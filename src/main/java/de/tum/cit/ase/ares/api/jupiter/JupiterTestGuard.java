package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.internal.ReportingUtils.doProceedAndPostProcess;
import static de.tum.cit.ase.ares.api.internal.ReportingUtils.redactHiddenLifecycleFailure;
import static de.tum.cit.ase.ares.api.internal.TestGuardUtils.checkForHidden;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.*;
import org.junit.platform.commons.support.AnnotationSupport;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;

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
	 * cannot be read is left to the tests.
	 */
	@Override
	public void beforeAll(ExtensionContext context) {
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
	 * before the deadline it fails with the test's scheduling message instead.
	 */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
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
		return proceedWithLifecycleCapture(invocation, extensionContext, shared);
	}

	/** Hides class setup output when the class includes hidden tests. */
	@Override
	public void interceptBeforeAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithLifecycleCapture(invocation, extensionContext, true);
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

	/** Hides class teardown output when the class includes hidden tests. */
	@Override
	public void interceptAfterAllMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedWithLifecycleCapture(invocation, extensionContext, true);
	}

	/** Checks the deadline and reports a supervised test result. */
	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		JupiterContext jupiterContext = JupiterContext.of(extensionContext);
		checkForHidden(jupiterContext);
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
		checkForHidden(jupiterContext);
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
	 * a hidden method among the declarations it runs, so not one it overrides, or a
	 * hidden test in a {@code @Nested} class below it or its supertypes, at any
	 * depth, whose tests share this class's {@code @BeforeAll} and
	 * {@code @AfterAll}.
	 */
	private static boolean hasHiddenTest(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return false;
		}
		return ConfigurationUtils.effectiveMethods(type).anyMatch(JupiterTestGuard::isMarkedHidden)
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
