package de.tum.cit.ase.ares.api.securitytest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.Opcodes;

import de.tum.cit.ase.ares.testutilities.LocalizedRefusal;

class TrustedTestClassResolverTest {

	/** The build folder of the fake project. */
	@TempDir
	Path buildFolder;

	/**
	 * Writes a real class file of the class its path names, nested in the class
	 * before its last {@code $} if it has one.
	 *
	 * @param folder   the output folder
	 * @param relative the file inside it
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private Path classFile(String folder, String relative) throws IOException {
		String internalName = relative.substring(0, relative.length() - ".class".length());
		int dollar = internalName.lastIndexOf('$');
		return writeClass(buildFolder.resolve(folder).resolve(relative), internalName,
				dollar < 0 ? null : internalName.substring(0, dollar));
	}

	/**
	 * Writes a file that only starts like a class file.
	 *
	 * @param relative the file inside the test-classes folder
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private Path malformedClassFile(String relative) throws IOException {
		Path file = buildFolder.resolve("test-classes").resolve(relative);
		Files.createDirectories(file.getParent());
		return Files.write(file, new byte[] { (byte) 0xCA, (byte) 0xFE });
	}

	/** Unlisted class from the test output folder is found. */
	@Test
	void unlistedClassFromTheTestOutputFolderIsFound() throws IOException {
		classFile("test-classes", "org/example/HiddenHelperTest.class");
		classFile("test-classes", "org/example/HiddenHelperTest$Nested.class");
		classFile("test-classes", "org/example/package-info.class");
		assertEquals(List.of("org.example.HiddenHelperTest"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes"))));
	}

	/**
	 * A top-level class whose name holds {@code $} is found, while a nested class
	 * with the same kind of name is left to its enclosing class, decided from the
	 * class files rather than from the names.
	 *
	 * @throws IOException if the class files cannot be written
	 */
	@Test
	void aDollarInATopLevelNameIsFoundWhileANestedClassIsNot() throws IOException {
		realClassFile("org/example/Price$Test", null);
		realClassFile("org/example/Price$Inner", "org/example/Price");
		assertEquals(List.of("org.example.Price$Test"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes"))));
	}

	/**
	 * Writes a real class file below the test-classes folder.
	 *
	 * @param internalName the class's name, with slashes
	 * @param outerName    the enclosing class for a nested class, or null
	 * @throws IOException if it cannot be written
	 */
	private void realClassFile(String internalName, String outerName) throws IOException {
		writeClass(buildFolder.resolve("test-classes").resolve(internalName + ".class"), internalName, outerName);
	}

	/**
	 * Writes a real class file.
	 *
	 * @param file         where to write it
	 * @param internalName the class's name, with slashes
	 * @param outerName    the enclosing class for a nested class, or null
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private static Path writeClass(Path file, String internalName, String outerName) throws IOException {
		ClassWriter writer = new ClassWriter(0);
		writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
		if (outerName != null) {
			writer.visitInnerClass(internalName, outerName, internalName.substring(outerName.length() + 1),
					Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
		}
		writer.visitEnd();
		Files.createDirectories(file.getParent());
		return Files.write(file, writer.toByteArray());
	}

	/**
	 * A class file that is no readable class, or that declares a class other than
	 * the one its path names, is never trusted, whatever its name.
	 *
	 * @throws IOException if the files cannot be written
	 */
	@Test
	void aMalformedOrMisnamedClassFileIsNotTrusted() throws IOException {
		malformedClassFile("org/example/Foo.class");
		writeClass(buildFolder.resolve("test-classes/org/example/Bar.class"), "org/example/Other", null);
		classFile("test-classes", "org/example/SortingTest.class");
		assertEquals(List.of("org.example.SortingTest"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes"))));
	}

	/**
	 * A class file Ares cannot read refuses the run in both languages, even without
	 * a {@code $} in its name.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void anUnreadableClassFileIsRefusedInBothLanguages() throws IOException {
		Path locked = classFile("test-classes", "org/example/Foo.class");
		Path testClasses = buildFolder.resolve("test-classes");
		Assumptions.assumeTrue(Files.getFileStore(locked).supportsFileAttributeView(PosixFileAttributeView.class),
				"Needs POSIX permissions");
		Set<PosixFilePermission> before = Files.getPosixFilePermissions(locked);
		Files.setPosixFilePermissions(locked, Set.of());
		try {
			Assumptions.assumeFalse(Files.isReadable(locked), "Runs as a user who reads every file");
			LocalizedRefusal.assertInBothLanguages(SecurityException.class,
					() -> TrustedTestClassResolver.testClassNamesIn(List.of(testClasses)),
					"security.autoinjection.test.classes.unreadable", testClasses);
		} finally {
			Files.setPosixFilePermissions(locked, before);
		}
	}

	/** Class from the main output folder is not found. */
	@Test
	void classFromTheMainOutputFolderIsNotFound() throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		classFile("classes", "org/example/SortingTestHelper.class");
		List<String> names = TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes")));
		assertFalse(names.contains("org.example.SortingTestHelper"));
		assertTrue(names.contains("org.example.SortingTest"));
	}

	/**
	 * A student's class named like a test class, or as if declared inside one,
	 * refuses the run in both languages wherever it lies on the class path, since
	 * the exemption goes by name. Before or after the tests makes no difference.
	 *
	 * @param copy the student's class file
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "org/example/SortingTest.class", "org/example/SortingTest$Evil.class" })
	void aCopyOutsideTheTestOutputIsRefusedInBothLanguages(String copy) throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		Path tests = buildFolder.resolve("test-classes");
		Path file = classFile("resources", copy);
		Path resources = buildFolder.resolve("resources");
		String name = copy.replace(".class", "").replace('/', '.');
		for (List<Path> classPath : List.of(List.of(resources, tests), List.of(tests, resources))) {
			try (URLClassLoader loader = loaderOf(classPath)) {
				LocalizedRefusal.assertInBothLanguages(SecurityException.class,
						() -> TrustedTestClassResolver.testClassNamesOnlyIn(List.of(tests), loader),
						"security.autoinjection.test.class.copied", name, file);
			}
		}
	}

	/**
	 * A copy in a JAR refuses the run too, also one of only a class declared inside
	 * a test class.
	 *
	 * @param copy the copied class file
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "org/example/SortingTest.class", "org/example/SortingTest$Helper.class" })
	void aCopyInAJarIsRefused(String copy) throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		Path original = classFile("test-classes", copy);
		Path jar = buildFolder.resolve("library.jar");
		try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
			out.putNextEntry(new JarEntry(copy));
			out.write(Files.readAllBytes(original));
			out.closeEntry();
		}
		Path tests = buildFolder.resolve("test-classes");
		try (URLClassLoader loader = loaderOf(List.of(tests, jar))) {
			assertThrows(SecurityException.class,
					() -> TrustedTestClassResolver.testClassNamesOnlyIn(List.of(tests), loader));
		}
	}

	/**
	 * Other student classes in the same package are accepted, also one whose name
	 * only starts like a test class, and so is a class that two trusted folders
	 * hold.
	 */
	@Test
	void otherStudentClassesInTheSamePackageAreAccepted() throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		classFile("test-classes", "TestWithoutPackage.class");
		classFile("more-tests", "org/example/SortingTest.class");
		classFile("classes", "org/example/SortingTestHelper.class");
		classFile("classes", "StudentWithoutPackage.class");
		List<Path> trusted = List.of(buildFolder.resolve("test-classes"), buildFolder.resolve("more-tests"),
				buildFolder.resolve("absent"));
		try (URLClassLoader loader = loaderOf(
				List.of(trusted.get(0), trusted.get(1), buildFolder.resolve("classes")))) {
			assertEquals(List.of("TestWithoutPackage", "org.example.SortingTest"),
					TrustedTestClassResolver.testClassNamesOnlyIn(trusted, loader));
		}
	}

	/**
	 * Builds a class loader that sees only the given folders and JARs.
	 *
	 * @param classPath the folders and JARs, in order
	 * @return the loader
	 * @throws IOException if a path has no URL
	 */
	private static URLClassLoader loaderOf(List<Path> classPath) throws IOException {
		URL[] urls = new URL[classPath.size()];
		for (int index = 0; index < urls.length; index++) {
			urls[index] = classPath.get(index).toUri().toURL();
		}
		return new URLClassLoader(urls, null);
	}

	/** Missing folder adds nothing. */
	@Test
	void missingFolderAddsNothing() {
		assertEquals(List.of(), TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("absent"))));
	}

	/** Symbolic link resolves to its real folder. */
	@Test
	void symbolicLinkResolvesToItsRealFolder() throws IOException {
		classFile("test-classes", "org/example/LinkedTest.class");
		Path link = buildFolder.resolve("linked");
		try {
			Files.createSymbolicLink(link, buildFolder.resolve("test-classes"));
		} catch (UnsupportedOperationException | IOException exception) {
			Assumptions.abort("symbolic links are not available here");
		}
		assertEquals(List.of("org.example.LinkedTest"), TrustedTestClassResolver.testClassNamesIn(List.of(link)));
	}

	/** Names are sorted and unique. */
	@Test
	void namesAreSortedAndUnique() throws IOException {
		classFile("a", "org/example/BTest.class");
		classFile("b", "org/example/ATest.class");
		classFile("b", "org/example/BTest.class");
		assertEquals(List.of("org.example.ATest", "org.example.BTest"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("a"), buildFolder.resolve("b"))));
	}

	/**
	 * A test-classes folder Ares cannot read refuses the run in both languages, at
	 * the top and further down, so no found test class is silently left out.
	 *
	 * @param below the folder made unreadable, relative to the test-classes folder
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "", "org/example" })
	void unreadableFolderIsRefusedInBothLanguages(String below) throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		Path testClasses = buildFolder.resolve("test-classes");
		Path locked = testClasses.resolve(below);
		Assumptions.assumeTrue(Files.getFileStore(locked).supportsFileAttributeView(PosixFileAttributeView.class),
				"Needs POSIX permissions");
		Set<PosixFilePermission> before = Files.getPosixFilePermissions(locked);
		Files.setPosixFilePermissions(locked, Set.of());
		try {
			Assumptions.assumeFalse(Files.isReadable(locked), "Runs as a user who reads every folder");
			LocalizedRefusal.assertInBothLanguages(SecurityException.class,
					() -> TrustedTestClassResolver.testClassNamesIn(List.of(testClasses)),
					"security.autoinjection.test.classes.unreadable", testClasses);
		} finally {
			Files.setPosixFilePermissions(locked, before);
		}
	}
}
