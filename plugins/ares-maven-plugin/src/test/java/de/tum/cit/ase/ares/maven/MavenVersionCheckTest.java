package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

/** Tests which Maven versions the plugin accepts. */
class MavenVersionCheckTest {

	/** Maven 3.9.0 and later 3.9 releases are accepted. */
	@Test
	void acceptsMaven39() {
		for (String version : new String[] { "3.9.0", "3.9.9", "3.9.12", "3.9.4-SNAPSHOT" }) {
			assertDoesNotThrow(() -> MavenVersionCheck.check(version), version);
		}
	}

	/** Older Maven and Maven 4 are refused with the message in both languages. */
	@Test
	void refusesOtherVersionsInBothLanguages() {
		for (String version : new String[] { "3.8.8", "4.0.0", "4.0.0-rc-4", "garbage" }) {
			BothLanguages.assertRefused(AresRefusal.class, () -> MavenVersionCheck.check(version), BothLanguages.PLUGIN,
					"ares.maven.version.unsupported", version, MavenVersionCheck.SUPPORTED);
		}
	}
}
