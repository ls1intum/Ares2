package de.tum.cit.ase.ares.api.securitytest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.Opcodes;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Finds the instructor's test classes in the test output folders the build
 * plugin names, so a test class missing from
 * {@code theFollowingClassesAreTestClasses} is still exempted like a listed
 * one. Only the folder decides, never a package or a name, and the main output
 * folder is never one of them. As the exemption goes by name, a second copy
 * elsewhere on the class path refuses the run.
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
	 * Returns the same names as {@link #testClassNamesIn}, after making sure that
	 * the test JVM can load these classes, and the classes the folders hold inside
	 * them, from the given folders only. A class outside that is merely named as if
	 * declared inside a test class is refused in a folder, but not found in a JAR.
	 *
	 * @param testClassesDirectories the test output folders
	 * @param classLoader            the loader of the tests, or null for the system
	 *                               one
	 * @return the names, sorted
	 * @throws SecurityException if the class path holds such a class elsewhere
	 */
	@Nonnull
	public static List<String> testClassNamesOnlyIn(@Nonnull Collection<Path> testClassesDirectories,
			@Nullable ClassLoader classLoader) {
		List<String> names = testClassNamesIn(testClassesDirectories);
		ClassLoader loader = classLoader == null ? ClassLoader.getSystemClassLoader() : classLoader;
		try {
			List<Path> trusted = new ArrayList<>();
			for (Path directory : testClassesDirectories) {
				if (Files.isDirectory(directory)) {
					trusted.add(directory.toRealPath());
				}
			}
			Set<String> testClasses = Set.copyOf(names);
			for (String name : withNestedOnesIn(trusted, testClasses)) {
				refuseCopiesOf(name, loader, trusted);
			}
			for (String folder : names.stream().map(TrustedTestClassResolver::packageFolderOf).distinct().toList()) {
				refuseCopiesIn(folder, testClasses, loader, trusted);
			}
			return names;
		} catch (IOException | UncheckedIOException | URISyntaxException exception) {
			throw new SecurityException(
					Messages.localized("security.autoinjection.test.classes.unreadable", testClassesDirectories),
					exception);
		}
	}

	/**
	 * The test classes together with the classes the trusted folders hold inside
	 * them, which are exempted through them.
	 */
	private static Set<String> withNestedOnesIn(List<Path> trusted, Set<String> names) throws IOException {
		Set<String> all = new TreeSet<>(names);
		for (Path root : trusted) {
			try (Stream<Path> files = Files.walk(root)) {
				files.map(file -> root.relativize(file).toString()).filter(file -> file.endsWith(CLASS_SUFFIX))
						.map(TrustedTestClassResolver::binaryNameOf).filter(name -> isExempted(name, names))
						.forEach(all::add);
			}
		}
		return all;
	}

	/** Whether a name is a test class or named as if declared inside one. */
	private static boolean isExempted(String name, Set<String> testClasses) {
		return testClasses.contains(name) || IntStream.range(0, name.length())
				.anyMatch(end -> name.charAt(end) == '$' && testClasses.contains(name.substring(0, end)));
	}

	/**
	 * Refuses a copy of one test class, or of a class inside it, outside the
	 * trusted folders, in a folder or a JAR.
	 */
	private static void refuseCopiesOf(String name, ClassLoader loader, List<Path> trusted)
			throws IOException, URISyntaxException {
		for (URL copy : Collections.list(loader.getResources(name.replace('.', '/') + CLASS_SUFFIX))) {
			if (!"file".equals(copy.getProtocol())) {
				throw copied(name, copy);
			}
			Path file = Path.of(copy.toURI());
			if (!liesIn(trusted, file)) {
				throw copied(name, file);
			}
		}
	}

	/**
	 * Refuses a class outside the trusted folders that is named like a test class
	 * or as if declared inside one, since both would be exempted. It looks at the
	 * folders the class path holds for one package, not into JARs.
	 */
	private static void refuseCopiesIn(String packageFolder, Set<String> names, ClassLoader loader, List<Path> trusted)
			throws IOException, URISyntaxException {
		String prefix = packageFolder.replace('/', '.');
		for (URL url : Collections.list(loader.getResources(packageFolder))) {
			if (!"file".equals(url.getProtocol()) || liesIn(trusted, Path.of(url.toURI()))) {
				continue;
			}
			Path folder = Path.of(url.toURI());
			try (Stream<Path> files = Files.list(folder)) {
				Optional<String> copy = files.map(file -> folder.relativize(file).toString())
						.filter(file -> file.endsWith(CLASS_SUFFIX))
						.filter(file -> isExempted(prefix + binaryNameOf(file), names)).sorted().findFirst();
				if (copy.isPresent()) {
					throw copied(prefix + binaryNameOf(copy.get()), folder.resolve(copy.get()));
				}
			}
		}
	}

	/** The folder of a class's package, ending in a slash, empty for none. */
	private static String packageFolderOf(String name) {
		return name.substring(0, name.lastIndexOf('.') + 1).replace('.', '/');
	}

	/** Whether a file or folder really lies in one of the trusted folders. */
	private static boolean liesIn(List<Path> trusted, Path path) throws IOException {
		Path real = path.toRealPath();
		return trusted.stream().anyMatch(real::startsWith);
	}

	/** Builds the refusal that names the class and where its copy lies. */
	private static SecurityException copied(String name, Object copy) {
		return new SecurityException(Messages.localized("security.autoinjection.test.class.copied", name, copy));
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
						.filter(file -> isTopLevelClassFile(file) && holdsTopLevelClass(root.resolve(file), file))
						.forEach(file -> names.add(binaryNameOf(file)));
				return names;
			}
		} catch (IOException | UncheckedIOException exception) {
			throw new SecurityException(Messages.localized("security.autoinjection.test.classes.unreadable", directory),
					exception);
		}
	}

	/**
	 * Whether a relative file name is a class file other than an info class. The
	 * file itself still decides, in {@link #holdsTopLevelClass}.
	 */
	static boolean isTopLevelClassFile(String relativeFile) {
		String fileName = relativeFile
				.substring(Math.max(relativeFile.lastIndexOf('/'), relativeFile.lastIndexOf('\\')) + 1);
		return fileName.endsWith(CLASS_SUFFIX) && !"module-info.class".equals(fileName)
				&& !"package-info.class".equals(fileName);
	}

	/**
	 * Whether a class file holds the top-level class its path names. Every file is
	 * read, since {@code $} is legal in a top-level name and a nested class names
	 * itself among its inner classes. A file that is no readable class, or declares
	 * another name, is never trusted.
	 *
	 * @param classFile    the class file
	 * @param relativeFile its path below the folder
	 * @return whether it holds that top-level class
	 * @throws UncheckedIOException if the file cannot be read
	 */
	private static boolean holdsTopLevelClass(Path classFile, String relativeFile) {
		try {
			ClassReader reader = new ClassReader(Files.readAllBytes(classFile));
			NestedClassCheck check = new NestedClassCheck(reader.getClassName());
			reader.accept(check, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
			return !check.nested && binaryNameOf(relativeFile).equals(reader.getClassName().replace('/', '.'));
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		} catch (RuntimeException malformed) {
			return false;
		}
	}

	/** Reads whether a class names itself among its inner classes. */
	private static final class NestedClassCheck extends ClassVisitor {

		/** The class's own name, with slashes. */
		private final String ownName;
		/** Whether the class named itself among its inner classes. */
		private boolean nested;

		/** Creates the check for the class with the given name. */
		private NestedClassCheck(String ownName) {
			super(Opcodes.ASM9);
			this.ownName = ownName;
		}

		/** Notes the class as nested when an inner-class entry names it. */
		@Override
		public void visitInnerClass(String name, String outerName, String innerName, int access) {
			nested = nested || ownName.equals(name);
		}
	}

	/** Turns a relative class file name into a dotted class name. */
	static String binaryNameOf(String relativeFile) {
		return relativeFile.substring(0, relativeFile.length() - CLASS_SUFFIX.length()).replace('\\', '.').replace('/',
				'.');
	}
}
