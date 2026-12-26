package de.tum.cit.ase.ares.maven;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Refuses a Maven the plugin does not support. The plugin is written against
 * Maven 3.9; on another Maven it could leave the tests without Ares unnoticed.
 */
final class MavenVersionCheck {

	/** The supported range, as the message names it. */
	static final String SUPPORTED = "3.9.0 – 3.9.x";

	/** The major and minor number at the start of a Maven version. */
	private static final Pattern MAJOR_MINOR = Pattern.compile("^(\\d+)\\.(\\d+)");

	/** Not to be created. */
	private MavenVersionCheck() {
	}

	/**
	 * Refuses every Maven outside 3.9.
	 *
	 * @param mavenVersion the version of the Maven running the build
	 * @throws AresRefusal if that version is not supported
	 */
	static void check(String mavenVersion) throws AresRefusal {
		Matcher matcher = MAJOR_MINOR.matcher(mavenVersion == null ? "" : mavenVersion.strip());
		boolean supported = matcher.find() && Integer.parseInt(matcher.group(1)) == 3
				&& Integer.parseInt(matcher.group(2)) == 9;
		if (!supported) {
			throw AresMessages.refusal("ares.maven.version.unsupported", mavenVersion, SUPPORTED);
		}
	}
}
