package de.tum.cit.ase.ares.api.securitytest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks how the build plugins' boundary reads its two lists and scans an
 * output folder. What it rejects is checked against both snippets in
 * {@link ReservedPackageBuildBoundaryTest}.
 */
class ReservedBuildOutputTest {

	/** A package list naming version 3. */
	private static final List<String> PACKAGES = List.of("# boundary-version=3", "java/**",
			"de/tum/cit/ase/ares/api/**");

	/** A resource list naming version 3. */
	private static final List<String> RESOURCES = List.of("# boundary-version=3", "META-INF/services/**", "logback.xml",
			"**/module-info.class");

	/** The output folder to scan. */
	@TempDir
	Path output;

	/** Every rejected file is listed, sorted, with forward slashes. */
	@Test
	void listsEveryRejectedFileOfTheOutput() throws Exception {
		write("org/example/Penguin.class");
		write("LogBack.XML");
		write("data/module-info.class");
		write("META-INF/Services/x.Y");
		write("de/tum/cit/ase/ares/api/Impostor.class");
		write("data/logback.xml");
		assertEquals(
				List.of("LogBack.XML", "META-INF/Services/x.Y", "data/module-info.class",
						"de/tum/cit/ase/ares/api/Impostor.class"),
				ReservedBuildOutput.parse(PACKAGES, RESOURCES).rejectedIn(output));
	}

	/** A folder that does not exist yet holds nothing to reject. */
	@Test
	void aMissingFolderHoldsNothing() {
		assertEquals(List.of(), ReservedBuildOutput.parse(PACKAGES, RESOURCES).rejectedIn(output.resolve("absent")));
	}

	/** A list without a version is refused rather than read as version-less. */
	@Test
	void refusesAListWithoutAVersion() {
		assertThrows(IllegalStateException.class,
				() -> ReservedBuildOutput.parse(PACKAGES, List.of("META-INF/services/**")));
		assertThrows(IllegalStateException.class, () -> ReservedBuildOutput.parse(List.of("java/**"), RESOURCES));
	}

	/** Two lists of different versions are refused, since one of them is stale. */
	@Test
	void refusesListsOfDifferentVersions() {
		assertThrows(IllegalStateException.class,
				() -> ReservedBuildOutput.parse(PACKAGES, List.of("# boundary-version=2", "META-INF/services/**")));
	}

	/**
	 * Writes an empty file below the output folder.
	 *
	 * @param relative the file, relative to the folder
	 * @throws Exception if it cannot be written
	 */
	private void write(String relative) throws Exception {
		Path file = output.resolve(relative);
		Files.createDirectories(file.getParent());
		Files.writeString(file, "");
	}
}
