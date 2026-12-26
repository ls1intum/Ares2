package de.tum.cit.ase.ares.api.jupiter;

import java.lang.annotation.AnnotationFormatError;
import java.lang.reflect.AnnotatedElement;
import java.util.Optional;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.ClassTemplate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.commons.JUnitException;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;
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
 * listener itself, since no extension of Ares runs around such a test. While a
 * build plugin supervises the run, Ares runs around every test, so nothing is
 * plain and the listener lifts nothing.
 */
@API(status = Status.INTERNAL)
public final class PlainTestsOfTheRun implements TestExecutionListener {

	/** The tests JUnit runs now, or {@code null} before it told them. */
	private volatile TestPlan running;

	/** Whether a build plugin supervises every test of the run. */
	private volatile boolean supervisedByAPlugin;

	/**
	 * The unique ID of the plain test or class that lifted the checks, or
	 * {@code null} while none did. What runs inside it changes nothing.
	 */
	private volatile String unchecked;

	/** Names the suspension the plain test or class above started. */
	private volatile Object suspension;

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
		supervisedByAPlugin = supervisesEveryTest(testPlan);
		running = testPlan;
	}

	/**
	 * Whether a build plugin supervises every test of a run. Settings Ares cannot
	 * read count as supervising, so the checks stay; the tests then fail with the
	 * reason.
	 *
	 * @param testPlan the tests of the run
	 * @return {@code false} only if no plugin supervises the run
	 */
	static boolean supervisesEveryTest(@Nonnull TestPlan testPlan) {
		try {
			return AresAutoInjectionSettings
					.read(testPlan.getConfigurationParameters()::get, Thread.currentThread().getContextClassLoader())
					.supervising();
		} catch (RuntimeException unreadable) {
			return true;
		}
	}

	/**
	 * Lifts the checks if what starts is plain and nothing plain is around it.
	 * Before the first Ares test has ended there is nothing to lift. Inside a plain
	 * class, it lifts them again if an Ares test that one ran itself ended that.
	 *
	 * @param started the test or container that starts
	 */
	@Override
	public void executionStarted(@Nonnull TestIdentifier started) {
		if (unchecked != null) {
			suspendAgain();
		} else if (JavaAOPTestCaseSettings.isSupervisionEnded() && isPlain(started)) {
			unchecked = started.getUniqueId();
			suspension = JupiterSecurityExtension.suspendSupervisionInBothClassLoaders();
		}
	}

	/**
	 * Checks again after the plain test or class that lifted the checks, unless an
	 * Ares test of another run in this JVM was armed meanwhile. After a test inside
	 * it, the checks stay lifted, or are lifted again as at a start.
	 *
	 * @param finished the test or container that finished
	 * @param result   how it finished
	 */
	@Override
	public void executionFinished(@Nonnull TestIdentifier finished, @Nonnull TestExecutionResult result) {
		if (finished.getUniqueId().equals(unchecked)) {
			unchecked = null;
			JupiterSecurityExtension.liftSuspension(suspension);
		} else if (unchecked != null) {
			suspendAgain();
		}
	}

	/**
	 * Lifts the checks again if an Ares test has ended the suspension, as one that
	 * a plain test runs itself does. While an Ares test is armed nothing changes.
	 */
	private void suspendAgain() {
		if (JavaAOPTestCaseSettings.isSupervisionEnded() && !JavaAOPTestCaseSettings.isSupervisionSuspended()) {
			suspension = JupiterSecurityExtension.suspendSupervisionInBothClassLoaders();
		}
	}

	/**
	 * Whether a test or container comes from a class or method and Ares guards
	 * neither it nor anything inside it. Under a build plugin nothing is plain. A
	 * class with one Ares test is not plain, so what runs between its tests stays
	 * checked.
	 *
	 * @param started the test or container
	 * @return {@code true} if Ares guards nothing of it
	 */
	private boolean isPlain(@Nonnull TestIdentifier started) {
		TestPlan plan = running;
		return !supervisedByAPlugin && plan != null && started.getSource().isPresent()
				&& Stream.concat(around(plan, started), plan.getDescendants(started).stream())
						.map(TestIdentifier::getSource).flatMap(Optional::stream)
						.noneMatch(source -> mayBeGuarded(source, false))
				&& Stream.concat(Stream.of(started), plan.getDescendants(started).stream())
						.map(TestIdentifier::getSource).flatMap(Optional::stream)
						.noneMatch(source -> mayBeGuarded(source, true));
	}

	/**
	 * A test and what is around it in the run, whose guard JUnit applies to it too.
	 * The run decides, not the class a nested class is written in, as a nested
	 * class can be inherited.
	 *
	 * @param plan    the tests of the run
	 * @param started the test or container
	 * @return the test, the container around it and so on
	 */
	private static Stream<TestIdentifier> around(@Nonnull TestPlan plan, @Nonnull TestIdentifier started) {
		return Stream.iterate(Optional.of(started), Optional::isPresent, inner -> inner.flatMap(plan::getParent))
				.flatMap(Optional::stream);
	}

	/**
	 * Whether Ares guards a test or container, by an annotation on its method or
	 * class. A test that is no class or method, or that cannot be read, counts as
	 * guarded, so the checks stay.
	 *
	 * @param source      where the test comes from
	 * @param withMembers whether to search the members of a template class too,
	 *                    which JUnit names only while it runs the template
	 * @return {@code false} only if Ares surely does not guard it
	 */
	private static boolean mayBeGuarded(@Nonnull TestSource source, boolean withMembers) {
		try {
			if (source instanceof MethodSource method) {
				return isGuarded(method.getJavaMethod()) || isGuarded(method.getJavaClass());
			}
			return !(source instanceof ClassSource type) || isGuarded(type.getJavaClass())
					|| withMembers && AnnotationSupport.isAnnotated(type.getJavaClass(), ClassTemplate.class)
							&& hasGuardedMember(type.getJavaClass());
		} catch (JUnitException | LinkageError | AnnotationFormatError | TypeNotPresentException
				| SecurityException unreadable) {
			return true;
		}
	}

	/**
	 * Whether a method or nested class of a class registers Ares' guard, inherited
	 * ones and those of nested classes included.
	 *
	 * @param testClass the class
	 * @return {@code true} if one does
	 */
	private static boolean hasGuardedMember(@Nonnull Class<?> testClass) {
		return !ReflectionSupport.findMethods(testClass, PlainTestsOfTheRun::isGuarded, HierarchyTraversalMode.TOP_DOWN)
				.isEmpty()
				|| ReflectionSupport
						.findNestedClasses(testClass, nested -> AnnotationSupport.isAnnotated(nested, Nested.class))
						.stream().anyMatch(nested -> isGuarded(nested) || hasGuardedMember(nested));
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
