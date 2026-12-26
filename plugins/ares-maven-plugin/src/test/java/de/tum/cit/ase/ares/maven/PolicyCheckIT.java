package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests, through real Maven builds, that the policy check stops a policy that
 * does not fit the build.
 */
class PolicyCheckIT {

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/**
	 * Runs a fixture and checks it stopped before compiling, with the message.
	 *
	 * @param fixture the fixture
	 * @param message the part of the message to find
	 */
	private static void assertStoppedBeforeCompiling(MavenFixture fixture, String message) {
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains(message), run.output());
		assertFalse(fixture.exists("target/classes/org/example/Student.class"), run.output());
	}

	/** A policy for Gradle is refused. */
	@Test
	void gradlePolicyRefused() {
		assertStoppedBeforeCompiling(new MavenFixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"),
				"names JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ, a configuration for Gradle");
	}

	/** An AspectJ policy with the weaver off is refused. */
	@Test
	void aspectjPolicyWithWeaverOffRefused() {
		assertStoppedBeforeCompiling(
				new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
						.property("ares.aspectj.weaver-is-enabled-in-this-exercise", "false"),
				"but ares.aspectj.weaver-is-enabled-in-this-exercise is false");
	}

	/** An instrumentation policy with the agent off is refused. */
	@Test
	void instrumentationPolicyWithAgentOffRefused() {
		assertStoppedBeforeCompiling(
				new MavenFixture(folder).policy("JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION")
						.property("ares.instrumentation.agent-is-enabled-in-this-exercise", "false"),
				"but ares.instrumentation.agent-is-enabled-in-this-exercise is false");
	}

	/**
	 * A base policy in the student's resources stops the build before anything
	 * runs.
	 */
	@Test
	void policyInMainResourcesRefused() {
		MavenFixture fixture = new MavenFixture(folder)
				.write("src/main/resources/SecurityPolicy.yaml",
						MavenFixture.policyText("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ"))
				.property("ares.the-standard-policy-for-this-exercise-is", "src/main/resources/SecurityPolicy.yaml");
		assertStoppedBeforeCompiling(fixture, "which lies in the student code");
	}
}
