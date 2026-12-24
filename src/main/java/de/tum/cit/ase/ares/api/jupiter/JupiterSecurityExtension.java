package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox.localize;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.*;
import org.junit.platform.commons.function.Try;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;

/**
 * Arms the security guard for a test method and for the constructor,
 * {@code @BeforeEach}, {@code @AfterEach}, {@code @BeforeAll} and
 * {@code @AfterAll} code around it. The class phases are guarded only if the
 * class itself carries {@code @Policy}. A per-method test instance is built
 * under the policy of its test method. It refuses to run while JUnit parallel
 * execution is enabled.
 */
@API(status = Status.INTERNAL)
public class JupiterSecurityExtension implements UnifiedInvocationInterceptor, TestInstantiationAwareExtension,
		TestInstancePreConstructCallback, BeforeTestExecutionCallback, AfterTestExecutionCallback, AfterEachCallback {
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
	/** JUnit setting that lets tests run in several threads at once. */
	private static final String PARALLEL_EXECUTION_ENABLED_KEY = "junit.jupiter.execution.parallel.enabled";

	private enum LifecycleState {
		PREPARING,
		PREPARED,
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
		return ExtensionContextScope.TEST_METHOD;
	}

	/**
	 * Refuses enabled parallel execution before a test instance is built, whether
	 * by its constructor or by a test instance factory, and reads the class's
	 * test-behaviour settings before any test code runs.
	 */
	@Override
	public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext extensionContext) {
		refuseParallelExecution(extensionContext);
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(extensionContext));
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
	 * Arms the guard while the constructor of a test class runs and closes it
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
			ReflectiveInvocationContext<java.lang.reflect.Constructor<T>> invocationContext,
			ExtensionContext extensionContext) throws Throwable {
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
	 * execution contexts.
	 */
	@Override
	public void beforeTestExecution(ExtensionContext extensionContext) throws Exception {
		try {
			prepareSecurityOnce(extensionContext);
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(extensionContext, failure);
		}
	}

	/**
	 * Reads the policy and arms the guard once for the given context. A second call
	 * for the same context does nothing, and a failure leaves the guard reset.
	 * Enabled parallel execution is refused before anything is reset or armed.
	 */
	private void prepareSecurityOnce(ExtensionContext extensionContext) {
		refuseParallelExecution(extensionContext);
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(extensionContext));
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		String stateKey = stateKey(extensionContext);
		synchronized (store) {
			LifecycleState state = store.get(stateKey, LifecycleState.class);
			if (state == LifecycleState.PREPARED || state == LifecycleState.PREPARING) {
				return;
			}
			store.put(stateKey, LifecycleState.PREPARING);
		}
		try {
			resetSettingsInStandardClassLoader();
			resetSettingsInBootstrapClassLoader();
			prepareSecurity(extensionContext);
			store.put(stateKey, LifecycleState.PREPARED);
		} catch (RuntimeException | Error failure) {
			store.remove(stateKey);
			try {
				resetSettingsInStandardClassLoader();
				resetSettingsInBootstrapClassLoader();
			} catch (RuntimeException | Error resetFailure) {
				failure.addSuppressed(resetFailure);
			}
			throw failure;
		}
	}

	/**
	 * Reads and arms the {@code @Policy} that applies, or the restrictive default
	 * when it names no file or a test method has none. A blank one that hides a
	 * farther policy file is refused before anything is read.
	 *
	 * @param extensionContext the context of the class or test.
	 * @throws SecurityException if the policy file or the code folder is unusable.
	 */
	void prepareSecurity(ExtensionContext extensionContext) {
		JupiterContext testContext = JupiterContext.of(extensionContext);
		Optional<Policy> policyOpt = ConfigurationUtils.findPolicy(testContext);
		boolean hasPolicyAnnotation = policyOpt.isPresent();
		boolean isAresActivated = policyOpt.map(Policy::activated).orElse(true);
		boolean isTestMethodPresent = testContext.testMethod().isPresent();

		if (isAresActivated && (hasPolicyAnnotation || isTestMethodPresent)) {
			Path policyPath = policyOpt.filter(p -> !p.value().isBlank())
					.map(JupiterSecurityExtension::testAndGetPolicyValue).orElse(null);
			Path withinPath = policyOpt.filter(p -> !p.withinPath().isBlank())
					.map(JupiterSecurityExtension::testAndGetPolicyWithinPath).orElse(Path.of(""));
			List<SecurityPolicyPreset> annotationPresets = policyOpt.map(ConfigurationUtils::annotationPresetsOf)
					.orElse(List.of());
			SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policyPath)
					.projectFolderPath(Path.of("").toAbsolutePath()).withinPath(withinPath)
					.annotationPresets(annotationPresets)
					.otherPolicyFilePaths(
							testClasses -> PolicyFilesOfTheRun.namedWith(extensionContext.getTestClass(), testClasses))
					.build().createTestCases().executeTestCases();
		}
	}

	/**
	 * Resets the security settings after each test method execution.
	 */
	@Override
	public void afterTestExecution(ExtensionContext extensionContext) throws Exception {
		try {
			closeSecurityOnce(extensionContext);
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
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(extensionContext, failure);
		}
	}

	/**
	 * Resets the guard once for the given context. It also reports a failed class
	 * transformation of the instrumentation agent.
	 */
	private static void closeSecurityOnce(ExtensionContext extensionContext) {
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		String stateKey = stateKey(extensionContext);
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
			resetSettingsInStandardClassLoader();
			resetSettingsInBootstrapClassLoader();
			store.remove(stateKey);
		}
	}

	/**
	 * Fails closed when JUnit parallel execution is enabled, read as JUnit reads
	 * it. The policy is one setting for the whole JVM, so a test that ends could
	 * lift it while another test still runs student code.
	 */
	private static void refuseParallelExecution(ExtensionContext extensionContext) {
		if (extensionContext.getConfigurationParameter(PARALLEL_EXECUTION_ENABLED_KEY, Boolean::parseBoolean)
				.orElse(false)) {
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
	 * Arms the guard for one invocation, such as a constructor, a lifecycle method
	 * or a test, and closes it afterwards. A failure is reported as
	 * {@link JupiterTestGuard#invocationFailure} allows, so setup code follows the
	 * same rules as the test.
	 */
	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		armForInvocation(extensionContext, invocationContext);
		T result = null;
		Throwable failure = null;
		try {
			result = invocation.proceed();
		} catch (Throwable t) {
			failure = t;
		} finally {
			try {
				closeSecurityOnce(extensionContext);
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
		return result;
	}

	public static void resetSettings(Class<?> javaTestCaseSettingsClass) {
		try {
			Method resetMethod = javaTestCaseSettingsClass.getDeclaredMethod("reset");
			resetMethod.setAccessible(true);
			resetMethod.invoke(null);
			resetMethod.setAccessible(false);
		} catch (NoSuchMethodException e) {
			throw new SecurityException(localize("security.settings.reset.method.not.found"), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.settings.reset.access.denied"), e);
		} catch (InvocationTargetException e) {
			throw new SecurityException(localize("security.settings.error.within.method"), e);
		}
	}

	/**
	 * Resets the settings in the standard (context) ClassLoader.
	 */
	public static void resetSettingsInStandardClassLoader() {
		String className = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";
		Try.call(() -> Class.forName(className, true, Thread.currentThread().getContextClassLoader()))
				.ifSuccess(JupiterSecurityExtension::resetSettings);
	}

	/**
	 * Attempts to reset the settings in the Bootstrap ClassLoader. This method
	 * silently fails if the class is not yet loaded in the Bootstrap ClassLoader,
	 * which happens before any instrumented code runs.
	 */
	public static void resetSettingsInBootstrapClassLoader() {
		try {
			// Use null as ClassLoader to load from Bootstrap ClassLoader
			// Use false to avoid class initialization
			Class<?> settingsClass = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", false,
					null);
			resetSettingsInClass(settingsClass);
		} catch (ClassNotFoundException e) {
			// Class not yet loaded in the bootstrap class loader: there is nothing to
			// reset, which is the only benign reason this can fail.
		}
	}

	static void resetSettingsInClass(Class<?> settingsClass) {
		try {
			resetSettingsWithMethod(settingsClass.getDeclaredMethod("reset"));
		} catch (NoSuchMethodException e) {
			// The class is present but its reset failed. Fail closed rather than let the
			// next test inherit stale security settings, matching resetSettings for the
			// standard class loader.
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
