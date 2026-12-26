package de.tum.cit.ase.ares.gradle;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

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

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/**
 * The reserved-package boundary: stops the build when the student's compiled
 * output holds a class in a package Ares trusts by name, a service file JUnit
 * would load by itself, or a file that would reconfigure JUnit or ArchUnit.
 * Letter case is ignored, as on Windows and macOS file systems.
 */
@DisableCachingByDefault(because = "It only checks the build and produces no output to cache")
public abstract class VerifyAresReservedPackagesTask extends DefaultTask {

	/** The list of reserved packages shipped inside the ares artefact. */
	private static final String PREFIX_LIST = "/de/tum/cit/ase/ares/api/configuration/reservedPackages/ReservedPackagePrefixes.txt";

	/** The line of the list that names the boundary's version. */
	private static final String VERSION_LINE = "# boundary-version=";

	/** Folders that may hold no file at all, whatever its name. */
	static final List<String> RESERVED_FILE_PREFIXES = List.of("META-INF/services/");

	/** Files that may not lie at the root of the output. */
	static final List<String> RESERVED_ROOT_FILES = List.of("junit-platform.properties", "archunit.properties");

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
	 * The reserved path prefixes, in lower case, separated by {@code /}.
	 *
	 * @return the prefixes
	 */
	@Input
	public abstract ListProperty<String> getReservedPrefixes();

	/**
	 * The file names reserved at the output's root, in lower case.
	 *
	 * @return the file names
	 */
	@Input
	public abstract ListProperty<String> getReservedRootFiles();

	/**
	 * The boundary's version, named in the message.
	 *
	 * @return the version
	 */
	@Input
	public abstract Property<String> getBoundaryVersion();

	/**
	 * Fills the reserved names from the list shipped inside the ares artefact.
	 *
	 * @param task the task to fill
	 */
	static void useShippedList(VerifyAresReservedPackagesTask task) {
		List<String> prefixes = new ArrayList<>();
		String version = "";
		for (String line : shippedLines()) {
			if (line.startsWith(VERSION_LINE)) {
				version = line.substring(VERSION_LINE.length()).strip();
			} else if (!line.isBlank() && !line.startsWith("#")) {
				prefixes.add(line.strip().replaceFirst("\\*\\*$", ""));
			}
		}
		prefixes.addAll(RESERVED_FILE_PREFIXES);
		task.getReservedPrefixes().set(prefixes.stream().map(prefix -> prefix.toLowerCase(Locale.ROOT)).toList());
		task.getReservedRootFiles()
				.set(RESERVED_ROOT_FILES.stream().map(name -> name.toLowerCase(Locale.ROOT)).toList());
		task.getBoundaryVersion().set(version);
	}

	/** Reads the shipped list line by line. */
	private static List<String> shippedLines() {
		try (InputStream stream = AresAutoInjectionSettings.class.getResourceAsStream(PREFIX_LIST)) {
			if (stream == null) {
				throw new IllegalStateException(PREFIX_LIST + " is missing from the ares artefact");
			}
			return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines().toList();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/** Scans the output and stops the build if any file is reserved. */
	@TaskAction
	public void verify() {
		List<String> forbidden = new ArrayList<>();
		for (File root : getStudentOutput().getFiles()) {
			if (root.isDirectory()) {
				forbidden.addAll(reservedFilesIn(root.toPath()));
			}
		}
		if (!forbidden.isEmpty()) {
			throw AresMessages.refusal("ares.gradle.reserved.rejected", getBoundaryVersion().get(),
					forbidden.stream().sorted().toList());
		}
	}

	/** Lists the reserved files below one output folder, as relative paths. */
	private List<String> reservedFilesIn(Path root) {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(Files::isRegularFile)
					.map(file -> root.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/"))
					.filter(this::isReserved).toList();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/** Whether one relative path is reserved, ignoring letter case. */
	private boolean isReserved(String relative) {
		String comparable = relative.toLowerCase(Locale.ROOT);
		return getReservedPrefixes().get().stream().anyMatch(comparable::startsWith)
				|| getReservedRootFiles().get().contains(comparable);
	}
}
