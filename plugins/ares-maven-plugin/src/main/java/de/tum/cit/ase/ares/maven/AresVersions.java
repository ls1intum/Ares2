package de.tum.cit.ase.ares.maven;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * The versions this plugin sets up, written into the plugin when it is built,
 * so the plugin always sets up the Ares of its own version.
 *
 * @param ares               the version of the ares artefact and of this plugin
 * @param aspectj            the version of the AspectJ runtime and compiler
 * @param aspectjMavenPlugin the version of the AspectJ Maven plugin that weaves
 */
record AresVersions(String ares, String aspectj, String aspectjMavenPlugin) {

	/** The resource the plugin build writes the versions into. */
	private static final String RESOURCE = "ares-maven-plugin.properties";

	/**
	 * Reads the versions the plugin was built with.
	 *
	 * @return the versions
	 */
	static AresVersions bundled() {
		Properties properties = new Properties();
		try (InputStream stream = AresVersions.class.getResourceAsStream(RESOURCE)) {
			if (stream == null) {
				throw new IllegalStateException(RESOURCE + " is missing from the Ares Maven plugin");
			}
			properties.load(stream);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		return new AresVersions(properties.getProperty("ares"), properties.getProperty("aspectj"),
				properties.getProperty("aspectjMavenPlugin"));
	}
}
