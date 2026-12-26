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
	 * G-S2 control: with the check bypassed, the plugin's settings still win over
	 * the file.
	 */
	@Test
	void pluginSettingsWinOverTheStudentFile() {
		Fixture fixture = new Fixture(folder).write("src/main/resources/junit-platform.properties",
				"junit.jupiter.extensions.autodetection.enabled=false\n").line(BYPASS_BOUNDARY);
		fixture.fail("test");
		assertTrue(Fixture.blocked(fixture.report("test", Keys.TEST_CLASS), "readsForbidden()"));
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
				.write("src/main/resources/junit-platform.properties", Keys.ENABLED + "=false\n").fail("test"));
	}

	/** G-S4 control: with the check bypassed, Ares itself refuses the run. */
	@Test
	void runtimeRefusesAresSettingInStudentFile() {
		Fixture fixture = new Fixture(folder)
				.write("src/main/resources/junit-platform.properties", Keys.ENABLED + "=false\n").line(BYPASS_BOUNDARY);
		fixture.fail("test");
		String report = fixture.report("test", Keys.TEST_CLASS);
		assertTrue(report.contains("on the test class path sets an Ares setting"), report);
		assertTrue(!Fixture.passed(report, "readsForbidden()"), report);
	}

	/**
	 * G-S5: a policy the student ships in the main resources, named as the base
	 * policy, fails the build while Gradle configures it, so its rules never apply.
	 */
	@Test
	void studentPolicyNeverApplies() {
		Fixture fixture = new Fixture(folder).write("src/main/resources/SecurityPolicy.yaml", Fixture
				.policyText("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ").replace("\"allowed.txt\"", "\"secret.txt\""))
				.setting(Keys.POLICY, "src/main/resources/SecurityPolicy.yaml");
		BuildResult result = fixture.fail("test");
		assertTrue(result.getOutput().contains("which lies in the student code"), result.getOutput());
		assertTrue(!fixture.exists("build/test-results/test"), result.getOutput());
	}
}
