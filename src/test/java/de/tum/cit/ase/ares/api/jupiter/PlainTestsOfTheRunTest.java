package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;

/**
 * The checks are lifted only while something runs that Ares surely does not
 * guard, and supervision ends again right after it.
 */
class PlainTestsOfTheRunTest {

	/** The listener under test. */
	private final PlainTestsOfTheRun listener = new PlainTestsOfTheRun();

	/** This test is plain itself, so its own run lifted the checks. */
	@BeforeEach
	void endSupervision() {
		JavaAOPTestCaseSettings.endSupervision();
	}

	/** A class with only plain tests, which runs without restrictions. */
	static class Plain {

		/** A plain test. */
		@Test
		void plain() {
		}
	}

	/** The same class with the mark a build plugin adds. */
	static class MarkedPlain extends Plain implements AresInjectedTest {
	}

	/** A class with a plain and an Ares test. */
	static class Mixed {

		/** A plain test. */
		@Test
		void plain() {
		}

		/** A test Ares guards. */
		@PublicTest
		void guarded() {
		}
	}

	/** An interface whose annotation JUnit applies to the class. */
	@Public
	interface Guarding {
	}

	/** A class Ares guards through its interface, nested tests included. */
	static class GuardedByAnInterface implements Guarding {

		/** Nested tests, which are guarded like the class around them. */
		@Nested
		class Inner {

			/** Looks plain, but is guarded. */
			@Test
			void nested() {
			}
		}
	}

	/** A template class whose Ares test JUnit names only while it runs. */
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class GuardedTemplate {

		/** The argument. */
		@Parameter
		int number;

		/** A test Ares guards. */
		@PublicTest
		void guarded() {
			assertEquals(1, number);
		}
	}

	/** A template class whose only Ares test is in a nested class. */
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class TemplateGuardedInside {

		/** The argument. */
		@Parameter
		int number;

		/** The nested class. */
		@Nested
		class Inner {

			/** A test Ares guards. */
			@PublicTest
			void guarded() {
				assertEquals(1, number);
			}
		}
	}

	/** A template class with a plain test only. */
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class PlainTemplate {

		/** The argument. */
		@Parameter
		int number;

		/** A plain test. */
		@Test
		void plain() {
			assertEquals(1, number);
		}
	}

	/** A plain class whose nested tests a guarded class inherits. */
	static class Inherited {

		/** The nested class. */
		@Nested
		class Inner {

			/** Guarded only where the class around it is. */
			@Test
			void nested() {
			}
		}
	}

	/** Runs the inherited nested tests as Ares tests. */
	@Public
	static class GuardedHeir extends Inherited {
	}

	/** Whether the checks are lifted now. */
	private static boolean lifted() throws ReflectiveOperationException {
		Field suspended = JavaAOPTestCaseSettings.class.getDeclaredField("supervisionSuspended");
		suspended.setAccessible(true);
		return suspended.getBoolean(null);
	}

	/**
	 * Hands the listener the tests of a class and starts one of them.
	 *
	 * @param testClass the class
	 * @param name      the display name of the test or class to start
	 * @return what was started
	 */
	private TestIdentifier start(Class<?> testClass, String name) {
		return start(testClass, name, Map.of());
	}

	/**
	 * Hands the listener the tests of a class, run with the given settings, and
	 * starts one of them.
	 *
	 * @param testClass the class
	 * @param name      the display name of the test or class to start
	 * @param settings  the settings of the run, as a build plugin passes them
	 * @return what was started
	 */
	private TestIdentifier start(Class<?> testClass, String name, Map<String, String> settings) {
		TestPlan plan = LauncherFactory.create().discover(LauncherDiscoveryRequestBuilder.request()
				.selectors(selectClass(testClass)).configurationParameters(settings).build());
		listener.testPlanExecutionStarted(plan);
		TestIdentifier started = plan.getRoots().stream().flatMap(root -> plan.getDescendants(root).stream())
				.filter(test -> test.getDisplayName().equals(name)).findFirst().orElseThrow();
		listener.executionStarted(started);
		return started;
	}

	/** A plain class lifts the checks until it has finished, not its tests. */
	@Test
	void aPlainClassLiftsTheChecksUntilItFinishes() throws ReflectiveOperationException {
		TestIdentifier plain = start(Plain.class, "PlainTestsOfTheRunTest$Plain");
		assertEquals(true, lifted());
		TestIdentifier test = start(Plain.class, "plain()");
		listener.executionFinished(test, TestExecutionResult.successful());
		assertEquals(true, lifted());
		listener.executionFinished(plain, TestExecutionResult.successful());
		assertEquals(false, lifted());
	}

	/**
	 * Before an Ares test has ended, a plain class changes nothing, so a test that
	 * arms the checks itself still meets them.
	 */
	@Test
	void aPlainClassChangesNothingBeforeAnAresTestHasEnded() throws ReflectiveOperationException {
		JavaAOPTestCaseSettings.reset();
		TestIdentifier plain = start(Plain.class, "PlainTestsOfTheRunTest$Plain");
		assertEquals(false, lifted());
		listener.executionFinished(plain, TestExecutionResult.successful());
		assertEquals(false, JavaAOPTestCaseSettings.isSupervisionEnded());
	}

	/** In a mixed class only the plain test lifts the checks. */
	@Test
	void aMixedClassStaysCheckedAroundItsPlainTest() throws ReflectiveOperationException {
		start(Mixed.class, "PlainTestsOfTheRunTest$Mixed");
		assertEquals(false, lifted());
		start(Mixed.class, "guarded()");
		assertEquals(false, lifted());
		start(Mixed.class, "plain()");
		assertEquals(true, lifted());
	}

	/** An annotation from an interface guards the class and its nested tests. */
	@Test
	void aTestGuardedThroughAnInterfaceKeepsTheChecks() throws ReflectiveOperationException {
		start(GuardedByAnInterface.class, "nested()");
		assertEquals(false, lifted());
	}

	/**
	 * A template class keeps the checks if a method or nested class of it is an
	 * Ares test, although JUnit names those only while it runs the template.
	 *
	 * @param template the simple name of the template class
	 * @param plain    whether it has plain tests only
	 */
	@ParameterizedTest
	@CsvSource({ "GuardedTemplate, false", "TemplateGuardedInside, false", "PlainTemplate, true" })
	void aTemplateClassLiftsTheChecksOnlyWithoutAnAresTest(String template, boolean plain)
			throws ReflectiveOperationException {
		String name = "PlainTestsOfTheRunTest$" + template;
		start(Class.forName("de.tum.cit.ase.ares.api.jupiter." + name), name);
		assertEquals(plain, lifted());
	}

	/** A nested test counts as guarded by the class it runs in, not its own. */
	@Test
	void anInheritedNestedTestIsGuardedByTheClassItRunsIn() throws ReflectiveOperationException {
		start(GuardedHeir.class, "nested()");
		assertEquals(false, lifted());
		start(Inherited.class, "nested()");
		assertEquals(true, lifted());
	}

	/** A plain class that ends leaves a test armed since then as it is. */
	@Test
	void aPlainClassThatEndsLeavesALaterTestArmed() throws ReflectiveOperationException {
		TestIdentifier plain = start(Plain.class, "PlainTestsOfTheRunTest$Plain");
		JavaAOPTestCase.setJavaAdviceSettingValue("supervisionSuspended", false, "ARCHUNIT", "ASPECTJ");
		JavaAOPTestCase.setJavaAdviceSettingValue("supervisionEndedOnThread", null, "ARCHUNIT", "ASPECTJ");
		listener.executionFinished(plain, TestExecutionResult.successful());
		assertEquals(false, JavaAOPTestCaseSettings.isSupervisionEnded());
	}

	/**
	 * An Ares test that a plain test runs itself ends the suspension of the plain
	 * class around it. The next test of that class lifts the checks again, and so
	 * does the end of the test for a set-down.
	 */
	@Test
	void aPlainClassLiftsTheChecksAgainAfterANestedAresTest() throws ReflectiveOperationException {
		TestIdentifier plain = start(Plain.class, "PlainTestsOfTheRunTest$Plain");
		TestIdentifier test = start(Plain.class, "plain()");
		JupiterSecurityExtension.endSupervisionInBothClassLoaders();
		assertEquals(false, lifted());
		listener.executionFinished(test, TestExecutionResult.successful());
		assertEquals(true, lifted());
		JupiterSecurityExtension.endSupervisionInBothClassLoaders();
		listener.executionStarted(test);
		assertEquals(true, lifted());
		listener.executionFinished(plain, TestExecutionResult.successful());
		assertEquals(false, lifted());
	}

	/**
	 * While another run has a test armed, a plain class does not lift its checks.
	 */
	@Test
	void aPlainClassDoesNotLiftTheChecksOfAnArmedTest() throws ReflectiveOperationException {
		start(Plain.class, "PlainTestsOfTheRunTest$Plain");
		JavaAOPTestCase.setJavaAdviceSettingValue("supervisionSuspended", false, "ARCHUNIT", "ASPECTJ");
		JavaAOPTestCase.setJavaAdviceSettingValue("supervisionEndedOnThread", null, "ARCHUNIT", "ASPECTJ");
		start(Plain.class, "plain()");
		assertEquals(false, lifted());
	}

	/**
	 * The settings a build plugin passes for a run it supervises.
	 *
	 * @param enabled whether the plugin keeps Ares on for the exercise
	 * @return the settings
	 */
	private static Map<String, String> underAPlugin(boolean enabled) {
		Map<String, String> settings = AutoInjectionRun.activeParameters(Path.of("").toAbsolutePath().toString());
		settings.put(AresAutoInjectionSettings.ENABLED, String.valueOf(enabled));
		return settings;
	}

	/** Under a build plugin Ares guards every test, so nothing is plain. */
	@Test
	void aPluginSupervisingTheRunKeepsAPlainClassChecked() throws ReflectiveOperationException {
		start(MarkedPlain.class, "PlainTestsOfTheRunTest$MarkedPlain", underAPlugin(true));
		assertEquals(false, lifted());
		start(MarkedPlain.class, "plain()", underAPlugin(true));
		assertEquals(false, lifted());
	}

	/** Settings a plugin passed but Ares cannot read keep the checks, too. */
	@Test
	void unreadablePluginSettingsKeepAPlainClassChecked() throws ReflectiveOperationException {
		Map<String, String> unreadable = underAPlugin(true);
		unreadable.put(AresAutoInjectionSettings.PROJECT_DIR, "relative/project");
		start(MarkedPlain.class, "PlainTestsOfTheRunTest$MarkedPlain", unreadable);
		assertEquals(false, lifted());
	}

	/**
	 * A plugin that switched Ares off guards nothing, so a plain class still lifts
	 * the checks.
	 */
	@Test
	void aPluginThatSwitchedAresOffLetsAPlainClassLiftTheChecks() throws ReflectiveOperationException {
		start(Plain.class, "PlainTestsOfTheRunTest$Plain", underAPlugin(false));
		assertEquals(true, lifted());
	}

	/** A test whose class cannot be loaded, or without a source, is not plain. */
	@Test
	void aTestThatCannotBeReadKeepsTheChecks() throws ReflectiveOperationException {
		start(Mixed.class, "guarded()");
		listener.executionStarted(TestIdentifier.from(descriptor(MethodSource.from("org.example.Missing", "test"))));
		assertEquals(false, lifted());
		listener.executionStarted(TestIdentifier.from(descriptor(null)));
		assertEquals(false, lifted());
	}

	/**
	 * A test that comes from the given place.
	 *
	 * @param source where the test comes from, or {@code null}
	 * @return its descriptor
	 */
	private static TestDescriptor descriptor(MethodSource source) {
		return new AbstractTestDescriptor(UniqueId.forEngine("other").append("test", String.valueOf(source)), "test",
				source) {

			@Override
			public Type getType() {
				return Type.TEST;
			}
		};
	}
}
