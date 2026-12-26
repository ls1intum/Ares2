package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The plugin under Gradle's configuration cache, with the settings in
 * build.gradle.
 */
class ConfigurationCacheFunctionalTest {

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/**
	 * A second run reuses the cache, still supervises the tests and still prints
	 * each readiness line once.
	 */
	@Test
	void reusedRunStillSupervisesAndPrintsEachLineOnce() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		fixture.fail("test", "--configuration-cache");
		BuildResult reused = fixture.fail("test", "--configuration-cache");
		String output = reused.getOutput();
		assertTrue(output.contains("Reusing configuration cache"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Keys.READINESS + "CONFIGURED"), output);
		assertEquals(1, Fixture.linesStartingWith(output, Keys.READINESS + "INITIALIZED"), output);
		assertTrue(Fixture.blocked(fixture.report("test", Keys.TEST_CLASS), "readsForbidden()"));
		assertTrue(Fixture.passed(fixture.report("test", Keys.TEST_CLASS), "readsAllowed()"));
	}

	/** Changing a setting in build.gradle is not hidden by the cache. */
	@Test
	void changedSettingIsNotHiddenByTheCache() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		fixture.fail("test", "--configuration-cache");
		BuildResult changed = fixture.setting(Keys.ENABLED, "false").line("test { useJUnitPlatform() }").build("test",
				"--configuration-cache");
		assertEquals(1, Fixture.linesStartingWith(changed.getOutput(), Keys.READINESS + "DISABLED"),
				changed.getOutput());
	}
}
