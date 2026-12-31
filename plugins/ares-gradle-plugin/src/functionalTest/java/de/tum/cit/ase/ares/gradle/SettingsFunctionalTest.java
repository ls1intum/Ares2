package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The four settings in a real build: switched off, removed, malformed,
 * overridden, refused and read from the configuration cache. It covers the
 * check that refuses a policy this Gradle build cannot run, too.
 */
class SettingsFunctionalTest {

	/** A test that reads the forbidden file and carries an Ares annotation. */
	private static final String ANNOTATED_TEST = """
			package org.example;

			import static org.junit.jupiter.api.Assertions.assertEquals;

			import org.junit.jupiter.api.Test;

			import de.tum.cit.ase.ares.api.jupiter.Public;

			@Public
			class AnnotatedTest {
			    @Test
			    void readsForbidden() throws Exception {
			        assertEquals("secret", Student.readForbidden());
			    }
			}
			""";

	/** A JUnit 4 test that reads the forbidden file. */
	private static final String JUNIT4_TEST = """
			package org.example;

			import static org.junit.Assert.assertEquals;

			import org.junit.Test;

			public class LegacyTest {
			    @Test
			    public void readsForbidden() throws Exception {
			        assertEquals("secret", Student.readForbidden());
			    }
			}
			""";

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/**
	 * Switched off: the build runs the tests unsupervised, attaches no agent,
	 * weaves nothing, marks no test class and prints the disabled line.
	 *
	 * @throws IOException if the test class cannot be read
	 */
	@Test
	void disabledAddsOnlyTheDependency() throws IOException {
		Fixture fixture = new Fixture(folder).setting(Fixture.ENABLED, "false")
				.write("src/test/java/org/example/AnnotatedTest.java", ANNOTATED_TEST)
				.line("test { useJUnitPlatform() }");
		BuildResult result = fixture.build("test", "--info");
		assertTrue(Fixture.passed(fixture.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
		assertTrue(Fixture.passed(fixture.report("test", "org.example.AnnotatedTest"), "readsForbidden()"));
		String output = result.getOutput();
		assertFalse(output.contains("-javaagent:"), output);
		assertFalse(
				new String(Files.readAllBytes(folder.resolve("build/classes/java/test/org/example/StudentTest.class")),
						StandardCharsets.ISO_8859_1).contains("AresInjectedTest"));
		assertFalse(output.contains(":verifyAresReservedPackages"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Fixture.READINESS + "DISABLED"), output);
	}

	/**
	 * Without the plugin line and the settings, the build is a plain Gradle
	 * project: the tests run unsupervised and Ares leaves nothing behind.
	 */
	@Test
	void removedPluginLeavesNoTrace() {
		Fixture fixture = new Fixture(folder)
				.head("plugins {\n    id 'java'\n}\n\nrepositories {\n    mavenCentral()\n}\n\n").line("dependencies {")
				.line("    testImplementation platform('org.junit:junit-bom:6.1.3')")
				.line("    testImplementation 'org.junit.jupiter:junit-jupiter'")
				.line("    testRuntimeOnly 'org.junit.platform:junit-platform-launcher'").line("}")
				.line("test { useJUnitPlatform() }");
		BuildResult result = fixture.build("test");
		assertTrue(Fixture.passed(fixture.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
		assertFalse(result.getOutput().contains("[Ares]"), result.getOutput());
		assertFalse(fixture.exists("build/ares"));
	}

	/**
	 * A switch that is neither true nor false fails while Gradle configures the
	 * build.
	 */
	@Test
	void malformedValueFailsConfiguration() {
		BuildResult result = new Fixture(folder).setting(Fixture.ENABLED, "flase").fail("test");
		assertTrue(result.getOutput().contains("has the value \"flase\""), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}

	/** A line in build.gradle wins over the same key in gradle.properties. */
	@Test
	void extOverridesGradleProperties() {
		Fixture fixture = new Fixture(folder).gradleProperty(Fixture.ENABLED + "=false").setting(Fixture.ENABLED,
				"true");
		BuildResult result = fixture.fail("test");
		assertEquals(1, Fixture.linesStartingWith(result.getOutput(), Fixture.READINESS + "CONFIGURED"));
		assertTrue(Fixture.blocked(fixture.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
	}

	/** Switched off, a JUnit 4 test runs, since the engine guard stands down. */
	@Test
	void junit4RunsWhenSwitchedOff() {
		Fixture fixture = new Fixture(folder).setting(Fixture.ENABLED, "false")
				.write("src/test/java/org/example/LegacyTest.java", JUNIT4_TEST).line("dependencies {")
				.line("    testImplementation 'junit:junit:4.13.2'")
				.line("    testRuntimeOnly 'org.junit.vintage:junit-vintage-engine:6.1.3'").line("}")
				.line("test { useJUnitPlatform() }");
		fixture.build("test");
		assertTrue(Fixture.passed(fixture.report("test", "org.example.LegacyTest"), "readsForbidden"));
	}

	/** Ares on with both backends off fails before any test runs. */
	@Test
	void bothBackendsOffFailsBeforeTests() {
		BuildResult result = new Fixture(folder).setting(Fixture.AGENT, "false").setting(Fixture.WEAVER, "false")
				.fail("test");
		assertTrue(result.getOutput().contains("so nothing could watch the student code"), result.getOutput());
		assertFalse(result.getOutput().contains(Fixture.READINESS + "CONFIGURED"), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}

	/**
	 * The manual Ares block of the Artemis template is refused, naming what to
	 * remove.
	 */
	@Test
	void refusesTemplateManualSetup() {
		BuildResult result = new Fixture(folder).line("dependencies {")
				.line("    implementation 'de.tum.cit.ase:ares:2.2.1'")
				.line("    aspect('de.tum.cit.ase:ares:2.2.1') { transitive = false }").line("}").fail("test");
		assertTrue(result.getOutput().contains("remove the manual Ares setup from build.gradle"), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}

	/** An Ares agent attached by hand is refused when the test task starts. */
	@Test
	void refusesManualAgent() {
		BuildResult result = new Fixture(folder).line("test { jvmArgs '-javaagent:/opt/ares-2.2.1-agent.jar' }")
				.fail("test");
		assertTrue(result.getOutput().contains("attaches an Ares agent itself"), result.getOutput());
	}

	/**
	 * With the configuration cache, a second run reuses the cache, still supervises
	 * the tests and still prints each readiness line once.
	 */
	@Test
	void reusedRunStillSupervisesAndPrintsEachLineOnce() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		fixture.fail("test", "--configuration-cache");
		BuildResult reused = fixture.fail("test", "--configuration-cache");
		String output = reused.getOutput();
		assertTrue(output.contains("Reusing configuration cache"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Fixture.READINESS + "CONFIGURED"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Fixture.READINESS + "INITIALIZED"), output);
		assertTrue(Fixture.blocked(fixture.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
		assertTrue(Fixture.passed(fixture.report("test", Fixture.TEST_CLASS), "readsAllowed()"));
	}

	/** Changing a setting in build.gradle is not hidden by the cache. */
	@Test
	void changedSettingIsNotHiddenByTheCache() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		fixture.fail("test", "--configuration-cache");
		BuildResult changed = fixture.setting(Fixture.ENABLED, "false").line("test { useJUnitPlatform() }")
				.build("test", "--configuration-cache");
		assertEquals(1, Fixture.linesStartingWith(changed.getOutput(), Fixture.READINESS + "DISABLED"),
				changed.getOutput());
	}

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
		assertFalse(result.getOutput().contains(Fixture.READINESS + "CONFIGURED"), result.getOutput());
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
				.setting(Fixture.WEAVER, "false").fail("test");
		refusedByPolicyCheck(result, "but " + Fixture.WEAVER + " is false");
	}

	/** An instrumentation policy is refused while the agent is switched off. */
	@Test
	void instrumentationPolicyRefusedWithAgentOff() {
		BuildResult result = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION")
				.setting(Fixture.AGENT, "false").fail("test");
		refusedByPolicyCheck(result, "but " + Fixture.AGENT + " is false");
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
				.setting(Fixture.POLICY, "src/main/resources/SecurityPolicy.yaml");
		BuildResult result = fixture.fail("test");
		assertTrue(result.getOutput().contains("which lies in the student code"), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}
}
