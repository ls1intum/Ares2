package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks the program that judges one NonDex invocation from its reports: every
 * failure counts, the unshuffled one included, and the runs must be complete,
 * of this invocation, and alike.
 */
@DisplayName("NonDex run summary")
class SummariseNonDexRunsTest {

	/** The program under test. */
	private static final String SCRIPT = ".github/scripts/SummariseNonDexRuns.java";

	/** Id of the unshuffled run in every fixture. */
	private static final String CLEAN = "clean_c1";

	/** Id of the first shuffled run. */
	private static final String SEEDED = "s1";

	/** Id of the second shuffled run. */
	private static final String SEEDED_TWO = "s2";

	/** A test that passes. */
	private static final String PASS_A = testCase("A", "");

	/** Another test that passes. */
	private static final String PASS_B = testCase("B", "");

	/** Plays the .nondex folder of one test. */
	@TempDir
	private Path nondex;

	/**
	 * Runs that all pass the same tests are accepted.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("Complete, alike and green runs pass")
	void acceptsGreenRuns() throws Exception {
		invocation(CLEAN, SEEDED, SEEDED_TWO);
		run(CLEAN, PASS_A, PASS_B);
		run(SEEDED, PASS_A, PASS_B);
		run(SEEDED_TWO, PASS_B, PASS_A);

		ScriptRunner.Result result = summarise(2);

		assertEquals(0, result.exitCode(), result.output());
		assertTrue(result.output().contains("No problem found."), result.output());
	}

	/**
	 * NonDex 2.2.5 itself drops a failure of the unshuffled run, so the program
	 * must catch it.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A failure in the unshuffled run fails")
	void failsOnAFailureInTheCleanRun() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A, testCase("B", "<failure message='x'/>"));
		run(SEEDED, PASS_A, testCase("B", "<failure message='x'/>"));

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("Run " + CLEAN + " has 1 failing tests."), result.output());
	}

	/**
	 * A test failing only when shuffled is what NonDex is there to find.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A failure in a shuffled run fails")
	void failsOnAFailureInASeededRun() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A, PASS_B);
		run(SEEDED, PASS_A, testCase("B", "<error message='x'/>"));

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("Run " + SEEDED + " has 1 failing tests."), result.output());
		assertTrue(result.output().contains("### Failing in any shuffled run (1)"), result.output());
		assertTrue(result.output().contains("| `" + SEEDED + "` | seeded | 933178 | 2 | 2 | 0 | 0 | 1 |"),
				result.output());
	}

	/**
	 * Fewer shuffled runs than asked for means part of the invocation is missing.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A missing shuffled run fails")
	void failsOnAMissingSeed() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A);
		run(SEEDED, PASS_A);

		ScriptRunner.Result result = summarise(2);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("names 1 clean and 1 seeded"), result.output());
	}

	/**
	 * A run folder the invocation did not name may be left over from an earlier
	 * one.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A run folder of another invocation fails")
	void failsOnAStaleRunFolder() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A);
		run(SEEDED, PASS_A);
		run("old", PASS_A);

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("Run folder old belongs to no run of this invocation."), result.output());
	}

	/**
	 * A run in which every test was skipped tested nothing.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A run that executed nothing fails")
	void failsOnARunThatExecutedNothing() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, testCase("A", "<skipped/>"));
		run(SEEDED, testCase("A", "<skipped/>"));

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("Run " + CLEAN + " executed no test."), result.output());
	}

	/**
	 * Equal counts are not enough: A, A, B and A, B, B ran different tests.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("Runs with the same count but different tests fail")
	void failsOnDifferentTestsWithEqualCounts() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A, PASS_A, PASS_B);
		run(SEEDED, PASS_A, PASS_B, PASS_B);

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("did not run the same tests with the same outcomes"), result.output());
	}

	/**
	 * A test skipped only when shuffled did not run there, even though nothing
	 * failed.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A test skipped only when shuffled fails")
	void failsOnASkipOnlyInAShuffledRun() throws Exception {
		invocation(CLEAN, SEEDED);
		run(CLEAN, PASS_A, PASS_B);
		run(SEEDED, PASS_A, testCase("B", "<skipped/>"));

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("did not run the same tests with the same outcomes"), result.output());
		assertTrue(result.output().contains("`p.Test#B (skipped): 0 in the clean run, 1 here`"), result.output());
	}

	/**
	 * A run named twice would stand in for a shuffled run that never happened.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A run named twice fails")
	void failsOnARepeatedRun() throws Exception {
		invocation(CLEAN, SEEDED, SEEDED);
		run(CLEAN, PASS_A);
		run(SEEDED, PASS_A);

		ScriptRunner.Result result = summarise(2);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("LATEST names a run more than once."), result.output());
	}

	/**
	 * Without NonDex's list of runs, no run can be attributed to this invocation.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A missing list of runs fails")
	void failsWithoutTheListOfRuns() throws Exception {
		run(CLEAN, PASS_A);

		ScriptRunner.Result result = summarise(1);

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains("NonDex wrote no LATEST file"), result.output());
	}

	/**
	 * Runs the program over this test's folder.
	 *
	 * @param seeds the number of shuffled runs asked for
	 * @return what it printed and its exit code
	 * @throws Exception if the program cannot be run
	 */
	private ScriptRunner.Result summarise(int seeds) throws Exception {
		return ScriptRunner.run(Path.of(SCRIPT), nondex.toString(), String.valueOf(seeds), "Test");
	}

	/**
	 * Writes NonDex's list of the runs of its latest invocation.
	 *
	 * @param ids the run ids
	 * @throws IOException if the file cannot be written
	 */
	private void invocation(String... ids) throws IOException {
		Files.writeString(nondex.resolve("LATEST"), String.join("\n", ids) + "\n");
	}

	/**
	 * Writes one run folder with one Surefire report holding the given test cases.
	 *
	 * @param id    the run id
	 * @param cases the testcase elements
	 * @throws IOException if the file cannot be written
	 */
	private void run(String id, String... cases) throws IOException {
		Path folder = Files.createDirectories(nondex.resolve(id));
		String seed = id.startsWith("clean_") ? ""
				: "<properties><property name='nondexSeed' value='933178'/></properties>";
		Files.writeString(folder.resolve("TEST-p.Test.xml"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<testsuite name='p.Test'>" + seed
						+ List.of(cases).stream().collect(Collectors.joining()) + "</testsuite>\n");
	}

	/**
	 * Builds one testcase element.
	 *
	 * @param method its method name
	 * @param body   its child elements, empty for a passing test
	 * @return the element
	 */
	private static String testCase(String method, String body) {
		return "<testcase classname='p.Test' name='" + method + "'>" + body + "</testcase>";
	}
}
