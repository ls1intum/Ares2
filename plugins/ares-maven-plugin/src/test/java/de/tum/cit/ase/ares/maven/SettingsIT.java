package de.tum.cit.ase.ares.maven;

import static de.tum.cit.ase.ares.maven.MavenFixture.READINESS;
import static de.tum.cit.ase.ares.maven.MavenFixture.blocked;
import static de.tum.cit.ase.ares.maven.MavenFixture.linesStartingWith;
import static de.tum.cit.ase.ares.maven.MavenFixture.passed;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests, through real Maven builds, how the settings switch Ares on and off.
 */
class SettingsIT {

	/** The main switch. */
	private static final String ENABLED = "ares.is-enabled-for-this-exercise";

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/**
	 * Switched off, the plugin adds only Ares itself; annotated and plain tests
	 * both run unwatched.
	 */
	@Test
	void disabledAddsOnlyTheDependency() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.property(ENABLED, "false").write("src/test/java/org/example/AnnotatedTest.java", """
						package org.example;

						import static org.junit.jupiter.api.Assertions.assertEquals;

						import de.tum.cit.ase.ares.api.Policy;
						import de.tum.cit.ase.ares.api.jupiter.PublicTest;

						@Policy(value = "src/test/resources/SecurityPolicy.yaml", withinPath = "classes/org/example")
						class AnnotatedTest {
						    @PublicTest
						    void readsForbidden() throws Exception {
						        assertEquals("secret", Student.readForbidden());
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.succeeded(), run.output());
		assertTrue(passed(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
		assertTrue(passed(fixture.report("org.example.AnnotatedTest"), "readsForbidden"));
		assertEquals(1, linesStartingWith(run.output(), READINESS + "DISABLED buildTool=MAVEN"), run.output());
		assertEquals(0, linesStartingWith(run.output(), READINESS + "INITIALIZED"), run.output());
		assertFalse(run.output().contains("ares-weave-main-classes"));
		assertFalse(run.output().contains("ares-verify-reserved-packages"));
	}

	/** A switch on the command line changes nothing: the run stays watched. */
	@Test
	void commandLineDoesNotOverridePom() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
		MavenFixture.Run run = fixture.run("test", "-D" + ENABLED + "=false");
		assertEquals(1, linesStartingWith(run.output(), READINESS + "INITIALIZED"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/**
	 * Without the plugin and its settings, the build is a plain Maven build with no
	 * trace of Ares.
	 */
	@Test
	void removedPluginLeavesNoTrace() {
		MavenFixture fixture = new MavenFixture(folder).withoutPlugin().dependency("""
				<dependency>
				    <groupId>org.junit.jupiter</groupId>
				    <artifactId>junit-jupiter</artifactId>
				    <version>6.1.3</version>
				    <scope>test</scope>
				</dependency>""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.succeeded(), run.output());
		assertTrue(passed(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
		assertFalse(run.output().contains("[Ares]"), run.output());
		assertFalse(run.output().contains("ares-maven-plugin"), run.output());
	}

	/** A switch that is neither true nor false stops the build. */
	@Test
	void malformedValueStopsTheBuild() {
		MavenFixture.Run run = new MavenFixture(folder).property(ENABLED, "flase").run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains(ENABLED) && run.output().contains("flase"), run.output());
	}

	/** An unknown setting stops the build; the Ares version property does not. */
	@Test
	void unknownSettingStopsTheBuildButVersionPropertyPasses() {
		MavenFixture.Run unknown = new MavenFixture(folder).property("ares.workflow", "postcompile").run("validate");
		assertFalse(unknown.succeeded());
		assertTrue(unknown.output().contains("the property ares.workflow is not an Ares setting"), unknown.output());
		MavenFixture.Run version = new MavenFixture(folder.resolve("version"))
				.property("ares.version", MavenFixture.version()).run("validate");
		assertTrue(version.succeeded(), version.output());
	}

	/**
	 * Switched off, a JUnit 4 test runs: no part of Ares refuses the old test
	 * engine.
	 */
	@Test
	void junit4RunsWhenSwitchedOff() {
		MavenFixture fixture = new MavenFixture(folder).property(ENABLED, "false").dependency("""
				<dependency>
				    <groupId>junit</groupId>
				    <artifactId>junit</artifactId>
				    <version>4.13.2</version>
				    <scope>test</scope>
				</dependency>
				<dependency>
				    <groupId>org.junit.vintage</groupId>
				    <artifactId>junit-vintage-engine</artifactId>
				    <version>6.1.3</version>
				    <scope>test</scope>
				</dependency>""").write("src/test/java/org/example/LegacyTest.java", """
				package org.example;

				import static org.junit.Assert.assertEquals;

				import org.junit.Test;

				public class LegacyTest {
					@Test
					public void runs() {
						assertEquals(2, 1 + 1);
					}
				}
				""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.succeeded(), run.output());
		assertTrue(passed(fixture.report("org.example.LegacyTest"), "runs"), run.output());
	}

	/**
	 * With Ares on, a JUnit 4 test stops the run: Ares cannot watch it. Surefire
	 * 3.6 adds the JUnit 4 engine itself, and an engine that found no test is
	 * accepted, as every other test with Surefire 3.6 or newer shows.
	 */
	@Test
	void junit4IsRefusedWhenSwitchedOn() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.plugin(WiringIT.surefire("")).write("src/test/java/org/example/LegacyTest.java", """
						package org.example;

						import static org.junit.Assert.assertEquals;

						import org.junit.Test;

						public class LegacyTest {
						    @Test
						    public void runs() {
						        assertEquals(2, 1 + 1);
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("Ares can only supervise JUnit Jupiter tests"), run.output());
	}

	/** Ares on with both watchers off stops the build before any test runs. */
	@Test
	void bothBackendsOffFailsBeforeTests() {
		MavenFixture fixture = new MavenFixture(folder)
				.property("ares.instrumentation.agent-is-enabled-in-this-exercise", "false")
				.property("ares.aspectj.weaver-is-enabled-in-this-exercise", "false");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("so nothing could watch the student code"), run.output());
		assertEquals(0, linesStartingWith(run.output(), READINESS));
		assertFalse(fixture.exists("target/surefire-reports"));
	}
}
