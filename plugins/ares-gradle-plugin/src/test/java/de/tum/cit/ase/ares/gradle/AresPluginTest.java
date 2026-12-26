package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.util.GradleVersion;
import org.junit.jupiter.api.Test;

/** Checks the plugin's Gradle version gate and the tasks it registers. */
class AresPluginTest {

	/** A Gradle older than the minimum is refused, in English and German. */
	@Test
	void gradleOlderThanTheMinimumIsRefusedInBothLanguages() {
		BothLanguages.assertRefused(InvalidUserDataException.class,
				() -> AresPlugin.refuseOldGradle(GradleVersion.version("8.13")), BothLanguages.PLUGIN,
				"ares.gradle.version.unsupported", "8.13", AresPlugin.MINIMUM_GRADLE);
	}

	/** Every supported Gradle version is accepted. */
	@Test
	void supportedGradleVersionsAreAccepted() {
		for (String version : new String[] { "8.14", "8.14.3", "9.0", "9.9.4" }) {
			assertDoesNotThrow(() -> AresPlugin.refuseOldGradle(GradleVersion.version(version)));
		}
	}

	/**
	 * Applying the plugin registers the policy check and the reserved-package
	 * check.
	 */
	@Test
	void applyingRegistersTheChecks() {
		Project project = ProjectBuilder.builder().build();
		project.getPluginManager().apply("de.tum.cit.ase.ares");
		assertNotNull(project.getTasks().findByName(AresPlugin.BOUNDARY_TASK));
		assertNotNull(project.getTasks().findByName(AresPlugin.POLICY_TASK));
	}
}
