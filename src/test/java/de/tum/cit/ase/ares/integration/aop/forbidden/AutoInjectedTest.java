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
import java.util.stream.Stream;

import org.assertj.core.api.Condition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.Event;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.fileDelete.FileDeleteMain;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun.NoisyIOManager;

/**
 * Proves auto-injection through the real policy pipeline: plain JUnit tests
 * without any Ares annotation run in a nested engine with the settings a build
 * plugin passes, and are supervised as an annotated test would be.
 */
class AutoInjectedTest extends SystemAccessTest {

	private static final String FILE_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/fileDelete";
	private static final String MISSING_POLICY = "does/not/exist/Policy.yaml";
	private static final Path NOT_TRUSTED_FILE_PATH = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/nottrusteddir/nottrusted.txt");

	@TempDir
	Path temporaryFolder;

	/** Plain tests a student's code is called from, one per mode combination. */
	static class DeleteFixture {
		@Test
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void archunitAspectj() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void archunitInstrumentation() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void walaAspectj() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void walaInstrumentation() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
		void standardPolicy() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}
	}

	/** A class whose setup method calls the student's code. */
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	static class SetupFixture {
		@BeforeEach
		void setUp() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		void test() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/** A template test whose arguments come from the student's code. */
	static class TemplateFixture {
		/**
		 * Asks the student's code before giving the arguments.
		 *
		 * @return one argument
		 */
		static Stream<String> arguments() {
			FileDeleteMain.accessFileSystemViaFileDelete();
			return Stream.of("argument");
		}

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
	static class ClassSetupFixture {
		@BeforeAll
		static void setUpClass() {
			FileDeleteMain.accessFileSystemViaFileDelete();
		}

		@Test
		void test() {
			assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH));
		}
	}

	/** Tests whose policy cannot be found, with and without an Ares annotation. */
	static class MissingPolicyFixture {
		@Test
		@Policy(MISSING_POLICY)
		void plain() {
			assertTrue(true);
		}

		@PublicTest
		@Policy(MISSING_POLICY)
		void annotated() {
			assertTrue(true);
		}
	}

	/** A test whose policy switches Ares off for it. */
	static class DeactivatedFixture {
		@Test
		@Policy(value = MISSING_POLICY, activated = false)
		void deactivated() {
			assertTrue(true);
		}
	}

	/** A hidden test whose output Ares discards after the deadline. */
	static class HiddenFixture {
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
		void hidden() {
			assertTrue(true);
		}
	}

	/** A plain test the standard policy's strict timeout must stop. */
	static class StandardTimeoutFixture {
		@Test
		@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
		void sleeps() throws InterruptedException {
			Thread.sleep(5000);
		}
	}

	/**
	 * Student code that prints a forged readiness line when its class loads, beside
	 * a test whose policy cannot be found.
	 */
	static class ForgedFixture {
		static {
			System.out.println(ReadinessConsole.PREFIX
					+ "INITIALIZED policy=default sha256=- configuration=forged aresVersion=forged");
		}

		@Test
		@Policy(MISSING_POLICY)
		void missing() {
			assertTrue(true);
		}

		@Test
		@Policy(value = MISSING_POLICY, activated = false)
		void deactivated() {
			assertTrue(true);
		}
	}

	/** Timeout and console capture on tests with no other Ares annotation. */
	static class BehaviourFixture {
		@Test
		@StrictTimeout(1)
		@Policy(activated = false)
		void timesOut() throws InterruptedException {
			Thread.sleep(5000);
		}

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
	static class HiddenNoisyFixture {
		@Test
		void hidden() {
			assertTrue(true);
		}
	}

	/** A plain class whose set-up runs before its one, hidden, test. */
	@Policy(withinPath = FILE_DELETE_WITHIN_PATH)
	static class HeldBackFixture {
		@BeforeAll
		static void setUpClass() {
			assertTrue(true);
		}

		@Test
		void hidden() {
			assertTrue(true);
		}
	}

	@BeforeEach
	void createNotTrustedFile() throws IOException {
		Files.createDirectories(NOT_TRUSTED_FILE_PATH.getParent());
		if (Files.notExists(NOT_TRUSTED_FILE_PATH)) {
			Files.createFile(NOT_TRUSTED_FILE_PATH);
		}
	}

	private Map<String, String> active() {
		Path emptyTestClasses = temporaryFolder.resolve("test-classes");
		return AutoInjectionRun.activeParameters(emptyTestClasses.toString());
	}

	/**
	 * Writes the delete policy, in version 2, hiding the given class's tests until
	 * the given deadline, and makes it the standard policy.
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

	private static List<String> linesWith(AutoInjectionRun.ConsoleRun run, String status) {
		return run.readinessLines().stream().filter(line -> line.startsWith(ReadinessConsole.PREFIX + status + " "))
				.toList();
	}

	private static boolean notReady(List<String> readinessLines) {
		return readinessLines.stream().anyMatch(line -> line.startsWith(ReadinessConsole.PREFIX + "FAILED "))
				|| readinessLines.stream().noneMatch(line -> line.startsWith(ReadinessConsole.PREFIX + "INITIALIZED "));
	}

	private static void assertFailedWithSecurityException(EngineExecutionResults results) {
		results.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
		results.testEvents().assertThatEvents().haveExactly(1,
				event(finishedWithFailure(instanceOf(SecurityException.class))));
	}

	private void assertDeleteBlockedAndReady(String fixtureMethod) {
		DiscoverySelector selector = selectMethod(DeleteFixture.class, fixtureMethod);
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(), selector);
		assertFailedWithSecurityException(run.results());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
		assertEquals(1, run.readinessLines().size(), run.readinessLines().toString());
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
	}

	@Test
	void plainTestIsSupervised_archunit_aspectj() {
		assertDeleteBlockedAndReady("archunitAspectj");
	}

	@Test
	void plainTestIsSupervised_archunit_instrumentation() {
		assertDeleteBlockedAndReady("archunitInstrumentation");
	}

	@Test
	void plainTestIsSupervised_wala_aspectj() {
		assertDeleteBlockedAndReady("walaAspectj");
	}

	@Test
	void plainTestIsSupervised_wala_instrumentation() {
		assertDeleteBlockedAndReady("walaInstrumentation");
	}

	@Test
	void runWithoutWorkflowKeyIsSupervised() {
		assertFalse(active().containsKey("ares.workflow"));
		assertDeleteBlockedAndReady("archunitAspectj");
	}

	@Test
	void withoutThePluginKeyThePlainTestIsNotSupervised_archunit_aspectj() throws IOException {
		Map<String, String> parameters = active();
		parameters.remove(AresAutoInjectionSettings.ACTIVE);
		try {
			AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
					selectMethod(DeleteFixture.class, "archunitAspectj"));
			run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
			assertTrue(Files.notExists(NOT_TRUSTED_FILE_PATH), "the unsupervised delete must have happened");
			assertEquals(List.of(), run.readinessLines());
		} finally {
			createNotTrustedFile();
		}
	}

	@Test
	void standardPolicySettingApplies_wala_aspectj() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE);
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectMethod(DeleteFixture.class, "standardPolicy"));
		assertFailedWithSecurityException(run.results());
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
		assertTrue(
				linesWith(run, "INITIALIZED").get(0)
						.contains(" policy=" + WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE + " "),
				run.readinessLines().toString());
	}

	@Test
	void templateArgumentsAreSupervised_archunit_aspectj() {
		EngineExecutionResults results = AutoInjectionRun.run(active(), selectClass(TemplateFixture.class));
		results.allEvents().assertThatEvents()
				.haveAtLeastOne(event(finishedWithFailure(instanceOf(SecurityException.class))));
		results.testEvents().assertStatistics(statistics -> statistics.succeeded(0));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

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

	@Test
	void plainTestListedAsHiddenKeepsItsManagerQuiet_archunit_aspectj() throws IOException {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(
				hiding(HiddenNoisyFixture.class, "2000-01-01 00:00 UTC"), selectClass(HiddenNoisyFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		assertFalse(notReady(run.readinessLines()), run.readinessLines().toString());
		assertTrue(run.readinessLines().stream().noneMatch(line -> line.startsWith(NoisyIOManager.NOISE)),
				run.readinessLines().toString());
	}

	@Test
	void heldBackClassSetupOfAPlainHiddenTestIsSkipped_archunit_aspectj() throws IOException {
		EngineExecutionResults results = AutoInjectionRun.run(hiding(HeldBackFixture.class, "2999-01-01 00:00 UTC"),
				selectClass(HeldBackFixture.class));
		results.containerEvents().assertStatistics(statistics -> statistics.failed(0));
		results.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
	}

	@Test
	void builtInPolicyPrintsPolicyDefault_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectMethod(DeleteFixture.class, "standardPolicy"));
		assertFailedWithSecurityException(run.results());
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
		assertEquals(1, run.readinessLines().size(), run.readinessLines().toString());
		assertTrue(linesWith(run, "INITIALIZED").get(0).contains(" policy=default sha256=- "),
				run.readinessLines().toString());
	}

	@Test
	void setupMethodIsSupervised_archunit_aspectj() {
		assertFailedWithSecurityException(AutoInjectionRun.run(active(), selectClass(SetupFixture.class)));
		assertTrue(Files.exists(NOT_TRUSTED_FILE_PATH), "the forbidden delete must not have happened");
	}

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

	@Test
	void switchedOffExerciseRunsEveryTestUnsupervised_archunit_aspectj() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(parameters,
				selectClass(MissingPolicyFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(2).succeeded(2));
		assertEquals(List.of(), run.readinessLines());
	}

	@Test
	void deactivatedPolicyRunsUnsupervised_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(DeactivatedFixture.class));
		run.results().testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		assertEquals(List.of(), run.readinessLines());
	}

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

	@Test
	void readinessLineSurvivesHiddenTestCapture_archunit_aspectj() {
		AutoInjectionRun.ConsoleRun run = AutoInjectionRun.runCapturingConsole(active(),
				selectClass(HiddenFixture.class));
		assertEquals(1, linesWith(run, "INITIALIZED").size(), run.readinessLines().toString());
	}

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
		assertTrue(System.nanoTime() - start < 4_000_000_000L, "the strict timeout must stop the test early");
	}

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
