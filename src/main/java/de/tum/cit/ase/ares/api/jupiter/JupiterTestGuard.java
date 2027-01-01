package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.internal.ReportingUtils.doProceedAndPostProcess;
import static de.tum.cit.ase.ares.api.internal.ReportingUtils.redactHiddenLifecycleFailure;
import static de.tum.cit.ase.ares.api.internal.TestGuardUtils.checkForHidden;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.function.Executable;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.ModifierSupport;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.internal.RefusalSink;
import de.tum.cit.ase.ares.api.internal.ReportingUtils;
import de.tum.cit.ase.ares.api.internal.SecurityViolationFeedback;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.io.IOTester;

/**
 * This class' main purpose is to guard the {@link HiddenTest}s execution and
 * evaluate the {@link Deadline}. While a build plugin switched Ares off for the
 * exercise, it holds nothing back and hides nothing.
 *
 * @author Christian Femers
 */
@API(status = Status.INTERNAL)
public final class JupiterTestGuard implements UnifiedInvocationInterceptor, BeforeAllCallback, BeforeEachCallback,
		AfterEachCallback, TestTemplateInvocationContextProvider, ClassTemplateInvocationContextProvider,
		BeforeClassTemplateInvocationCallback, AfterClassTemplateInvocationCallback {

	/** Store namespace for the hidden stream capture. */
	private static final ExtensionContext.Namespace CAPTURE_NAMESPACE = ExtensionContext.Namespace
			.create(JupiterTestGuard.class);
	/** Store key for the capture installed before test callbacks. */
	private static final String CAPTURE_KEY = "hiddenOutputCapture"; //$NON-NLS-1$
	/** Store key for what hides a template's argument sources. */
	private static final String TEMPLATE_CAPTURE_KEY = "hiddenTemplateCapture"; //$NON-NLS-1$

	/**
	 * Checks the policy's visibility entries once for a class that carries an Ares
	 * annotation itself, so a refused entry fails the class once, before any of its
	 * tests run, instead of every test. Runs only where JUnit registers the guard
	 * on the class: {@code @Public}, {@code @Hidden} or a build plugin's mark. A
	 * policy that cannot be read is left to the tests. Fixes the class's scheduling
	 * time. Under a plugin it refuses an Ares extension in a static field.
	 */
	@Override
	public void beforeAll(ExtensionContext context) {
		if (switchedOff(context)) {
			return;
		}
		if (AresAutoInjectionSettings.of(context).supervising()) {
			OwnAresRegistrations.refuseInStaticFields(context);
		}
		decisionTime(context);
		ConfigurationUtils.requireVisibilityEntriesMatch(JupiterContext.of(context));
	}

	/**
	 * Starts capture before I/O managers and other test callbacks run. Under a
	 * build plugin it first refuses an Ares extension the test registers in a field
	 * of its own.
	 */
	@Override
	public void beforeEach(ExtensionContext context) {
		if (AresAutoInjectionSettings.of(context).supervising()) {
			OwnAresRegistrations.refuseInInstanceFields(context);
		}
		if (!switchedOff(context) && isHidden(context)) {
			context.getStore(CAPTURE_NAMESPACE).put(CAPTURE_KEY, HiddenOutputCapture.start());
		}
	}

	/**
	 * Restores the streams after I/O managers and other callbacks complete, and
	 * then tells of the refusals that were caught.
	 */
	@Override
	public void afterEach(ExtensionContext context) {
		HiddenOutputCapture capture = context.getStore(CAPTURE_NAMESPACE).remove(CAPTURE_KEY,
				HiddenOutputCapture.class);
		if (capture != null) {
			capture.close();
		}
		CollectedRefusals refusals = context.getStore(CAPTURE_NAMESPACE).get(REFUSALS_KEY + context.getUniqueId(),
				CollectedRefusals.class);
		if (refusals != null) {
			refusals.close();
		}
	}

	/** Starts the store key of the refusals of a test, before its unique id. */
	private static final String REFUSALS_KEY = "refusals-of-"; //$NON-NLS-1$

	/**
	 * Makes the calling thread collect the refusals of a test from now on, in each
	 * of its phases. A context without a test method collects none, and neither
	 * does one of an exercise that switched Ares off.
	 *
	 * @param context the context of the test
	 */
	static void collectRefusals(ExtensionContext context) {
		if (!switchedOff(context) && JupiterContext.of(context).testMethod().isPresent()) {
			context.getStore(CAPTURE_NAMESPACE)
					.computeIfAbsent(REFUSALS_KEY + context.getUniqueId(),
							key -> new CollectedRefusals(context, new RefusalSink()), CollectedRefusals.class)
					.sink().use();
		}
	}

	/**
	 * The refusals of one test. JUnit closes them with the context, for a test
	 * whose set-up failed too early for {@link JupiterTestGuard#afterEach} and for
	 * a dynamic test, which has no such callback.
	 *
	 * @param context the context of the test
	 * @param sink    what collects them
	 */
	private record CollectedRefusals(ExtensionContext context, RefusalSink sink) implements AutoCloseable {

		/**
		 * Stops collecting, on whichever thread JUnit calls it, and writes a line for
		 * each caught refusal to the error output Ares found before any student code
		 * ran. A hidden test, or any test of a class with a hidden one, writes nothing.
		 * Neither does a test whose policy cannot be read. The result of the test never
		 * changes.
		 */
		@Override
		public void close() {
			List<SecurityViolationFeedback.Violation> caught = sink.close();
			try {
				if (caught.isEmpty() || isHidden(context) || containsHiddenTest(outermostClass(context))) {
					return;
				}
				ReportingUtils.linesOfCaughtRefusals(caught, JupiterContext.of(context))
						.forEach(IOTester.consoleStreamsFoundFirst()[1]::println);
			} catch (@SuppressWarnings("unused") RuntimeException unreadablePolicy) {
				return;
			}
		}
	}

	/**
	 * Holds back a hidden template test, such as a parameterised one, before JUnit
	 * runs its argument source, and hides what the source prints once the test may
	 * run. JUnit reads the source outside every other hook.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsTestTemplate(ExtensionContext context) {
		if (!switchedOff(context) && isHidden(context)) {
			holdBackUntilScheduled(context);
			context.getStore(CAPTURE_NAMESPACE).put(TEMPLATE_CAPTURE_KEY, new TemplateCapture());
		}
		return false;
	}

	/** Never called, as {@link #supportsTestTemplate} supports no template. */
	@Override
	public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(ExtensionContext context) {
		return Stream.empty();
	}

	/**
	 * Holds back a template class while its shared phases are held back, and hides
	 * what its argument source prints when a test of the class is hidden.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsClassTemplate(ExtensionContext context) {
		if (switchedOff(context)) {
			return false;
		}
		Optional<RuntimeException> heldBack = sharedPhaseDecision(context);
		if (heldBack.isPresent()) {
			throw heldBack.get();
		}
		if (isHidden(context) || containsHiddenTest(context)) {
			context.getStore(CAPTURE_NAMESPACE).put(classTemplateKey(context), new TemplateCapture());
		}
		return false;
	}

	/** Never called, as {@link #supportsClassTemplate} supports no template. */
	@Override
	public Stream<ClassTemplateInvocationContext> provideClassTemplateInvocationContexts(ExtensionContext context) {
		return Stream.empty();
	}

	/** Shows output again for one invocation of a template class. */
	@Override
	public void beforeClassTemplateInvocation(ExtensionContext context) {
		templateCapture(context).ifPresent(TemplateCapture::pause);
	}

	/** Hides output again once an invocation of a template class is over. */
	@Override
	public void afterClassTemplateInvocation(ExtensionContext context) {
		templateCapture(context).ifPresent(TemplateCapture::resume);
	}

	/**
	 * Names the capture of a template class. A nested class also sees what is
	 * stored for the classes around it, so the class is part of the name.
	 *
	 * @param context the context.
	 * @return the key
	 */
	private static Object classTemplateKey(ExtensionContext context) {
		return List.of(TEMPLATE_CAPTURE_KEY, context.getRequiredTestClass());
	}

	/**
	 * Finds what hides the argument sources of the template class of a context.
	 *
	 * @param context the context.
	 * @return the capture, if there is one
	 */
	private static Optional<TemplateCapture> templateCapture(ExtensionContext context) {
		return Optional
				.ofNullable(context.getStore(CAPTURE_NAMESPACE).get(classTemplateKey(context), TemplateCapture.class));
	}

	/**
	 * Hides what is printed between the invocations of one template. JUnit closes
	 * it with the template.
	 */
	private static final class TemplateCapture implements AutoCloseable {

		/** The running capture, or {@code null} during an invocation. */
		private HiddenOutputCapture current = HiddenOutputCapture.start();

		/** Shows output again. */
		void pause() {
			if (current != null) {
				current.close();
				current = null;
			}
		}

		/** Hides output again. */
		void resume() {
			pause();
			current = HiddenOutputCapture.start();
		}

		/** Shows output again when the template is over. */
		@Override
		public void close() {
			pause();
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
		if (switchedOff(extensionContext)) {
			return invocation.proceed();
		}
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

	/**
	 * Reports a failure while JUnit reads the tests of a factory as it reports one
	 * of the factory itself, since JUnit reads them after the factory returned.
	 * With Ares switched off it changes nothing.
	 */
	@Override
	public <T> T interceptTestFactoryMethod(Invocation<T> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		if (switchedOff(extensionContext)) {
			return invocation.proceed();
		}
		T tests = interceptGenericInvocation(invocation, extensionContext, Optional.of(invocationContext));
		JupiterContext jupiterContext = JupiterContext.of(extensionContext);
		return TimedFactoryTests.of(tests, new TimedFactoryTests.Timer() {
			@Override
			public <V> V run(Invocation<V> step) throws Throwable {
				return doProceedAndPostProcess(step, jupiterContext);
			}
		});
	}

	/** Checks the deadline and reports a supervised test result. */
	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		if (switchedOff(extensionContext)) {
			return invocation.proceed();
		}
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
		if (switchedOff(context)) {
			return invocation.proceed();
		}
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
	 * Runs what Ares itself runs for a class before JUnit's shared phases, as
	 * {@link #proceedWithSharedPhase} runs those: not at all while the shared
	 * phases are held back, and without output when the class or a test of it is
	 * hidden. The caller reports a failure.
	 *
	 * @param context the class's context
	 * @param phase   what to run
	 * @throws Throwable the failure of the phase, unchanged
	 */
	static void runBeforeSharedPhases(ExtensionContext context, Executable phase) throws Throwable {
		if (switchedOff(context)) {
			phase.execute();
			return;
		}
		if (sharedPhaseDecision(context).isPresent()) {
			return;
		}
		if (!isHidden(context) && !containsHiddenTest(context)) {
			phase.execute();
			return;
		}
		HiddenOutputCapture capture = HiddenOutputCapture.start();
		try {
			phase.execute();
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
		if (switchedOff(context)) {
			invocation.proceed();
			return;
		}
		if (sharedPhaseDecision(context).isPresent()) {
			invocation.skip();
			return;
		}
		proceedWithLifecycleCapture(invocation, context, true);
	}

	/**
	 * Whether a build plugin switched Ares off for this exercise, so the guard
	 * schedules, hides and checks nothing, as if the test carried no Ares
	 * annotation.
	 *
	 * @param context any context of the run
	 * @return whether Ares stands down
	 */
	private static boolean switchedOff(ExtensionContext context) {
		return AresAutoInjectionSettings.of(context).switchedOff();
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
		ExtensionContext outermost = outermostClass(context);
		return outermost.getStore(CAPTURE_NAMESPACE).computeIfAbsent(
				new DecisionTimeKey(outermost.getTestClass().orElse(null)), key -> TestGuardUtils.schedulingTime(),
				ZonedDateTime.class);
	}

	/**
	 * Finds the context of the top-level test class.
	 *
	 * @param context any context of the class, its tests or its nested classes.
	 * @return the context of the top-level class
	 */
	private static ExtensionContext outermostClass(ExtensionContext context) {
		ExtensionContext outermost = context;
		while (outermost.getParent().flatMap(ExtensionContext::getTestClass).isPresent()) {
			outermost = outermost.getParent().get();
		}
		return outermost;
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
	 * Why a class's shared phases are held back: a hidden test below it is refused
	 * at the class's time and no test JUnit runs, {@code @Disabled} ones left out,
	 * may run then. A public test, or a hidden one that may run, lets them run,
	 * even one JUnit leaves out by selection or another condition. A policy that
	 * cannot be read holds them back.
	 *
	 * @param context the class's context.
	 * @return the first refusal, redacted when hidden; empty when they run.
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
		Iterator<PlannedTest> tests = testsBelow(testClass.get(), new HashSet<>(), false).iterator();
		while (tests.hasNext()) {
			PlannedTest test = tests.next();
			Optional<RuntimeException> refusal = refusalOf(test.contextIn(context), time);
			if (refusal.isEmpty() && !test.disabled()) {
				return Optional.empty();
			}
			if (first == null && refusal.isPresent()) {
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
	 * The tests of a class: its own, inherited and those of the {@code @Nested}
	 * classes JUnit runs, at any depth, each marked disabled when it or a nested
	 * class around it is {@code @Disabled}. JUnit's selection and other conditions
	 * are not known here.
	 *
	 * @param type     the class.
	 * @param visited  the classes already searched, against cycles.
	 * @param disabled whether the class lies in a disabled nested class.
	 * @return the tests with the class each runs in
	 */
	private static Stream<PlannedTest> testsBelow(Class<?> type, Set<Class<?>> visited, boolean disabled) {
		if (!visited.add(type)) {
			return Stream.empty();
		}
		Stream<PlannedTest> own = ConfigurationUtils.testMethodsJUnitRuns(type).map(method -> new PlannedTest(type,
				method, disabled || AnnotationSupport.isAnnotated(method, Disabled.class)));
		Stream<PlannedTest> nested = nestedClassesJUnitRuns(type).stream().flatMap(
				inner -> testsBelow(inner, visited, disabled || AnnotationSupport.isAnnotated(inner, Disabled.class)));
		return Stream.concat(own, nested);
	}

	/**
	 * The {@code @Nested} classes JUnit runs inside a class, declared or inherited,
	 * found by JUnit's own search. JUnit never runs a static, private or abstract
	 * one, and of those left with one simple name it runs only the first found, the
	 * class's own before an inherited one. A class JUnit does not run must not
	 * count here, as its public test would let a hidden class's setup run early.
	 *
	 * @param type the class.
	 * @return the nested classes, in the order JUnit finds them
	 */
	private static List<Class<?>> nestedClassesJUnitRuns(Class<?> type) {
		Set<String> simpleNames = new HashSet<>();
		return ReflectionSupport.findNestedClasses(type, JupiterTestGuard::isNestedClassJUnitRuns).stream()
				.filter(inner -> simpleNames.add(inner.getSimpleName())).toList();
	}

	/**
	 * Whether JUnit runs a class as a {@code @Nested} class: it carries the
	 * annotation and is an inner class, neither static, private nor abstract.
	 *
	 * @param candidate the class.
	 * @return whether JUnit runs it inside the class around it
	 */
	static boolean isNestedClassJUnitRuns(Class<?> candidate) {
		return AnnotationSupport.isAnnotated(candidate, Nested.class) && candidate.isMemberClass()
				&& ModifierSupport.isNotStatic(candidate) && ModifierSupport.isNotPrivate(candidate)
				&& ModifierSupport.isNotAbstract(candidate);
	}

	/**
	 * A test of a class, with the class it runs in.
	 *
	 * @param owner    the class running the test.
	 * @param method   the test method.
	 * @param disabled whether {@code @Disabled} keeps JUnit from running it.
	 */
	private record PlannedTest(Class<?> owner, Method method, boolean disabled) {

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
	 * Reports a failure of a test's constructor or lifecycle method before Jupiter
	 * receives it: a hidden test's as its fixed text, otherwise as the policy's
	 * failure feedback allows, a blocked action at the feedback level, and, when
	 * only privileged failures are reported, any other failure except JUnit's own
	 * abort as the policy's message.
	 *
	 * @param context the invocation's context.
	 * @param failure the failure.
	 * @return the failure to throw instead.
	 */
	static Throwable invocationFailure(ExtensionContext context, Throwable failure) {
		return ReportingUtils.processLifecycleFailure(failure, JupiterContext.of(context));
	}

	/**
	 * Redacts a hidden callback failure, or applies the policy's feedback level to
	 * a blocked action that fails a JUnit callback, before Jupiter receives it.
	 *
	 * @param context the callback's context.
	 * @param failure the failure.
	 * @return the failure to throw instead.
	 */
	static RuntimeException callbackFailure(ExtensionContext context, Throwable failure) {
		Throwable safe = isHidden(context) ? redactHiddenLifecycleFailure(failure)
				: ReportingUtils.processBlockedAction(failure, JupiterContext.of(context));
		if (safe instanceof Error error) {
			throw error;
		}
		return (RuntimeException) safe;
	}

	/**
	 * Reports a failure of what Ares runs before a class or container starts: like
	 * {@link #callbackFailure}, and as the fixed hidden text for a class that runs
	 * a hidden test, whose report the class's failure replaces.
	 *
	 * @param context the context of the class or container.
	 * @param failure the failure.
	 * @return the failure to throw instead.
	 */
	static RuntimeException containerFailure(ExtensionContext context, Throwable failure) {
		if (context.getTestMethod().isEmpty() && containsHiddenTest(context)) {
			return (RuntimeException) redactHiddenLifecycleFailure(failure);
		}
		return callbackFailure(context, failure);
	}

	/**
	 * Reports a failure of a test class's static initialiser like one of a test's
	 * constructor, see {@link #invocationFailure}, and as the fixed hidden text for
	 * a class that runs a hidden test.
	 *
	 * @param context the context of the class.
	 * @param failure the failure.
	 * @return the failure to throw instead.
	 */
	static RuntimeException initialiserFailure(ExtensionContext context, Throwable failure) {
		Throwable safe = containsHiddenTest(context) ? redactHiddenLifecycleFailure(failure)
				: invocationFailure(context, failure);
		if (safe instanceof Error error) {
			throw error;
		}
		return (RuntimeException) safe;
	}

	/**
	 * Whether a class runs a hidden test, nested ones and disabled ones included,
	 * judged as each test itself is: by its own annotation, then those of its class
	 * and the classes around it, then the policy. A policy that cannot be read
	 * counts as hidden, so the shared phases stay protected.
	 *
	 * @param context the class's context.
	 * @return whether a test below the class is hidden
	 */
	private static boolean containsHiddenTest(ExtensionContext context) {
		return context.getTestClass().map(type -> testsBelow(type, new HashSet<>(), false)
				.anyMatch(test -> isHiddenTest(test.contextIn(context)))).orElse(false);
	}

	/**
	 * Whether a test is hidden, a test whose policy cannot be read included.
	 *
	 * @param test the test's Ares context.
	 * @return whether it counts as hidden
	 */
	private static boolean isHiddenTest(JupiterContext test) {
		try {
			return test.findTestType().orElse(null) == TestType.HIDDEN;
		} catch (RuntimeException unreadable) {
			return true;
		}
	}
}
