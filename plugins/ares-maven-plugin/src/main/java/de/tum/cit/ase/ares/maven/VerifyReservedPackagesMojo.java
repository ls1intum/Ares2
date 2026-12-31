package de.tum.cit.ase.ares.maven;

import java.nio.file.Path;
import java.util.List;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

import de.tum.cit.ase.ares.api.securitytest.ReservedBuildOutput;

/**
 * The reserved-package boundary: refuses student output that lies in a package
 * Ares or its tools own, or that holds a file a test framework reads by itself,
 * such as a service file or a JUnit, ArchUnit, Logback, Mockito or JaCoCo
 * setting. It rejects exactly what the shipped snippet rejects, from the lists
 * shipped in the Ares JAR, ignoring letter case. It runs whenever Ares is on.
 */
@Mojo(name = "verify-reserved-packages", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public class VerifyReservedPackagesMojo extends AbstractAresMojo {

	/** Creates the goal; Maven fills in its fields. */
	public VerifyReservedPackagesMojo() {
		super();
	}

	/**
	 * Runs the check on the student code's output folder. Before compilation it
	 * holds the copied resources only; a folder not created yet holds nothing.
	 *
	 * @throws MojoFailureException if a reserved file is found
	 */
	@Override
	public void execute() throws MojoFailureException {
		ReservedBuildOutput reserved = ReservedBuildOutput.shipped();
		List<String> forbidden = reserved.rejectedIn(Path.of(project().getBuild().getOutputDirectory()));
		if (!forbidden.isEmpty()) {
			throw new MojoFailureException(
					AresMessages.localized("ares.maven.reserved.rejected", reserved.boundaryVersion(), forbidden));
		}
	}
}
