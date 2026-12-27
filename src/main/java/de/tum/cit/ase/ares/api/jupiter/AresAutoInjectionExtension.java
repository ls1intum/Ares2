package de.tum.cit.ase.ares.api.jupiter;

import java.io.PrintStream;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.AfterClassTemplateInvocationCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeClassTemplateInvocationCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ClassTemplateInvocationContext;
import org.junit.jupiter.api.extension.ClassTemplateInvocationContextProvider;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.DynamicTestInvocationContext;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestInstanceFactoryContext;
import org.junit.jupiter.api.extension.TestInstancePreConstructCallback;
import org.junit.jupiter.api.extension.TestInstances;
import org.junit.jupiter.api.extension.TestInstantiationAwareExtension;
import org.junit.jupiter.api.extension.TestTemplateInvocationContext;
import org.junit.jupiter.api.extension.TestTemplateInvocationContextProvider;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;

/**
 * Runs Ares around every Jupiter test without an Ares annotation, once a build
 * plugin switched auto-injection on. JUnit finds it through the service file
 * when extension autodetection is enabled; without the plugin's activation key
 * it does nothing. Each part of the usual Ares chain that a test already
 * registers itself is left to that registration, so nothing runs twice.
 */
@API(status = Status.INTERNAL)
public class AresAutoInjectionExtension implements InvocationInterceptor, TestInstantiationAwareExtension,
		TestInstancePreConstructCallback, BeforeAllCallback, ExecutionCondition, TestTemplateInvocationContextProvider,
		ClassTemplateInvocationContextProvider, BeforeClassTemplateInvocationCallback,
		AfterClassTemplateInvocationCallback, BeforeEachCallback, AfterEachCallback, BeforeTestExecutionCallback,
		AfterTestExecutionCallback, ParameterResolver {

	/** Namespace of the values JUnit registered from extension fields. */
	private static final ExtensionContext.Namespace FIELD_VALUES = ExtensionContext.Namespace
			.create(AresAutoInjectionExtension.class);

	/**
	 * Makes the delegate that captures and mirrors console output, as
	 * {@code @JupiterAresTest} does. It runs once Ares supervises a class, before
	 * its test objects are built, since making it puts Ares's streams in front of
	 * the console, which a test object may keep in a field.
	 */
	private final Supplier<JupiterIOExtension> ioExtensionFactory;
	/** The console delegate once made, or null before Ares supervised a test. */
	private JupiterIOExtension ioExtension;
	/** Applies the hidden-test and deadline rules. */
	private final JupiterTestGuard testGuard;
	/** Prepares the policy and arms the security checks. */
	private final JupiterSecurityExtension securityExtension;
	/** Applies {@code @StrictTimeout}. */
	private final JupiterStrictTimeoutExtension timeoutExtension;
	/**
	 * The console in place when JUnit created this extension, behind the stream
	 * Ares puts in front of it, so capturing a hidden test's output cannot swallow
	 * the readiness line printed there.
	 */
	private final PrintStream console;

	/** Creates the extension JUnit registers through the service file. */
	public AresAutoInjectionExtension() {
		this(JupiterIOExtension::new, new JupiterTestGuard(), new JupiterSecurityExtension(),
				new JupiterStrictTimeoutExtension());
	}

	/** Creates the extension around the given delegates, for tests. */
	AresAutoInjectionExtension(JupiterIOExtension ioExtension, JupiterTestGuard testGuard,
			JupiterSecurityExtension securityExtension, JupiterStrictTimeoutExtension timeoutExtension) {
		this(() -> ioExtension, testGuard, securityExtension, timeoutExtension);
	}

	/**
	 * Creates the extension around the given delegates, the console delegate made
	 * on first use only, for tests.
	 */
	AresAutoInjectionExtension(Supplier<JupiterIOExtension> ioExtensionFactory, JupiterTestGuard testGuard,
			JupiterSecurityExtension securityExtension, JupiterStrictTimeoutExtension timeoutExtension) {
		this.ioExtensionFactory = ioExtensionFactory;
		this.testGuard = testGuard;
		this.securityExtension = securityExtension;
		this.timeoutExtension = timeoutExtension;
		this.console = PermanentConsoleStreams.behind(System.out);
	}

	/** One interception of one delegate, written once per JUnit callback. */
	@FunctionalInterface
	private interface Interception<T> {
		/** Lets the delegate intercept the given invocation. */
		T apply(InvocationInterceptor interceptor, Invocation<T> invocation) throws Throwable;
	}

	/**
	 * Builds the test object in the context of its test method, as the security
	 * extension needs.
	 */
	@Override
	public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
		keepConsoleIfSupervising(rootContext);
		return securityExtension.getTestInstantiationExtensionContextScope(rootContext);
	}

	/**
	 * Refuses parallel execution and reads the test-behaviour settings before a
	 * test object is built, as the security extension does.
	 */
	@Override
	public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext extensionContext) {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			securityExtension.preConstructTestInstance(factoryContext, extensionContext);
		}
	}

	/**
	 * Reports a failed static initialiser of the class, as the security extension
	 * does.
	 */
	@Override
	public void beforeAll(ExtensionContext extensionContext) {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			securityExtension.beforeAll(extensionContext);
		}
	}

	/**
	 * Lets the security extension initialise a class under its policy and the
	 * timeout end the limit of a template invocation. Neither disables a test.
	 */
	@Override
	public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			keepConsoleIfSupervising(extensionContext);
			ConditionEvaluationResult result = securityExtension.evaluateExecutionCondition(extensionContext);
			if (result.isDisabled()) {
				return result;
			}
		}
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			return timeoutExtension.evaluateExecutionCondition(extensionContext);
		}
		return ConditionEvaluationResult.enabled("Ares auto-injection disables no test");
	}

	/**
	 * Guards a template test and starts the limit between its invocations, before
	 * JUnit asks any provider for them.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsTestTemplate(ExtensionContext extensionContext) {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			keepConsoleIfSupervising(extensionContext);
			securityExtension.supportsTestTemplate(extensionContext);
		}
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			timeoutExtension.supportsTestTemplate(extensionContext);
		}
		return false;
	}

	/** Never called, as {@link #supportsTestTemplate} supports no template. */
	@Override
	public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Guards a template class as {@link #supportsTestTemplate} does a template
	 * test.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsClassTemplate(ExtensionContext extensionContext) {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			keepConsoleIfSupervising(extensionContext);
			securityExtension.supportsClassTemplate(extensionContext);
		}
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			timeoutExtension.supportsClassTemplate(extensionContext);
		}
		return false;
	}

	/** Never called, as {@link #supportsClassTemplate} supports no template. */
	@Override
	public Stream<ClassTemplateInvocationContext> provideClassTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Ends the time limit between invocations while one of a template class runs.
	 */
	@Override
	public void beforeClassTemplateInvocation(ExtensionContext extensionContext) {
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			timeoutExtension.beforeClassTemplateInvocation(extensionContext);
		}
	}

	/**
	 * Starts the time limit between invocations again after one of a template
	 * class.
	 */
	@Override
	public void afterClassTemplateInvocation(ExtensionContext extensionContext) {
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			timeoutExtension.afterClassTemplateInvocation(extensionContext);
		}
	}

	/** Supervises the constructor. */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
		return intercept(invocation, extensionContext, (interceptor, inner) -> interceptor
				.interceptTestClassConstructor(inner, invocationContext, extensionContext));
	}

	/** Supervises a {@code @BeforeAll} method. */
	@Override
	public void interceptBeforeAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptBeforeAllMethod(inner, invocationContext, extensionContext)));
	}

	/** Supervises a {@code @BeforeEach} method. */
	@Override
	public void interceptBeforeEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptBeforeEachMethod(inner, invocationContext, extensionContext)));
	}

	/** Supervises a {@code @Test} method. */
	@Override
	public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> invocationContext,
			ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptTestMethod(inner, invocationContext, extensionContext)));
	}

	/** Supervises a {@code @TestFactory} method. */
	@Override
	public <T> T interceptTestFactoryMethod(Invocation<T> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		return intercept(invocation, extensionContext, (interceptor, inner) -> interceptor
				.interceptTestFactoryMethod(inner, invocationContext, extensionContext));
	}

	/** Supervises a parameterised, repeated or other template invocation. */
	@Override
	public void interceptTestTemplateMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptTestTemplateMethod(inner, invocationContext, extensionContext)));
	}

	/** Supervises a dynamic test a {@code @TestFactory} returned. */
	@Override
	public void interceptDynamicTest(Invocation<Void> invocation, DynamicTestInvocationContext invocationContext,
			ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptDynamicTest(inner, invocationContext, extensionContext)));
	}

	/** Supervises an {@code @AfterEach} method. */
	@Override
	public void interceptAfterEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptAfterEachMethod(inner, invocationContext, extensionContext)));
	}

	/** Supervises an {@code @AfterAll} method. */
	@Override
	public void interceptAfterAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		intercept(invocation, extensionContext, (interceptor, inner) -> voidResult(
				() -> interceptor.interceptAfterAllMethod(inner, invocationContext, extensionContext)));
	}

	/**
	 * Starts holding back a hidden test's output, then console capture, in the
	 * order of {@code @JupiterAresTest}, so a custom I/O manager's set-up output of
	 * a hidden test is held back too, also when the test registers the guard
	 * itself, since JUnit calls that guard only after this extension.
	 */
	@Override
	public void beforeEach(ExtensionContext extensionContext) {
		if (holdsBackOutput(extensionContext)) {
			testGuard.beforeEach(extensionContext);
		}
		if (runs(JupiterIOExtension.class, extensionContext)) {
			io().beforeEach(extensionContext);
		}
	}

	/** Arms the security checks right before the test body. */
	@Override
	public void beforeTestExecution(ExtensionContext extensionContext) throws Exception {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			securityExtension.beforeTestExecution(extensionContext);
		}
	}

	/** Clears the security checks right after the test body. */
	@Override
	public void afterTestExecution(ExtensionContext extensionContext) throws Exception {
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			securityExtension.afterTestExecution(extensionContext);
		}
	}

	/**
	 * Starts the time limit between template invocations again, clears what is
	 * left, stops console capture, then stops holding back a hidden test's output,
	 * in the reverse order of {@code @JupiterAresTest}. Every step runs even if an
	 * earlier one fails, as JUnit runs each after-each callback; the first failure
	 * is thrown, with the later ones added to it.
	 */
	@Override
	public void afterEach(ExtensionContext extensionContext) throws Exception {
		List<VoidCall> steps = new ArrayList<>();
		if (runs(JupiterStrictTimeoutExtension.class, extensionContext)) {
			steps.add(() -> timeoutExtension.afterEach(extensionContext));
		}
		if (runs(JupiterSecurityExtension.class, extensionContext)) {
			steps.add(() -> securityExtension.afterEach(extensionContext));
		}
		if (runs(JupiterIOExtension.class, extensionContext)) {
			steps.add(() -> io().afterEach(extensionContext));
		}
		if (holdsBackOutput(extensionContext)) {
			steps.add(() -> testGuard.afterEach(extensionContext));
		}
		runAll(steps);
	}

	/**
	 * Whether this extension holds back a hidden test's output: when it adds the
	 * guard, or when it adds console capture, which has to run inside the held-back
	 * output even if the test registers the guard itself.
	 */
	private static boolean holdsBackOutput(ExtensionContext extensionContext) {
		return runs(JupiterTestGuard.class, extensionContext) || runs(JupiterIOExtension.class, extensionContext);
	}

	/**
	 * Runs every step, then throws the first failure with the later ones added to
	 * it.
	 */
	private static void runAll(List<VoidCall> steps) throws Exception {
		Throwable first = null;
		for (VoidCall step : steps) {
			try {
				step.run();
			} catch (Throwable failure) {
				first = collected(first, failure);
			}
		}
		if (first instanceof Exception exception) {
			throw exception;
		}
		if (first instanceof Error error) {
			throw error;
		}
		if (first != null) {
			throw new IllegalStateException(first);
		}
	}

	/** The first failure, with a later one added to it as suppressed. */
	private static Throwable collected(Throwable first, Throwable later) {
		if (first == null) {
			return later;
		}
		first.addSuppressed(later);
		return first;
	}

	/**
	 * Provides the console tester to a parameter of the running test method only,
	 * and never for a parameter of type {@link Object}, so it does not compete with
	 * other resolvers on tests that never asked for Ares.
	 */
	@Override
	public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		Class<?> type = parameterContext.getParameter().getType();
		return runs(JupiterIOExtension.class, extensionContext) && Object.class != type
				&& parameterContext.getDeclaringExecutable() instanceof Method method
				&& extensionContext.getTestMethod().filter(method::equals).isPresent()
				&& io().providesControllerFor(type);
	}

	/** Hands out the console tester of the running test. */
	@Override
	public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		return io().resolveParameter(parameterContext, extensionContext);
	}

	/**
	 * Wraps the invocation in each delegate the test does not register itself, the
	 * test guard outermost and the timeout innermost, as {@code @JupiterAresTest}
	 * orders them.
	 */
	private <T> T intercept(Invocation<T> invocation, ExtensionContext extensionContext, Interception<T> interception)
			throws Throwable {
		Invocation<T> current = invocation;
		List<InvocationInterceptor> chain = interceptorsFor(extensionContext);
		for (int index = chain.size() - 1; index >= 0; index--) {
			InvocationInterceptor interceptor = chain.get(index);
			current = new ChainedInvocation<>(interceptor, current, interception);
		}
		return current.proceed();
	}

	/**
	 * One link of the chain: proceeding lets the delegate intercept the inner
	 * invocation, and skipping skips the inner one, so a delegate that skips a
	 * phase it holds back reaches JUnit's own invocation.
	 *
	 * @param interceptor  the delegate
	 * @param inner        the invocation the delegate wraps
	 * @param interception how the delegate intercepts it
	 * @param <T>          the invocation's result type
	 */
	private record ChainedInvocation<T> (InvocationInterceptor interceptor, Invocation<T> inner,
			Interception<T> interception) implements Invocation<T> {

		/** Lets the delegate intercept the inner invocation. */
		@Override
		public T proceed() throws Throwable {
			return interception.apply(interceptor, inner);
		}

		/** Skips the inner invocation, and so in the end JUnit's own. */
		@Override
		public void skip() {
			inner.skip();
		}
	}

	/** The interceptors that run for this context, outermost first. */
	private List<InvocationInterceptor> interceptorsFor(ExtensionContext extensionContext) {
		List<InvocationInterceptor> chain = new ArrayList<>();
		if (!AresAutoInjectionSettings.of(extensionContext).supervising()) {
			return chain;
		}
		ReadinessConsole.keepConsole(extensionContext, console);
		Set<Class<?>> registered = registeredAresExtensions(extensionContext);
		addUnlessRegistered(chain, testGuard, registered);
		addUnlessRegistered(chain, securityExtension, registered);
		addUnlessRegistered(chain, timeoutExtension, registered);
		return chain;
	}

	/** The console delegate, made the first time Ares supervises a test. */
	private synchronized JupiterIOExtension io() {
		if (ioExtension == null) {
			ioExtension = ioExtensionFactory.get();
		}
		return ioExtension;
	}

	/**
	 * Keeps this extension's console for the readiness line while Ares runs, and
	 * makes the console delegate there, before any test object of the class is
	 * built, so a test object keeping the console in a field keeps Ares's stream.
	 */
	private void keepConsoleIfSupervising(ExtensionContext extensionContext) {
		if (AresAutoInjectionSettings.of(extensionContext).supervising()) {
			ReadinessConsole.keepConsole(extensionContext, console);
			if (runs(JupiterIOExtension.class, extensionContext)) {
				io();
			}
		}
	}

	/** Adds a delegate unless the test registers its class or a subclass itself. */
	private static void addUnlessRegistered(List<InvocationInterceptor> chain, InvocationInterceptor delegate,
			Set<Class<?>> registered) {
		if (registered.stream().noneMatch(type -> delegate.getClass().isAssignableFrom(type))) {
			chain.add(delegate);
		}
	}

	/** Whether this extension runs the given delegate for the context. */
	private static boolean runs(Class<? extends Extension> delegateType, ExtensionContext extensionContext) {
		return AresAutoInjectionSettings.of(extensionContext).supervising()
				&& registeredAresExtensions(extensionContext).stream().noneMatch(delegateType::isAssignableFrom);
	}

	/**
	 * The Ares extensions the test, its class or, for an inner class, an enclosing
	 * class registers itself, through an Ares annotation, {@code @ExtendWith} or a
	 * {@code @RegisterExtension} field. A static nested class does not count what
	 * its enclosing class registers, since JUnit does not apply that to it.
	 */
	static Set<Class<?>> registeredAresExtensions(ExtensionContext extensionContext) {
		Set<Class<?>> registered = new HashSet<>();
		if (registrationScope(extensionContext)
				.anyMatch(element -> AnnotationSupport.isAnnotated(element, JupiterAresTest.class))) {
			registered.addAll(List.of(JupiterIOExtension.class, JupiterTestGuard.class, JupiterSecurityExtension.class,
					JupiterStrictTimeoutExtension.class));
		}
		registrationScope(extensionContext)
				.flatMap(element -> AnnotationSupport.findRepeatableAnnotations(element, ExtendWith.class).stream())
				.forEach(extendWith -> registered.addAll(List.of(extendWith.value())));
		extensionContext.getTestClass().ifPresent(type -> addFieldRegistrations(type, extensionContext, registered));
		return registered;
	}

	/**
	 * The test method and the classes whose registrations JUnit applies to it: the
	 * test class and, for an inner class, its enclosing classes.
	 */
	private static Stream<AnnotatedElement> registrationScope(ExtensionContext extensionContext) {
		Stream<Class<?>> classes = extensionContext.getTestClass().map(type -> Stream.<Class<?>>iterate(type,
				Objects::nonNull, AresAutoInjectionExtension::enclosingClassOfInner)).orElseGet(Stream::empty);
		return Stream.concat(extensionContext.getTestMethod().stream(), classes);
	}

	/**
	 * Adds what the class, and for an inner class its enclosing classes, register
	 * through {@code @RegisterExtension} fields: each field's declared type and the
	 * value JUnit registered, an instance field's only once a test instance holding
	 * it exists, since JUnit registers it only then.
	 */
	private static void addFieldRegistrations(Class<?> testClass, ExtensionContext extensionContext,
			Set<Class<?>> registered) {
		List<Object> instances = extensionContext.getTestInstances().map(TestInstances::getAllInstances)
				.orElse(List.of());
		for (Class<?> type = testClass; type != null; type = enclosingClassOfInner(type)) {
			addExtendWithFields(type, instances, registered);
			for (Field field : AnnotationSupport.findAnnotatedFields(type, RegisterExtension.class)) {
				if (Modifier.isStatic(field.getModifiers())) {
					registered.add(field.getType());
					registered.addAll(registeredValueTypes(field, null, extensionContext));
				} else {
					instances.stream().filter(field.getDeclaringClass()::isInstance).forEach(instance -> {
						registered.add(field.getType());
						registered.addAll(registeredValueTypes(field, instance, extensionContext));
					});
				}
			}
		}
	}

	/**
	 * Adds what the fields of one class, inherited ones included, register through
	 * {@code @ExtendWith}: an instance field's extensions only once a test instance
	 * holding it exists, since JUnit registers them only then.
	 *
	 * @param type       the class
	 * @param instances  the test instances that exist now
	 * @param registered the set to add to
	 */
	private static void addExtendWithFields(Class<?> type, List<Object> instances, Set<Class<?>> registered) {
		for (Field field : ReflectionSupport.findFields(type, AresAutoInjectionExtension::extendsWith,
				HierarchyTraversalMode.TOP_DOWN)) {
			if (Modifier.isStatic(field.getModifiers())
					|| instances.stream().anyMatch(field.getDeclaringClass()::isInstance)) {
				AnnotationSupport.findRepeatableAnnotations(field, ExtendWith.class)
						.forEach(extendWith -> registered.addAll(List.of(extendWith.value())));
			}
		}
	}

	/**
	 * Whether a field carries {@code @ExtendWith}, directly or through a composed
	 * annotation.
	 *
	 * @param field the field
	 * @return whether it registers an extension that way
	 */
	private static boolean extendsWith(Field field) {
		return !AnnotationSupport.findRepeatableAnnotations(field, ExtendWith.class).isEmpty();
	}

	/**
	 * The class of a field's registered value, read once and kept in the context of
	 * the field's class or instance, so later changes do not count. JUnit registers
	 * static fields before any callback, instance fields after every
	 * post-processor.
	 *
	 * @param field            the field
	 * @param instance         the instance, or null
	 * @param extensionContext the asking context
	 * @return the value's class, or none
	 */
	private static List<Class<?>> registeredValueTypes(Field field, Object instance,
			ExtensionContext extensionContext) {
		ExtensionContext owner = instance == null ? classContextOf(field.getDeclaringClass(), extensionContext)
				: instanceContextOf(instance, extensionContext);
		return owner.getStore(FIELD_VALUES).computeIfAbsent(new RegisteredField(field, instance),
				key -> new ValueTypes(ReflectionSupport.tryToReadFieldValue(field, instance).toOptional()
						.<List<Class<?>>>map(value -> List.of(value.getClass())).orElse(List.of())),
				ValueTypes.class).types();
	}

	/**
	 * The outermost context, from the given one up, that holds the test instance,
	 * which is the class's context when the class shares one instance.
	 */
	private static ExtensionContext instanceContextOf(Object instance, ExtensionContext extensionContext) {
		ExtensionContext owner = extensionContext;
		for (Optional<ExtensionContext> parent = extensionContext.getParent(); parent
				.isPresent(); parent = parent.get().getParent()) {
			if (parent.get().getTestInstances().map(TestInstances::getAllInstances).orElse(List.of()).stream()
					.anyMatch(held -> held == instance)) {
				owner = parent.get();
			}
		}
		return owner;
	}

	/**
	 * The nearest class context, from the given one up, whose class declares or
	 * inherits the field, or the given context if there is none.
	 */
	private static ExtensionContext classContextOf(Class<?> declaringClass, ExtensionContext extensionContext) {
		for (Optional<ExtensionContext> context = Optional.of(extensionContext); context
				.isPresent(); context = context.get().getParent()) {
			ExtensionContext candidate = context.get();
			if (candidate.getTestMethod().isEmpty()
					&& candidate.getTestClass().filter(declaringClass::isAssignableFrom).isPresent()) {
				return candidate;
			}
		}
		return extensionContext;
	}

	/**
	 * The enclosing class of an inner class, whose registrations JUnit applies to
	 * it too, or null for any other class.
	 */
	private static Class<?> enclosingClassOfInner(Class<?> type) {
		return Modifier.isStatic(type.getModifiers()) ? null : type.getEnclosingClass();
	}

	/**
	 * The class of the value JUnit registered from one field, none for a field
	 * without a value.
	 *
	 * @param types the value's class, or none
	 */
	private record ValueTypes(List<Class<?>> types) {
	}

	/**
	 * A store key for one field of one test instance, or of no instance for a
	 * static field, which matches the instance by identity rather than equality.
	 */
	private static final class RegisteredField {

		/** The field. */
		private final Field field;
		/** The test instance, or null for a static field. */
		private final Object instance;

		/**
		 * Creates the key.
		 *
		 * @param field    the field
		 * @param instance the test instance, or null for a static field
		 */
		RegisteredField(Field field, Object instance) {
			this.field = field;
			this.instance = instance;
		}

		/** Equal for the same field of the very same instance. */
		@Override
		public boolean equals(Object other) {
			return other instanceof RegisteredField key && key.field.equals(field) && key.instance == instance;
		}

		/** Hashes the field and the instance's identity. */
		@Override
		public int hashCode() {
			return 31 * field.hashCode() + System.identityHashCode(instance);
		}
	}

	/** Runs a call without a result, for interceptions of {@code Void} methods. */
	private static Void voidResult(VoidCall call) throws Throwable {
		call.run();
		return null;
	}

	/** A call without a result that may throw. */
	@FunctionalInterface
	private interface VoidCall {
		/** Runs the call. */
		void run() throws Throwable;
	}
}
