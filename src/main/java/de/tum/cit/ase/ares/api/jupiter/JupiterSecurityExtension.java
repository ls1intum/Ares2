package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox.localize;

import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassTemplate;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.*;
import org.junit.platform.commons.annotation.Testable;
import org.junit.platform.commons.function.Try;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ModifierSupport;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.internal.AbandonedRun;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.internal.TimeoutUtils;
import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;
import de.tum.cit.ase.ares.api.securitytest.TrustedTestClassResolver;

/**
 * Arms the guard for a test method, the code around it, and what JUnit builds
 * or closes around a template, factory or parameterised class. Class phases are
 * guarded only if the class carries {@code @Policy}. After a test, code it left
 * running gets the allowances of an enclosing container, or none; the thread
 * that ended it goes unchecked. It refuses parallel execution.
 */
@API(status = Status.INTERNAL)
public class JupiterSecurityExtension
		implements UnifiedInvocationInterceptor, TestInstantiationAwareExtension, TestInstancePreConstructCallback,
		BeforeAllCallback, BeforeTestExecutionCallback, AfterTestExecutionCallback, AfterEachCallback,
		ExecutionCondition, TestTemplateInvocationContextProvider, ClassTemplateInvocationContextProvider {
	/** Namespace of the guard state in the extension store. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(JupiterSecurityExtension.class);
	/** Store key for the guard state of a test method. */
	private static final String POLICY_PREPARED_KEY = "policy-prepared";
	/**
	 * Store key for the guard state of callbacks that run without a test method. It
	 * differs from the method key because a store lookup also reads the parent's
	 * entries, and a method must never see a state of the class.
	 */
	private static final String CLASS_POLICY_PREPARED_KEY = "class-policy-prepared";
	/**
	 * Store key prefix for the guard state of a container, armed while JUnit builds
	 * or closes what it runs. The container's unique ID completes it, as a store
	 * lookup also reads the entries of enclosing containers.
	 */
	private static final String TEMPLATE_POLICY_PREPARED_KEY = "template-policy-prepared:";
	/** Store key for the resource that closes the guard of a container. */
	private static final String TEMPLATE_CLOSER_KEY = "template-guard-closer";
	/**
	 * Store key for the innermost armed container, read from below, so ending a
	 * test inside it arms the container again.
	 */
	private static final String ARMED_CONTAINER_KEY = "armed-container";
	/**
	 * Store key prefix for the policy last prepared for a context; the context's
	 * unique ID completes it.
	 */
	private static final String PREPARED_POLICY_KEY = "prepared-policy:";
	/**
	 * Store key prefix for the guard state while a class with a policy is
	 * initialised; the class context's unique ID completes it.
	 */
	private static final String CLASS_INITIALISATION_KEY = "class-initialisation:";
	/** Store key for the failure of a class's static initialiser. */
	private static final String INITIALISER_FAILURE_KEY = "initialiser-failure";
	/**
	 * Store key prefix for the resource that ends a pause no test followed; the key
	 * of the paused guard state completes it.
	 */
	private static final String PAUSE_CLOSER_KEY = "pause-closer:";
	/** Store key for the resource that sets the default locales again. */
	private static final String LOCALES_RESTORER_KEY = "default-locales-restorer";
	/** Store key for the default locales a template test or factory starts with. */
	private static final String TEMPLATE_LOCALES_KEY = "template-default-locales";
	/**
	 * Store key prefix for the default locales a class or test starts with; the
	 * context's unique ID completes it.
	 */
	private static final String FORMER_LOCALES_KEY = "former-default-locales:";
	/** Store key for the default locales each dynamic test of a factory gets. */
	private static final String DYNAMIC_TEST_LOCALES_KEY = "dynamic-test-default-locales";
	/** The settings class whose two copies hold the armed policy. */
	private static final String SETTINGS_CLASS_NAME = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";
	/** JUnit setting that lets tests run in several threads at once. */
	private static final String PARALLEL_EXECUTION_ENABLED_KEY = "junit.jupiter.execution.parallel.enabled";
	/**
	 * The console in place when JUnit created this extension, behind the stream
	 * Ares puts in front of it, so capturing a hidden test's output cannot swallow
	 * the readiness line printed there.
	 */
	private final PrintStream console = PermanentConsoleStreams.behind(System.out);
	/** Marks the last suspension of the checks, a new object for each one. */
	private static volatile Object lastSuspension;

	/**
	 * Store key of the test cases a test method's earlier phase created and whose
	 * analysis passed, kept for its later phases. The invocations of a template
	 * find those of the template, since a store lookup also reads the entries of
	 * enclosing contexts.
	 */
	private static final String ANALYSED_POLICY_KEY = "analysed-policy";

	/**
	 * What a {@code @Policy} annotation says about the policy to arm.
	 *
	 * @param policyPath        the policy file, or {@code null}
	 * @param withinPath        the analysed part of the project
	 * @param annotationPresets the presets the annotation adds
	 */
	record NamedPolicy(@Nullable Path policyPath, Path withinPath, List<SecurityPolicyPreset> annotationPresets) {
	}

	/**
	 * Test cases whose analysis passed in an earlier phase of a test method, or for
	 * the template it is an invocation of.
	 *
	 * @param policy   the policy they were created for
	 * @param director the created test cases
	 */
	private record AnalysedPolicy(NamedPolicy policy, SecurityPolicyReaderAndDirector director) {
	}

	/**
	 * Holds the innermost armed container in a store. The store closes what it
	 * holds that can be closed, and a context can, so the context is not stored
	 * itself.
	 *
	 * @param context  the armed container
	 * @param prepared the policy prepared for it, or empty if it armed none
	 */
	private record ArmedContainer(ExtensionContext context, Optional<SecurityPolicyReaderAndDirector> prepared) {
	}

	/** How far the guard of one context is. */
	private enum LifecycleState {
		/** It is being armed. */
		PREPARING,
		/** It is armed. */
		PREPARED,
		/** Its allowances stay for the test ahead. */
		PAUSED,
		/** It is being closed. */
		CLOSED
	}

	// <editor-fold desc="Lifecycle Callbacks">

	/**
	 * Makes JUnit hand the constructor interception the context of the test method,
	 * so the policy on that method is known when a per-method test instance is
	 * created. A shared instance is still built under the class context.
	 */
	@Override
	public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
		keepConsoleIfSupervising(rootContext);
		return ExtensionContextScope.TEST_METHOD;
	}

	/**
	 * Keeps this extension's console for the readiness line of a run a build plugin
	 * supervises, before a test could replace {@code System.out}.
	 *
	 * @param extensionContext any context of the run
	 */
	private void keepConsoleIfSupervising(ExtensionContext extensionContext) {
		if (AresAutoInjectionSettings.of(extensionContext).supervising()) {
			ReadinessConsole.keepConsole(extensionContext, console);
		}
	}

	/**
	 * Refuses enabled parallel execution before a test instance is built, whether
	 * by its constructor or by a test instance factory, and reads the class's
	 * test-behaviour settings before any test code runs. An instance for one test
	 * can change the language, so what the test starts with is remembered first. A
	 * shared instance is built before {@link #beforeAll}, so a failed initialiser
	 * is reported here too.
	 */
	@Override
	public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext extensionContext) {
		refuseParallelExecution(extensionContext);
		if (extensionContext.getTestMethod().isPresent()) {
			keepDefaultLocales(extensionContext);
		}
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(extensionContext));
		reportFailedInitialiser(extensionContext);
	}

	/** Reports a failed static initialiser, as the class is not skipped. */
	@Override
	public void beforeAll(ExtensionContext extensionContext) {
		reportFailedInitialiser(extensionContext);
	}

	/**
	 * Initialises a class with a policy under it, before JUnit does so for a static
	 * {@code @TempDir} field for example. It never disables a test, and a later
	 * condition may still skip the class, so a failure is only kept here and
	 * reported once JUnit runs the class.
	 */
	@Override
	public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
		keepConsoleIfSupervising(extensionContext);
		DefaultLocales former = keepDefaultLocales(extensionContext);
		AbandonedRun.watchThisJvm();
		if (AbandonedRun.isThisJvmAbandoned()) {
			return ConditionEvaluationResult.enabled("Ares fails each test, since an earlier one still runs");
		}
		if (extensionContext.getTestMethod().isEmpty() && !isContainer(extensionContext)) {
			inItsLanguage(extensionContext, former, () -> {
				try {
					initialiseTestClassUnderItsPolicy(extensionContext);
				} catch (RuntimeException | Error failure) {
					extensionContext.getStore(NAMESPACE).put(INITIALISER_FAILURE_KEY, failure);
				}
			});
		}
		return ConditionEvaluationResult.enabled("Ares guards what JUnit runs in this container");
	}

	/**
	 * Guards a template test before JUnit asks any provider for its invocations.
	 * JUnit calls this only for a template no condition skipped.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsTestTemplate(ExtensionContext extensionContext) {
		guardTemplate(extensionContext);
		return false;
	}

	/** Never called, as {@link #supportsTestTemplate} supports no template. */
	@Override
	public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Guards a template class as {@link #supportsTestTemplate} does a template test
	 * and initialises it under its policy.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsClassTemplate(ExtensionContext extensionContext) {
		guardTemplate(extensionContext);
		return false;
	}

	/** Never called, as {@link #supportsClassTemplate} supports no template. */
	@Override
	public Stream<ClassTemplateInvocationContext> provideClassTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Arms the guard for a template and initialises a template class. What fails
	 * here is shown as the policy's feedback settings and the tests' visibility
	 * allow. Once the run is abandoned, even a template without a policy is
	 * refused.
	 *
	 * @param extensionContext the context of the template test or class
	 */
	private void guardTemplate(ExtensionContext extensionContext) {
		keepConsoleIfSupervising(extensionContext);
		inItsLanguage(extensionContext, DefaultLocales.now(), () -> {
			AbandonedRun.refuseLaterTestsInThisJvm();
			try {
				guardContainer(extensionContext);
			} catch (RuntimeException | Error failure) {
				throw JupiterTestGuard.containerFailure(extensionContext, failure);
			}
			initialiseTestClassUnderItsPolicy(extensionContext);
		});
	}

	/**
	 * Runs an action in the language {@link UseLocale} names on the test or class,
	 * which JUnit applies only later, so its messages follow it.
	 *
	 * @param extensionContext the context of the test or class
	 * @param former           the default locales to set again afterwards
	 * @param action           what to run
	 */
	private static void inItsLanguage(ExtensionContext extensionContext, DefaultLocales former, Runnable action) {
		Optional<UseLocale> language = AnnotationSupport.findAnnotation(extensionContext.getElement(), UseLocale.class);
		language.ifPresent(named -> Locale.setDefault(new Locale(named.value())));
		try {
			action.run();
		} finally {
			language.ifPresent(named -> former.restore());
		}
	}

	/**
	 * Arms the guard for a container with a policy, since an argument source, a
	 * factory's stream or a closed argument can run student code. A container whose
	 * policy is deactivated suspends the checks instead. Either holds until the
	 * container ends.
	 *
	 * @param extensionContext the context of the container
	 */
	private void guardContainer(ExtensionContext extensionContext) {
		if (!armsAPolicy(extensionContext) && !hasDeactivatedPolicy(extensionContext)) {
			return;
		}
		prepareSecurityOnce(extensionContext, containerKey(extensionContext));
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		store.put(ARMED_CONTAINER_KEY, new ArmedContainer(extensionContext, Optional.ofNullable(store
				.get(PREPARED_POLICY_KEY + extensionContext.getUniqueId(), SecurityPolicyReaderAndDirector.class))));
		store.put(TEMPLATE_CLOSER_KEY,
				(AutoCloseable) () -> closeSecurityOnce(extensionContext, containerKey(extensionContext)));
	}

	/**
	 * Throws the failure {@link #evaluateExecutionCondition} kept, if any.
	 *
	 * @param extensionContext the context of the class
	 */
	private static void reportFailedInitialiser(ExtensionContext extensionContext) {
		Throwable failure = extensionContext.getStore(NAMESPACE).get(INITIALISER_FAILURE_KEY, Throwable.class);
		if (failure instanceof Error error) {
			throw error;
		}
		if (failure != null) {
			throw (RuntimeException) failure;
		}
	}

	/**
	 * Remembers the default locales when JUnit enters a class or test, and sets
	 * them again when it has left it, so a language student code chooses does not
	 * reach later tests. Only the first call for a context does so, which for a
	 * test with an instance of its own comes before that is built. An invocation of
	 * a template test starts with those of the template, since its argument source
	 * may have changed them.
	 *
	 * @param extensionContext the context of the class or test
	 * @return the locales the context starts with
	 */
	private static DefaultLocales keepDefaultLocales(ExtensionContext extensionContext) {
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		String formerKey = FORMER_LOCALES_KEY + extensionContext.getUniqueId();
		DefaultLocales former = store.get(formerKey, DefaultLocales.class);
		if (former != null) {
			return former;
		}
		boolean isTest = extensionContext.getTestMethod().isPresent();
		if (isTest) {
			Optional.ofNullable(store.get(TEMPLATE_LOCALES_KEY, DefaultLocales.class))
					.ifPresent(DefaultLocales::restore);
		}
		DefaultLocales locales = DefaultLocales.now();
		store.put(formerKey, locales);
		store.put(LOCALES_RESTORER_KEY, (AutoCloseable) locales::restore);
		if (isTest && isContainer(extensionContext)) {
			store.put(TEMPLATE_LOCALES_KEY, locales);
		}
		return locales;
	}

	/**
	 * Whether a context is a container in which JUnit runs student code between its
	 * tests: a template test or a parameterised class, not one of their
	 * invocations, or a test factory.
	 */
	private static boolean isContainer(ExtensionContext extensionContext) {
		Optional<Method> testMethod = extensionContext.getTestMethod();
		if (testMethod.isPresent()) {
			return isFactory(extensionContext) || AnnotationSupport.isAnnotated(testMethod.get(), TestTemplate.class)
					&& extensionContext.getParent().flatMap(ExtensionContext::getTestMethod).isEmpty();
		}
		return extensionContext.getTestClass()
				.filter(testClass -> AnnotationSupport.isAnnotated(testClass, ClassTemplate.class)).isPresent();
	}

	/** Whether a context is that of a test factory. */
	private static boolean isFactory(ExtensionContext extensionContext) {
		return AnnotationSupport.isAnnotated(extensionContext.getTestMethod(), TestFactory.class);
	}

	/**
	 * Names the state key of a container, unique to it.
	 */
	private static String containerKey(ExtensionContext extensionContext) {
		return TEMPLATE_POLICY_PREPARED_KEY + extensionContext.getUniqueId();
	}

	/**
	 * Initialises the test class of a class context under the class's policy, so
	 * its static initialiser runs under it if nothing initialised it earlier. A
	 * class without a policy, or in an exercise that switched Ares off, is left to
	 * JUnit. If the policy cannot be armed, the class is not initialised here, and
	 * each test under it fails with the reason. JUnit can still initialise the
	 * class earlier, for a static {@code @TempDir} or {@code @RegisterExtension}
	 * field, and nothing is checked then.
	 */
	private void initialiseTestClassUnderItsPolicy(ExtensionContext extensionContext) {
		Optional<Class<?>> testClass = extensionContext.getTestClass();
		if (extensionContext.getTestMethod().isPresent() || testClass.isEmpty()
				|| AresAutoInjectionSettings.of(extensionContext).switchedOff() || !hasActivePolicy(extensionContext)) {
			return;
		}
		boolean armedAsContainer = isContainer(extensionContext);
		String stateKey = CLASS_INITIALISATION_KEY + extensionContext.getUniqueId();
		try {
			if (!armedAsContainer) {
				prepareSecurityOnce(extensionContext, stateKey);
			}
		} catch (RuntimeException | Error failure) {
			return;
		}
		try {
			initialiseThenClose(testClass.get(), extensionContext,
					armedAsContainer ? Optional.empty() : Optional.of(stateKey));
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.initialiserFailure(extensionContext, failure);
		}
	}

	/**
	 * Initialises a test class and then closes the guard armed for it, so a failure
	 * is reported only once the guard is closed. The initialiser runs under the
	 * strict timeout of the class, as its constructor does, and like the class's
	 * other shared phases it shows no output of a hidden class and waits for its
	 * deadline. A thread the initialiser started keeps its allowances for the tests
	 * ahead.
	 *
	 * @param testClass        the class to initialise
	 * @param extensionContext the class's context
	 * @param stateKey         the store key of the guard to close, if any
	 */
	private void initialiseThenClose(Class<?> testClass, ExtensionContext extensionContext, Optional<String> stateKey) {
		try {
			JupiterTestGuard.runBeforeSharedPhases(extensionContext,
					() -> TimeoutUtils.performTimeoutExecution(
							() -> Class.forName(testClass.getName(), true, testClass.getClassLoader()),
							JupiterContext.of(extensionContext)));
		} catch (RuntimeException | Error failure) {
			throw failure;
		} catch (Throwable e) {
			throw new IllegalStateException(e);
		} finally {
			stateKey.ifPresent(key -> closeSecurityOnce(extensionContext, key, true));
		}
	}

	/**
	 * Whether a deactivated {@code @Policy} applies to the given context.
	 */
	private static boolean hasDeactivatedPolicy(ExtensionContext extensionContext) {
		return TestContextUtils.findAnnotationIn(JupiterContext.of(extensionContext), Policy.class)
				.filter(policy -> !policy.activated()).isPresent();
	}

	/**
	 * Whether an activated {@code @Policy} applies to the given context, or, where
	 * none does, the standard policy of a build plugin.
	 */
	private static boolean hasActivePolicy(ExtensionContext extensionContext) {
		return TestContextUtils.findAnnotationIn(JupiterContext.of(extensionContext), Policy.class)
				.map(Policy::activated).orElseGet(() -> hasStandardPolicy(extensionContext));
	}

	/**
	 * Whether a build plugin supervises the run and a plugin policy holds where no
	 * {@code @Policy} applies: the named standard policy, or, without one, the
	 * built-in policy for a class phase whose class has a test without a
	 * {@code @Policy} of its own, since that test runs under it anyway.
	 *
	 * @param extensionContext the context of the class or test
	 * @return whether the exercise's standard or built-in policy applies
	 */
	private static boolean hasStandardPolicy(ExtensionContext extensionContext) {
		AresAutoInjectionSettings settings = AresAutoInjectionSettings.of(extensionContext);
		return settings.supervising() && (!settings.standardPolicy().isBlank()
				|| extensionContext.getTestMethod().isEmpty() && extensionContext.getTestClass()
						.filter(JupiterSecurityExtension::hasATestWithoutItsOwnPolicy).isPresent());
	}

	/**
	 * Whether a class, or a {@code @Nested} class inside it that JUnit runs, has a
	 * test that no {@code @Policy} of its own, of its class or of a nested class
	 * covers. A method JUnit never runs as a test does not count.
	 *
	 * @param testClass the class
	 * @return whether such a test exists
	 */
	static boolean hasATestWithoutItsOwnPolicy(Class<?> testClass) {
		if (AnnotationSupport.isAnnotated(testClass, Policy.class)) {
			return false;
		}
		return AnnotationSupport.findAnnotatedMethods(testClass, Testable.class, HierarchyTraversalMode.TOP_DOWN)
				.stream().filter(JupiterSecurityExtension::isMethodJUnitRuns)
				.anyMatch(method -> !AnnotationSupport.isAnnotated(method, Policy.class))
				|| ReflectionSupport.findNestedClasses(testClass, JupiterTestGuard::isNestedClassJUnitRuns).stream()
						.anyMatch(JupiterSecurityExtension::hasATestWithoutItsOwnPolicy);
	}

	/**
	 * Whether JUnit can run an annotated method as a test, which it does for no
	 * private, static or abstract one.
	 *
	 * @param method the method
	 * @return whether it can
	 */
	private static boolean isMethodJUnitRuns(Method method) {
		return ModifierSupport.isNotPrivate(method) && ModifierSupport.isNotStatic(method)
				&& ModifierSupport.isNotAbstract(method);
	}

	/**
	 * Arms the guard before a setup method runs and leaves it armed for the test. A
	 * failure or abort closes it again, because the callback that normally does so
	 * is then skipped.
	 */
	@Override
	public void interceptBeforeEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedArmedUntilTestEnds(invocation, extensionContext, invocationContext);
	}

	/**
	 * Arms the guard while the constructor of a test class runs and pauses it
	 * afterwards. For a per-method instance the policy is that of the test method.
	 * If the guard cannot be armed, the constructor does not run and the test
	 * fails, even one JUnit would skip, as the constructor may call student code,
	 * and its failure is shown as the policy's feedback settings allow. A failed
	 * installation of the instrumentation is reported first. A shared instance is
	 * built under the class context, so the guard is armed only for a class with a
	 * policy.
	 */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
		try {
			prepareSecurityOnce(extensionContext);
		} catch (RuntimeException | Error armingFailure) {
			JavaInstrumentationAgent.throwIfActivationFailed();
			throw JupiterTestGuard.callbackFailure(extensionContext, armingFailure);
		}
		return interceptGenericInvocation(invocation, extensionContext, Optional.of(invocationContext));
	}

	/**
	 * Arms the guard, runs the invocation and leaves the guard armed for the test
	 * that follows. It closes the guard only when the invocation throws, because
	 * the callback that usually closes it is not reached then; the failure is then
	 * reported as {@link JupiterTestGuard#invocationFailure} allows.
	 */
	private <T> T proceedArmedUntilTestEnds(Invocation<T> invocation, ExtensionContext extensionContext,
			ReflectiveInvocationContext<Method> invocationContext) throws Throwable {
		armForInvocation(extensionContext, Optional.<ReflectiveInvocationContext<?>>of(invocationContext));
		try {
			return invocation.proceed();
		} catch (Throwable failure) {
			try {
				closeSecurityOnce(extensionContext);
			} catch (Throwable closeFailure) {
				failure.addSuppressed(closeFailure);
			}
			throw JupiterTestGuard.invocationFailure(extensionContext, failure);
		}
	}

	/**
	 * Sets up the security policy before each test method execution.
	 * <p>
	 * This callback is used as a reliable alternative to
	 * {@link InvocationInterceptor#interceptTestTemplateMethod} and
	 * {@link InvocationInterceptor#interceptTestMethod}, which are not invoked when
	 * tests are executed via {@code EngineTestKit} (e.g., in meta-tests). Lifecycle
	 * callbacks like {@link BeforeTestExecutionCallback} are reliably called in all
	 * execution contexts. JUnit builds the dynamic tests of a factory after its
	 * method returned, so a factory is guarded as a container as well, and the
	 * default locales are remembered for them.
	 */
	@Override
	public void beforeTestExecution(ExtensionContext extensionContext) throws Exception {
		try {
			if (isFactory(extensionContext)) {
				guardContainer(extensionContext);
			}
			prepareSecurityOnce(extensionContext);
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(extensionContext, failure);
		}
	}

	/**
	 * Arms the guard once for the given context, under the store key of its level.
	 */
	private void prepareSecurityOnce(ExtensionContext extensionContext) {
		prepareSecurityOnce(extensionContext, stateKey(extensionContext));
	}

	/**
	 * Reads the policy and arms the guard once for the given context and key. Only
	 * the calling thread goes unchecked meanwhile. Other threads keep what they may
	 * do now: nothing after a test, the class's allowances after its set-up. A
	 * second call does nothing, and a failure leaves the test ended and an
	 * enclosing container armed again. Enabled parallel execution is refused before
	 * anything else.
	 */
	private void prepareSecurityOnce(ExtensionContext extensionContext, String stateKey) {
		AbandonedRun.refuseLaterTestsInThisJvm();
		refuseParallelExecution(extensionContext);
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(extensionContext));
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		synchronized (store) {
			LifecycleState state = store.get(stateKey, LifecycleState.class);
			if (state == LifecycleState.PREPARED || state == LifecycleState.PREPARING) {
				return;
			}
			store.put(stateKey, LifecycleState.PREPARING);
		}
		if (isFactory(extensionContext) || !isContainer(extensionContext)) {
			JupiterTestGuard.collectRefusals(extensionContext);
		}
		try {
			exemptThisThread(extensionContext, stateKey);
			prepareSecurity(extensionContext);
			store.put(stateKey, LifecycleState.PREPARED);
		} catch (RuntimeException | Error failure) {
			store.remove(stateKey);
			try {
				endSupervisionInBothClassLoaders();
				rearmEnclosingContainer(extensionContext, stateKey);
			} catch (RuntimeException | Error resetFailure) {
				failure.addSuppressed(resetFailure);
			}
			throw failure;
		}
	}

	/**
	 * Lets the calling thread go unchecked while a policy is read and armed. If it
	 * already does, nothing changes, so a thread an unguarded set-up started goes
	 * unchecked until then too. The allowances stay for other threads if they are
	 * those of an enclosing container, or of this very test, whose set-up runs
	 * before a test factory is guarded as a container. Any other test that is still
	 * armed was never closed, so it is ended.
	 *
	 * @param extensionContext the context to prepare
	 * @param stateKey         the store key of its guard state
	 */
	private void exemptThisThread(ExtensionContext extensionContext, String stateKey) {
		if (JavaAOPTestCaseSettings.isSupervisionEnded()) {
			invokeInBothClassLoaders("moveExemptionToCallingThread");
		} else if (enclosingArmedContainer(extensionContext, stateKey).isPresent() || extensionContext
				.getStore(NAMESPACE).get(stateKey(extensionContext), LifecycleState.class) == LifecycleState.PREPARED) {
			invokeInBothClassLoaders("pauseSupervision");
		} else {
			endSupervisionInBothClassLoaders();
		}
	}

	/**
	 * Reads and arms the {@code @Policy} that applies, a build plugin's standard
	 * policy, or the restrictive default. A policy reader from another place than
	 * this extension is refused. A deactivated policy lifts the checks for all but
	 * left-over threads. A class phase without a policy only keeps supervision
	 * ended. A plugin that switched Ares off makes this do nothing.
	 *
	 * @param extensionContext the context of the class or test.
	 * @throws SecurityException if the policy, its reader or the code folder is
	 *                           unusable.
	 */
	void prepareSecurity(ExtensionContext extensionContext) {
		AresAutoInjectionSettings settings = AresAutoInjectionSettings.of(extensionContext);
		if (settings.switchedOff() || AbandonedRun.isThisJvmAbandoned()) {
			return;
		}
		keepConsoleIfSupervising(extensionContext);
		if (armsAPolicy(extensionContext)) {
			requireSameOrigin(JupiterSecurityExtension.class, policyDirectorType());
			JupiterContext testContext = JupiterContext.of(extensionContext);
			PolicyPathResolver.Resolution resolution = settings.supervising()
					? recordingFailure(extensionContext, ReadinessConsole.FailureCode.POLICY_UNREADABLE,
							() -> PolicyPathResolver.resolve(testContext, settings))
					: PolicyPathResolver.resolve(testContext, settings);
			NamedPolicy policy = new NamedPolicy(resolution.policyPath(), resolution.withinPath(),
					resolution.annotationPresets());
			SecurityPolicyReaderAndDirector prepared = testContext.testMethod().isPresent()
					? armPhaseOfTestMethod(extensionContext, policy)
					: createTestCases(extensionContext, policy).executeTestCases();
			extensionContext.getStore(NAMESPACE).put(PREPARED_POLICY_KEY + extensionContext.getUniqueId(), prepared);
		} else if (hasDeactivatedPolicy(extensionContext)) {
			suspendSupervisionInBothClassLoaders();
		} else {
			invokeInBothClassLoaders("keepSupervisionEnded");
		}
	}

	/**
	 * Names the class that reads the policy and arms the guard. Tests override it
	 * to check that a class of another origin is refused.
	 *
	 * @return the policy reader and director class
	 */
	Class<?> policyDirectorType() {
		return SecurityPolicyReaderAndDirector.class;
	}

	/**
	 * Refuses a class that was not loaded by the same class loader and from the
	 * same location as a reference class. It stops a copy of the policy reader
	 * placed earlier on the class path, but not one that also replaces this
	 * extension, so the reserved-package build check stays the real boundary.
	 *
	 * @param reference the class whose origin counts as Ares' own
	 * @param candidate the class to check
	 * @throws SecurityException if the loader or the location differs, or a
	 *                           location is unknown
	 */
	static void requireSameOrigin(Class<?> reference, Class<?> candidate) {
		URL referenceLocation = locationOf(reference);
		URL candidateLocation = locationOf(candidate);
		if (reference.getClassLoader() != candidate.getClassLoader() || referenceLocation == null
				|| candidateLocation == null || !referenceLocation.toString().equals(candidateLocation.toString())) {
			throw new SecurityException(localize("security.jupiter.director.origin", candidate.getName(),
					candidateLocation, referenceLocation));
		}
	}

	/**
	 * Returns where a class was loaded from.
	 *
	 * @param type the class
	 * @return its code source location, or null if it has none
	 */
	private static URL locationOf(Class<?> type) {
		CodeSource source = type.getProtectionDomain().getCodeSource();
		return source == null ? null : source.getLocation();
	}

	/**
	 * Arms the policy for one phase of a test method, such as its constructor, a
	 * setup method or the test itself. Test cases whose analysis passed in an
	 * earlier phase of the same test, or for the template or factory it belongs to,
	 * are armed again without analysing while nothing they depend on has changed.
	 * Otherwise they are created and analysed afresh, and kept only once that
	 * passed.
	 *
	 * @param extensionContext the context of the test method
	 * @param policy           the policy the annotation names
	 * @return the armed test cases
	 */
	private SecurityPolicyReaderAndDirector armPhaseOfTestMethod(ExtensionContext extensionContext,
			NamedPolicy policy) {
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		AnalysedPolicy analysed = store.get(ANALYSED_POLICY_KEY, AnalysedPolicy.class);
		if (analysed != null && analysed.policy().equals(policy) && analysed.director().analysisStillApplies()) {
			return analysed.director().rearmTestCases();
		}
		store.remove(ANALYSED_POLICY_KEY);
		SecurityPolicyReaderAndDirector director = createTestCases(extensionContext, policy).executeTestCases();
		store.put(ANALYSED_POLICY_KEY, new AnalysedPolicy(policy, director));
		return director;
	}

	/**
	 * Reads the policy and creates its test cases for the project in the working
	 * directory. Under an active build plugin the project is the plugin's project
	 * directory, the test classes it found are exempted too, and the compiled code
	 * and the backend are checked and the readiness line printed before anything is
	 * armed.
	 *
	 * @param extensionContext the context of the class or test
	 * @param policy           the policy that applies
	 * @return the created test cases, not yet analysed or armed
	 */
	SecurityPolicyReaderAndDirector createTestCases(ExtensionContext extensionContext, NamedPolicy policy) {
		AresAutoInjectionSettings settings = AresAutoInjectionSettings.of(extensionContext);
		return settings.supervising() ? createVerifiedTestCases(extensionContext, policy, settings)
				: directorFor(extensionContext, policy, settings, List.of()).createTestCases();
	}

	/**
	 * Creates the test cases under an active plugin and checks them before anything
	 * is armed, so the readiness line is printed before any student code runs.
	 */
	private static SecurityPolicyReaderAndDirector createVerifiedTestCases(ExtensionContext extensionContext,
			NamedPolicy policy, AresAutoInjectionSettings settings) {
		SecurityPolicyReaderAndDirector director = recordingFailure(extensionContext,
				ReadinessConsole.FailureCode.POLICY_UNREADABLE,
				() -> createdMatchingTheCompiledCode(directorFor(extensionContext, policy, settings,
						TrustedTestClassResolver.testClassNamesOnlyIn(settings.testClassesDirectories(),
								extensionContext.getTestClass().map(Class::getClassLoader).orElse(null)))));
		TestCaseAbstractFactoryAndBuilder factory = director.factoryAndBuilder();
		recordingFailure(extensionContext, ReadinessConsole.FailureCode.BACKEND_UNAVAILABLE, () -> {
			AresInitializationVerifier.verify(factory.aopMode(), settings);
			factory.requireEnforcementInPlace();
			return factory;
		});
		ReadinessConsole.print(extensionContext, ReadinessConsole.initializedLine(policy.policyPath(),
				settings.projectDirectory(), configurationNameOf(factory)));
		return director;
	}

	/**
	 * Creates the test cases of a director and checks that the compiled code
	 * matches their scope.
	 *
	 * @param director the reader and director of the policy
	 * @return the director with its test cases created, not yet armed
	 * @throws SecurityException if the compiled code does not match the scope
	 */
	private static SecurityPolicyReaderAndDirector createdMatchingTheCompiledCode(
			SecurityPolicyReaderAndDirector director) {
		SecurityPolicyReaderAndDirector created = director.createTestCases();
		created.factoryAndBuilder().requireCompiledCodeToMatchThePolicy();
		return created;
	}

	/**
	 * Builds the reader and director for a policy, protecting the policy files of
	 * the other tests of this run. The project is the plugin's project directory
	 * under an active plugin, and the working directory otherwise.
	 *
	 * @param extensionContext      the context of the class or test
	 * @param policy                the policy that applies
	 * @param settings              the build plugin's settings
	 * @param additionalTestClasses the test class names the build plugin found
	 * @return the reader and director
	 */
	private static SecurityPolicyReaderAndDirector directorFor(ExtensionContext extensionContext, NamedPolicy policy,
			AresAutoInjectionSettings settings, List<String> additionalTestClasses) {
		Path projectFolder = settings.active() ? settings.projectDirectory() : Path.of("").toAbsolutePath();
		return SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy.policyPath())
				.projectFolderPath(projectFolder).withinPath(policy.withinPath())
				.annotationPresets(policy.annotationPresets())
				.otherPolicyFilePaths(testClasses -> PolicyFilesOfTheRun.namedWith(extensionContext.getTestClass(),
						withFound(testClasses, additionalTestClasses), projectFolder, standardPolicyOf(settings)))
				.additionalTestClasses(additionalTestClasses).build();
	}

	/**
	 * The test classes a policy lists, followed by those the build plugin found, so
	 * the policies of tests in another test JVM are found too.
	 *
	 * @param listed the test classes the policy lists
	 * @param found  the test classes the build plugin found
	 * @return both, each once
	 */
	private static List<String> withFound(List<String> listed, List<String> found) {
		return Stream.concat(listed.stream(), found.stream()).distinct().toList();
	}

	/**
	 * The standard policy a build plugin names, relative to its project directory,
	 * which later tests without a {@code @Policy} run under.
	 *
	 * @param settings the build plugin's settings
	 * @return the policy file, empty without a plugin or a named policy
	 */
	private static Optional<Path> standardPolicyOf(AresAutoInjectionSettings settings) {
		return Optional.of(settings.standardPolicy()).filter(value -> settings.active() && !value.isBlank())
				.map(Path::of);
	}

	/**
	 * Runs a step, printing the {@code FAILED} readiness line with the given code
	 * and the failure's own message if it throws.
	 */
	private static <T> T recordingFailure(ExtensionContext extensionContext, ReadinessConsole.FailureCode code,
			Supplier<T> step) {
		try {
			return step.get();
		} catch (RuntimeException failure) {
			try {
				ReadinessConsole.print(extensionContext, ReadinessConsole.failedLine(code, failure.getMessage()));
			} catch (RuntimeException printFailure) {
				failure.addSuppressed(printFailure);
			}
			throw failure;
		}
	}

	/** The programming language configuration name of the modes a factory runs. */
	static String configurationNameOf(TestCaseAbstractFactoryAndBuilder factory) {
		return "JAVA_USING_" + factory.buildMode().name() + "_" + factory.architectureMode().name() + "_AND_"
				+ factory.aopMode().name();
	}

	/**
	 * Ends the test after its method. If that ran on a thread of its own, the
	 * thread JUnit goes on with goes unchecked instead of that one.
	 */
	@Override
	public void afterTestExecution(ExtensionContext extensionContext) throws Exception {
		try {
			closeSecurityOnce(extensionContext);
			invokeInBothClassLoaders("moveExemptionToCallingThread");
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(extensionContext, failure);
		}
	}

	/**
	 * Closes the guard if nothing else did, for example when an interceptor outside
	 * this extension failed a setup method after it had returned. JUnit calls this
	 * for every test, even when {@link #afterTestExecution} was skipped.
	 */
	@Override
	public void afterEach(ExtensionContext extensionContext) throws Exception {
		try {
			closeSecurityOnce(extensionContext);
			invokeInBothClassLoaders("moveExemptionToCallingThread");
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(extensionContext, failure);
		}
	}

	/**
	 * Closes the guard once for the given context, under the store key of its
	 * level.
	 */
	private void closeSecurityOnce(ExtensionContext extensionContext) {
		closeSecurityOnce(extensionContext, stateKey(extensionContext));
	}

	/**
	 * Ends the test once for the given context and key: its allowances go, so code
	 * it left running is refused.
	 */
	private void closeSecurityOnce(ExtensionContext extensionContext, String stateKey) {
		closeSecurityOnce(extensionContext, stateKey, false);
	}

	/**
	 * Ends or pauses the guard once. While the test is ahead, threads keep the
	 * allowances until the next arming or the end of the context. Then an armed
	 * container around it is armed again. Also reports a failed class
	 * transformation of the agent.
	 *
	 * @param extensionContext the context of the class or test
	 * @param stateKey         the store key of its guard state
	 * @param testIsAhead      whether to pause the guard instead of ending the test
	 */
	private void closeSecurityOnce(ExtensionContext extensionContext, String stateKey, boolean testIsAhead) {
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		synchronized (store) {
			LifecycleState state = store.get(stateKey, LifecycleState.class);
			if (state == null || state == LifecycleState.CLOSED) {
				return;
			}
			store.put(stateKey, LifecycleState.CLOSED);
		}
		try {
			JavaInstrumentationAgent.throwIfTransformationFailed();
		} finally {
			if (testIsAhead) {
				invokeInBothClassLoaders(armsAPolicy(extensionContext) ? "pauseSupervision" : "keepSupervisionEnded");
				store.put(stateKey, LifecycleState.PAUSED);
				store.put(PAUSE_CLOSER_KEY + stateKey, (AutoCloseable) () -> endPause(extensionContext, stateKey));
			} else {
				invokeInBothClassLoaders(
						isOneOfSeveral(extensionContext, stateKey) ? "pauseSupervision" : "endSupervision");
				store.remove(stateKey);
			}
			rearmEnclosingContainer(extensionContext, stateKey);
		}
	}

	/**
	 * Whether a context is one invocation of an armed template test or one dynamic
	 * test of an armed factory. The same policy then holds after it as before.
	 *
	 * @param extensionContext the context of the class or test
	 * @param stateKey         the store key of its guard state
	 * @return whether the container of the same test method goes on after it
	 */
	private static boolean isOneOfSeveral(ExtensionContext extensionContext, String stateKey) {
		Optional<Method> testMethod = JupiterContext.of(extensionContext).testMethod();
		return testMethod.isPresent() && armsAPolicy(extensionContext)
				&& enclosingArmedContainer(extensionContext, stateKey).map(ArmedContainer::context)
						.filter(container -> !container.equals(extensionContext)).map(ExtensionContext::getTestMethod)
						.filter(testMethod::equals).isPresent();
	}

	/**
	 * Ends a guard that is still paused when its context closes, as after a test
	 * that was skipped once its instance was built.
	 *
	 * @param extensionContext the context of the class or test
	 * @param stateKey         the store key of its guard state
	 */
	private void endPause(ExtensionContext extensionContext, String stateKey) {
		if (extensionContext.getStore(NAMESPACE).get(stateKey, LifecycleState.class) == LifecycleState.PAUSED) {
			closeSecurityOnce(extensionContext, stateKey);
		}
	}

	/**
	 * Arms the innermost armed container around a context again, after a test in it
	 * or the container's own phase has ended. A container that itself ends looks
	 * for the one around it. The container's settings are published again, without
	 * reading its policy or checking the compiled classes a second time. If its
	 * policy is deactivated, the checks are suspended again only after a phase that
	 * armed no policy either, so code an active test left running stays refused. An
	 * abandoned run arms nothing again.
	 */
	private void rearmEnclosingContainer(ExtensionContext extensionContext, String closedKey) {
		if (AbandonedRun.isThisJvmAbandoned()) {
			return;
		}
		enclosingArmedContainer(extensionContext, closedKey)
				.filter(container -> armsAPolicy(container.context()) || !armsAPolicy(extensionContext))
				.ifPresent(container -> container.prepared().ifPresentOrElse(
						SecurityPolicyReaderAndDirector::publishSettingsAgain,
						() -> prepareSecurity(container.context())));
	}

	/**
	 * Finds the innermost armed container around a guard. For the guard of a
	 * container itself that is the one around it.
	 *
	 * @param extensionContext the context of the guard
	 * @param stateKey         the store key of its state
	 * @return the armed container, if any
	 */
	private static Optional<ArmedContainer> enclosingArmedContainer(ExtensionContext extensionContext,
			String stateKey) {
		Optional<ExtensionContext> searchFrom = stateKey.equals(containerKey(extensionContext))
				? extensionContext.getParent()
				: Optional.of(extensionContext);
		return searchFrom.map(context -> context.getStore(NAMESPACE).get(ARMED_CONTAINER_KEY, ArmedContainer.class))
				.filter(container -> container.context().getStore(NAMESPACE).get(containerKey(container.context()),
						LifecycleState.class) == LifecycleState.PREPARED);
	}

	/**
	 * Whether preparing a context arms a policy rather than suspending the checks:
	 * its policy is not deactivated, and it is a test method, has a {@code @Policy}
	 * or falls under a build plugin's standard policy.
	 */
	private static boolean armsAPolicy(ExtensionContext extensionContext) {
		JupiterContext testContext = JupiterContext.of(extensionContext);
		Optional<Policy> policyOpt = TestContextUtils.findAnnotationIn(testContext, Policy.class);
		return policyOpt.map(Policy::activated).orElse(true) && (policyOpt.isPresent()
				|| testContext.testMethod().isPresent() || hasStandardPolicy(extensionContext));
	}

	/**
	 * Fails closed when JUnit parallel execution is enabled, read as JUnit reads
	 * it, unless a build plugin switched Ares off. The policy is one setting for
	 * the whole JVM, so a test that ends could lift it while another test still
	 * runs student code.
	 */
	private static void refuseParallelExecution(ExtensionContext extensionContext) {
		if (extensionContext.getConfigurationParameter(PARALLEL_EXECUTION_ENABLED_KEY, Boolean::parseBoolean)
				.orElse(false) && !AresAutoInjectionSettings.of(extensionContext).switchedOff()) {
			throw new SecurityException(localize("security.policy.parallel.execution.refused"));
		}
	}

	/**
	 * Picks the store key that matches the level of the given context.
	 */
	private static String stateKey(ExtensionContext extensionContext) {
		return extensionContext.getTestMethod().isPresent() ? POLICY_PREPARED_KEY : CLASS_POLICY_PREPARED_KEY;
	}

	// </editor-fold>

	/**
	 * Arms the guard before an invocation. The architecture check runs here, so a
	 * blocked action it finds is reported like one the invocation itself raises
	 * ({@link #reportedFailure}).
	 */
	private void armForInvocation(ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		try {
			prepareSecurityOnce(extensionContext);
		} catch (RuntimeException | Error armingFailure) {
			throw reportedFailure(extensionContext, invocationContext, armingFailure);
		}
	}

	/**
	 * The failure to throw for an invocation. A failure of the test method itself
	 * is thrown unchanged, because the outer guard reports it with its type intact;
	 * a constructor or lifecycle failure goes through
	 * {@link JupiterTestGuard#invocationFailure}.
	 */
	private static Throwable reportedFailure(ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext, Throwable failure) {
		return isTestBody(extensionContext, invocationContext) ? failure
				: JupiterTestGuard.invocationFailure(extensionContext, failure);
	}

	/**
	 * Whether an invocation is the test itself: the test method, or a dynamic test,
	 * which comes without a reflective context.
	 */
	private static boolean isTestBody(ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) {
		return invocationContext.isEmpty()
				|| invocationContext.get().getExecutable().equals(extensionContext.getTestMethod().orElse(null));
	}

	/**
	 * Whether an invocation that did not fail comes before the test: a constructor,
	 * a set-up method of the class or a test factory, whose dynamic tests follow. A
	 * thread it started keeps its allowances.
	 */
	private static boolean isBeforeTheTest(Optional<ReflectiveInvocationContext<?>> invocationContext) {
		return invocationContext.<Executable>map(ReflectiveInvocationContext::getExecutable)
				.filter(executable -> executable instanceof Constructor
						|| AnnotationSupport.isAnnotated(executable, BeforeAll.class)
						|| AnnotationSupport.isAnnotated(executable, TestFactory.class))
				.isPresent();
	}

	/**
	 * Arms the guard for one invocation, such as a constructor, a lifecycle method
	 * or a test, and closes it afterwards. A failure is reported as
	 * {@link JupiterTestGuard#invocationFailure} allows, so setup code follows the
	 * same rules as the test. A dynamic test gets the default locales from when its
	 * factory returned, since code that made the test may have changed them.
	 */
	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		Optional<DefaultLocales> ofTheFactory = invocationContext.isEmpty()
				? Optional.ofNullable(
						extensionContext.getStore(NAMESPACE).get(DYNAMIC_TEST_LOCALES_KEY, DefaultLocales.class))
				: Optional.empty();
		ofTheFactory.ifPresent(DefaultLocales::restore);
		armForInvocation(extensionContext, invocationContext);
		T result = null;
		Throwable failure = null;
		try {
			result = invocation.proceed();
		} catch (Throwable t) {
			failure = t;
		} finally {
			ofTheFactory.ifPresent(DefaultLocales::restore);
			try {
				closeSecurityOnce(extensionContext, stateKey(extensionContext),
						failure == null && isBeforeTheTest(invocationContext));
			} catch (Throwable teardownFailure) {
				if (failure == null) {
					throw teardownFailure;
				}
				failure.addSuppressed(teardownFailure);
			}
		}
		if (failure != null) {
			throw reportedFailure(extensionContext, invocationContext, failure);
		}
		if (isFactoryMethod(extensionContext, invocationContext)) {
			extensionContext.getStore(NAMESPACE).put(DYNAMIC_TEST_LOCALES_KEY, DefaultLocales.now());
		}
		return result;
	}

	/**
	 * Tells whether JUnit calls the factory method itself, not a method around it
	 * or one of its dynamic tests.
	 *
	 * @param extensionContext  the context JUnit called with
	 * @param invocationContext the called method, or empty for a dynamic test
	 * @return whether it is the factory method
	 */
	private static boolean isFactoryMethod(ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) {
		return isFactory(extensionContext) && invocationContext.map(ReflectiveInvocationContext::getExecutable)
				.equals(extensionContext.getTestMethod());
	}

	/**
	 * Ends the current test in both copies of the settings, see
	 * {@code JavaAOPTestCaseSettings.endSupervision}.
	 */
	static void endSupervisionInBothClassLoaders() {
		invokeInBothClassLoaders("endSupervision");
	}

	/**
	 * Lifts the checks in both copies of the settings, see
	 * {@code JavaAOPTestCaseSettings.suspendSupervision}.
	 *
	 * @return what names this suspension for {@link #liftSuspension}
	 */
	static Object suspendSupervisionInBothClassLoaders() {
		Object suspension = new Object();
		lastSuspension = suspension;
		invokeInBothClassLoaders("suspendSupervision");
		return suspension;
	}

	/**
	 * Ends a suspension in both copies of the settings, unless another test was
	 * armed or suspended the checks since.
	 *
	 * @param suspension what {@link #suspendSupervisionInBothClassLoaders} returned
	 */
	static void liftSuspension(Object suspension) {
		if (suspension == lastSuspension && JavaAOPTestCaseSettings.isSupervisionSuspended()) {
			invokeInBothClassLoaders("liftSuspension");
		}
	}

	/**
	 * Runs a static method of the settings class, by name, in the copy of the
	 * standard class loader and in that of the boot class loader. A copy that is
	 * not loaded has nothing to change.
	 */
	private static void invokeInBothClassLoaders(String methodName) {
		Try.call(() -> Class.forName(SETTINGS_CLASS_NAME, true, Thread.currentThread().getContextClassLoader()))
				.ifSuccess(settingsClass -> invokeSettingsMethod(settingsClass, methodName));
		Try.call(() -> Class.forName(SETTINGS_CLASS_NAME, false, null))
				.ifSuccess(settingsClass -> invokeSettingsMethod(settingsClass, methodName));
	}

	/**
	 * Runs a static method of one copy of the settings class. A missing method
	 * fails closed, so no test inherits the settings of the one before.
	 */
	static void invokeSettingsMethod(Class<?> settingsClass, String methodName) {
		try {
			resetSettingsWithMethod(settingsClass.getDeclaredMethod(methodName));
		} catch (NoSuchMethodException e) {
			throw new SecurityException(localize("security.settings.reset.method.not.found"), e);
		}
	}

	static void resetSettingsWithMethod(Method resetMethod) {
		try {
			resetMethod.invoke(null);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.settings.reset.access.denied"), e);
		} catch (InvocationTargetException e) {
			throw new SecurityException(localize("security.settings.error.within.method"), e);
		}
	}

	public static Path testAndGetPolicyValue(Policy policyAnnotation) {
		String policyValue = policyAnnotation.value();
		if (policyValue.isBlank()) {
			throw new SecurityException(localize("security.policy.reader.path.blank"));
		}
		try {
			Path policyPath = Path.of(policyValue);
			if (!policyPath.toFile().exists()) {
				throw new SecurityException(localize("security.policy.reader.path.not.exists", policyPath));
			}
			return policyPath;
		} catch (InvalidPathException e) {
			throw new SecurityException(localize("security.policy.reader.path.invalid", policyValue));
		}
	}

	public static Path testAndGetPolicyWithinPath(Policy policyAnnotation) {
		String policyValue = policyAnnotation.withinPath();
		try {
			Path policyWithinPath = Path.of(policyValue);
			if (!policyWithinPath.startsWith("classes") && !policyWithinPath.startsWith("test-classes")) {
				throw new SecurityException(localize("security.policy.within.path.wrong.bytecode.path", policyValue));
			}
			return policyWithinPath;
		} catch (InvalidPathException e) {
			throw new SecurityException(localize("security.policy.within.path.invalid", policyValue));
		}
	}
}
