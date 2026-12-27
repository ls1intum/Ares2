package de.tum.cit.ase.ares.integration.precompile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks that the helper compiling the made-up exercises reuses classes for
 * equal inputs only. The compiler writes its log on every start, so a missing
 * log shows that the classes of an earlier compile were taken.
 */
class ExerciseCompilerTest {

	/** A class name no other test compiles. */
	private static final String CLASS = "ExerciseCompilerSample";

	/** The source of the sample class. */
	private static final String SOURCE = "class " + CLASS + " { int value() { return 1; } }";

	/** The folder each test writes its sources and classes to. */
	@TempDir
	private Path directory;

	/** Equal sources in another folder get the same classes without a compile. */
	@Test
	void equalSourcesAreCompiledOnce() throws Exception {
		assertTrue(compiles("first", CLASS, SOURCE, JceGeneratedExerciseTest.classpath()));
		assertFalse(compiles("second", CLASS, SOURCE, JceGeneratedExerciseTest.classpath()));

		assertArrayEquals(Files.readAllBytes(classFile("first")), Files.readAllBytes(classFile("second")));
	}

	/**
	 * A changed text, a renamed file, a further file and another class path are
	 * each compiled anew.
	 */
	@Test
	void everyChangedInputIsCompiledAnew() throws Exception {
		String source = SOURCE.replace("1", "2");
		compiles("base", CLASS, source, JceGeneratedExerciseTest.classpath());

		assertTrue(compiles("text", CLASS, source.replace("2", "3"), JceGeneratedExerciseTest.classpath()));
		assertTrue(compiles("name", "Renamed", source, JceGeneratedExerciseTest.classpath()));
		assertTrue(
				compiles("path", CLASS, source, JceGeneratedExerciseTest.classpath() + File.pathSeparator + directory));
		Files.writeString(Files.createDirectories(directory.resolve("more/sources")).resolve("Further.java"),
				"class Further { }");
		assertTrue(compiles("more", CLASS, source, JceGeneratedExerciseTest.classpath()));
	}

	/** A failing compile is not remembered, so it fails again. */
	@Test
	void aFailedCompileFailsAgain() {
		String broken = "class " + CLASS + " { missing }";

		assertThrows(AssertionError.class,
				() -> compiles("broken", CLASS, broken, JceGeneratedExerciseTest.classpath()));
		assertThrows(AssertionError.class,
				() -> compiles("again", CLASS, broken, JceGeneratedExerciseTest.classpath()));
	}

	/** Compiles one source file and tells whether the compiler was started. */
	private boolean compiles(String folder, String fileName, String source, String classPath) throws Exception {
		Path project = directory.resolve(folder);
		Path sources = Files.createDirectories(project.resolve("sources"));
		Files.writeString(sources.resolve(fileName + ".java"), source);
		Path log = project.resolve("compile.log");
		ExerciseCompiler.compile(sources, project.resolve("classes"), classPath, log);
		return Files.exists(log);
	}

	/** Returns the compiled sample class of a folder. */
	private Path classFile(String folder) {
		return directory.resolve(folder).resolve("classes").resolve(CLASS + ".class");
	}
}
