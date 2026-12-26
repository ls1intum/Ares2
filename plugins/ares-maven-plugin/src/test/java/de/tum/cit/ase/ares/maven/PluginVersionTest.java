package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Tests that the plugin carries the version of Ares itself, so a version bump
 * cannot forget it.
 */
class PluginVersionTest {

	/** The project's own version in a pom.xml, after its artefact name. */
	private static final Pattern VERSION = Pattern.compile(
			"<artifactId>(ares|ares-maven-plugin)</artifactId>\\s*(?:<!--.*?-->\\s*)?<version>([^<]+)</version>");

	/**
	 * Reads the project version from a pom.xml.
	 *
	 * @param pom the pom.xml
	 * @return the version
	 * @throws IOException if it cannot be read
	 */
	private static String versionOf(Path pom) throws IOException {
		Matcher matcher = VERSION.matcher(Files.readString(pom));
		if (!matcher.find()) {
			throw new IllegalStateException("No project version in " + pom);
		}
		return matcher.group(2);
	}

	/**
	 * The plugin's version equals the root pom.xml's, and the versions built into
	 * the plugin match it.
	 */
	@Test
	void pluginVersionEqualsAresVersion() throws IOException {
		String ares = versionOf(Path.of(System.getProperty("ares.root"), "pom.xml"));
		assertEquals(ares, versionOf(Path.of("pom.xml")));
		assertEquals(ares, AresVersions.bundled().ares());
	}

	/** The AspectJ version the plugin sets up equals the one Ares is built with. */
	@Test
	void aspectjVersionEqualsAresVersion() throws IOException {
		Matcher matcher = Pattern.compile("<aspectj-version>([^<]+)</aspectj-version>")
				.matcher(Files.readString(Path.of(System.getProperty("ares.root"), "pom.xml")));
		matcher.find();
		assertEquals(matcher.group(1), AresVersions.bundled().aspectj());
	}
}
