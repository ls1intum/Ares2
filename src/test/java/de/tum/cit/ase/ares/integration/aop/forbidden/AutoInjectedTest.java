package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;
import static org.junit.platform.testkit.engine.EventConditions.event;
import static org.junit.platform.testkit.engine.EventConditions.finishedSuccessfully;
import static org.junit.platform.testkit.engine.EventConditions.finishedWithFailure;
import static org.junit.platform.testkit.engine.EventConditions.test;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.instanceOf;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.message;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.assertj.core.api.Condition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.Event;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.AresInjectedTest;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.JupiterTestGuard;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.fileDelete.FileDeleteMain;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun.NoisyIOManager;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun.ShownNoisyIOManager;

/**
 * Proves auto-injection through the real policy pipeline: plain JUnit tests
 * without any Ares annotation run in a nested engine with the settings a build
 * plugin passes, and are supervised as an annotated test would be.
 */
class AutoInjectedTest extends SystemAccessTest {

	/** The folder the student code under test lies in. */
	private static final String FILE_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/fileDelete";
	/** JUnit's setting that runs tests in parallel. */
	private static final String PARALLEL_EXECUTION = "junit.jupiter.execution.parallel.enabled";
	/** A policy file that does not exist. */
	private static final String MISSING_POLICY = "does/not/exist/Policy.yaml";
	/** The file the student code tries to delete. */
	private static final Path NOT_TRUSTED_FILE_PATH = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/nottrusteddir/nottrusted.txt");

	/** A folder of the test's own. */
	@TempDir
	Path temporaryFolder;

	/** Plain tests a student's code is called from, one per mode combination. */
	static class DeleteFixture implements AresInjectedTest {
		/** Calls the student code under the ArchUnit and AspectJ policy. */
		@Test
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void archunitAspectj() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** Calls the student code under the ArchUnit and instrumentation policy. */
		@Test
		@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void archunitInstrumentation() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** Calls the student code under the WALA and AspectJ policy. */
		@Test
		@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void walaAspectj() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** Calls the student code under the WALA and instrumentation policy. */
		@Test
		@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void walaInstrumentation() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** Calls the student code under the standard policy. */
		@Test
		@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
		void standardPolicy() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}
	}

	/** A class whose setup method calls the student's code. */
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	static class SetupFixture implements AresInjectedTest {
		/** Calls the student code before each test. */
		@BeforeEach
		void setUp() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** A test that checks the file was not deleted. */
		@Test
		void test() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/** A template test whose arguments come from the student's code. */
	static class TemplateFixture implements AresInjectedTest {
		/**
		 * Asks the student's code before giving the arguments.
		 *
		 * @return one argument
		 */
		static Stream<String> arguments() {
			FileDeleteMain.accessFileSystemViaFileDelete();
			return Stream.of("argument");
		}

		/**
		 * Checks the file was not deleted.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@MethodSource("arguments")
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void template(String argument) {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/**
	 * A class without a policy of its own whose class set-up calls the student's
	 * code.
	 */
	static class ClassSetupFixture implements AresInjectedTest {
		/** Calls the student code before the class. */
		@BeforeAll
		static void setUpClass() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** A test that checks the file was not deleted. */
		@Test
		void test() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/**
	 * A class whose class set-up calls the student's code, with one test under its
	 * own policy and one under none.
	 */
	static class MixedClassSetupFixture implements AresInjectedTest {
		/** Calls the student code before the class. */
		@BeforeAll
		static void setUpClass() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		/** A test under its own policy. */
		@Test
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void annotated() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}

		/** A test under no policy of its own. */
		@Test
		void plain() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/** A class with a class set-up whose every test carries its own policy. */
	static class AllOwnPolicyFixture implements AresInjectedTest {
		/** A class set-up that calls nothing. */
		@BeforeAll
		static void setUpClass() {
			assertTrue(true);
		}

		/** A test under its own policy. */
		@Test
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void annotated() {
			assertTrue(true);
		}
	}

	/** A hidden test whose deadline has not passed. */
	static class HiddenBeforeDeadlineFixture implements AresInjectedTest {
		/** A hidden test before its deadline. */
		@HiddenTest
		@Deadline("2999-01-01 00:00")
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void hidden() {
			assertTrue(true);
		}
	}

	/** A class whose static initialiser runs past its own strict timeout. */
	@Public
	@StrictTimeout(1)
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	static class SlowInitialiserFixture implements AresInjectedTest {
		static {
			sleepPastTheLimit();
		}

		/** A test that needs nothing Ares checks. */
		@Test
		void plain() {
			assertTrue(true);
		}

		/** Sleeps one and a half seconds, past the limit of one second. */
		private static void sleepPastTheLimit() {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException interrupted) {
				throw new IllegalStateException(interrupted);
			}
		}
	}

	/** An annotated test that needs nothing Ares checks. */
	static class ParallelFixture implements AresInjectedTest {
		/** A public test under its own policy. */
		@PublicTest
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void plain() {
			assertTrue(true);
		}
	}

	/** Tests whose policy cannot be found, with and without an Ares annotation. */
	static class MissingPolicyFixture implements AresInjectedTest {
		/** A plain test under the missing policy. */
		@Test
		@Policy(MISSING_POLICY)
		void plain() {
			assertTrue(true);
		}

		/** An annotated test under the missing policy. */
		@PublicTest
		@Policy(MISSING_POLICY)
		void annotated() {
			assertTrue(true);
		}
	}

	/** A test whose policy switches Ares off for it. */
	static class DeactivatedFixture implements AresInjectedTest {
		/** A test whose policy is switched off. */
		@Test
		@Policy(value = MISSING_POLICY, activated = false)
		void deactivated() {
			assertTrue(true);
		}
	}

	/** A hidden test whose output Ares discards after the deadline. */
	static class HiddenFixture implements AresInjectedTest {
		/** A hidden test past its deadline. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void hidden() {
			assertTrue(true);
		}
	}

	/** A plain test the standard policy's strict timeout must stop. */
	static class StandardTimeoutFixture implements AresInjectedTest {
		/**
		 * Sleeps past the time limit.
		 *
		 * @throws InterruptedException if interrupted
		 */
		@Test
		@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
		void sleeps() throws InterruptedException {
			Thread.sleep(120_000);
		}
	}

	/**
	 * Student code that prints a forged readiness line when its class loads, beside
	 * a test whose policy cannot be found.
	 */
	static class ForgedFixture implements AresInjectedTest {
		static {
			System.out.println(ReadinessConsole.PREFIX
					+ "INITIALIZED policy=default sha256=- configuration=forged aresVersion=forged");
		}

		/** A test under the missing policy. */
		@Test
		@Policy(MISSING_POLICY)
		void missing() {
			assertTrue(true);
		}

		/** A test whose policy is switched off. */
		@Test
		@Policy(value = MISSING_POLICY, activated = false)
		void deactivated() {
			assertTrue(true);
		}
	}

	/** Timeout and console capture on tests with no other Ares annotation. */
	static class BehaviourFixture implements AresInjectedTest {
		/**
		 * Sleeps past its own time limit.
		 *
		 * @throws InterruptedException if interrupted
		 */
		@Test
		@StrictTimeout(1)
		@Policy(activated = false)
		void timesOut() throws InterruptedException {
			Thread.sleep(5000);
		}

		/**
		 * Prints a line and reads it back.
		 *
		 * @param tester the captured console
		 */
		@Test
		@Policy(activated = false)
		void capturesOutput(IOTester tester) {
			System.out.println("captured line");
			assertEquals("captured line", tester.out().getLinesAsString().get(0));
		}
	}

	/**
	 * A plain test the policy lists as hidden, whose I/O manager prints when it is
	 * built, set up and torn down.
	 */
	@WithIOManager(NoisyIOManager.class)
	@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
	static class HiddenNoisyFixture implements AresInjectedTest {
		/** A plain test the policy hides. */
		@Test
		void hidden() {
			assertTrue(true);
		}
	}

	/**
	 * A plain test the policy lists as hidden, which registers only the guard
	 * itself and whose I/O manager prints when it is built, set up and torn down.
	 */
	@Order(1)
	@ExtendWith(JupiterTestGuard.class)
	@WithIOManager(NoisyIOManager.class)
	@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
	static class HiddenNoisyGuardOnlyFixture implements AresInjectedTest {
		/** A plain test the policy hides. */
		@Test
		void hidden() {
			assertTrue(true);
		}
	}

	/**
	 * A public plain test run after {@link HiddenNoisyGuardOnlyFixture}, whose I/O
	 * manager prints labelled lines, so its output shows the console was given back
	 * and cannot be mistaken for the hidden test's.
	 */
	@Order(2)
	@WithIOManager(ShownNoisyIOManager.class)
	@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
	static class PublicNoisyAfterHiddenFixture implements AresInjectedTest {
		/** A plain public test. */
		@Test
		void shown() {
			assertTrue(true);
		}
	}

	/** Whether the class set-up of {@link HeldBackFixture} ran. */
	private static final AtomicBoolean HELD_BACK_SET_UP_RAN = new AtomicBoolean();

	/** A plain class whose set-up runs before its one, hidden, test. */
	@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
	static class HeldBackFixture implements AresInjectedTest {
		/** Notes that the class set-up ran, which it must not while held back. */
		@BeforeAll
		static void setUpClass() {
			HELD_BACK_SET_UP_RAN.set(true);
		}

		/** A plain test the policy hides. */
		@Test
		void hidden() {
			assertTrue(true);
		}
	}

	/**
	 * Puts back the file the student code tries to delete.
	 *
	 * @throws IOException if it cannot be created
	 */
	@BeforeEach
	void createNotTrustedFile() throws IOException {
		Files.createDirectories(NOT_TRUSTED_FILE_PATH.getParent());
		if (Files.notExists(NOT_TRUSTED_FILE_PATH)) {
			Files.createFile(NOT_TRUSTED_FILE_PATH);
		}
	}

	/**
	 * The settings of an active build plugin, with no test classes of its own.
	 *
	 * @return the settings
	 */
	private Map<String, String> active() {
		Path emptyTestClasses = temporaryFolder.resolve("test-classes");
		return AutoInjectionRun.activeParameters(emptyTestClasses.toString());
	}

	/**
	 * Writes the delete policy, in version 2, hiding the given class's tests until
	 * the given deadline, and makes it the standard policy.
	 *
	 * @param testClass the class to hide
	 * @param deadline  the deadline
	 * @return the settings
	 * @throws IOException if the policy cannot be written
	 */
	private Map<String, String> hiding(Class<?> testClass, String deadline) throws IOException {
		String policy = Files.readString(Path.of(ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE))
				.replace("thisPolicyFileCompliesToThePolicyVersion: 1", "thisPolicyFileCompliesToThePolicyVersion: 2")
				.stripTrailing()
				+ "\n  theFollowingTestBehaviorIsConfigured:\n    regardingTheVisibilityAndScheduleOfTheTestCases:\n"
				+ "      theDeadlineIs: \"" + deadline + "\"\n      testsNotListedHereAreHidden: false\n"
				+ "      theFollowingTestsAreHidden:\n        - \"" + testClass.getCanonicalName() + "\"\n";
		Path policyFile = Files.writeString(temporaryFolder.resolve("HidingPolicy.yaml"), policy);
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, policyFile.toString());
		return parameters;
	}

	/**
	 * The readiness lines of one status.
	 *
	 * @param run    the run
	 * @param status the status
	 * @return the lines
	 */
	private static List<String> linesWith(AutoInjectionRun.ConsoleRun run, String status) {
		return run.readinessLines().stream().filter(line -> line.startsWith(ReadinessConsole.PREFIX + status + " "))
				.toList();
	}

	/**
	 * Whether the readiness lines say Ares is not ready.
	 *
	 * @param readinessLines the lines
	 * @return whether it is not ready
	 */
	private static boolean notReady(List<String> readinessLines) {
		return readinessLines.stream().anyMatch(line -> line.startsWith(ReadinessConsole.PREFIX + "FAILED "))
				|| readinessLines.stream().noneMatch(line -> line.startsWith(ReadinessConsole.PREFIX + "INITIALIZED "));
	}

	/**
	 * Asserts that the one test failed with a security error.
	 *
	 * @param results the results of the run
	 */
	private static void assertFailedWithSecurityException(EngineExecutionResults results) {
		results.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
		results.testEvents().assertThatEvents().haveExactly(1,
				event(finishedWithFailure(instanceOf(SecurityException.class))));
	}

	/**
	 * Asserts that the one test failed because Ares denied the student's delete,
	 * and not because of a failure before the checks were armed.
	 *
	 * @param results the results of the run
	 */
	private static void assertDeleteDenied(EngineExecutionResults results) {
		assertFailedWithSecurityException(results);
		String denial = results.testEvents().failed().stream()
				.map(failed -> failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow())
				.map(Throwable::getMessage).findFirst().orElseThrow();
		assertTrue(denial.contains("illegally delete") || denial.contains("illegal zu löschen"), denial);
		assertTrue(denial.contains(FileDeleteMain.class.getName()), denial);
	}

	/**
	 * Asserts that the class set-up failed because the built-in policy was armed
	 * for it: in this repository that policy points to the folder of
	 * {@code de.tum.cit.aet}, which holds no classes, so Ares refuses with exactly
	 * that folder. Any other failure, and a delete that happened, fail the test.
	 *
	 * @param run the run of a fixture whose class set-up deletes a file
	 */
	private static void assertClassSetupUnderTheBuiltInPolicy(AutoInjectionRun.ConsoleRun run) {
		String builtInFolder = Path.of("target", "classes", "de", "tum", "cit", "aet").toAbsolutePath().toString();
		List<String> failures = run.results().allEvents().failed().stream()
				.map(failed -> failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow())
				.filter(SecurityException.class::isInstance).map(Throwable::getMessage).toList();
		assertFalse(failures.isEmpty(), run.readinessLines().toString());
		assertTrue(failures.stream().allMatch(refusal -> refusal.contains(builtInFolder)), failures.toString());
		run.results().testEvents().assertStatistics(statistics -> statistics.succeeded(0));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

	/**
	 * Asserts that the delete was denied and one readiness line said ready.
	 *
	 * @param fixtureMethod the test of {@link DeleteFixture} to run
	 */
	private void assertDeleteBlockedAndReady(String fixtureMethod) {
		DiscoverySelector selector = selectMethod(DeleteFixture.class, fixtureMethod);
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(), selector);
		assertDeleteDenied(run.results());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
		assertEquals(1, run.readinessLines().size(), run.readinessLines().toString());
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
	}

	/** Plain test is supervised, under ArchUnit and AspectJ. */
	@Test
	void plainTestIsSupervised_archunit_aspectj() {
		assertDeleteBlockedAndReady("archunitAspectj");
	}

	/** Plain test is supervised, under ArchUnit and instrumentation. */
	@Test
	void plainTestIsSupervised_archunit_instrumentation() {
		assertDeleteBlockedAndReady("archunitInstrumentation");
	}

	/** Plain test is supervised, under WALA and AspectJ. */
	@Test
	void plainTestIsSupervised_wala_aspectj() {
		assertDeleteBlockedAndReady("walaAspectj");
	}

	/** Plain test is supervised, under WALA and instrumentation. */
	@Test
	void plainTestIsSupervised_wala_instrumentation() {
		assertDeleteBlockedAndReady("walaInstrumentation");
	}

	/** Run without workflow key is supervised. */
	@Test
	void runWithoutWorkflowKeyIsSupervised() {
		assertFalse(active().containsKey("ares.workflow"));
		assertDeleteBlockedAndReady("archunitAspectj");
	}

	/**
	 * Without the plugin key, as when an IDE runs the marked classes itself, the
	 * plain test runs under Ares like an annotated one and no readiness line is
	 * printed, under ArchUnit and AspectJ.
	 */
	@Test
	void withoutThePluginKeyTheMarkedTestRunsUnderAres_archunit_aspectj() {
		Map<String, String> parameters = active();
		parameters.remove(AresAutoInjectionSettings.ACTIVE);
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectMethod(DeleteFixture.class, "archunitAspectj"));
		assertDeleteDenied(run.results());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
		assertEquals(List.of(), run.readinessLines());
	}

	/** Standard policy setting applies, under WALA and AspectJ. */
	@Test
	void standardPolicySettingApplies_wala_aspectj() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE);
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectMethod(DeleteFixture.class, "standardPolicy"));
		assertDeleteDenied(run.results());
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
		assertTrue(
				linesWith(run, "INITIALIZED").get(0)
						.contains(" policy=" + WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE + " "),
				run.readinessLines().toString());
	}

	/** Template arguments are supervised, under ArchUnit and AspectJ. */
	@Test
	void templateArgumentsAreSupervised_archunit_aspectj() {
		EngineExecutionResults results = AutoInjectionRun.run(active(), selectClass(TemplateFixture.class));
		results.allEvents().assertThatEvents()
				.haveAtLeastOne(event(finishedWithFailure(instanceOf(SecurityException.class))));
		results.testEvents().assertStatistics(statistics -> statistics.succeeded(0));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

	/** Class setup follows the standard policy, under WALA and AspectJ. */
	@Test
	void classSetupFollowsTheStandardPolicy_wala_aspectj() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE);
		EngineExecutionResults results = AutoInjectionRun.run(parameters, selectClass(ClassSetupFixture.class));
		results.allEvents().assertThatEvents()
				.haveAtLeastOne(event(finishedWithFailure(instanceOf(SecurityException.class))));
		results.testEvents().assertStatistics(statistics -> statistics.succeeded(0));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

	/**
	 * Without a standard policy, the class set-up of a class with a test under no
	 * policy of its own runs under the built-in policy, under ArchUnit and AspectJ.
	 */
	@Test
	void classSetupFollowsTheBuiltInPolicy_archunit_aspectj() {
		assertClassSetupUnderTheBuiltInPolicy(
				AutoInjectionRun.runCapturingConsole(active(), selectClass(ClassSetupFixture.class)));
	}

	/**
	 * A policy whose scope misses the compiled classes prints a failed readiness
	 * line and no ready one, since Ares refuses it before arming, under ArchUnit
	 * and AspectJ.
	 */
	@Test
	void aScopeMissingTheCompiledClassesIsReportedAsNotReady_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(ClassSetupFixture.class));
		assertClassSetupUnderTheBuiltInPolicy(run);
		assertEquals(List.of(), linesWith(run, "INITIALIZED"), run.readinessLines().toString());
		assertFalse(linesWith(run, "FAILED").isEmpty(), run.readinessLines().toString());
		assertTrue(linesWith(run, "FAILED").stream().allMatch(line -> line.contains(" code=POLICY_UNREADABLE ")),
				run.readinessLines().toString());
		assertTrue(notReady(run.readinessLines()));
	}

	/**
	 * The class set-up of a class with one test under its own policy and one under
	 * none is guarded, under ArchUnit and AspectJ.
	 */
	@Test
	void classSetupOfAMixedClassIsGuarded_archunit_aspectj() {
		assertClassSetupUnderTheBuiltInPolicy(
				AutoInjectionRun.runCapturingConsole(active(), selectClass(MixedClassSetupFixture.class)));
	}

	/**
	 * A class whose every test carries its own policy arms no built-in policy for
	 * its class phases, so one readiness line is printed, under ArchUnit and
	 * AspectJ.
	 */
	@Test
	void classWhoseTestsAllCarryAPolicyPrintsOneReadinessLine_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(AllOwnPolicyFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		assertEquals(1, run.readinessLines().size(), run.readinessLines().toString());
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
	}

	/**
	 * A hidden test before its deadline runs like any other once the exercise
	 * switches Ares off, and is held back while Ares runs.
	 */
	@Test
	void switchedOffExerciseRunsAHiddenTestBeforeItsDeadline() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.run(parameters, selectClass(HiddenBeforeDeadlineFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.started(1).succeeded(1));
		String heldBack = Messages.localized("test_guard.hidden_test_before_deadline_message", "\u0000");
		String heldBackStart = heldBack.substring(0, heldBack.indexOf('\u0000'));
		EngineExecutionResults held = AutoInjectionRun.run(active(), selectClass(HiddenBeforeDeadlineFixture.class));
		held.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1).succeeded(0));
		held.testEvents().assertThatEvents().haveExactly(1,
				event(finishedWithFailure(instanceOf(SecurityException.class),
						message(text -> text.startsWith(heldBackStart)))));
	}

	/**
	 * Once the exercise switches Ares off, the static initialiser of a class with
	 * an active policy runs without the class's strict timeout.
	 */
	@Test
	void switchedOffExerciseInitialisesAClassWithoutItsTimeout() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		EngineExecutionResults results = AutoInjectionRun.run(parameters, selectClass(SlowInitialiserFixture.class));
		results.containerEvents().assertStatistics(statistics -> statistics.failed(0));
		results.testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
	}

	/**
	 * Parallel execution is refused while Ares runs and allowed once the exercise
	 * switches Ares off.
	 */
	@Test
	void switchedOffExerciseDoesNotRefuseParallelExecution() {
		Map<String, String> parameters = active();
		parameters.put(PARALLEL_EXECUTION, "true");
		AutoInjectionRun.run(parameters, selectClass(ParallelFixture.class)).testEvents().assertThatEvents()
				.haveExactly(1, event(finishedWithFailure(instanceOf(SecurityException.class),
						message(Messages.localized("security.policy.parallel.execution.refused")))));
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.run(parameters, selectClass(ParallelFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.started(1).succeeded(1));
	}

	/**
	 * Plain test listed as hidden keeps its manager quiet, under ArchUnit and
	 * AspectJ.
	 */
	@Test
	void plainTestListedAsHiddenKeepsItsManagerQuiet_archunit_aspectj() throws IOException {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(
				hiding(HiddenNoisyFixture.class, "2000-01-01 00:00 UTC"), selectClass(HiddenNoisyFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		assertFalse(notReady(run.readinessLines()), run.readinessLines().toString());
		assertTrue(run.readinessLines().stream().noneMatch(line -> line.startsWith(NoisyIOManager.NOISE)),
				run.readinessLines().toString());
	}

	/**
	 * Plain test listed as hidden that registers only the guard keeps its manager
	 * quiet and gives the console back for the next class, under ArchUnit and
	 * AspectJ.
	 */
	@Test
	void plainHiddenTestRegisteringOnlyTheGuardKeepsItsManagerQuiet_archunit_aspectj() throws IOException {
		Map<String, String> parameters = hiding(HiddenNoisyGuardOnlyFixture.class, "2000-01-01 00:00 UTC");
		parameters.put("junit.jupiter.testclass.order.default", ClassOrderer.OrderAnnotation.class.getName());
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectClass(HiddenNoisyGuardOnlyFixture.class), selectClass(PublicNoisyAfterHiddenFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(2).succeeded(2));
		String shown = NoisyIOManager.NOISE + ShownNoisyIOManager.LABEL;
		assertEquals(List.of(shown + "constructor", shown + "before", shown + "after"),
				run.readinessLines().stream().filter(line -> line.startsWith(NoisyIOManager.NOISE)).toList(),
				run.readinessLines().toString());
	}

	/**
	 * Held back class setup of a plain hidden test is skipped, under ArchUnit and
	 * AspectJ.
	 */
	@Test
	void heldBackClassSetupOfAPlainHiddenTestIsSkipped_archunit_aspectj() throws IOException {
		HELD_BACK_SET_UP_RAN.set(false);
		EngineExecutionResults results = AutoInjectionRun.run(hiding(HeldBackFixture.class, "2999-01-01 00:00 UTC"),
				selectClass(HeldBackFixture.class));
		results.containerEvents().assertStatistics(statistics -> statistics.failed(0));
		results.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
		assertFalse(HELD_BACK_SET_UP_RAN.get(), "the held-back class set-up must not have run");
	}

	/**
	 * The built-in policy, whose scope holds no compiled class in this repository,
	 * is refused before Ares says it is ready, under ArchUnit and AspectJ. How a
	 * ready line names it is checked in {@code ReadinessConsoleTest}.
	 */
	@Test
	void builtInPolicyMissingTheCompiledClassesIsNotReady_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectMethod(DeleteFixture.class, "standardPolicy"));
		assertFailedWithSecurityException(run.results());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
		assertEquals(1, run.readinessLines().size(), run.readinessLines().toString());
		assertTrue(linesWith(run, "FAILED").get(0).contains(" code=POLICY_UNREADABLE "),
				run.readinessLines().toString());
	}

	/** Setup method is supervised, under ArchUnit and AspectJ. */
	@Test
	void setupMethodIsSupervised_archunit_aspectj() {
		assertFailedWithSecurityException(AutoInjectionRun.run(active(), selectClass(SetupFixture.class)));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

	/**
	 * Missing policy fails the test and the readiness, under ArchUnit and AspectJ.
	 */
	@Test
	void missingPolicyFailsTheTestAndTheReadiness_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectMethod(MissingPolicyFixture.class, "plain"));
		assertFailedWithSecurityException(run.results());
		assertEquals(1, linesWith(run, "FAILED").size(), run.readinessLines().toString());
		assertTrue(linesWith(run, "FAILED").get(0).contains(" code=POLICY_UNREADABLE "),
				run.readinessLines().toString());
		assertTrue(notReady(run.readinessLines()));
	}

	/**
	 * Switched off exercise runs every test unsupervised, under ArchUnit and
	 * AspectJ.
	 */
	@Test
	void switchedOffExerciseRunsEveryTestUnsupervised_archunit_aspectj() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectClass(MissingPolicyFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(2).succeeded(2));
		assertEquals(List.of(), run.readinessLines());
	}

	/** Deactivated policy runs unsupervised, under ArchUnit and AspectJ. */
	@Test
	void deactivatedPolicyRunsUnsupervised_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(DeactivatedFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		assertEquals(List.of(), run.readinessLines());
	}

	/**
	 * Disabled backend fails naming the setting, under ArchUnit and
	 * instrumentation.
	 */
	@Test
	void disabledBackendFailsNamingTheSetting_archunit_instrumentation() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.AGENT_ENABLED, "false");
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectMethod(DeleteFixture.class, "archunitInstrumentation"));
		run.results().testEvents().assertThatEvents().haveExactly(1,
				event(finishedWithFailure(instanceOf(SecurityException.class),
						message(Messages.localized("security.autoinjection.backend.unavailable", "instrumentation",
								AresAutoInjectionSettings.AGENT_ENABLED)))));
		assertEquals(1, linesWith(run, "FAILED").size(), run.readinessLines().toString());
		assertTrue(linesWith(run, "FAILED").get(0).contains(" code=BACKEND_UNAVAILABLE "),
				run.readinessLines().toString());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

	/** Readiness line survives hidden test capture, under ArchUnit and AspectJ. */
	@Test
	void readinessLineSurvivesHiddenTestCapture_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(HiddenFixture.class));
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
	}

	/** Standard policy behaviour applies, under ArchUnit and AspectJ. */
	@Test
	void standardPolicyBehaviourApplies_archunit_aspectj() throws IOException {
		String policy = Files.readString(Path.of(ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE))
				.replace("thisPolicyFileCompliesToThePolicyVersion: 1", "thisPolicyFileCompliesToThePolicyVersion: 2")
				.stripTrailing()
				+ "\n  theFollowingTestBehaviorIsConfigured:\n    regardingTheStrictTimeoutForTheTestCases:\n"
				+ "      theStrictTimeoutIs: \"200 MILLISECONDS\"\n";
		Path policyFile = Files.writeString(temporaryFolder.resolve("TimeoutPolicy.yaml"), policy);
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, policyFile.toString());
		long start = System.nanoTime();
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectClass(StandardTimeoutFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
		run.results().testEvents().assertThatEvents().haveExactly(1, event(test("sleeps"), timedOutAfter("200 ms")));
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
		assertTrue(System.nanoTime() - start < 60_000_000_000L, "the strict timeout must stop the test early");
	}

	/** Forged readiness line cannot hide a failure, under ArchUnit and AspectJ. */
	@Test
	void forgedReadinessLineCannotHideAFailure_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(ForgedFixture.class));
		assertTrue(linesWith(run, "INITIALIZED").stream().anyMatch(line -> line.contains("configuration=forged")),
				run.readinessLines().toString());
		assertTrue(linesWith(run, "FAILED").stream().anyMatch(line -> line.contains(" code=POLICY_UNREADABLE ")),
				run.readinessLines().toString());
		assertTrue(notReady(run.readinessLines()));
	}

	/**
	 * Timeout and console capture work on plain tests, under ArchUnit and AspectJ.
	 */
	@Test
	void timeoutAndConsoleCaptureWorkOnPlainTests_archunit_aspectj() {
		EngineExecutionResults results = AutoInjectionRun.run(active(), selectClass(BehaviourFixture.class));
		results.testEvents().assertStatistics(statistics -> statistics.started(2).succeeded(1).failed(1));
		results.testEvents().assertThatEvents().haveExactly(1, event(test("timesOut"), timedOutAfter("1 s")))
				.haveExactly(1, event(test("capturesOutput"), finishedSuccessfully()));
	}

	/**
	 * The failure of a test the strict timeout stopped, which names the time limit
	 * as written for the student.
	 *
	 * @param timeout the time limit as the message shows it
	 * @return the condition
	 */
	private static Condition<Event> timedOutAfter(String timeout) {
		return finishedWithFailure(instanceOf(SecurityException.class),
				message(Messages.localized("timeout.failure_message", timeout)));
	}
}
