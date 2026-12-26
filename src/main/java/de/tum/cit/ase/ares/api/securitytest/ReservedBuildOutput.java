package de.tum.cit.ase.ares.api.securitytest;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * The reserved-package build boundary as the build plugins apply it: the
 * package folders and the framework files a student's output must not hold,
 * read from the two lists shipped in the Ares JAR, so a plugin rejects exactly
 * what the shipped snippets reject. Names are compared ignoring letter case.
 *
 * @param boundaryVersion  the boundary version both lists name
 * @param packageFolders   the reserved package folders, case-folded, ending in
 *                         a slash
 * @param resourcePatterns the reserved resource patterns, case-folded
 */
@API(status = Status.INTERNAL)
public record ReservedBuildOutput(@Nonnull String boundaryVersion, @Nonnull List<String> packageFolders,
		@Nonnull List<String> resourcePatterns) {

	/** The folder of the shipped lists inside the Ares JAR. */
	private static final String FOLDER = "/de/tum/cit/ase/ares/api/configuration/reservedPackages/";

	/** The list of reserved package folders. */
	static final String PACKAGE_LIST = FOLDER + "ReservedPackagePrefixes.txt";

	/** The list of reserved resource patterns. */
	static final String RESOURCE_LIST = FOLDER + "ReservedResourcePatterns.txt";

	/** The line of a list that names the boundary's version. */
	private static final String VERSION_LINE = "# boundary-version=";

	/** The end of a pattern that covers a whole folder. */
	private static final String WHOLE_FOLDER = "/**";

	/** The start of a pattern that covers a file name in any folder. */
	private static final String ANY_FOLDER = "**/";

	/** Copies the lists, so the record cannot change after it is built. */
	public ReservedBuildOutput {
		packageFolders = List.copyOf(packageFolders);
		resourcePatterns = List.copyOf(resourcePatterns);
	}

	/**
	 * Reads the two lists shipped in the Ares JAR.
	 *
	 * @return what the boundary reserves
	 * @throws IllegalStateException if a list is missing, names no version, or the
	 *                               two name different versions
	 */
	@Nonnull
	public static ReservedBuildOutput shipped() {
		return parse(shippedLines(PACKAGE_LIST), shippedLines(RESOURCE_LIST));
	}

	/**
	 * Builds the boundary from the lines of the two lists.
	 *
	 * @param packageLines  the lines of the package list
	 * @param resourceLines the lines of the resource list
	 * @return what the boundary reserves
	 * @throws IllegalStateException if a list names no version, or the two name
	 *                               different versions
	 */
	@Nonnull
	static ReservedBuildOutput parse(@Nonnull List<String> packageLines, @Nonnull List<String> resourceLines) {
		String version = versionOf(packageLines, PACKAGE_LIST);
		if (!version.equals(versionOf(resourceLines, RESOURCE_LIST))) {
			throw new IllegalStateException(PACKAGE_LIST + " and " + RESOURCE_LIST + " name different versions");
		}
		List<String> folders = entriesOf(packageLines).map(
				entry -> entry.endsWith(WHOLE_FOLDER) ? entry.substring(0, entry.length() - WHOLE_FOLDER.length() + 1)
						: entry)
				.toList();
		return new ReservedBuildOutput(version, folders, entriesOf(resourceLines).toList());
	}

	/**
	 * Tells whether the boundary rejects one file of the output.
	 *
	 * @param relativePath the file, relative to the output folder, with forward
	 *                     slashes
	 * @return true if the file lies in a reserved package or is a reserved resource
	 */
	public boolean rejects(@Nonnull String relativePath) {
		String folded = fold(relativePath);
		return packageFolders.stream().anyMatch(folded::startsWith)
				|| resourcePatterns.stream().anyMatch(pattern -> covers(pattern, folded));
	}

	/**
	 * Lists the files below one output folder that the boundary rejects, sorted. A
	 * folder that does not exist holds none. Symbolic links are followed, the
	 * folder itself included, since the compiler and the tests follow them too, and
	 * each file is named by the way through the link.
	 *
	 * @param outputFolder the output folder
	 * @return the rejected files, relative to the folder, with forward slashes
	 * @throws UncheckedIOException if the folder cannot be read, or a link leads
	 *                              nowhere or in a circle
	 */
	@Nonnull
	public List<String> rejectedIn(@Nonnull Path outputFolder) {
		if (!Files.isDirectory(outputFolder)) {
			return List.of();
		}
		try (Stream<Path> files = Files.walk(outputFolder, FileVisitOption.FOLLOW_LINKS)) {
			return files
					.map(ReservedBuildOutput::followable).filter(Files::isRegularFile).map(file -> outputFolder
							.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/"))
					.filter(this::rejects).sorted().toList();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * Returns a path of the scan unchanged, refusing a symbolic link that leads
	 * nowhere, since what it hides could not be checked.
	 *
	 * @param file a path below the output folder
	 * @return the path
	 * @throws UncheckedIOException if it is a link whose target cannot be reached
	 */
	@Nonnull
	private static Path followable(@Nonnull Path file) {
		if (Files.isSymbolicLink(file) && !Files.exists(file)) {
			throw new UncheckedIOException(new IOException("The symbolic link " + file + " leads nowhere"));
		}
		return file;
	}

	/**
	 * Whether one case-folded pattern covers one case-folded path: a folder pattern
	 * every file below it, a name pattern that name in any folder, any other
	 * pattern only that file at the root.
	 */
	private static boolean covers(String pattern, String folded) {
		if (pattern.endsWith(WHOLE_FOLDER)) {
			return folded.startsWith(pattern.substring(0, pattern.length() - WHOLE_FOLDER.length() + 1));
		}
		if (pattern.startsWith(ANY_FOLDER)) {
			String name = pattern.substring(ANY_FOLDER.length());
			return folded.equals(name) || folded.endsWith("/" + name);
		}
		return folded.equals(pattern);
	}

	/** The entries of a list, case-folded, without comments and blank lines. */
	private static Stream<String> entriesOf(List<String> lines) {
		return lines.stream().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#"))
				.map(ReservedBuildOutput::fold);
	}

	/** The boundary version a list names, refusing a list that names none. */
	private static String versionOf(List<String> lines, String list) {
		return lines.stream().map(String::strip).filter(line -> line.startsWith(VERSION_LINE))
				.map(line -> line.substring(VERSION_LINE.length()).strip()).filter(version -> !version.isEmpty())
				.findFirst().orElseThrow(() -> new IllegalStateException(list + " names no boundary version"));
	}

	/**
	 * Folds letter case as the shipped snippets do, upper case first, so letters
	 * whose lower case has two forms compare equal.
	 */
	private static String fold(String text) {
		return text.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
	}

	/** Reads the lines of one shipped list. */
	private static List<String> shippedLines(String list) {
		try (InputStream stream = ReservedBuildOutput.class.getResourceAsStream(list)) {
			if (stream == null) {
				throw new IllegalStateException(list + " is missing from the ares artefact");
			}
			return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines().toList();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
