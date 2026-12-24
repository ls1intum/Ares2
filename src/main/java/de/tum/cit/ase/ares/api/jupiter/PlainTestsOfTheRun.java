package de.tum.cit.ase.ares.api.jupiter;

import java.lang.annotation.AnnotationFormatError;
import java.lang.reflect.AnnotatedElement;
import java.util.Optional;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.commons.JUnitException;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;

/**
 * Lets plain JUnit tests run with no restrictions after an Ares test in the
 * same JVM. The end of an Ares test keeps code it left running refused, and a
 * thread older than that end looks just like such code. So Ares lifts every
 * check while a test without an Ares annotation runs, or a class that holds
 * only such tests, and ends supervision again after it. JUnit loads this
 * listener itself, since no extension of Ares runs around such a test.
 */
@API(status = Status.INTERNAL)
public final class PlainTestsOfTheRun implements TestExecutionListener {

	/** The tests JUnit runs now, or {@code null} before it told them. */
	private volatile TestPlan running;

	/**
	 * The unique ID of the plain test or class that lifted the checks, or
	 * {@code null} while none did. What runs inside it changes nothing.
	 */
	private volatile String unchecked;

	/** Creates the listener that JUnit loads as a service. */
	public PlainTestsOfTheRun() {
		super();
	}

	/**
	 * Remembers the tests of the run.
	 *
	 * @param testPlan the tests of this run
	 */
	@Override
	public void testPlanExecutionStarted(@Nonnull TestPlan testPlan) {
		running = testPlan;
	}

	/**
	 * Lifts the checks if what starts is plain and nothing plain is around it.
	 * Before the first Ares test has ended there is nothing to lift.
	 *
	 * @param started the test or container that starts
	 */
	@Override
	public void executionStarted(@Nonnull TestIdentifier started) {
		if (unchecked == null && JavaAOPTestCaseSettings.isSupervisionEnded() && isPlain(started)) {
			unchecked = started.getUniqueId();
			JupiterSecurityExtension.suspendSupervisionInBothClassLoaders();
		}
	}

	/**
	 * Ends supervision again after the plain test or class that lifted the checks.
	 *
	 * @param finished the test or container that finished
	 * @param result   how it finished
	 */
	@Override
	public void executionFinished(@Nonnull TestIdentifier finished, @Nonnull TestExecutionResult result) {
		if (finished.getUniqueId().equals(unchecked)) {
			unchecked = null;
			JupiterSecurityExtension.endSupervisionInBothClassLoaders();
		}
	}

	/**
	 * Whether a test or container comes from a class or method and Ares guards
	 * neither it nor anything inside it. A class with one Ares test is not plain,
	 * so what runs between its tests stays checked.
	 *
	 * @param started the test or container
	 * @return {@code true} if Ares guards nothing of it
	 */
	private boolean isPlain(@Nonnull TestIdentifier started) {
		TestPlan plan = running;
		return plan != null && started.getSource().filter(source -> !mayBeGuarded(source)).isPresent()
				&& plan.getDescendants(started).stream().map(TestIdentifier::getSource).flatMap(Optional::stream)
						.noneMatch(PlainTestsOfTheRun::mayBeGuarded);
	}

	/**
	 * Whether Ares guards a test, by an annotation on its method, its class or a
	 * class around that. A test that is no class or method, or that cannot be read,
	 * counts as guarded, so the checks stay.
	 *
	 * @param source where the test comes from
	 * @return {@code false} only if Ares surely does not guard it
	 */
	private static boolean mayBeGuarded(@Nonnull TestSource source) {
		try {
			if (source instanceof MethodSource method) {
				return isGuarded(method.getJavaMethod()) || isGuardedClass(method.getJavaClass());
			}
			return !(source instanceof ClassSource type) || isGuardedClass(type.getJavaClass());
		} catch (JUnitException | LinkageError | AnnotationFormatError | TypeNotPresentException
				| SecurityException unreadable) {
			return true;
		}
	}

	/**
	 * Whether a class or a class around it registers Ares' guard, which JUnit also
	 * applies to nested classes.
	 *
	 * @param testClass the class
	 * @return {@code true} if Ares guards its tests
	 */
	private static boolean isGuardedClass(@Nonnull Class<?> testClass) {
		Class<?> around = testClass;
		while (around != null) {
			if (isGuarded(around)) {
				return true;
			}
			around = around.getEnclosingClass();
		}
		return false;
	}

	/**
	 * Whether a class or method itself registers Ares' guard, as every Ares test
	 * annotation does.
	 *
	 * @param element the class or method
	 * @return {@code true} if it does
	 */
	private static boolean isGuarded(@Nonnull AnnotatedElement element) {
		return AnnotationSupport.findRepeatableAnnotations(element, ExtendWith.class).stream()
				.flatMap(extensions -> Stream.of(extensions.value()))
				.anyMatch(JupiterSecurityExtension.class::isAssignableFrom);
	}
}
