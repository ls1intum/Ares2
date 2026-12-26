package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The policy check, which refuses a policy this Gradle build cannot run, before
 * any test.
 */
class PolicyCheckFunctionalTest {

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/**
	 * Asserts that the policy check failed the build with the given text and no
	 * test ran.
	 *
	 * @param result   the build
	 * @param fragment the text the refusal must contain
	 */
	private static void refusedByPolicyCheck(BuildResult result, String fragment) {
		assertEquals(TaskOutcome.FAILED, result.task(":checkAresPolicy").getOutcome());
		assertTrue(result.getOutput().contains(fragment), result.getOutput());
		assertFalse(result.getOutput().contains(Keys.READINESS + "CONFIGURED"), result.getOutput());
	}

	/** A policy for Maven is refused in a Gradle build. */
	@Test
	void mavenPolicyRefused() {
		BuildResult result = new Fixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").fail("test");
		refusedByPolicyCheck(result, "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ, a configuration for Maven");
	}

	/** An AspectJ policy is refused while the weaver is switched off. */
	@Test
	void aspectjPolicyRefusedWithWeaverOff() {
		BuildResult result = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
				.setting(Keys.WEAVER, "false").fail("test");
		refusedByPolicyCheck(result, "but " + Keys.WEAVER + " is false");
	}

	/** An instrumentation policy is refused while the agent is switched off. */
	@Test
	void instrumentationPolicyRefusedWithAgentOff() {
		BuildResult result = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION")
				.setting(Keys.AGENT, "false").fail("test");
		refusedByPolicyCheck(result, "but " + Keys.AGENT + " is false");
	}

	/**
	 * A policy in the student's main resources is refused while Gradle configures
	 * the build.
	 */
	@Test
	void policyInMainResourcesRefused() {
		Fixture fixture = new Fixture(folder)
				.write("src/main/resources/SecurityPolicy.yaml",
						Fixture.policyText("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"))
				.setting(Keys.POLICY, "src/main/resources/SecurityPolicy.yaml");
		BuildResult result = fixture.fail("test");
		assertTrue(result.getOutput().contains("which lies in the student code"), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}
}
