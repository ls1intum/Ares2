package de.tum.cit.ase.ares.maven;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;

/**
 * Prints the readiness line that tells Artemis the build is set up for Ares, or
 * that Ares is switched off. With Ares on it runs after the build checks, so
 * the line appears only once they passed.
 */
@Mojo(name = "readiness", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public class ReadinessMojo extends AbstractAresMojo {

	/** The build tool the line names. */
	static final String BUILD_TOOL = "MAVEN";

	/** Creates the goal; Maven fills in its fields. */
	public ReadinessMojo() {
		super();
	}

	/**
	 * Prints the line.
	 *
	 * @throws MojoFailureException if a setting is wrong
	 */
	@Override
	public void execute() throws MojoFailureException {
		String line = settings().enabled() ? ReadinessConsole.configuredLine(BUILD_TOOL)
				: ReadinessConsole.disabledLine(BUILD_TOOL);
		getLog().info(line);
	}
}
