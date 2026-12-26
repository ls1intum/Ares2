package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apiguardian.api.API;

/**
 * Finds the Java files below a folder, in a fixed order: hidden folders and
 * folders whose names are no Java names are searched too, linked folders and
 * files are followed, and each file is listed once. Files and folders the
 * default excludes of Maven and Gradle leave out are skipped.
 */
@API(status = API.Status.INTERNAL)
public final class JavaSourceFiles {

	/**
	 * The ending of a Java source file name.
	 */
	private static final String JAVA_FILE_ENDING = ".java";

	/**
	 * Folders the default excludes of both Maven (plexus, maven-compiler-plugin 3)
	 * and Gradle (Ant) leave out, so their files are never compiled.
	 */
	private static final Set<String> EXCLUDED_FOLDERS = Set.of(".git", ".svn", "CVS", ".hg", "SCCS", ".bzr");

	/**
	 * Starts of file names the default excludes of both Maven and Gradle leave out:
	 * macOS metadata files and editor lock files.
	 */
	private static final List<String> EXCLUDED_FILE_STARTS = List.of("._", ".#");

	/**
	 * Lists entries plain ones first, links last, each group by name, so a file is
	 * reported under its own path rather than through a link to it.
	 */
	private static final Comparator<Path> PLAIN_FIRST = Comparator.comparing(Files::isSymbolicLink)
			.thenComparing(path -> String.valueOf(path.getFileName()));

	/**
	 * Not instantiable: it only offers static methods.
	 *
	 * @throws SecurityException always
	 */
	private JavaSourceFiles() {
		throw new SecurityException(localized("ast.hide.implicit.constructor"));
	}

	/**
	 * The regular files ending in .java at and below a folder, as reached from it.
	 * A first pass reads the folder without following links; a second follows the
	 * links whose targets the first did not reach. A target is read once.
	 *
	 * @param root the folder to search, or a single Java file
	 * @return the files, in a fixed order, each once
	 * @throws IOException if a folder or a link cannot be read
	 */
	public static List<Path> below(Path root) throws IOException {
		Walk walk = new Walk();
		if (Files.isRegularFile(root)) {
			walk.keepIfJavaFile(root);
			return walk.files;
		}
		walk.visitFolder(root);
		while (!walk.links.isEmpty()) {
			walk.follow(walk.links.removeFirst());
		}
		return walk.files;
	}

	/**
	 * Whether the build tools' default excludes leave out a file or folder of this
	 * name.
	 *
	 * @param entry    the file or folder
	 * @param isFolder whether it is a folder
	 * @return true if it is never compiled
	 */
	private static boolean isExcluded(Path entry, boolean isFolder) {
		String name = String.valueOf(entry.getFileName());
		return isFolder ? EXCLUDED_FOLDERS.contains(name) : EXCLUDED_FILE_STARTS.stream().anyMatch(name::startsWith);
	}

	/**
	 * The state of one search: the files found, the folders and files already
	 * reached by their real path, and the links still to follow.
	 */
	private static final class Walk {

		/**
		 * The Java files found, in the order reached.
		 */
		private final List<Path> files = new ArrayList<>();

		/**
		 * The real paths of the folders and files already reached.
		 */
		private final Set<Path> reached = new HashSet<>();

		/**
		 * The links found but not yet followed, in the order found.
		 */
		private final Deque<Path> links = new ArrayDeque<>();

		/**
		 * Reads a folder that was not reached before, keeping its Java files, going
		 * into its plain folders and noting its links for later.
		 *
		 * @param folder the folder
		 * @throws IOException if the folder cannot be read
		 */
		private void visitFolder(Path folder) throws IOException {
			if (!reached.add(folder.toRealPath())) {
				return;
			}
			for (Path entry : sortedEntries(folder)) {
				if (Files.isSymbolicLink(entry)) {
					links.addLast(entry);
				} else if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
					visitFolderUnlessExcluded(entry);
				} else {
					keepIfJavaFile(entry);
				}
			}
		}

		/**
		 * Follows a link to a folder or a file, unless its target was reached before or
		 * the link is broken.
		 *
		 * @param link the link
		 * @throws IOException if the target cannot be read
		 */
		private void follow(Path link) throws IOException {
			if (Files.isDirectory(link)) {
				visitFolderUnlessExcluded(link);
			} else {
				keepIfJavaFile(link);
			}
		}

		/**
		 * Reads a folder unless the build tools leave it out.
		 *
		 * @param folder the folder
		 * @throws IOException if the folder cannot be read
		 */
		private void visitFolderUnlessExcluded(Path folder) throws IOException {
			if (!isExcluded(folder, true)) {
				visitFolder(folder);
			}
		}

		/**
		 * Keeps a regular Java file the build tools compile, unless its target was
		 * reached before.
		 *
		 * @param file the file, as reached
		 * @throws IOException if its real path cannot be found
		 */
		private void keepIfJavaFile(Path file) throws IOException {
			boolean javaFile = String.valueOf(file.getFileName()).endsWith(JAVA_FILE_ENDING)
					&& Files.isRegularFile(file) && !isExcluded(file, false);
			if (javaFile && reached.add(file.toRealPath())) {
				files.add(file);
			}
		}

		/**
		 * The entries of a folder, plain ones first and links last, each by name.
		 *
		 * @param folder the folder
		 * @return its entries
		 * @throws IOException if the folder cannot be read
		 */
		private static List<Path> sortedEntries(Path folder) throws IOException {
			List<Path> entries = new ArrayList<>();
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
				stream.forEach(entries::add);
			} catch (DirectoryIteratorException e) {
				throw e.getCause();
			}
			entries.sort(PLAIN_FIRST);
			return entries;
		}
	}
}
