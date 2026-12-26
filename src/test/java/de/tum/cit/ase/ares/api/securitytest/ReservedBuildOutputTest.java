package de.tum.cit.ase.ares.api.securitytest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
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
	 * A linked output folder and a linked folder inside it are scanned through the
	 * links, so a rejected file behind either is found.
	 *
	 * @param elsewhere a folder outside the output folder
	 * @throws Exception if the files or links cannot be made
	 */
	@Test
	void followsLinkedFolders(@TempDir Path elsewhere) throws Exception {
		Path hidden = Files.createDirectories(elsewhere.resolve("hidden/de/tum/cit/ase/ares/api"));
		Files.writeString(hidden.resolve("Impostor.class"), "");
		Path resources = Files.createDirectories(elsewhere.resolve("resources"));
		Files.writeString(resources.resolve("logback.xml"), "");
		link(output.resolve("de"), elsewhere.resolve("hidden/de"));
		write("org/example/Penguin.class");
		Path linkedOutput = link(elsewhere.resolve("linked-output"), output);
		link(output.resolve("data"), resources);
		ReservedBuildOutput boundary = ReservedBuildOutput.parse(PACKAGES, RESOURCES);
		assertEquals(List.of("de/tum/cit/ase/ares/api/Impostor.class"), boundary.rejectedIn(output));
		assertEquals(List.of("de/tum/cit/ase/ares/api/Impostor.class"), boundary.rejectedIn(linkedOutput));
		assertEquals(List.of("logback.xml"), boundary.rejectedIn(link(elsewhere.resolve("linked-data"), resources)));
	}

	/**
	 * A link that leads nowhere, and a link back to a folder above it, fail the
	 * scan instead of being skipped.
	 *
	 * @throws Exception if the links cannot be made
	 */
	@Test
	void refusesBrokenAndCircularLinks() throws Exception {
		ReservedBuildOutput boundary = ReservedBuildOutput.parse(PACKAGES, RESOURCES);
		Path broken = link(output.resolve("Broken.class"), output.resolve("absent.class"));
		assertThrows(UncheckedIOException.class, () -> boundary.rejectedIn(output));
		Files.delete(broken);
		link(Files.createDirectories(output.resolve("org")).resolve("loop"), output);
		assertThrows(UncheckedIOException.class, () -> boundary.rejectedIn(output));
	}

	/**
	 * Makes a symbolic link, skipping the test where the file system cannot.
	 *
	 * @param link   the link to make
	 * @param target where it leads
	 * @return the link
	 * @throws Exception if it cannot be made for another reason
	 */
	private static Path link(Path link, Path target) throws Exception {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | FileSystemException unsupported) {
			assumeTrue(false, "symbolic links are not available: " + unsupported.getMessage());
			return link;
		}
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
