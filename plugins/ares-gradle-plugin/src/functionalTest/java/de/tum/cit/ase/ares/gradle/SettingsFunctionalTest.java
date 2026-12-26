package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The four settings in a real build: switched off, removed, malformed,
 * overridden and refused.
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
	 * weaves nothing, sets no autodetection and prints the disabled line.
	 */
	@Test
	void disabledAddsOnlyTheDependency() {
		Fixture fixture = new Fixture(folder).setting(Keys.ENABLED, "false")
				.write("src/test/java/org/example/AnnotatedTest.java", ANNOTATED_TEST)
				.line("test { useJUnitPlatform() }");
		BuildResult result = fixture.build("test", "--info");
		assertTrue(Fixture.passed(fixture.report("test", Keys.TEST_CLASS), "readsForbidden()"));
		assertTrue(Fixture.passed(fixture.report("test", "org.example.AnnotatedTest"), "readsForbidden()"));
		String output = result.getOutput();
		assertFalse(output.contains("-javaagent:"), output);
		assertFalse(output.contains("junit.jupiter.extensions.autodetection.enabled=true"), output);
		assertFalse(output.contains(":verifyAresReservedPackages"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Keys.READINESS + "DISABLED"), output);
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
		assertTrue(Fixture.passed(fixture.report("test", Keys.TEST_CLASS), "readsForbidden()"));
		assertFalse(result.getOutput().contains("[Ares]"), result.getOutput());
		assertFalse(fixture.exists("build/ares"));
	}

	/**
	 * A switch that is neither true nor false fails while Gradle configures the
	 * build.
	 */
	@Test
	void malformedValueFailsConfiguration() {
		BuildResult result = new Fixture(folder).setting(Keys.ENABLED, "flase").fail("test");
		assertTrue(result.getOutput().contains("has the value \"flase\""), result.getOutput());
		assertTrue(result.getTasks().isEmpty(), result.getOutput());
	}

	/** A line in build.gradle wins over the same key in gradle.properties. */
	@Test
	void extOverridesGradleProperties() {
		Fixture fixture = new Fixture(folder).gradleProperty(Keys.ENABLED + "=false").setting(Keys.ENABLED, "true");
		BuildResult result = fixture.fail("test");
		assertEquals(1, Fixture.linesStartingWith(result.getOutput(), Keys.READINESS + "CONFIGURED"));
		assertTrue(Fixture.blocked(fixture.report("test", Keys.TEST_CLASS), "readsForbidden()"));
	}

	/** Switched off, a JUnit 4 test runs, since the engine guard stands down. */
	@Test
	void junit4RunsWhenSwitchedOff() {
		Fixture fixture = new Fixture(folder).setting(Keys.ENABLED, "false")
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
		BuildResult result = new Fixture(folder).setting(Keys.AGENT, "false").setting(Keys.WEAVER, "false")
				.fail("test");
		assertTrue(result.getOutput().contains("so nothing could watch the student code"), result.getOutput());
		assertFalse(result.getOutput().contains(Keys.READINESS + "CONFIGURED"), result.getOutput());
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
}
