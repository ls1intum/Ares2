package de.tum.cit.ase.ares.integration.precompile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Compiles the made-up exercises of these tests with the AspectJ compiler, once
 * for each distinct set of source files.
 * <p>
 * Many cases differ only in what they run afterwards. Compiling the same files
 * again would give the same classes and takes most of a case's time, so a
 * repeated compile writes the classes of the first one.
 */
final class ExerciseCompiler {

	/** The classes of every compile that succeeded in this JVM. */
	private static final Map<Inputs, Map<String, byte[]>> COMPILED = new HashMap<>();

	/**
	 * Everything a compile depends on besides the fixed compiler options.
	 *
	 * @param sources   every file below the source root, by relative path
	 * @param classPath the class path
	 */
	private record Inputs(Map<String, String> sources, String classPath) {
	}

	/** Prevents instances of the helper. */
	private ExerciseCompiler() {
	}

	/**
	 * Writes the classes of all sources below a folder. Only the first compile of
	 * equal sources starts the compiler and writes the log; a failed one is not
	 * remembered.
	 *
	 * @param sources   the source root
	 * @param classes   the folder to write the classes to
	 * @param classPath the class path, whose content must not change while the
	 *                  tests run
	 * @param log       the file receiving the compiler's output
	 * @throws Exception if a file cannot be read or written or the compiler cannot
	 *                   be started; a failing compile fails an assertion instead
	 */
	static void compile(Path sources, Path classes, String classPath, Path log) throws Exception {
		Inputs inputs = new Inputs(sourceContents(sources), classPath);
		Map<String, byte[]> compiled = COMPILED.get(inputs);
		if (compiled == null) {
			compiled = runCompiler(sources, classPath, log);
			COMPILED.put(inputs, compiled);
		}
		for (Map.Entry<String, byte[]> file : compiled.entrySet()) {
			Path destination = classes.resolve(file.getKey());
			Files.createDirectories(destination.getParent());
			Files.write(destination, file.getValue());
		}
	}

	/**
	 * Runs the compiler into a new, empty folder and returns what it wrote.
	 *
	 * @param sources   the source root
	 * @param classPath the class path
	 * @param log       the file receiving the compiler's output
	 * @return the written files, by relative path
	 * @throws Exception if the compiler cannot be started or its output not read
	 */
	private static Map<String, byte[]> runCompiler(Path sources, String classPath, Path log) throws Exception {
		Path output = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "exercise-classes-");
		JceGeneratedExerciseTest.requireSuccess(List.of(JceGeneratedExerciseTest.javaExecutable(), "-cp",
				JceGeneratedExerciseTest.compiler().toString(), "org.aspectj.tools.ajc.Main", "-17", "-d",
				output.toString(), "-classpath", classPath, "-sourceroots", sources.toString()), log);
		Map<String, byte[]> written = new TreeMap<>();
		for (Path file : filesBelow(output)) {
			written.put(output.relativize(file).toString(), Files.readAllBytes(file));
		}
		return written;
	}

	/**
	 * Reads every file below a source root as text.
	 *
	 * @param sources the source root
	 * @return the contents, by relative path
	 * @throws Exception if a file cannot be read
	 */
	static Map<String, String> sourceContents(Path sources) throws Exception {
		Map<String, String> contents = new TreeMap<>();
		for (Path file : filesBelow(sources)) {
			contents.put(sources.relativize(file).toString(), Files.readString(file));
		}
		return contents;
	}

	/**
	 * Lists the files below a folder.
	 *
	 * @param folder the folder
	 * @return its files, without folders
	 * @throws Exception if it cannot be read
	 */
	private static List<Path> filesBelow(Path folder) throws Exception {
		try (Stream<Path> files = Files.walk(folder)) {
			return files.filter(Files::isRegularFile).toList();
		}
	}
}
