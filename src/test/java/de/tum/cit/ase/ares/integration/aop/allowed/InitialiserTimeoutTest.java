package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.ProviderReader;
import de.tum.cit.ase.ares.testutilities.ChildJvm;

/**
 * The static initialiser of a test class runs under the strict timeout of the
 * class, as its constructor does. An endless one ends the JVM, so each such
 * fixture runs in a JVM of its own, and all of them start together.
 */
class InitialiserTimeoutTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** The file the policy allows to be read. */
	private static final String TRUSTED_FILE = "src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt";
	/** A file the policy does not allow to be read. */
	private static final String FORBIDDEN_FILE = "pom.xml";
	/** How the names of the endless fixtures end: the mode, or a hidden class. */
	private static final List<String> MODES = List.of("ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ",
			"WalaInstrumentation", "HiddenArchunitAspectJ", "HiddenArchunitInstrumentation");
	/** How long a JVM may take until Ares has ended it, in seconds. */
	private static final long LIMIT_SECONDS = 90;

	/** Holds what each JVM printed. */
	@TempDir
	private static Path logs;
	/** The running JVMs by mode. */
	private static final Map<String, Process> JVMS = new LinkedHashMap<>();

	/**
	 * Restores the read fixture, which an earlier test may remove, and starts one
	 * JVM for each mode.
	 *
	 * @throws IOException if the file cannot be created or a JVM not started
	 */
	@BeforeAll
	static void startTheJvms() throws IOException {
		Path trusted = Path.of(TRUSTED_FILE);
		if (Files.notExists(trusted)) {
			Files.createFile(trusted);
		}
		for (String mode : MODES) {
			List<String> command = ChildJvm.command();
			command.add("-cp");
			command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
			command.add(InitialiserTimeoutTest.class.getName());
			command.add(InitialiserTimeoutTest.class.getName() + "$Endless" + mode);
			JVMS.put(mode, new ProcessBuilder(command).redirectErrorStream(true)
					.redirectOutput(logs.resolve(mode + ".log").toFile()).start());
		}
	}

	/** Ends every JVM a failed check left running and waits for its end. */
	@AfterAll
	static void endTheJvms() {
		JVMS.values().forEach(Process::destroyForcibly);
		JVMS.values().forEach(jvm -> jvm.onExit().join());
	}

	/**
	 * Runs one fixture and then waits, so that only Ares can end the JVM.
	 *
	 * @param arguments the class name of the fixture
	 * @throws ClassNotFoundException if there is no such fixture
	 * @throws InterruptedException   if the wait is interrupted
	 */
	public static void main(String[] arguments) throws ClassNotFoundException, InterruptedException {
		run(Class.forName(arguments[0], false, InitialiserTimeoutTest.class.getClassLoader()));
		Thread.sleep(Long.MAX_VALUE);
	}

	/**
	 * Runs a fixture through the JUnit engine.
	 *
	 * @param fixture the fixture
	 * @return its results
	 */
	private static EngineExecutionResults run(Class<?> fixture) {
		return EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute();
	}

	/**
	 * Loads a fixture without initialising it.
	 *
	 * @param kind how its name starts
	 * @param mode the mode its name ends with
	 * @return the fixture
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	private static Class<?> fixture(String kind, String mode) throws ClassNotFoundException {
		return Class.forName(InitialiserTimeoutTest.class.getName() + "$" + kind + mode, false,
				InitialiserTimeoutTest.class.getClassLoader());
	}

	/** Runs for ever and ignores every interruption. */
	private static void spin() {
		while (true) {
			Thread.onSpinWait();
		}
	}

	/** Sleeps far longer than the limit, but stops when interrupted. */
	private static void sleepUntilAsked() {
		try {
			Thread.sleep(20_000);
		} catch (InterruptedException interrupted) {
			throw new IllegalStateException(interrupted);
		}
	}

	/**
	 * An endless static initialiser ends the JVM with the exit code of a timeout.
	 *
	 * @param mode the mode
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ", "WalaInstrumentation",
			"HiddenArchunitAspectJ", "HiddenArchunitInstrumentation" })
	void endlessInitialiserEndsTheJvm(String mode) throws Exception {
		Process jvm = JVMS.get(mode);
		boolean ended = jvm.waitFor(LIMIT_SECONDS, TimeUnit.SECONDS);
		String output = Files.readString(logs.resolve(mode + ".log"));
		assertTrue(ended, output);
		assertEquals(124, jvm.exitValue(), output);
	}

	/**
	 * A static initialiser that stops when interrupted fails its class with the
	 * timeout, and the run goes on.
	 *
	 * @param mode the mode
	 * @throws ClassNotFoundException if the fixture is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ", "WalaInstrumentation" })
	void initialiserThatStopsFailsItsClass(String mode) throws ClassNotFoundException {
		EngineExecutionResults results = run(fixture("Stopping", mode));
		List<String> failures = messagesOf(results);
		assertEquals(0, results.testEvents().succeeded().count());
		assertEquals(1, failures.size(), failures.toString());
		assertTrue(failures.get(0).contains("1 s"), failures.toString());
		assertTrue(failures.get(0).startsWith("Ares "), failures.toString());
	}

	/**
	 * A static initialiser that keeps to the limit runs under the policy, although
	 * a thread of its own runs it.
	 *
	 * @param mode the mode
	 * @throws ClassNotFoundException if the fixture is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ", "WalaInstrumentation" })
	void initialiserWithinItsLimitRunsUnderThePolicy(String mode) throws ClassNotFoundException {
		EngineExecutionResults results = run(fixture("Reading", mode));
		assertEquals(List.of(), messagesOf(results));
		assertEquals(1, results.testEvents().succeeded().count());
	}

	/**
	 * Lists the messages of everything that failed.
	 *
	 * @param results the results
	 * @return the messages
	 */
	private static List<String> messagesOf(EngineExecutionResults results) {
		return results
				.allEvents().failed().stream().map(event -> event.getRequiredPayload(TestExecutionResult.class)
						.getThrowable().map(Throwable::getMessage).orElse(event.getTestDescriptor().getDisplayName()))
				.toList();
	}

	/**
	 * An endless static initialiser of a hidden class under ArchUnit and AspectJ.
	 */
	@Hidden
	@Deadline("2000-01-01 00:00 UTC")
	@StrictTimeout(2)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessHiddenArchunitAspectJ {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * An endless static initialiser of a hidden class under ArchUnit and
	 * instrumentation.
	 */
	@Hidden
	@Deadline("2000-01-01 00:00 UTC")
	@StrictTimeout(2)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessHiddenArchunitInstrumentation {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/** An endless static initialiser under ArchUnit and AspectJ. */
	@Public
	@StrictTimeout(2)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessArchunitAspectJ {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that stops when interrupted, under ArchUnit and AspectJ.
	 */
	@Public
	@StrictTimeout(1)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class StoppingArchunitAspectJ {

		static {
			sleepUntilAsked();
		}

		/** Never runs, since its class failed to initialise. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that reads within its limit, under ArchUnit and AspectJ.
	 */
	@Public
	@StrictTimeout(30)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ReadingArchunitAspectJ {

		/** What reading the allowed file gave. */
		private static final String ALLOWED = new ProviderReader(TRUSTED_FILE).outcome();

		/** What reading the forbidden file gave. */
		private static final String FORBIDDEN = new ProviderReader(FORBIDDEN_FILE).outcome();

		/** The policy allowed one read and refused the other. */
		@Test
		void initialiserRanUnderThePolicy() {
			assertEquals("read", ALLOWED);
			assertEquals("refused", FORBIDDEN);
		}
	}

	/** An endless static initialiser under ArchUnit and instrumentation. */
	@Public
	@StrictTimeout(2)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessArchunitInstrumentation {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that stops when interrupted, under ArchUnit and
	 * instrumentation.
	 */
	@Public
	@StrictTimeout(1)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class StoppingArchunitInstrumentation {

		static {
			sleepUntilAsked();
		}

		/** Never runs, since its class failed to initialise. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that reads within its limit, under ArchUnit and
	 * instrumentation.
	 */
	@Public
	@StrictTimeout(30)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ReadingArchunitInstrumentation {

		/** What reading the allowed file gave. */
		private static final String ALLOWED = new ProviderReader(TRUSTED_FILE).outcome();

		/** What reading the forbidden file gave. */
		private static final String FORBIDDEN = new ProviderReader(FORBIDDEN_FILE).outcome();

		/** The policy allowed one read and refused the other. */
		@Test
		void initialiserRanUnderThePolicy() {
			assertEquals("read", ALLOWED);
			assertEquals("refused", FORBIDDEN);
		}
	}

	/** An endless static initialiser under WALA and AspectJ. */
	@Public
	@StrictTimeout(2)
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessWalaAspectJ {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/** A static initialiser that stops when interrupted, under WALA and AspectJ. */
	@Public
	@StrictTimeout(1)
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class StoppingWalaAspectJ {

		static {
			sleepUntilAsked();
		}

		/** Never runs, since its class failed to initialise. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/** A static initialiser that reads within its limit, under WALA and AspectJ. */
	@Public
	@StrictTimeout(30)
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ReadingWalaAspectJ {

		/** What reading the allowed file gave. */
		private static final String ALLOWED = new ProviderReader(TRUSTED_FILE).outcome();

		/** What reading the forbidden file gave. */
		private static final String FORBIDDEN = new ProviderReader(FORBIDDEN_FILE).outcome();

		/** The policy allowed one read and refused the other. */
		@Test
		void initialiserRanUnderThePolicy() {
			assertEquals("read", ALLOWED);
			assertEquals("refused", FORBIDDEN);
		}
	}

	/** An endless static initialiser under WALA and instrumentation. */
	@Public
	@StrictTimeout(2)
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessWalaInstrumentation {

		static {
			spin();
		}

		/** Never runs, since its class never finishes. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that stops when interrupted, under WALA and
	 * instrumentation.
	 */
	@Public
	@StrictTimeout(1)
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class StoppingWalaInstrumentation {

		static {
			sleepUntilAsked();
		}

		/** Never runs, since its class failed to initialise. */
		@Test
		void neverRuns() {
			assertTrue(true);
		}
	}

	/**
	 * A static initialiser that reads within its limit, under WALA and
	 * instrumentation.
	 */
	@Public
	@StrictTimeout(30)
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ReadingWalaInstrumentation {

		/** What reading the allowed file gave. */
		private static final String ALLOWED = new ProviderReader(TRUSTED_FILE).outcome();

		/** What reading the forbidden file gave. */
		private static final String FORBIDDEN = new ProviderReader(FORBIDDEN_FILE).outcome();

		/** The policy allowed one read and refused the other. */
		@Test
		void initialiserRanUnderThePolicy() {
			assertEquals("read", ALLOWED);
			assertEquals("refused", FORBIDDEN);
		}
	}
}
