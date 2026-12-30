package de.tum.cit.ase.ares.integration.precompile;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.TestExecutionResult;
import org.opentest4j.MultipleFailuresError;
import org.opentest4j.TestAbortedException;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns;

/**
 * Checks what a precompile exercise reports when its policy sets nothing about
 * the failure feedback, so the default level {@code HIGH} applies.
 */
class GeneratedDefaultReportingTest {

	/** The text of the blocked action the fixture throws. */
	private static final String VIOLATION = "Ares Security Error (Reason: Student-Code; Stage: Execution): blocked read";

	/** What a report says when a failure's own text cannot be read. */
	private static final String UNREADABLE = "Ares could not read this failure completely, so its details are not shown.";

	/** The fixture's package and name. */
	private static final String FIXTURE = "com.example.fixtures.DefaultFixture";

	/** The generated project, shared by every test of this class. */
	@TempDir
	static Path tempDir;

	/** Every failed or aborted fixture test, by its method's name. */
	private static Map<String, Throwable> reports;

	/** The folder of the generated hooks. */
	private static Path generated;

	/**
	 * Generates the exercise, compiles it with the fixture and runs that once.
	 *
	 * @throws Exception if generating, compiling or running fails
	 */
	@BeforeAll
	static void generateCompileAndRun() throws Exception {
		Path project = Files.createDirectory(tempDir.resolve("project"));
		Files.writeString(project.resolve("pom.xml"),
				"""
						<project>
							<properties><maven.compiler.release>17</maven.compiler.release><junit.version>6.1.3</junit.version></properties>
							<dependency><artifactId>junit-jupiter</artifactId><version>${junit.version}</version></dependency>
						</project>
						""");
		Files.createDirectories(project.resolve("src/main/java"));
		Files.createDirectories(project.resolve("target/classes"));
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		Path policy = tempDir.resolve("SecurityPolicy.yaml");
		Files.writeString(policy, """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: "com.example"
				  theMainClassInsideThisPackageIs: "Main"
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""");
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
				.createTestCases().writeTestCases(testSources);
		generated = testSources.resolve("de/tum/cit/ase/ares/generated");
		Path compiled = Files.createDirectories(tempDir.resolve("compiled"));
		GeneratedCodeRuns.compile(compiled,
				List.of(generated, testSources.resolve("com/example/ares/api/localization"), writeFixture()),
				testSources.resolve("com/example/ares/api/util/LruCache.java"));
		Path resources = project.resolve("src/test/resources");
		String include = Files.readAllLines(resources.resolve("junit-platform.properties")).stream()
				.filter(line -> line.startsWith("junit.jupiter.extensions.autodetection.include="))
				.map(line -> line.substring(line.indexOf('=') + 1)).findFirst().orElseThrow();
		reports = new TreeMap<>();
		GeneratedCodeRuns
				.runFresh(GeneratedCodeRuns.classPath(List.of(compiled, resources)), FIXTURE, true, include,
						Locale.ENGLISH)
				.testEvents().finished().stream()
				.forEach(event -> event.getPayload(TestExecutionResult.class)
						.flatMap(TestExecutionResult::getThrowable).ifPresent(failure -> reports.put(
								event.getTestDescriptor().getDisplayName().replace("()", ""), failure)));
	}

	/**
	 * Writes the fixture and a stand-in for the copied blocked-action class.
	 *
	 * @return the fixture's source root
	 * @throws IOException if writing fails
	 */
	private static Path writeFixture() throws IOException {
		Path root = tempDir.resolve("fixtures");
		Path aspects = Files.createDirectories(root.resolve("com/example/ares/api/aop/java/aspectj/adviceandpointcut"));
		Files.writeString(aspects.resolve("AresSecurityViolation.java"), """
				package com.example.ares.api.aop.java.aspectj.adviceandpointcut;

				public final class AresSecurityViolation extends SecurityException {
					private static final long serialVersionUID = 1L;
					public AresSecurityViolation(String message) { super(message); }
					public String kind() { return "file"; }
					public String action() { return "read"; }
					public String target() { return "secret.txt"; }
				}
				""");
		Path fixtures = Files.createDirectories(root.resolve("com/example/fixtures"));
		Files.writeString(fixtures.resolve("DefaultFixture.java"),
				"""
						package com.example.fixtures;

						import com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation;
						import org.junit.jupiter.api.Assertions;
						import org.junit.jupiter.api.Test;

						class DefaultFixture {
							static AresSecurityViolation blocked() { return new AresSecurityViolation("%s"); }
							static class Faulty extends RuntimeException {
								Faulty(Throwable cause) { super("lost", cause); }
								@Override public String getMessage() { throw new IllegalStateException("faulty"); }
							}
							static class Worded extends RuntimeException {
								Worded(Throwable cause) { super("lost", cause); }
								@Override public String getMessage() { return "own wording"; }
							}
							@Test void plain() { throw new IllegalStateException("plain"); }
							@Test void values() { Assertions.assertEquals("a", "b"); }
							@Test void directlyBlocked() { throw blocked(); }
							@Test void faulty() { throw new Faulty(null); }
							@Test void worded() { throw new Worded(null); }
							@Test void faultyInside() { throw new IllegalStateException("outer", new Faulty(null)); }
							@Test void looping() { throw new RuntimeException() { @Override public String getMessage() { while (!Thread.currentThread().isInterrupted()) { Thread.onSpinWait(); } throw new IllegalStateException("stopped"); } }; }
							@Test void blockedInside() { throw new IllegalStateException("could not start", blocked()); }
							@Test void blockedAndNamed() { throw new RuntimeException(blocked()); }
							@Test void blockedInsideFaulty() { throw new Faulty(blocked()); }
							@Test void blockedInsideAbort() { throw new org.opentest4j.TestAbortedException("skip", blocked()); }
							@Test void abort() { throw new org.opentest4j.TestAbortedException("skip"); }
							@Test void group() {
								Assertions.assertAll(java.util.stream.IntStream.range(0, 400)
										.mapToObj(number -> () -> Assertions.fail("member " + number)));
							}
							@Test void softAssertions() {
								org.assertj.core.api.SoftAssertions soft = new org.assertj.core.api.SoftAssertions();
								soft.assertThat(1).as("first").isEqualTo(2);
								soft.assertThat(3).as("second").isEqualTo(4);
								soft.assertAll();
							}
						}
						"""
						.formatted(VIOLATION));
		return root;
	}

	/** Failures that run no student code reach JUnit unchanged. */
	@Test
	void harmlessFailuresStayAsTheyAre() {
		assertThat(reports.get("plain")).isExactlyInstanceOf(IllegalStateException.class).hasMessage("plain");
		assertThat(reports.get("values").getMessage()).contains("expected: <a> but was: <b>");
		assertThat(reports.get("directlyBlocked").getClass().getSimpleName()).isEqualTo("AresSecurityViolation");
		assertThat(reports.get("abort")).isExactlyInstanceOf(TestAbortedException.class).hasMessage("skip");
		assertThat(((MultipleFailuresError) reports.get("group")).getFailures()).hasSize(400);
		assertThat(reports.get("group").getMessage()).contains("member 399");
	}

	/** A failure whose message throws or never returns is still reported. */
	@Test
	void aFailureThatCannotBeReadNamesItsType() {
		assertThat(reports.get("faulty")).hasMessage(FIXTURE + "$Faulty: " + UNREADABLE);
		assertThat(reports.get("faulty").getStackTrace()).isNotEmpty();
		assertThat(reports.get("faultyInside")).hasMessage("outer").cause()
				.hasMessage(FIXTURE + "$Faulty: " + UNREADABLE);
		assertThat(reports.get("looping")).hasMessage(FIXTURE + "$1: " + UNREADABLE);
	}

	/** A failure that words its own message keeps that text. */
	@Test
	void aFailureWithItsOwnWordingKeepsIt() {
		assertThat(reports.get("worded")).hasMessage(FIXTURE + "$Worded: own wording");
		assertThat(reports.get("softAssertions").getMessage()).contains("first", "second");
	}

	/** A blocked action inside another failure is what the report names first. */
	@Test
	void aBlockedActionInsideAnotherFailureComesFirst() {
		assertThat(reports.get("blockedInside")).isExactlyInstanceOf(SecurityException.class).hasMessage(VIOLATION);
		assertThat(reports.get("blockedInside").getSuppressed()).singleElement().satisfies(
				outer -> assertThat(outer).isInstanceOf(IllegalStateException.class).hasMessage("could not start"));
		assertThat(reports.get("blockedAndNamed")).isExactlyInstanceOf(RuntimeException.class);
		assertThat(reports.get("blockedAndNamed").getMessage()).endsWith(VIOLATION);
		assertThat(reports.get("blockedInsideFaulty")).hasMessage(VIOLATION);
		assertThat(reports.get("blockedInsideAbort")).isExactlyInstanceOf(SecurityException.class)
				.hasMessage(VIOLATION);
	}

	/** The default adds no test of its own to the exercise. */
	@Test
	void theDefaultAddsNoVisibleTest() throws IOException {
		try (var files = Files.list(generated)) {
			assertThat(files.map(file -> file.getFileName().toString())).contains("GeneratedFailureReporting.java")
					.noneMatch(name -> name.endsWith("SentinelTest.java"));
		}
	}
}
