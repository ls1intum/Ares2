package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import de.tum.cit.ase.ares.api.securitytest.ReservedBuildOutput;

/**
 * The reserved-package boundary: stops the build when the student's compiled
 * output holds a class in a package Ares trusts by name, or a file a test
 * framework reads by itself, such as a service file or a JUnit, ArchUnit,
 * Logback, Mockito or JaCoCo setting. It rejects exactly what the shipped
 * snippets reject, from the lists shipped in the Ares JAR, ignoring letter
 * case.
 */
@DisableCachingByDefault(because = "It only checks the build and produces no output to cache")
public abstract class VerifyAresReservedPackagesTask extends DefaultTask {

	/** Creates the object; Gradle fills in its properties. */
	public VerifyAresReservedPackagesTask() {
		super();
	}

	/**
	 * The student's compiled classes and resources.
	 *
	 * @return the output folders of {@code main}
	 */
	@InputFiles
	@PathSensitive(PathSensitivity.RELATIVE)
	public abstract ConfigurableFileCollection getStudentOutput();

	/**
	 * The reserved package folders, case-folded, ending in a slash.
	 *
	 * @return the folders
	 */
	@Input
	public abstract ListProperty<String> getReservedPackageFolders();

	/**
	 * The reserved resource patterns, case-folded.
	 *
	 * @return the patterns
	 */
	@Input
	public abstract ListProperty<String> getReservedResourcePatterns();

	/**
	 * The boundary's version, named in the message.
	 *
	 * @return the version
	 */
	@Input
	public abstract Property<String> getBoundaryVersion();

	/**
	 * Fills the reserved names from the lists shipped inside the ares artefact.
	 *
	 * @param task the task to fill
	 */
	static void useShippedList(VerifyAresReservedPackagesTask task) {
		ReservedBuildOutput shipped = ReservedBuildOutput.shipped();
		task.getReservedPackageFolders().set(shipped.packageFolders());
		task.getReservedResourcePatterns().set(shipped.resourcePatterns());
		task.getBoundaryVersion().set(shipped.boundaryVersion());
	}

	/** Scans the output and stops the build if any file is reserved. */
	@TaskAction
	public void verify() {
		ReservedBuildOutput boundary = new ReservedBuildOutput(getBoundaryVersion().get(),
				getReservedPackageFolders().get(), getReservedResourcePatterns().get());
		List<String> forbidden = new ArrayList<>();
		for (File root : getStudentOutput().getFiles()) {
			forbidden.addAll(boundary.rejectedIn(root.toPath()));
		}
		if (!forbidden.isEmpty()) {
			throw AresMessages.refusal("ares.gradle.reserved.rejected", getBoundaryVersion().get(),
					forbidden.stream().sorted().toList());
		}
	}
}
