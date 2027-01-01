package de.tum.cit.ase.ares.integration.precompile;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Runs whole precompile exercises whose code does not stop at the strict
 * timeout: the test shows its timeout, every later one names it, nothing stays
 * permitted, and the JVM ends some seconds later instead of at once.
 */
class PrecompileAbandonedRunTest {

	/** The package of the made-up exercises, as the policy names it. */
	private static final String EXERCISE = "de.tum.cit.aet.gate";

	/** Student code that does not stop, in several ways, or only when asked. */
	private static final String MAIN = """
			package de.tum.cit.aet.gate;

			public class Main {
			    public static final class Task implements Runnable {
			        @Override
			        public void run() {
			            loop();
			        }
			    }
			    public static final class Stubborn extends java.nio.channels.spi.AbstractInterruptibleChannel {
			        public void block() {
			            begin();
			            loop();
			        }
			        @Override
			        protected void implCloseChannel() {
			            loop();
			        }
			    }
			    public static void loop() {
			        while (true) {
			            Thread.onSpinWait();
			        }
			    }
			    public static void print() {
			        while (true) {
			            System.out.println("NOISE");
			        }
			    }
			    public static void blockTheInterrupt() {
			        new Stubborn().block();
			    }
			    public static void leaveAThread() {
			        new Thread(new Task()).start();
			        sleep();
			    }
			    public static void sleep() {
			        try {
			            Thread.sleep(60_000);
			        } catch (InterruptedException interrupted) {
			            return;
			        }
			    }
			}
			""";

	/** What the tests of every made-up exercise share. */
	private static final String TESTS = """
			package de.tum.cit.aet.gate;

			import org.junit.jupiter.api.*;

			@TestMethodOrder(MethodOrderer.MethodName.class)
			class LateTest {
			    static void ran() { System.out.println("TEST_CODE_RAN"); }
			    %s
			}
			""";

	/** Two tests that run after the one that does not stop. */
	private static final String LATER_TESTS = """
			@Nested class Later {
			        Later() { ran(); }
			        @BeforeEach void setUp() { ran(); }
			        @Test void later() { ran(); }
			    }
			    @Test void second() { ran(); }
			""";

	/** Holds the built exercises. */
	@TempDir
	Path tempDir;

	/**
	 * Code that ignores the interruption, prints without end, blocks whoever
	 * interrupts it, or leaves a thread behind shows the timeout in its own test
	 * only. The later tests name it and run nothing, no allowance is left, nothing
	 * more is printed, and the JVM ends with the timeout's exit code.
	 *
	 * @param analysis the static checks
	 * @param aop      the runtime checks
	 * @param method   what the student's code does
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "ARCHUNIT, INSTRUMENTATION, loop", "WALA, ASPECTJ, loop", "ARCHUNIT, INSTRUMENTATION, print",
			"ARCHUNIT, INSTRUMENTATION, blockTheInterrupt", "ARCHUNIT, INSTRUMENTATION, leaveAThread",
			"ARCHUNIT, ASPECTJ, leaveAThread" })
	void codeThatDoesNotStopEndsTheRunLater(String analysis, String aop, String method) throws Exception {
		String output = run(analysis, aop, "@Test void first() { Main." + method + "(); } " + LATER_TESTS, "", true);

		assertThat(output).startsWith("124\n")
				.contains("RUN_COMPLETE", "RESULT first: FAILED " + timeout(),
						"RESULT second: FAILED " + Messages.localized("timeout.run.abandoned", "first"),
						"RESULT later: FAILED " + Messages.localized("timeout.run.abandoned", "first"),
						"TAKEN threadNumberAllowedToBeCreated")
				.doesNotContain("TEST_CODE_RAN", "LEFT ");
		assertThat(output.substring(output.indexOf("RESULT first"))).doesNotContain("NOISE");
	}

	/**
	 * A constructor or a set-up that does not stop is handled like a test. A class
	 * set-up belongs to no test, so the later tests name none.
	 *
	 * @param phase the code of the phase
	 * @param shown what fails with the timeout
	 * @param named whether the later tests name the test
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "Late() { Main.loop(); }, first, true", "@BeforeEach void setUp() { Main.loop(); }, first, true",
			"@BeforeAll static void setUp() { Main.loop(); }, Late, false" })
	void aPhaseThatDoesNotStopEndsTheRunLater(String phase, String shown, boolean named) throws Exception {
		String output = run("ARCHUNIT", "INSTRUMENTATION",
				"@Nested @TestClassOrder(ClassOrderer.ClassName.class) class Order { @Nested class Late { " + phase
						+ " @Test void first() { ran(); } } @Nested class Zero { @Test void second() { ran(); } } }",
				"", true);

		assertThat(output)
				.startsWith(
						"124\n")
				.contains("RUN_COMPLETE", "RESULT " + shown + ": FAILED " + timeout(),
						"RESULT second: FAILED " + (named ? Messages.localized("timeout.run.abandoned", "first")
								: Messages.localized("timeout.run.abandoned.unnamed")))
				.doesNotContain("TEST_CODE_RAN");
	}

	/**
	 * A hidden test that does not stop shows only its fixed text, and no later test
	 * names it.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void aHiddenTestThatDoesNotStopStaysUnnamed() throws Exception {
		String output = run("ARCHUNIT", "INSTRUMENTATION", "@Test void first() { Main.print(); } " + LATER_TESTS,
				String.join("\n", "    regardingTheVisibilityAndScheduleOfTheTestCases:",
						"      testsNotListedHereAreHidden: false",
						"      theDeadlineIs: \"2000-01-01 00:00 Europe/Berlin\"",
						"      theFollowingTestsAreHidden: [ \"" + EXERCISE + ".LateTest#first\" ]",
						"      theFollowingTestsArePublic: [ ]", ""),
				true);

		assertThat(output).startsWith("124\n")
				.contains("RESULT first: FAILED " + Messages.localized("test_guard.hidden_test_failed"),
						"RESULT second: FAILED " + Messages.localized("timeout.run.abandoned.unnamed"))
				.doesNotContain("NOISE", Messages.localized("timeout.run.abandoned", "first"));
	}

	/**
	 * Code that stops when asked fails its own test alone, and the later ones run,
	 * one after the other or at the same time as threads of another test.
	 *
	 * @param parallel whether JUnit runs the tests at the same time
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void codeThatStopsFailsAlone(boolean parallel) throws Exception {
		String output = run("ARCHUNIT", "INSTRUMENTATION",
				"@Test void first() { Main.sleep(); } @Test void busy() throws Exception { Thread.sleep(800); "
						+ "Thread own = new Thread(() -> { long end = System.nanoTime() + 900_000_000L; "
						+ "while (System.nanoTime() < end) { Thread.onSpinWait(); } }); own.start(); } " + LATER_TESTS,
				"", false, "junit.jupiter.execution.parallel.enabled=" + parallel,
				"junit.jupiter.execution.parallel.mode.default=concurrent");

		assertThat(output).startsWith("0\n").contains("RUN_COMPLETE", "RESULT first: FAILED " + timeout(),
				"RESULT busy: SUCCESSFUL", "RESULT second: SUCCESSFUL", "RESULT later: SUCCESSFUL", "TEST_CODE_RAN");
	}

	/**
	 * The text of a test that ran past the timeout of these exercises.
	 *
	 * @return the text
	 */
	private static String timeout() {
		return Messages.localized("timeout.failure_message", "1 s");
	}

	/**
	 * Builds an exercise with a strict timeout and runs its tests.
	 *
	 * @param analysis  the static checks
	 * @param aop       the runtime checks
	 * @param tests     the members of the test class
	 * @param behaviour further policy lines on the test behaviour
	 * @param stays     whether the JVM lives on after the tests, as one with more
	 *                  test classes would
	 * @param settings  the JUnit settings of the run
	 * @return the exit code, then what the run printed
	 * @throws Exception if a step fails
	 */
	private String run(String analysis, String aop, String tests, String behaviour, boolean stays, String... settings)
			throws Exception {
		Path root = PrecompileTestGateTest.build(tempDir, analysis, aop, Map.of("Main", MAIN), "LateTest",
				TESTS.formatted(tests),
				String.join("\n", "  theFollowingTestBehaviorIsConfigured:",
						"    regardingTheStrictTimeoutForTheTestCases:", "      theStrictTimeoutIs: \"1 SECONDS\"",
						"      theGracePeriodIs: \"300 MILLISECONDS\"", "") + behaviour);
		return PrecompileTestGateTest.runTests(root, aop, "LateTest",
				stays ? List.of("-Dstays.after=" + EXERCISE) : List.of(), settings);
	}
}
