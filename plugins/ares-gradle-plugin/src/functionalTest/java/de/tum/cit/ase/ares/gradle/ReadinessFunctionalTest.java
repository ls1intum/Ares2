package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The readiness lines in the build log, which tell Artemis whether Ares watched
 * the tests.
 */
class ReadinessFunctionalTest {

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/**
	 * The configured line and the forwarded initialized line each appear exactly
	 * once, whether or not the test output is shown.
	 *
	 * @param showStandardStreams whether Gradle shows the test output itself
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void eachLineExactlyOnce(boolean showStandardStreams) {
		BuildResult result = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
				.line("test { testLogging.showStandardStreams = " + showStandardStreams + " }").fail("test");
		String output = result.getOutput();
		assertEquals(1, Fixture.linesStartingWith(output, Fixture.READINESS + "CONFIGURED"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Fixture.READINESS + "INITIALIZED"), output);
	}

	/**
	 * The configured line names the build tool and the Ares version, and nothing
	 * else.
	 */
	@Test
	void configuredLineIsExact() {
		BuildResult result = new Fixture(folder).fail("test");
		String expected = Fixture.READINESS + "CONFIGURED buildTool=GRADLE aresVersion=" + Fixture.aresVersion();
		assertTrue(result.getOutput().lines().map(String::strip).anyMatch(expected::equals), result.getOutput());
	}

	/** A policy Ares cannot read is reported as a failed line. */
	@Test
	void unreadablePolicyIsReportedAsFailed() {
		BuildResult result = new Fixture(folder).write("src/test/resources/SecurityPolicy.yaml", "::: not a policy")
				.setting(Fixture.POLICY, "src/test/resources/SecurityPolicy.yaml").fail("test");
		assertEquals(1,
				Fixture.linesStartingWith(result.getOutput(), Fixture.READINESS + "FAILED code=POLICY_UNREADABLE"),
				result.getOutput());
	}

	/** Switched off, the build prints the disabled line. */
	@Test
	void disabledLine() {
		BuildResult result = new Fixture(folder).setting(Fixture.ENABLED, "false").line("test { useJUnitPlatform() }")
				.build("test");
		String expected = Fixture.READINESS + "DISABLED buildTool=GRADLE aresVersion=" + Fixture.aresVersion();
		assertTrue(result.getOutput().lines().map(String::strip).anyMatch(expected::equals), result.getOutput());
	}

	/** A build that skips the tests prints no readiness line. */
	@Test
	void skippedTestsPrintNothing() {
		BuildResult result = new Fixture(folder).build("build", "-x", "test");
		assertFalse(result.getOutput().contains(Fixture.READINESS), result.getOutput());
	}

	/**
	 * A reserved-package impostor fails the build before the test task, so no
	 * configured line appears.
	 */
	@Test
	void impostorFailsBeforeTheTestTask() {
		BuildResult result = new Fixture(folder).write("src/main/java/de/tum/cit/ase/ares/api/Impostor.java",
				"package de.tum.cit.ase.ares.api;\n\npublic class Impostor {\n}\n").fail("test");
		assertTrue(result.getOutput().contains("reserved-package check"), result.getOutput());
		assertFalse(result.getOutput().contains(Fixture.READINESS + "CONFIGURED"), result.getOutput());
		assertTrue(result.task(":test") == null, result.getOutput());
	}
}
