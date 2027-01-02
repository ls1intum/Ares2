package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What a student could ship to switch Ares off or take it over, each refused.
 */
class SecurityFunctionalTest {

	/**
	 * The line that turns the reserved-package check off, for the control runs
	 * only.
	 */
	private static final String BYPASS_BOUNDARY = "tasks.named('verifyAresReservedPackages') { enabled = false }";

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/**
	 * Asserts that the reserved-package check failed the build.
	 *
	 * @param result the build
	 */
	private static void refusedByBoundary(BuildResult result) {
		assertEquals(TaskOutcome.FAILED, result.task(":verifyAresReservedPackages").getOutcome());
		assertTrue(result.getOutput().contains("reserved-package check"), result.getOutput());
	}

	/**
	 * G-S1: a service file registering a JUnit extension, in any spelling, fails
	 * the build.
	 *
	 * @param folderName how the student spells the services folder
	 */
	@ParameterizedTest
	@ValueSource(strings = { "META-INF/services", "meta-inf/services", "META-INF/Services" })
	void serviceFileIsRefused(String folderName) {
		BuildResult result = new Fixture(folder)
				.write("src/main/resources/" + folderName + "/org.junit.jupiter.api.extension.Extension",
						"org.example.Student\n")
				.fail("test");
		refusedByBoundary(result);
	}

	/** G-S2: a junit-platform.properties in the student code fails the build. */
	@Test
	void junitPlatformPropertiesIsRefused() {
		refusedByBoundary(new Fixture(folder).write("src/main/resources/junit-platform.properties",
				"junit.jupiter.extensions.autodetection.enabled=false\n").fail("test"));
	}

	/**
	 * G-S2 control: with the check bypassed, Ares refuses the run when JUnit opens
	 * it, so no test runs with the student's file in force.
	 */
	@Test
	void runtimeRefusesTheStudentFileWhenTheBoundaryIsBypassed() {
		Fixture fixture = new Fixture(folder).write("src/main/resources/junit-platform.properties",
				"junit.jupiter.extensions.autodetection.enabled=false\n").line(BYPASS_BOUNDARY);
		refusedAtRuntime(fixture);
	}

	/**
	 * G-S2: a Logback, Mockito or JaCoCo setting, an ArchUnit ignore list or a
	 * module descriptor in the student code fails the build, as the shipped
	 * snippet's boundary version 3 does.
	 *
	 * @param path where the student puts the file, below the resources
	 */
	@ParameterizedTest
	@ValueSource(strings = { "logback-test.xml", "mockito-extensions/org.mockito.plugins.MockMaker",
			"jacoco-agent.properties", "archunit_ignore_patterns.txt", "data/module-info.class" })
	void frameworkFileIsRefused(String path) {
		refusedByBoundary(new Fixture(folder).write("src/main/resources/" + path, "x\n").fail("test"));
	}

	/** G-S3: a class in a reserved Ares package fails the build. */
	@Test
	void reservedPackageImpostorIsRefused() {
		refusedByBoundary(new Fixture(folder).write("src/main/java/de/tum/cit/ase/ares/api/Impostor.java",
				"package de.tum.cit.ase.ares.api;\n\npublic class Impostor {\n}\n").fail("test"));
	}

	/**
	 * G-S4: an Ares setting in the student's junit-platform.properties fails the
	 * build.
	 */
	@Test
	void aresSettingInStudentFileIsRefused() {
		refusedByBoundary(new Fixture(folder)
				.write("src/main/resources/junit-platform.properties", Fixture.ENABLED + "=false\n").fail("test"));
	}

	/** G-S4 control: with the check bypassed, Ares itself refuses the run. */
	@Test
	void runtimeRefusesAresSettingInStudentFile() {
		refusedAtRuntime(
				new Fixture(folder).write("src/main/resources/junit-platform.properties", Fixture.ENABLED + "=false\n")
						.line(BYPASS_BOUNDARY));
	}

	/**
	 * Asserts that the test task fails because Ares refuses the student's framework
	 * file when JUnit opens the run, before any test runs.
	 *
	 * @param fixture the fixture, with the boundary bypassed
	 */
	private static void refusedAtRuntime(Fixture fixture) {
		BuildResult result = fixture.fail("test");
		assertEquals(TaskOutcome.FAILED, result.task(":test").getOutcome());
		String refusal = "The compiled submission contains junit-platform.properties";
		assertTrue(result.getOutput().contains(refusal) || fixture.allReports("test").contains(refusal),
				result.getOutput());
		assertTrue(!fixture.exists("build/test-results/test/TEST-" + Fixture.TEST_CLASS + ".xml"), result.getOutput());
	}

	/**
	 * A class file the student ships among the resources, named like a test class,
	 * would share that class's exemption, and a class path with the student's
	 * output first would load it. The run is refused and no test passes.
	 */
	@Test
	void studentResourceNamedLikeATestClassIsRefused() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
				.write("src/main/resources/org/example/StudentTest$Evil.class", "x\n")
				.line("tasks.named('test') { classpath = sourceSets.main.output + classpath }");
		BuildResult result = fixture.fail("test");
		String report = fixture.report("test", Fixture.TEST_CLASS);
		assertTrue(report.contains("holds org.example.StudentTest$Evil a second time"), result.getOutput() + report);
		assertTrue(!Fixture.passed(report, "readsAllowed()"), report);
	}

	/**
	 * G-S5: a policy the student ships in the main resources, named as the base
	 * policy, fails the build while Gradle configures it, so its rules never apply.
	 */
	@Test
	void studentPolicyNeverApplies() {
		Fixture fixture = new Fixture(folder).write("src/main/resources/SecurityPolicy.yaml", Fixture
				.policyText("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ").replace("\"allowed.txt\"", "\"secret.txt\""))
				.setting(Fixture.POLICY, "src/main/resources/SecurityPolicy.yaml");
		BuildResult result = fixture.fail("test");
		assertTrue(result.getOutput().contains("which lies in the student code"), result.getOutput());
		assertTrue(!fixture.exists("build/test-results/test"), result.getOutput());
	}
}
