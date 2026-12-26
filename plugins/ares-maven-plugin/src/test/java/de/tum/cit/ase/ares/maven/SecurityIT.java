package de.tum.cit.ase.ares.maven;

import static de.tum.cit.ase.ares.maven.MavenFixture.blocked;
import static de.tum.cit.ase.ares.maven.MavenFixture.passed;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests, through real Maven builds, the attacks a student could try on the
 * plugin's setup.
 */
class SecurityIT {

	/** What the boundary's refusal says. */
	private static final String REJECTED = "rejected these files of the student code";

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/**
	 * A fixture with a policy, ready for an attack.
	 *
	 * @param name the sub-folder
	 * @return the fixture
	 */
	private MavenFixture fixture(String name) {
		return new MavenFixture(folder.resolve(name)).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
	}

	/**
	 * M-S1: a JUnit extension registered by the student, in any letter case, stops
	 * the build.
	 */
	@Test
	void studentServiceRegistrationStopsTheBuild() {
		for (String path : new String[] { "META-INF/services/org.junit.jupiter.api.extension.Extension",
				"meta-inf/Services/org.junit.platform.launcher.LauncherSessionListener" }) {
			MavenFixture.Run run = fixture(path.substring(0, 4))
					.write("src/main/resources/" + path, "org.example.Student\n").run("test");
			assertFalse(run.succeeded(), path);
			assertTrue(run.output().contains(REJECTED), run.output());
		}
	}

	/**
	 * M-S2: a student file switching autodetection off stops the build; placed
	 * where the boundary does not look, the settings the plugin hands JUnit still
	 * win and the read is blocked.
	 */
	@Test
	void studentJUnitPropertiesDisablingAutodetection() {
		String disabling = "junit.jupiter.extensions.autodetection.enabled=false\n";
		MavenFixture.Run run = fixture("main").write("src/main/resources/junit-platform.properties", disabling)
				.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains(REJECTED + ": [junit-platform.properties]"), run.output());
		MavenFixture control = fixture("control").write("src/test/resources/junit-platform.properties", disabling);
		control.run("test");
		assertTrue(blocked(control.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/**
	 * M-S2: a Logback, Mockito or JaCoCo setting, an ArchUnit ignore list or a
	 * module descriptor in the student code stops the build, as the shipped
	 * snippet's boundary version 3 does.
	 */
	@Test
	void studentFrameworkFilesStopTheBuild() {
		for (String path : new String[] { "logback-test.xml", "mockito-extensions/org.mockito.plugins.MockMaker",
				"jacoco-agent.properties", "archunit_ignore_patterns.txt", "data/module-info.class" }) {
			MavenFixture.Run run = fixture(path.replace('/', '-')).write("src/main/resources/" + path, "x\n")
					.run("test");
			assertFalse(run.succeeded(), path);
			assertTrue(run.output().contains(REJECTED), run.output());
		}
	}

	/**
	 * M-S2: a service file naming an annotation processor stops the build once the
	 * resources are copied, before the compiler could run the student's processor.
	 */
	@Test
	void studentAnnotationProcessorStopsTheBuildBeforeCompiling() {
		MavenFixture fixture = fixture("processor").write(
				"src/main/resources/META-INF/services/javax.annotation.processing.Processor",
				"org.example.StudentProcessor\n");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("(ares-verify-reserved-resources)"), run.output());
		assertTrue(run.output().contains(REJECTED), run.output());
		assertFalse(fixture.exists("target/classes/org"), run.output());
	}

	/** M-S3: a class in a package Ares relies on stops the build. */
	@Test
	void reservedPackageImpostorStopsTheBuild() {
		MavenFixture.Run run = fixture("impostor").write("src/main/java/de/tum/cit/ase/ares/api/Impostor.java",
				"package de.tum.cit.ase.ares.api;\n\npublic class Impostor {\n}\n").run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains(REJECTED), run.output());
	}

	/**
	 * M-S4: a student file switching Ares off stops the build; placed where the
	 * boundary does not look, the Ares runtime refuses the run.
	 */
	@Test
	void studentJUnitPropertiesSwitchingAresOff() {
		String switchingOff = "ares.is-enabled-for-this-exercise=false\n";
		MavenFixture.Run run = fixture("main").write("src/main/resources/junit-platform.properties", switchingOff)
				.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains(REJECTED), run.output());
		MavenFixture control = fixture("control").write("src/test/resources/junit-platform.properties", switchingOff);
		MavenFixture.Run controlRun = control.run("test");
		assertFalse(controlRun.succeeded());
		assertFalse(passed(control.report(MavenFixture.TEST_CLASS), "readsForbidden"), controlRun.output());
	}

	/**
	 * A test output folder set to the student's output folder stops the build
	 * before anything compiles, since Ares would trust every student class in it.
	 */
	@Test
	void testOutputInTheStudentOutputStopsTheBuild() {
		MavenFixture fixture = fixture("shared")
				.buildLine("    <testOutputDirectory>target/classes</testOutputDirectory>");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("a folder of the student code"), run.output());
		assertFalse(fixture.exists("target/surefire-reports"), run.output());
	}

	/**
	 * M-S5: a policy the student ships and pom.xml names stops the build before
	 * anything is compiled.
	 */
	@Test
	void studentPolicyStopsTheBuild() {
		MavenFixture fixture = new MavenFixture(folder)
				.write("src/main/resources/SecurityPolicy.yaml",
						MavenFixture.policyText("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").replace("allowed.txt", "."))
				.property("ares.the-standard-policy-for-this-exercise-is", "src/main/resources/SecurityPolicy.yaml");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("which lies in the student code"), run.output());
		assertFalse(fixture.exists("target/surefire-reports"));
	}
}
