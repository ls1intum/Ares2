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

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.Opcodes;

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
