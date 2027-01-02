package de.tum.cit.ase.ares.api.securitytest.java;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitSupervisedClasses;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Refuses tests that take classes from a folder Ares does not know. A build may
 * write its classes elsewhere, and Ares would then check one folder while the
 * tests run another. This compares folders only and never reads the build file,
 * so it does not matter where the build sets the folder. Precompile copies this
 * class into the exercise beside {@link PrecompileGuard}.
 */
public final class OutputFolderCheck {

	/**
	 * Every entry of the class path, a missing folder included. Read once, when
	 * this class loads, so a later change has no effect. Maven may start the JVM
	 * with a single archive only and sets this property afterwards, so the value
	 * from the start of the JVM is of no use.
	 */
	private static final List<Path> ENTRIES = pathsIn(System.getProperty("java.class.path", ""));

	/** Where Gradle puts the classes of Java, below its build folder. */
	private static final Path GRADLE_JAVA_CLASSES = Path.of("classes", "java");

	/** The ending of a compiled class file. */
	private static final String CLASS_SUFFIX = ".class";

	/** Prevents creating instances of this utility class. */
	private OutputFolderCheck() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", OutputFolderCheck.class.getSimpleName()));
	}

	/**
	 * {@link #requireKnownFolders(Path, Path)} with the default folders of the
	 * build tool, the only ones Precompile knows.
	 *
	 * @throws SecurityException if the tests run classes from another folder
	 */
	public static void requireKnownFolders() {
		Path production = JavaArchunitSupervisedClasses.productionOutputRoot();
		requireKnownFolders(production,
				production.resolveSibling(production.endsWith("classes") ? "test-classes" : "test"));
	}

	/**
	 * Refuses a run that takes classes from a folder Ares does not know. Call it
	 * only when the JVM runs in the project folder.
	 *
	 * @param production the folder Ares reads the production classes from
	 * @param test       the folder Ares reads the test classes from
	 * @throws SecurityException naming the first such folder
	 */
	public static void requireKnownFolders(@Nonnull Path production, @Nonnull Path test) {
		try {
			List<Path> folders = foldersOnTheClassPath();
			List<Path> entries = Stream.concat(folders.stream(), ENTRIES.stream()).toList();
			requireKnownFolders(Path.of(""), production, test, folders, entries);
		} catch (IOException | UncheckedIOException | URISyntaxException | IllegalArgumentException unreadable) {
			throw new SecurityException(Messages.localized("security.output.folder.class.path.unreadable"), unreadable);
		}
	}

	/**
	 * Refuses an unknown folder with a class file in the project. One outside, such
	 * as another module, is refused only if the production output is not on the
	 * class path. Every source set of the same Gradle build folder is known, unless
	 * the production output holds classes the tests do not run.
	 *
	 * @param project    the project
	 * @param production the production output
	 * @param test       the test output
	 * @param folders    the folders on the class path
	 * @param entries    every entry of it
	 * @throws IOException if a folder's place cannot be read
	 */
	static void requireKnownFolders(@Nonnull Path project, @Nonnull Path production, @Nonnull Path test,
			@Nonnull List<Path> folders, @Nonnull List<Path> entries) throws IOException {
		Path realProject = realPlaceOf(project);
		Path realProduction = realPlaceOf(production);
		Path realTest = realPlaceOf(test);
		boolean runsProduction = runsProduction(realProduction, entries);
		boolean knowsSourceSets = runsProduction || !mayHoldClass(realProduction);
		for (Path folder : folders) {
			Path realFolder = realPlaceOf(folder);
			boolean known = realFolder.equals(realProduction) || realFolder.equals(realTest) || knowsSourceSets
					&& (isSourceSetBeside(realProduction, realFolder) || isSourceSetBeside(realTest, realFolder));
			if (!known && mayHoldClass(realFolder) && (liesIn(realProject, folder) || !runsProduction)) {
				throw new SecurityException(
						Messages.localized("security.output.folder.unknown", folder, realProduction));
			}
		}
	}

	/**
	 * The existing folders this JVM takes classes from. The loader that loaded this
	 * class is asked, as it also loads the student's classes. Student code can
	 * replace the context class loader of a thread, but not this one. The property
	 * of the class path only repeats what the build tool wrote there.
	 *
	 * @return the folders, as the class path names them
	 * @throws IOException        if the class path cannot be read
	 * @throws URISyntaxException if the address of a folder is malformed
	 */
	@Nonnull
	private static List<Path> foldersOnTheClassPath() throws IOException, URISyntaxException {
		return PrecompileEarlyTestCode
				.foldersAmong(Collections.list(OutputFolderCheck.class.getClassLoader().getResources("")));
	}

	/**
	 * Splits a class path into its entries and leaves out what is no valid path.
	 *
	 * @param classPath the class path
	 * @return the entries
	 */
	@Nonnull
	static List<Path> pathsIn(@Nonnull String classPath) {
		List<Path> paths = new ArrayList<>();
		for (String entry : classPath.split(File.pathSeparator)) {
			try {
				if (!entry.isEmpty()) {
					paths.add(Path.of(entry));
				}
			} catch (InvalidPathException noPath) {
				continue;
			}
		}
		return List.copyOf(paths);
	}

	/**
	 * Whether the class path names the production output, even if that is missing
	 * because nothing was compiled, or an archive the build made of it.
	 *
	 * @param production the real place of the production output
	 * @param entries    every entry of the class path
	 * @return whether the production classes run from a place Ares expects
	 * @throws IOException if the place of an entry cannot be read
	 */
	private static boolean runsProduction(@Nonnull Path production, @Nonnull List<Path> entries) throws IOException {
		Path archives = isGradleOutput(production) ? production.resolve("../../../libs").normalize()
				: production.resolveSibling("");
		for (Path entry : entries) {
			Path real = realPlaceOf(entry);
			if (real.equals(production) || Files.isRegularFile(real) && archives.equals(real.getParent())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether an output lies where Gradle puts the classes of Java.
	 *
	 * @param output the output folder
	 * @return whether it is a folder such as {@code build/classes/java/main}
	 */
	private static boolean isGradleOutput(@Nonnull Path output) {
		return output.resolveSibling("").endsWith(GRADLE_JAVA_CLASSES);
	}

	/**
	 * Whether a folder belongs to a source set of the same Gradle build folder,
	 * such as {@code build/classes/kotlin/integrationTest} or
	 * {@code build/resources/integrationTest}.
	 *
	 * @param output the output Ares reads
	 * @param folder the folder
	 * @return whether Gradle puts the output of a source set there
	 */
	private static boolean isSourceSetBeside(@Nonnull Path output, @Nonnull Path folder) {
		if (!isGradleOutput(output)) {
			return false;
		}
		Path classes = output.resolve("../..").normalize();
		Path resources = classes.resolveSibling("resources");
		return folder.startsWith(classes) && folder.getNameCount() == classes.getNameCount() + 2
				|| folder.startsWith(resources) && folder.getNameCount() == resources.getNameCount() + 1;
	}

	/**
	 * Whether a folder lies in the project, either where the class path names it or
	 * where a link leads it.
	 *
	 * @param project the real place of the project
	 * @param folder  the folder as the class path names it
	 * @return whether one of both lies in the project
	 * @throws IOException if the place of a folder cannot be read
	 */
	private static boolean liesIn(@Nonnull Path project, @Nonnull Path folder) throws IOException {
		if (realPlaceOf(folder).startsWith(project)) {
			return true;
		}
		for (Path above = folder.toAbsolutePath().normalize(); above != null; above = above.getParent()) {
			if (realPlaceOf(above).equals(project)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a folder holds a class file, in either letter case. Links are
	 * followed, as the JVM does. A folder that cannot be read counts as if it did,
	 * a missing one holds none.
	 *
	 * @param folder the folder
	 * @return false only when it holds none
	 */
	private static boolean mayHoldClass(@Nonnull Path folder) {
		if (Files.notExists(folder)) {
			return false;
		}
		try (Stream<Path> files = Files.walk(folder, FileVisitOption.FOLLOW_LINKS)) {
			return files.anyMatch(file -> file.toString().toLowerCase(Locale.ROOT).endsWith(CLASS_SUFFIX));
		} catch (IOException | UncheckedIOException unreadable) {
			return true;
		}
	}

	/**
	 * The place a path really leads to, with every link resolved and in the letter
	 * case of the file system. What does not exist yet is added unchanged.
	 *
	 * @param path the path
	 * @return its real place
	 * @throws IOException if that cannot be read
	 */
	@Nonnull
	private static Path realPlaceOf(@Nonnull Path path) throws IOException {
		Path absolute = path.toAbsolutePath();
		Path existing = absolute;
		while (existing != null && !Files.exists(existing)) {
			existing = existing.getParent();
		}
		if (existing == null) {
			throw new NoSuchFileException(absolute.toString());
		}
		return existing.toRealPath().resolve(existing.relativize(absolute)).normalize();
	}
}
