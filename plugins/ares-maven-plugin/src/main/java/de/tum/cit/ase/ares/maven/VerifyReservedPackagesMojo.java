package de.tum.cit.ase.ares.maven;

import java.io.BufferedReader;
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

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/**
 * The reserved-package boundary: refuses student output that lies in a package
 * Ares or its tools own, or that registers something with JUnit or ArchUnit,
 * since such a file could replace part of the tools that watch the tests. No
 * setting turns it off.
 */
@Mojo(name = "verify-reserved-packages", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public class VerifyReservedPackagesMojo extends AbstractAresMojo {

	/** The list of reserved packages inside the Ares JAR. */
	private static final String PREFIX_LIST = "/de/tum/cit/ase/ares/api/configuration/reservedPackages/ReservedPackagePrefixes.txt";

	/** The line of that list that names the boundary's version. */
	private static final String VERSION_LINE = "# boundary-version=";

	/** Folders of resources through which code registers itself with JUnit. */
	static final List<String> RESERVED_FILE_PREFIXES = List.of("META-INF/services/");

	/** Files directly in the output that configure JUnit or ArchUnit. */
	static final List<String> RESERVED_ROOT_FILES = List.of("junit-platform.properties", "archunit.properties");

	/** Creates the goal; Maven fills in its fields. */
	public VerifyReservedPackagesMojo() {
		super();
	}

	/**
	 * Runs the check on the compiled student code and its resources.
	 *
	 * @throws MojoFailureException if a reserved file is found
	 */
	@Override
	public void execute() throws MojoFailureException {
		Path output = Path.of(project().getBuild().getOutputDirectory());
		Reserved reserved = Reserved.shipped();
		List<String> forbidden = Files.isDirectory(output) ? reservedFilesIn(output, reserved) : List.of();
		if (!forbidden.isEmpty()) {
			throw new MojoFailureException(AresMessages.localized("ares.maven.reserved.rejected", reserved.version(),
					forbidden.stream().sorted().toList()));
		}
	}

	/**
	 * Lists the reserved files below one folder, as paths relative to it.
	 *
	 * @param root     the folder
	 * @param reserved what is reserved
	 * @return the reserved files
	 */
	static List<String> reservedFilesIn(Path root, Reserved reserved) {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(Files::isRegularFile)
					.map(file -> root.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/"))
					.filter(reserved::contains).toList();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * What the boundary reserves, compared without regard to letter case.
	 *
	 * @param version   the boundary's version
	 * @param prefixes  the reserved path beginnings, in lower case
	 * @param rootFiles the reserved files directly in the output, in lower case
	 */
	record Reserved(String version, List<String> prefixes, List<String> rootFiles) {

		/**
		 * Reads the list shipped in the Ares JAR and adds the reserved resources.
		 *
		 * @return what is reserved
		 */
		static Reserved shipped() {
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
			return new Reserved(version, prefixes.stream().map(prefix -> prefix.toLowerCase(Locale.ROOT)).toList(),
					RESERVED_ROOT_FILES.stream().map(name -> name.toLowerCase(Locale.ROOT)).toList());
		}

		/**
		 * Tells whether one file is reserved.
		 *
		 * @param relative the file, relative to the output folder, with forward slashes
		 * @return true if it is
		 */
		boolean contains(String relative) {
			String comparable = relative.toLowerCase(Locale.ROOT);
			return prefixes.stream().anyMatch(comparable::startsWith) || rootFiles.contains(comparable);
		}

		/**
		 * Reads the lines of the shipped list.
		 *
		 * @return its lines
		 */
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
	}
}
