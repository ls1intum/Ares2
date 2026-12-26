package de.tum.cit.ase.ares.api.securitytest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Finds the instructor's test classes in the test output folders the build
 * plugin names, so a test class missing from
 * {@code theFollowingClassesAreTestClasses} is still exempted like a listed
 * one. Only the folder decides, never a package or a name, and the main output
 * folder is never one of them.
 */
@API(status = Status.INTERNAL)
public final class TrustedTestClassResolver {

	/** The suffix of a compiled class file. */
	private static final String CLASS_SUFFIX = ".class";

	/** Not instantiable. */
	private TrustedTestClassResolver() {
	}

	/**
	 * Returns the names of the top-level classes compiled into the given folders,
	 * sorted. Classes declared inside them are covered through their enclosing
	 * class, as for a listed test class. A folder that does not exist adds nothing.
	 */
	@Nonnull
	public static List<String> testClassNamesIn(@Nonnull Collection<Path> testClassesDirectories) {
		TreeSet<String> names = new TreeSet<>();
		for (Path directory : testClassesDirectories) {
			names.addAll(classNamesIn(directory));
		}
		return List.copyOf(names);
	}

	/**
	 * Lists the top-level class names below one folder, after resolving links. A
	 * folder that cannot be read, at the top or further down, refuses the run.
	 */
	private static List<String> classNamesIn(Path directory) {
		if (!Files.isDirectory(directory)) {
			return List.of();
		}
		try {
			Path root = directory.toRealPath();
			try (Stream<Path> files = Files.walk(root)) {
				List<String> names = new ArrayList<>();
				files.filter(Files::isRegularFile).map(root::relativize).map(Path::toString)
						.filter(TrustedTestClassResolver::isTopLevelClassFile)
						.forEach(file -> names.add(binaryNameOf(file)));
				return names;
			}
		} catch (IOException | UncheckedIOException exception) {
			throw new SecurityException(Messages.localized("security.autoinjection.test.classes.unreadable", directory),
					exception);
		}
	}

	/**
	 * Whether a relative file name is a top-level class, not a nested or info
	 * class.
	 */
	static boolean isTopLevelClassFile(String relativeFile) {
		String fileName = relativeFile
				.substring(Math.max(relativeFile.lastIndexOf('/'), relativeFile.lastIndexOf('\\')) + 1);
		return fileName.endsWith(CLASS_SUFFIX) && fileName.indexOf('$') < 0 && !"module-info.class".equals(fileName)
				&& !"package-info.class".equals(fileName);
	}

	/** Turns a relative class file name into a dotted class name. */
	static String binaryNameOf(String relativeFile) {
		return relativeFile.substring(0, relativeFile.length() - CLASS_SUFFIX.length()).replace('\\', '.').replace('/',
				'.');
	}
}
