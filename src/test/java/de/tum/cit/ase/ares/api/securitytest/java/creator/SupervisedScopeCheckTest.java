package de.tum.cit.ase.ares.api.securitytest.java.creator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The withinPath of a policy and its supervised package must name the same
 * student classes: a misspelt or foreign package and a withinPath that leaves
 * part of the package out are refused, and so is a compiled class both leave
 * out. A matching pair passes.
 */
class SupervisedScopeCheckTest {

	/** The compiled production output of the fake project. */
	private Path classes;

	/** The compiled test output of the fake project. */
	private Path testClasses;

	/**
	 * Writes a project whose student code is {@code org.example.Penguin} and
	 * {@code org.example.sub.Sub}, with the test class
	 * {@code org.example.PenguinTest}.
	 *
	 * @param project the project folder
	 * @throws IOException if a file cannot be written
	 */
	@BeforeEach
	void writeProject(@TempDir Path project) throws IOException {
		classes = project.resolve("target/classes");
		testClasses = project.resolve("target/test-classes");
		touch(classes.resolve("org/example/Penguin.class"));
		touch(classes.resolve("org/example/sub/Sub.class"));
		touch(testClasses.resolve("org/example/PenguinTest.class"));
	}

	/**
	 * Creates an empty file and its folders.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be written
	 */
	private static void touch(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Files.createFile(file);
	}

	/**
	 * Runs the check with the test class exempted.
	 *
	 * @param scopeClassNames the classes found in the scope
	 * @param scope           the scope folder
	 * @param packageName     the supervised package
	 */
	private void check(List<String> scopeClassNames, Path scope, String packageName) {
		check(scopeClassNames, scope, packageName, false);
	}

	/**
	 * Runs the check with the test class exempted.
	 *
	 * @param scopeClassNames the classes found in the scope
	 * @param scope           the scope folder
	 * @param packageName     the supervised package
	 * @param scopeWasNamed   whether the policy names the scope
	 */
	private void check(List<String> scopeClassNames, Path scope, String packageName, boolean scopeWasNamed) {
		SupervisedScopeCheck.requireScopeToMatchPackage(scopeClassNames, scope, classes, packageName,
				List.of("org.example.PenguinTest"), scopeWasNamed);
	}

	/**
	 * Asserts the check refuses and names the given class.
	 *
	 * @param className       the class the refusal must name
	 * @param scopeClassNames the classes found in the scope
	 * @param scope           the scope folder
	 * @param packageName     the supervised package
	 */
	private void assertRefusedNaming(String className, List<String> scopeClassNames, Path scope, String packageName) {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> check(scopeClassNames, scope, packageName));
		assertTrue(refusal.getMessage().contains(className), refusal.getMessage());
	}

	/** A withinPath and package that name the same classes pass. */
	@Test
	void matchingScopeAndPackagePass() {
		assertDoesNotThrow(() -> check(List.of("org.example.Penguin", "org.example.sub.Sub"),
				classes.resolve("org/example"), "org.example"));
	}

	/** A parent of the student package still covers every student class. */
	@Test
	void parentPackagePasses() throws IOException {
		Files.delete(classes.resolve("org/example/Penguin.class"));
		assertDoesNotThrow(
				() -> check(List.of("org.example.sub.Sub"), classes.resolve("org/example/sub"), "org.example"));
	}

	/** A misspelt, a foreign or a too narrow package is refused. */
	@Test
	void packageThatMissesTheStudentClassesIsRefused() {
		List<String> studentClasses = List.of("org.example.Penguin", "org.example.sub.Sub");
		Path scope = classes.resolve("org/example");
		assertRefusedNaming("org.example.Penguin", studentClasses, scope, "org.exmaple");
		assertRefusedNaming("org.example.Penguin", studentClasses, scope, "com.other");
		assertRefusedNaming("org.example.Penguin", studentClasses, scope, "org.example.sub");
		assertRefusedNaming("org.example.Penguin", studentClasses, scope, "org.ex");
	}

	/**
	 * A withinPath naming a sub-folder leaves the rest of the package unchecked.
	 */
	@Test
	void scopeNamingASubFolderIsRefused() {
		assertRefusedNaming("org.example.Penguin", List.of("org.example.sub.Sub"), classes.resolve("org/example/sub"),
				"org.example");
	}

	/** A withinPath naming the test output leaves the student code unchecked. */
	@Test
	void scopeNamingTheTestOutputIsRefused() {
		assertRefusedNaming("org.example.Penguin", List.of("org.example.PenguinTest"),
				testClasses.resolve("org/example"), "org.example");
	}

	/**
	 * A production class beside the supervised package, or in the default package,
	 * is refused although the scope never names it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void classThatNeitherNamesIsRefused() throws IOException {
		List<String> studentClasses = List.of("org.example.Penguin", "org.example.sub.Sub");
		Path scope = classes.resolve("org/example");
		touch(classes.resolve("org/evil/Evil.class"));
		assertRefusedNaming("org.evil.Evil", studentClasses, scope, "org.example");
		touch(classes.resolve("Main.class"));
		assertRefusedNaming("Main", studentClasses, scope, "org.example");
	}

	/**
	 * A named scope accepts classes outside it: beside the package, in the rest of
	 * it, and in Gradle's further outputs.
	 *
	 * @param project the project folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void namedScopeAcceptsClassesOutsideIt(@TempDir Path project) throws IOException {
		touch(classes.resolve("org/evil/Evil.class"));
		assertDoesNotThrow(
				() -> check(List.of("org.example.sub.Sub"), classes.resolve("org/example/sub"), "org.example", true));
		Path javaOutput = project.resolve("build/classes/java/main");
		touch(javaOutput.resolve("org/example/Penguin.class"));
		touch(project.resolve("build/classes/kotlin/main/org/evil/Evil.class"));
		touch(project.resolve("build/resources/main/org/example/Inside.class"));
		assertDoesNotThrow(() -> SupervisedScopeCheck.requireScopeToMatchPackage(List.of("org.example.Penguin"),
				javaOutput.resolve("org/example"), javaOutput, "org.example", List.of(), true));
	}

	/** A named scope still has to lie in the supervised package. */
	@Test
	void namedScopeOutsideThePackageIsRefused() {
		assertThrows(SecurityException.class,
				() -> check(List.of("org.example.Penguin"), classes.resolve("org/example"), "org.exmaple", true));
	}

	/**
	 * Descriptors, files that are no classes and an exempted class are no
	 * unsupervised student classes.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void filesThatCannotEscapePass() throws IOException {
		touch(classes.resolve("module-info.class"));
		touch(classes.resolve("org/package-info.class"));
		touch(classes.resolve("org/evil/notes.txt"));
		touch(classes.resolve("org/checks/PenguinTest.class"));
		touch(classes.resolve("META-INF/exercise.kotlin_module"));
		assertDoesNotThrow(() -> SupervisedScopeCheck.requireScopeToMatchPackage(
				List.of("org.example.Penguin", "org.example.sub.Sub"), classes.resolve("org/example"), classes,
				"org.example", List.of("org.checks.PenguinTest"), false));
	}

	/**
	 * A class in the package of a library is no library, as an exercise compiles
	 * none, so it is refused like any other class outside the supervised package.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void classInThePackageOfALibraryIsRefused() throws IOException {
		touch(classes.resolve("org/apache/Helper.class"));
		assertRefusedNaming("org.apache.Helper", List.of("org.example.Penguin", "org.example.sub.Sub"),
				classes.resolve("org/example"), "org.example");
	}

	/**
	 * Gradle's further output folders are on the class path too. A class outside
	 * the supervised package is refused in each, one of the package only among the
	 * resources, while other files and the output of another source set pass. The
	 * build folder may have another name.
	 *
	 * @param className the class, as a path
	 * @param build     the build folder
	 * @param folder    the output folder in it
	 * @param project   the project folder
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ "org/example/Inside, build, resources/main", "org/evil/Evil, build, resources/main",
			"org/evil/Evil, build, classes/kotlin/main", "org/example/Inside, out, resources/main",
			"org/evil/Evil, out, classes/groovy/main" })
	void classInAFurtherGradleOutputIsRefused(String className, String build, String folder, @TempDir Path project)
			throws IOException {
		Path javaOutput = project.resolve(build).resolve("classes/java/main");
		Path output = project.resolve(build).resolve(folder);
		Path kotlinOutput = project.resolve(build).resolve("classes/kotlin/main");
		touch(javaOutput.resolve("org/example/Penguin.class"));
		touch(output.resolve("org/example/notes.txt"));
		touch(kotlinOutput.resolve("META-INF/exercise.kotlin_module"));
		touch(kotlinOutput.resolve("org/example/KotlinReader.class"));
		touch(output.resolveSibling("test").resolve("org/example/Other.class"));
		touch(javaOutput.resolveSibling("integration").resolve("org/example/Other.class"));
		Executable check = () -> SupervisedScopeCheck.requireScopeToMatchPackage(List.of("org.example.Penguin"),
				javaOutput.resolve("org/example"), javaOutput, "org.example", List.of(), false);
		assertDoesNotThrow(check);
		touch(output.resolve(className + ".class"));
		SecurityException refusal = assertThrows(SecurityException.class, check);
		assertTrue(refusal.getMessage().contains(className.replace('/', '.')), refusal.getMessage());
	}

	/**
	 * A copy of an analysed class among the resources passes, but not one that
	 * differs, which could run in place of the analysed class. An exempted class
	 * and Ares' own packages take no part there either.
	 *
	 * @param project the project folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void onlyAnEqualCopyAmongTheGradleResourcesPasses(@TempDir Path project) throws IOException {
		Path javaOutput = project.resolve("build/classes/java/main");
		Path resources = project.resolve("build/resources/main");
		touch(javaOutput.resolve("org/example/Penguin.class"));
		touch(resources.resolve("org/example/Penguin.class"));
		touch(resources.resolve("org/example/PenguinTest.class"));
		touch(resources.resolve("de/tum/cit/ase/ares/api/Policy.class"));
		Executable check = () -> SupervisedScopeCheck.requireScopeToMatchPackage(List.of("org.example.Penguin"),
				javaOutput.resolve("org/example"), javaOutput, "org.example", List.of("org.example.PenguinTest"),
				false);
		assertDoesNotThrow(check);
		Files.writeString(resources.resolve("org/example/Penguin.class"), "different");
		SecurityException refusal = assertThrows(SecurityException.class, check);
		assertTrue(refusal.getMessage().contains("org.example.Penguin"), refusal.getMessage());
	}

	/** Ares' own packages in the output take no part, as the checks skip them. */
	@Test
	void reservedPackagesAreLeftOut() throws IOException {
		Path aresClasses = classes.resolveSibling("ares-classes");
		touch(aresClasses.resolve("de/tum/cit/ase/ares/api/Policy.class"));
		assertDoesNotThrow(() -> SupervisedScopeCheck.requireScopeToMatchPackage(List.of("de.tum.cit.ase.ares.Main"),
				testClasses, aresClasses, "de.tum.cit.ase.ares", List.of(), false));
	}
}
