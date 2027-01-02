package de.tum.cit.ase.ares.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * The Ares and AspectJ versions this plugin sets up, written into the plugin
 * when it is built, so the plugin always sets up the Ares of its own version.
 *
 * @param ares    the version of the ares artefact
 * @param aspectj the version of the AspectJ runtime
 */
record AresVersions(String ares, String aspectj) {

	/** The resource the plugin build writes the versions into. */
	private static final String RESOURCE = "versions.properties";

	/**
	 * Reads the versions the plugin was built with.
	 *
	 * @return the versions
	 */
	static AresVersions bundled() {
		Properties properties = new Properties();
		try (InputStream stream = AresVersions.class.getResourceAsStream(RESOURCE)) {
			if (stream == null) {
				throw new IllegalStateException(RESOURCE + " is missing from the Ares Gradle plugin");
			}
			properties.load(stream);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		return new AresVersions(properties.getProperty("ares"), properties.getProperty("aspectj"));
	}
}
