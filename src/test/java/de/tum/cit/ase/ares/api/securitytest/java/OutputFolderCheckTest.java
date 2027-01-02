package de.tum.cit.ase.ares.api.securitytest.java;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks which folders on a class path {@link OutputFolderCheck} accepts, with
 * the class path handed in. {@link OutputFolderCheckForkedTest} covers the
 * class path of a real JVM.
 */
class OutputFolderCheckTest {

	/** Where the Maven outputs and the Gradle outputs lie by default. */
	private static final String MAVEN = "target/classes";

	/** The Gradle output of the production classes. */
	private static final String GRADLE = "build/classes/java/main";

	/** A folder that holds the project and its neighbours. */
	@TempDir
	Path workspace;

	/** The project, in a folder whose name needs escaping in an address. */
	private Path project;

	/**
	 * Creates the project folder.
	 *
	 * @throws IOException if that fails
	 */
	@BeforeEach
	void createTheProject() throws IOException {
		project = Files.createDirectories(workspace.resolve("\u00dcbung 1"));
	}

	/**
	 * The default outputs pass, whether or not the student compiled anything.
	 *
	 * @param output the production output
	 * @param holds  whether it holds a class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ MAVEN + ",true", MAVEN + ",false", GRADLE + ",true", GRADLE + ",false" })
	void acceptsTheDefaultOutputs(String output, boolean holds) throws IOException {
		Path production = project.resolve(output);
		List<Path> folders = holds ? List.of(classIn(testOf(production)), classIn(production))
				: List.of(classIn(testOf(production)));

		assertDoesNotThrow(() -> check(production, folders, List.of(production)));
	}

	/**
	 * An unknown folder in the project that holds a class is refused, whether the
	 * default output is missing, empty or left from an earlier build.
	 *
	 * @param output  the production output Ares reads
	 * @param earlier the state of that folder
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ MAVEN + ",missing", MAVEN + ",empty", MAVEN + ",stale", GRADLE + ",missing", GRADLE + ",empty",
			GRADLE + ",stale" })
	void refusesAnotherOutputInTheProject(String output, String earlier) throws IOException {
		Path production = project.resolve(output);
		if ("empty".equals(earlier)) {
			Files.createDirectories(production);
		}
		if ("stale".equals(earlier)) {
			classIn(production);
		}
		Path other = classIn(project.resolve("out/main"));

		assertRefused(other, production, List.of(classIn(testOf(production)), other), List.of(other));
		assertRefused(other, production, List.of(production, other), List.of(production, other));
	}

	/**
	 * A folder without classes, such as one of settings, is harmless, and so is a
	 * loop-free link to one.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void acceptsAnUnknownFolderWithoutClasses() throws IOException {
		Path settings = Files.createDirectories(project.resolve("config/deep"));
		Files.writeString(settings.resolve("notes.txt"), "no class");

		assertDoesNotThrow(() -> check(project.resolve(MAVEN), List.of(project.resolve("config")), List.of()));
	}

	/**
	 * The ending counts in either letter case, as some file systems ignore it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void findsAClassFileWithAnUpperCaseEnding() throws IOException {
		Path other = Files.createDirectories(project.resolve("out"));
		Files.writeString(other.resolve("A.CLASS"), "");

		assertRefused(other, project.resolve(MAVEN), List.of(other), List.of());
	}

	/**
	 * Gradle puts each source set and language into a folder of its own in the same
	 * build folder, and all of them pass, also if only the test output tells where
	 * that build folder is.
	 *
	 * @param folder a folder of the build folder
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "classes/java/integrationTest", "classes/kotlin/main", "classes/kotlin/integrationTest",
			"resources/main", "resources/integrationTest" })
	void acceptsEverySourceSetOfTheGradleBuildFolder(String folder) throws IOException {
		Path production = classIn(project.resolve(GRADLE));
		Path sibling = classIn(project.resolve("build").resolve(folder));

		assertDoesNotThrow(() -> check(production, List.of(production, sibling), List.of(production)));
		Path moved = classIn(project.resolve("out/main"));
		assertDoesNotThrow(() -> OutputFolderCheck.requireKnownFolders(project, moved, testOf(production),
				List.of(moved, sibling), List.of(moved)));
	}

	/**
	 * A build may also move the production classes to a folder that looks like a
	 * further source set. Classes of an earlier build in the default folder give
	 * that away. Without any, as for an empty submission, the folder passes.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void refusesASourceSetThatRunsInPlaceOfTheProductionClasses() throws IOException {
		Path production = project.resolve(GRADLE);
		Path moved = classIn(project.resolve("build/classes/java/other"));

		assertDoesNotThrow(() -> check(production, List.of(moved), List.of(moved)));
		Files.createDirectories(production);
		assertDoesNotThrow(() -> check(production, List.of(moved), List.of(moved)));
		classIn(production);
		assertRefused(moved, production, List.of(moved), List.of(moved));
	}

	/**
	 * A folder of the build folder that is no output of a source set, and the same
	 * names in another build folder or beside a Maven output, are refused.
	 *
	 * @param production the production output Ares reads
	 * @param folder     the folder
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ GRADLE + ",build/classes/main", GRADLE + ",build/classes/java/main/deeper",
			GRADLE + ",out/classes/java/main", GRADLE + ",build/other/java/main", GRADLE + ",build/resources",
			MAVEN + ",target/classes/java/main", MAVEN + ",target/resources/main", MAVEN + ",out/main",
			"classes/target/classes,classes/out/main" })
	void refusesWhatIsNoSourceSetOfTheBuildFolder(String production, String folder) throws IOException {
		Path known = classIn(project.resolve(production));
		Path other = classIn(project.resolve(folder));

		assertRefused(other, known, List.of(known, other), List.of(known));
	}

	/**
	 * The output of another module lies outside the project. It passes while the
	 * class path names the production output, even a missing one, or an archive of
	 * it where the build tool puts it.
	 *
	 * @param output the production output
	 * @param entry  what the class path names for the production classes
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ MAVEN + "," + MAVEN, GRADLE + "," + GRADLE, MAVEN + ",target/exercise.jar",
			GRADLE + ",build/libs/exercise.jar" })
	void acceptsTheOutputOfAnotherModule(String output, String entry) throws IOException {
		Path module = classIn(workspace.resolve("lib/target/classes"));
		Path production = project.resolve(output);
		Path named = project.resolve(entry);
		if (entry.endsWith(".jar")) {
			classIn(production);
			Files.writeString(Files.createDirectories(named.getParent()).resolve(named.getFileName()), "archive");
		}

		assertDoesNotThrow(() -> check(production, List.of(module), List.of(module, named)));
	}

	/**
	 * Without the production output on the class path, a folder outside the project
	 * may be that output, so it is refused. An archive elsewhere or a missing one
	 * changes nothing.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void refusesAFolderOutsideThatMayBeTheOutput() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		Path outside = classIn(workspace.resolve("elsewhere/classes"));
		Path library = Files.writeString(Files.createDirectories(project.resolve("libs")).resolve("a.jar"), "archive");

		assertRefused(outside, production, List.of(outside),
				List.of(outside, library, project.resolve("target/missing.jar")));
	}

	/**
	 * A link is followed, both where it leads and where it lies: one in the project
	 * that leads outside and one outside that leads into the project are refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void followsALinkedFolder() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		Path outside = classIn(workspace.resolve("elsewhere"));
		Path inside = classIn(project.resolve("out"));
		Path leadsOut = link(project.resolve("leadsOut"), outside);
		Path leadsIn = link(workspace.resolve("leadsIn"), inside);

		assertRefused(leadsOut, production, List.of(production, leadsOut), List.of(production));
		assertRefused(leadsIn, production, List.of(production, leadsIn), List.of(production));
	}

	/**
	 * A class behind a link inside an unknown folder counts, and a link that leads
	 * in a circle makes the folder unreadable, which counts as well.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void looksBehindTheLinksInAFolder() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		Path linked = Files.createDirectories(project.resolve("linked"));
		link(linked.resolve("p"), classIn(workspace.resolve("elsewhere")));
		Path circle = Files.createDirectories(project.resolve("circle"));
		link(circle.resolve("again"), circle);

		assertRefused(linked, production, List.of(production, linked), List.of(production));
		assertRefused(circle, production, List.of(production, circle), List.of(production));
	}

	/**
	 * A project reached through a link, as below {@code /tmp} on macOS, passes: the
	 * class path may name the real place while Ares reads the other, or the other
	 * way round.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void acceptsAProjectReachedThroughALink() throws IOException {
		Path real = classIn(project.resolve(MAVEN));
		Path linkedProject = link(workspace.resolve("linked project"), project);
		Path linked = linkedProject.resolve(MAVEN);

		assertDoesNotThrow(() -> OutputFolderCheck.requireKnownFolders(linkedProject, linked, testOf(linked),
				List.of(real), List.of(real)));
		assertDoesNotThrow(() -> OutputFolderCheck.requireKnownFolders(project, real, testOf(real), List.of(linked),
				List.of(linked)));
	}

	/**
	 * A build may name a neighbour through the project, as in
	 * {@code exercise/../lib}. It is taken for the place it leads to.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void resolvesAPathThatStepsUp() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		classIn(workspace.resolve("lib/target/classes"));
		Path module = project.resolve("../lib/target/classes");

		assertDoesNotThrow(() -> check(production, List.of(module), List.of(production, module)));
	}

	/**
	 * A class path may name the output through a link and {@code ..}. Linux and
	 * macOS follow the link first and so reach the output. Windows takes {@code ..}
	 * first and reaches nothing, so there the output does not run.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void stepsUpFromALinkAsTheSystemDoes() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		Path module = classIn(workspace.resolve("lib/target/classes"));
		Path linked = link(workspace.resolve("linked"), project.resolve("target"));
		Path throughLink = linked.resolve("..").resolve(MAVEN);

		if (Files.exists(throughLink)) {
			assertDoesNotThrow(() -> check(production, List.of(module), List.of(throughLink, module)));
		} else {
			assertRefused(module, production, List.of(module), List.of(throughLink, module));
		}
	}

	/**
	 * A folder Ares cannot list may hold a class, so it is refused. The JVM can
	 * still load a class from it by name.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void refusesAnUnreadableFolder() throws IOException {
		Path locked = Files.createDirectories(project.resolve("locked"));
		assumeTrue(locked.toFile().setReadable(false) && !Files.isReadable(locked),
				"this system or user can read every folder");
		try {
			assertRefused(locked, project.resolve(MAVEN), List.of(locked), List.of());
		} finally {
			assertTrue(locked.toFile().setReadable(true));
		}
	}

	/**
	 * Where the file system ignores the letter case, as on Windows and usually on
	 * macOS, a folder written in another case is the same folder.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void ignoresTheLetterCaseWhereTheFileSystemDoes() throws IOException {
		Path production = classIn(project.resolve(MAVEN));
		Path shouted = project.resolve(MAVEN.toUpperCase(Locale.ROOT));
		assumeTrue(Files.exists(shouted), "this file system tells letter cases apart");

		assertDoesNotThrow(() -> check(production, List.of(shouted), List.of(shouted)));
	}

	/** A class path is split into its entries, and what is no path is left out. */
	@Test
	void splitsAClassPath() {
		String text = String.join(File.pathSeparator, "a", "", "b\0c", "d");

		assertEquals(List.of(Path.of("a"), Path.of("d")), OutputFolderCheck.pathsIn(text));
	}

	/**
	 * Runs the check for the project.
	 *
	 * @param production the production output Ares reads
	 * @param folders    the existing folders on the class path
	 * @param entries    the entries of the class path
	 * @throws IOException if the place of a folder cannot be read
	 */
	private void check(Path production, List<Path> folders, List<Path> entries) throws IOException {
		OutputFolderCheck.requireKnownFolders(project, production, testOf(production), folders, entries);
	}

	/**
	 * Asserts that the check refuses and names both folders.
	 *
	 * @param unknown    the folder it must name
	 * @param production the production output Ares reads
	 * @param folders    the existing folders on the class path
	 * @param entries    the entries of the class path
	 * @throws IOException if the project's place cannot be read
	 */
	private void assertRefused(Path unknown, Path production, List<Path> folders, List<Path> entries)
			throws IOException {
		SecurityException refusal = assertThrows(SecurityException.class, () -> check(production, folders, entries));

		assertEquals(Messages.localized("security.output.folder.unknown", unknown,
				project.toRealPath().resolve(project.relativize(production))), refusal.getMessage());
	}

	/**
	 * The test output beside a production output.
	 *
	 * @param production the production output
	 * @return the test output of the same build tool
	 */
	private static Path testOf(Path production) {
		return production.endsWith("classes") ? production.resolveSibling("test-classes")
				: production.resolveSibling("test");
	}

	/**
	 * Puts a class file into a folder, which is created if missing.
	 *
	 * @param folder the folder
	 * @return the folder
	 * @throws IOException if it cannot be written
	 */
	private static Path classIn(Path folder) throws IOException {
		Files.writeString(Files.createDirectories(folder.resolve("p")).resolve("A.class"), "");
		return folder;
	}

	/**
	 * Creates a link, or skips the test where the system does not allow that.
	 *
	 * @param link   the link
	 * @param target where it leads
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException notAllowed) {
			assumeTrue(false, "this system does not allow links: " + notAllowed);
			return link;
		}
	}
}
