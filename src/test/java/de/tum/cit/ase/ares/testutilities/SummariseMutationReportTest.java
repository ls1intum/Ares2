package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks the program that turns the two PIT reports of the mutation workflows
 * into one table per folder: which report counts a class, how a class pattern
 * selects rows, and how it fails.
 */
@DisplayName("Mutation report summary")
class SummariseMutationReportTest {

	/** The program under test. */
	private static final Path SCRIPT = Path.of(".github", "scripts", "SummariseMutationReport.java");

	/** The package the rows are taken from. */
	private static final String API = "de.tum.cit.ase.ares.api.";

	/**
	 * A pom whose run without the agent owns every class in the aop.own package.
	 */
	private static final String POM = """
			<project xmlns="http://maven.apache.org/POM/4.0.0">
			  <build><plugins><plugin><executions>
			    <execution>
			      <id>mutation-report</id>
			    </execution>
			    <execution>
			      <id>mutation-report-without-agent</id>
			      <configuration><targetClasses><param>de.tum.cit.ase.ares.api.aop.own.*</param></targetClasses></configuration>
			    </execution>
			  </executions></plugin></plugins></build>
			</project>
			""";

	/** Holds the pom and both report folders of one test. */
	@TempDir
	private Path folder;

	/** The pom of this test. */
	private Path pom;

	/** The report folder of the run with the agent. */
	private Path agent;

	/** The report folder of the run without the agent. */
	private Path withoutAgent;

	/**
	 * Writes the pom and creates both report folders.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@BeforeEach
	void writePom() throws IOException {
		pom = Files.writeString(folder.resolve("pom.xml"), POM);
		agent = Files.createDirectories(folder.resolve("agent"));
		withoutAgent = Files.createDirectories(folder.resolve("without-agent"));
	}

	/**
	 * A class owned by the run without the agent counts from that run only, never
	 * twice.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("The run without the agent owns its classes")
	void countsAnOwnedClassFromTheRunWithoutTheAgentOnly() throws Exception {
		report(agent, mutant("aop.own.Toolbox", "NO_COVERAGE", false), mutant("aop.Other", "KILLED", true));
		report(withoutAgent, mutant("aop.own.Toolbox", "KILLED", true));

		ScriptRunner.Result result = summarise(API + "*");

		assertEquals(0, result.exitCode(), result.output());
		assertTrue(result.output().contains("| aop | 2 | 2 | 100.0 % | 100.0 % | 2 |\n"), result.output());
		assertFalse(result.output().contains("NO_COVERAGE |"), result.output());
	}

	/**
	 * A class the run without the agent was not asked to measure points at a broken
	 * pom or report.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A class outside the list of the run without the agent is refused")
	void refusesAClassTheRunWithoutTheAgentDoesNotOwn() throws Exception {
		report(agent);
		report(withoutAgent, mutant("aop.Stranger", "KILLED", true));

		ScriptRunner.Result result = summarise(API + "*");

		assertTrue(result.exitCode() != 0, result.output());
		assertTrue(result.output().contains("not in its class list"), result.output());
	}

	/**
	 * A narrowed run lists only matching classes, from both reports, and nested
	 * classes belong to the folder of their outer class.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("The target pattern filters both reports")
	void filtersBothReportsByTheTargetPattern() throws Exception {
		report(agent, mutant("io.Reader$Inner", "SURVIVED", false), mutant("util.Cache", "KILLED", true));
		report(withoutAgent, mutant("aop.own.Toolbox", "KILLED", true));

		ScriptRunner.Result result = summarise(API + "io.*");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals(List.of("| io |", "| **total** |"), rowNames(result.output()));
	}

	/**
	 * PIT reads {@code **.} as zero or more package names, so the pattern also
	 * matches a class directly in that package.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A double star followed by a dot also matches no package at all")
	void readsADoubleStarLikePit() throws Exception {
		report(agent, mutant("io.A", "KILLED", true), mutant("x.io.B", "KILLED", true),
				mutant("iox.C", "KILLED", true));
		report(withoutAgent);

		ScriptRunner.Result result = summarise(API + "**.io.*");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals(List.of("| io |", "| x |", "| **total** |"), rowNames(result.output()));
	}

	/**
	 * Every status PIT flags as detected counts as detected and keeps a column of
	 * its own, and a class directly in api gets the root row.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("Detected follows PIT's flag, and every status gets a column")
	void followsPitsDetectedFlag() throws Exception {
		report(agent, mutant("util.A", "TIMED_OUT", true), mutant("util.A", "RUN_ERROR", true),
				mutant("util.A", "NON_VIABLE", true), mutant("util.A", "SURVIVED", false),
				mutant("Root", "KILLED", true));
		report(withoutAgent);

		ScriptRunner.Result result = summarise(API + "*");

		assertEquals(0, result.exitCode(), result.output());
		assertTrue(result.output().contains(
				"| Folder | Mutants | Detected | Detected % | Strength | KILLED | SURVIVED | TIMED_OUT | RUN_ERROR | NON_VIABLE |"),
				result.output());
		assertTrue(result.output().contains("| util | 4 | 3 | 75.0 % | 75.0 % | 0 | 1 | 1 | 1 | 1 |"), result.output());
		assertTrue(result.output().contains("| (classes directly in api) | 1 | 1 | 100.0 % |"), result.output());
		assertTrue(result.output().contains("| **total** | 5 | 4 | 80.0 % | 80.0 % | 1 | 1 | 1 | 1 | 1 |"),
				result.output());
	}

	/**
	 * A folder no test reaches has no strength to show, which must not read as 100
	 * %.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("Strength without a covered mutant is n/a")
	void showsNoStrengthWithoutACoveredMutant() throws Exception {
		report(agent, mutant("io.A", "NO_COVERAGE", false), mutant("io.B", "NO_COVERAGE", false));
		report(withoutAgent);

		ScriptRunner.Result result = summarise(API + "*");

		assertEquals(0, result.exitCode(), result.output());
		assertTrue(result.output().contains("| io | 2 | 0 | 0.0 % | n/a | 2 |"), result.output());
	}

	/**
	 * No matching mutant is a result, not an error.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("No matching mutant says so")
	void saysSoWhenNoMutantMatches() throws Exception {
		report(agent, mutant("io.A", "KILLED", true));
		report(withoutAgent);

		ScriptRunner.Result result = summarise(API + "policy.*");

		assertEquals(0, result.exitCode(), result.output());
		assertTrue(result.output().contains("No mutants matched."), result.output());
	}

	/**
	 * A missing report ends the summary with a failure that names the file.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A missing report fails and is named")
	void failsOnAMissingReport() throws Exception {
		report(agent, mutant("io.A", "KILLED", true));

		ScriptRunner.Result result = summarise(API + "*");

		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains(withoutAgent.resolve("mutations.xml").toString()), result.output());
	}

	/**
	 * A mutant without PIT's detected flag cannot be counted either way.
	 *
	 * @throws Exception if the program cannot be run
	 */
	@Test
	@DisplayName("A mutant without its detected flag is refused")
	void refusesAMutantWithoutItsDetectedFlag() throws Exception {
		Files.writeString(agent.resolve("mutations.xml"), "<mutations><mutation status='KILLED'><mutatedClass>" + API
				+ "io.A</mutatedClass></mutation></mutations>");
		report(withoutAgent);

		ScriptRunner.Result result = summarise(API + "*");

		assertTrue(result.exitCode() != 0, result.output());
		assertFalse(result.output().contains("| io |"), result.output());
	}

	/**
	 * Runs the program over this test's folders.
	 *
	 * @param target the target class pattern
	 * @return what it printed and its exit code
	 * @throws Exception if the program cannot be run
	 */
	private ScriptRunner.Result summarise(String target) throws Exception {
		return ScriptRunner.run(SCRIPT, agent.toString(), withoutAgent.toString(), pom.toString(), target, "Test");
	}

	/**
	 * Writes a mutations.xml with the given mutants.
	 *
	 * @param reportFolder the folder
	 * @param mutants      the mutation elements
	 * @throws IOException if the file cannot be written
	 */
	private static void report(Path reportFolder, String... mutants) throws IOException {
		Files.writeString(reportFolder.resolve("mutations.xml"),
				"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n"
						+ String.join("\n", mutants) + "\n</mutations>\n");
	}

	/**
	 * Builds one mutation element as PIT writes it.
	 *
	 * @param className the class below the api package
	 * @param status    PIT's status
	 * @param detected  PIT's detected flag
	 * @return the element
	 */
	private static String mutant(String className, String status, boolean detected) {
		return "<mutation detected='" + detected + "' status='" + status
				+ "' numberOfTestsRun='1'><sourceFile>A.java</sourceFile>" + "<mutatedClass>" + API + className
				+ "</mutatedClass><mutatedMethod>m</mutatedMethod>" + "<lineNumber>1</lineNumber></mutation>";
	}

	/**
	 * Lists the first cell of every table row below the header.
	 *
	 * @param output the program's output
	 * @return the cells, each as {@code | name |}
	 */
	private static List<String> rowNames(String output) {
		return output.lines().filter(l -> l.startsWith("| ") && !l.startsWith("| Folder") && !l.startsWith("| ---"))
				.map(l -> l.substring(0, l.indexOf(" | ", 2) + 2)).collect(Collectors.toList());
	}
}
