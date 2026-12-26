package de.tum.cit.ase.ares.maven;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

/**
 * What every goal of the plugin shares: the project it runs on and the
 * instructor's settings, read again from pom.xml so a goal run on its own sees
 * the same settings as the set-up build.
 */
abstract class AbstractAresMojo extends AbstractMojo {

	/** The project the goal runs on; Maven fills it in. */
	@Parameter(defaultValue = "${project}", readonly = true, required = true)
	private MavenProject project;

	/**
	 * Returns the project the goal runs on.
	 *
	 * @return the project
	 */
	protected MavenProject project() {
		return project;
	}

	/**
	 * Reads the instructor's settings.
	 *
	 * @return the settings
	 * @throws MojoFailureException if a setting is wrong
	 */
	protected AresSettings settings() throws MojoFailureException {
		try {
			return AresSettings.read(project.getProperties(), ProjectWiring.folders(project));
		} catch (AresRefusal refusal) {
			throw new MojoFailureException(refusal.getMessage(), refusal);
		}
	}
}
