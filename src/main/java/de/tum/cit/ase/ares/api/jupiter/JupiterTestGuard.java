package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.internal.ReportingUtils.doProceedAndPostProcess;
import static de.tum.cit.ase.ares.api.internal.ReportingUtils.redactHiddenLifecycleFailure;
import static de.tum.cit.ase.ares.api.internal.TestGuardUtils.checkForHidden;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.*;
import org.junit.platform.commons.support.AnnotationSupport;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;

/**
 * This class' main purpose is to guard the {@link HiddenTest}s execution and
 * evaluate the {@link Deadline}.
 *
 * @author Christian Femers
 */
@API(status = Status.INTERNAL)
public final class JupiterTestGuard
		implements UnifiedInvocationInterceptor, BeforeAllCallback, BeforeEachCallback, AfterEachCallback {

	/** Store namespace for the hidden stream capture. */
	private static final ExtensionContext.Namespace CAPTURE_NAMESPACE = ExtensionContext.Namespace
			.create(JupiterTestGuard.class);
	/** Store key for the capture installed before test callbacks. */
	private static final String CAPTURE_KEY = "hiddenOutputCapture"; //$NON-NLS-1$

	/**
	 * Checks the policy's visibility entries once for a class that carries an Ares
	 * annotation itself, so a refused entry fails the class once, before any of its
	 * tests run, instead of every test. Runs only where JUnit registers the guard
	 * on the class: {@code @Public} or {@code @Hidden} on the class. A policy that
	 * cannot be read is left to the tests. Fixes the class's scheduling time.
	 */
	@Override
	public void beforeAll(ExtensionContext context) {
		decisionTime(context);
		ConfigurationUtils.requireVisibilityEntriesMatch(JupiterContext.of(context));
	}

	/** Starts capture before I/O managers and other test callbacks run. */
	@Override
	public void beforeEach(ExtensionContext context) {
		if (isHidden(context)) {
			context.getStore(CAPTURE_NAMESPACE).put(CAPTURE_KEY, HiddenOutputCapture.start());
		}
	}

	/** Restores the streams after I/O managers and other callbacks complete. */
	@Override
	public void afterEach(ExtensionContext context) {
		HiddenOutputCapture capture = context.getStore(CAPTURE_NAMESPACE).remove(CAPTURE_KEY,
				HiddenOutputCapture.class);
		if (capture != null) {
			capture.close();
		}
	}

	/**
	 * Makes JUnit hand the constructor interception the context of the test method,
	 * so a per-method test instance is judged by its own test's visibility. A
	 * shared instance is still built under the class context.
	 */
	@Override
	public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
		return ExtensionContextScope.TEST_METHOD;
	}

	/**
	 * Hides a hidden test constructor's output and failure details. A per-test
	 * instance is judged by its own test, a shared one by its class. A per-test
	 * instance of a hidden test is built only when the test itself may run, so
	 * before the deadline it fails with the test's scheduling message instead. A
	 * shared instance is not built while no test of its class may run, and fails
	 * the class with that message.
	 */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
		decisionTime(extensionContext);
		boolean shared = extensionContext.getTestMethod().isEmpty();
		if (!shared && isHidden(extensionContext)) {
			JupiterContext jupiterContext = holdBackUntilScheduled(extensionContext);
			HiddenOutputCapture capture = HiddenOutputCapture.start();
			try {
				return doProceedAndPostProcess(invocation, jupiterContext);
			} finally {
				capture.close();
			}
		}
		if (shared) {
			Optional<RuntimeException> heldBack = sharedPhaseDecision(extensionContext);
			if (heldBack.isPresent()) {
				throw heldBack.get();
			}
		}
		return proceedWithLifecycleCapture(invocation, extensionContext, shared);
	}

	/**
	 * Hides class setup output when the class includes hidden tests, and skips the
	 * setup while no test of the class may run.
	 */
	@Override
	public void interceptBeforeAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithSharedPhase(invocation, extensionContext);
	}

	/**
	 * Hides setup output for a hidden test, and holds the setup back until the test
	 * itself may run.
	 */
	@Override
	public void interceptBeforeEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithLifecycleCapture(invocation, extensionContext, false);
	}

	/**
	 * Hides teardown output for a hidden test, and holds the teardown back until
	 * the test itself may run.
	 */
	@Override
	public void interceptAfterEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithLifecycleCapture(invocation, extensionContext, false);
	}

	/**
	 * Hides class teardown output when the class includes hidden tests, and skips
	 * the teardown while no test of the class may run.
	 */
	@Override
	public void interceptAfterAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithSharedPhase(invocation, extensionContext);
	}

	/** Checks the deadline and reports a supervised test result. */
	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		JupiterContext jupiterContext = JupiterContext.of(extensionContext);
		checkForHidden(jupiterContext, decisionTime(extensionContext));
		return doProceedAndPostProcess(invocation, jupiterContext);
	}

	/**
	 * Runs a lifecycle phase with output capture if it belongs to a hidden test. A
	 * hidden test's own phase runs only when the test may run; a phase shared by
	 * the class runs as before.
	 */
	private static <T> T proceedWithLifecycleCapture(Invocation<T> invocation, ExtensionContext context, boolean shared)
			throws Throwable {
		boolean hidden = isHidden(context);
		if (!hidden && !(shared && containsHiddenTest(context))) {
			return invocation.proceed();
		}
		if (!shared) {
			return doProceedAndPostProcess(invocation, holdBackUntilScheduled(context));
		}
		HiddenOutputCapture capture = HiddenOutputCapture.start();
		try {
			if (hidden) {
				return doProceedAndPostProcess(invocation, JupiterContext.of(context));
			}
			try {
				return invocation.proceed();
			} catch (Throwable failure) {
				throw redactHiddenLifecycleFailure(failure);
			}
		} finally {
			capture.close();
		}
	}

	/**
	 * Runs a {@code @BeforeAll} or {@code @AfterAll} method, or skips it when the
	 * class's shared phases are held back. Each test then fails on its own with its
	 * scheduling message, as a hidden test held back does.
	 *
	 * @param invocation the shared phase.
	 * @param context    the class's context.
	 * @throws Throwable the phase's failure, redacted when hidden.
	 */
	private static void proceedWithSharedPhase(Invocation<Void> invocation, ExtensionContext context) throws Throwable {
		if (sharedPhaseDecision(context).isPresent()) {
			invocation.skip();
			return;
		}
		proceedWithLifecycleCapture(invocation, context, true);
	}

	/**
	 * The time every scheduling decision of a top-level test class and its
	 * {@code @Nested} classes uses: read once, at the first event Ares sees, so
	 * setup, tests and teardown follow one decision even if a date passes mid-run.
	 *
	 * @param context any context of the class, its tests or its nested classes.
	 * @return the scheduling time
	 */
	private static ZonedDateTime decisionTime(ExtensionContext context) {
		ExtensionContext outermost = context;
		while (outermost.getParent().flatMap(ExtensionContext::getTestClass).isPresent()) {
			outermost = outermost.getParent().get();
		}
		return outermost.getStore(CAPTURE_NAMESPACE).computeIfAbsent(
				new DecisionTimeKey(outermost.getTestClass().orElse(null)), key -> TestGuardUtils.schedulingTime(),
				ZonedDateTime.class);
	}

	/**
	 * The store key of a top-level class's scheduling time.
	 *
	 * @param testClass the top-level test class.
	 */
	private record DecisionTimeKey(Class<?> testClass) {
	}

	/**
	 * Whether a class's shared phases are held back, decided once, at its first
	 * shared phase, and kept for the class, so its teardown runs exactly when its
	 * setup ran.
	 *
	 * @param context the class's context.
	 * @return the refusal holding the phases back; empty when they run.
	 */
	private static Optional<RuntimeException> sharedPhaseDecision(ExtensionContext context) {
		SharedDecision decision = context.getStore(CAPTURE_NAMESPACE).computeIfAbsent(
				new SharedDecisionKey(context.getTestClass().orElse(null)),
				key -> new SharedDecision(sharedPhaseHeldBack(context).orElse(null)), SharedDecision.class);
		return Optional.ofNullable(decision.heldBack());
	}

	/**
	 * The store key of a class's shared-phase decision. It names the class, since a
	 * nested class's store also sees the entries of the classes around it.
	 *
	 * @param testClass the class whose shared phases are decided.
	 */
	private record SharedDecisionKey(Class<?> testClass) {
	}

	/**
	 * A class's shared-phase decision.
	 *
	 * @param heldBack the refusal holding the phases back, or null when they run.
	 */
	private record SharedDecision(RuntimeException heldBack) {
	}

	/**
	 * Why a class's shared phases are held back: every test the class declares or
	 * inherits, {@code @Nested} ones included and {@code @Disabled} ones left out,
	 * is hidden and may not run now. Any other test lets them run, even one JUnit
	 * leaves out by selection or another condition. A policy that cannot be read
	 * holds them back, since every test then fails.
	 *
	 * @param context the class's context.
	 * @return the first test's refusal, redacted when the class is hidden; empty
	 *         when the shared phases may run.
	 */
	private static Optional<RuntimeException> sharedPhaseHeldBack(ExtensionContext context) {
		Optional<Class<?>> testClass = context.getTestClass();
		if (testClass.isEmpty() || !containsHiddenTest(context)) {
			return Optional.empty();
		}
		try {
			ConfigurationUtils.findPolicyVisibilityAndSchedule(JupiterContext.of(context));
		} catch (RuntimeException | Error failure) {
			return Optional.of(callbackFailure(context, failure));
		}
		ZonedDateTime time = decisionTime(context);
		RuntimeException first = null;
		Iterator<PlannedTest> tests = testsBelow(testClass.get(), new HashSet<>()).iterator();
		while (tests.hasNext()) {
			Optional<RuntimeException> refusal = refusalOf(tests.next().contextIn(context), time);
			if (refusal.isEmpty()) {
				return Optional.empty();
			}
			if (first == null) {
				first = refusal.get();
			}
		}
		return Optional.ofNullable(first);
	}

	/**
	 * Why a test may not run at the given time: only a hidden test outside its
	 * schedule is refused, with the message it fails with itself.
	 *
	 * @param test the test's Ares context.
	 * @param time the class's scheduling time.
	 * @return the refusal; empty when the test may run.
	 */
	private static Optional<RuntimeException> refusalOf(JupiterContext test, ZonedDateTime time) {
		if (test.findTestType().orElse(null) != TestType.HIDDEN) {
			return Optional.empty();
		}
		try {
			checkForHidden(test, time);
			return Optional.empty();
		} catch (RuntimeException refusal) {
			return Optional.of(refusal);
		}
	}

	/**
	 * The tests of a class: its own, its inherited ones and those of the
	 * {@code @Nested} classes it or a supertype declares, at any depth, leaving out
	 * a method or nested class marked {@code @Disabled}. JUnit's selection and its
	 * other conditions are not known here, so a test they leave out stays in.
	 *
	 * @param type    the class.
	 * @param visited the classes already searched, against cycles.
	 * @return the tests with the class each runs in
	 */
	private static Stream<PlannedTest> testsBelow(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return Stream.empty();
		}
		Stream<PlannedTest> own = ConfigurationUtils.testMethodsJUnitRuns(type)
				.filter(method -> !AnnotationSupport.isAnnotated(method, Disabled.class))
				.map(method -> new PlannedTest(type, method));
		Stream<PlannedTest> nested = ConfigurationUtils.typeHierarchy(type)
				.flatMap(current -> Stream.of(current.getDeclaredClasses()))
				.filter(inner -> AnnotationSupport.isAnnotated(inner, Nested.class))
				.filter(inner -> !AnnotationSupport.isAnnotated(inner, Disabled.class))
				.flatMap(inner -> testsBelow(inner, visited));
		return Stream.concat(own, nested);
	}

	/**
	 * A test of a class, with the class it runs in.
	 *
	 * @param owner  the class running the test.
	 * @param method the test method.
	 */
	private record PlannedTest(Class<?> owner, Method method) {

		/**
		 * The test's Ares context, as it will be when the test runs, built from its
		 * class's context so the policy is read from the same run.
		 *
		 * @param classContext the context of the class whose shared phase runs.
		 * @return the context
		 */
		JupiterContext contextIn(ExtensionContext classContext) {
			return new PlannedTestContext(classContext, owner, method);
		}
	}

	/** The Ares context of a test that has not started yet. */
	private static final class PlannedTestContext extends JupiterContext {

		/** The class running the test. */
		private final Class<?> owner;

		/** The test method. */
		private final Method method;

		/**
		 * Creates the context.
		 *
		 * @param classContext the context of the class whose shared phase runs.
		 * @param owner        the class running the test.
		 * @param method       the test method.
		 */
		PlannedTestContext(ExtensionContext classContext, Class<?> owner, Method method) {
			super(classContext);
			this.owner = owner;
			this.method = method;
		}

		/** The test method. */
		@Override
		public Optional<Method> testMethod() {
			return Optional.of(method);
		}

		/** The class running the test. */
		@Override
		public Optional<Class<?>> testClass() {
			return Optional.of(owner);
		}

		/** The method's name, as the test's display name is not known yet. */
		@Override
		public Optional<String> displayName() {
			return Optional.of(method.getName() + "()"); //$NON-NLS-1$
		}
	}

	/**
	 * Lets a hidden test's own phase run only when the test itself may, and fails
	 * it with the test's scheduling message otherwise. A policy that cannot be read
	 * fails with the hidden test's fixed text, as the phase itself would have.
	 *
	 * @param context the phase's context, which belongs to a hidden test.
	 * @return the Ares context of the test.
	 */
	private static JupiterContext holdBackUntilScheduled(ExtensionContext context) {
		JupiterContext jupiterContext = JupiterContext.of(context);
		try {
			ConfigurationUtils.findPolicyVisibilityAndSchedule(jupiterContext);
		} catch (RuntimeException | Error failure) {
			throw callbackFailure(context, failure);
		}
		checkForHidden(jupiterContext, decisionTime(context));
		return jupiterContext;
	}

	/** Tells whether the current Jupiter context belongs to a hidden test. */
	private static boolean isHidden(ExtensionContext context) {
		return JupiterContext.of(context).findTestType().orElse(null) == TestType.HIDDEN;
	}

	/**
	 * Redacts a failure of a hidden test's constructor or lifecycle method before
	 * Jupiter receives it; any other failure is returned unchanged.
	 *
	 * @param context the invocation's context.
	 * @param failure the failure.
	 * @return the failure to throw instead.
	 */
	static Throwable invocationFailure(ExtensionContext context, Throwable failure) {
		return isHidden(context) ? redactHiddenLifecycleFailure(failure) : failure;
	}

	/** Redacts a hidden callback failure before Jupiter receives it. */
	static RuntimeException callbackFailure(ExtensionContext context, Throwable failure) {
		Throwable safe = isHidden(context) ? redactHiddenLifecycleFailure(failure) : failure;
		if (safe instanceof Error error) {
			throw error;
		}
		return (RuntimeException) safe;
	}

	/**
	 * Finds a hidden method in a mixed test class for class lifecycle methods.
	 * Annotations decide alone here: a test is under Ares only through an Ares
	 * annotation on it or its class, and a list entry naming a test without one, or
	 * contradicting its annotation, fails every test.
	 */
	private static boolean containsHiddenTest(ExtensionContext context) {
		return context.getTestClass().map(JupiterTestGuard::hasHiddenMethodInHierarchy).orElse(false);
	}

	/**
	 * Finds a hidden test of this class, inherited ones and nested ones included.
	 */
	private static boolean hasHiddenMethodInHierarchy(Class<?> type) {
		return hasHiddenTest(type, new HashSet<>());
	}

	/**
	 * Whether a class runs a hidden test: a hidden annotation on it or a supertype,
	 * a hidden test among those JUnit runs in it, so not one it overrides, or a
	 * hidden test in a {@code @Nested} class below it or its supertypes, at any
	 * depth, whose tests share this class's {@code @BeforeAll} and
	 * {@code @AfterAll}.
	 */
	private static boolean hasHiddenTest(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return false;
		}
		return ConfigurationUtils.testMethodsJUnitRuns(type).anyMatch(JupiterTestGuard::isMarkedHidden)
				|| ConfigurationUtils.typeHierarchy(type)
						.anyMatch(current -> isMarkedHidden(current) || hasHiddenNestedTest(current, visited));
	}

	/** Whether a {@code @Nested} class a type declares runs a hidden test. */
	private static boolean hasHiddenNestedTest(Class<?> type, Set<Class<?>> visited) {
		for (Class<?> nested : type.getDeclaredClasses()) {
			if (AnnotationSupport.isAnnotated(nested, Nested.class) && hasHiddenTest(nested, visited)) {
				return true;
			}
		}
		return false;
	}

	/** Whether a class or method carries an Ares annotation that hides it. */
	private static boolean isMarkedHidden(AnnotatedElement element) {
		return AnnotationSupport.findAnnotation(element, JupiterAresTest.class).map(JupiterAresTest::value)
				.orElse(null) == TestType.HIDDEN;
	}
}
