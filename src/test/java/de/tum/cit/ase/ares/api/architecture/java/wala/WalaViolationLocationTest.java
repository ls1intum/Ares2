package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * The file and line a WALA violation names: those of the student's own call,
 * not those of the forbidden method, as ArchUnit names them.
 */
class WalaViolationLocationTest {

	/** The method the rule forbids. */
	private static final String FORBIDDEN = "java.io.File.delete()";

	/**
	 * The student file. The forbidden call is on line 4 in a second class, on line
	 * 7 in an anonymous class, and on lines 10 and 11 of one method.
	 */
	private static final String SOURCE = """
			package student.code;
			public class Main {
			}
			class Second { static boolean clean(java.io.File file) { return file.delete(); } }
			class Outer {
				static boolean clean(java.io.File file) {
					return new java.util.function.Supplier<Boolean>() { public Boolean get() { return file.delete(); } }.get(); }
			}
			class Twice { static void clean(java.io.File file) {
				file.delete();
				file.delete(); }
			}
			""";

	/** The folder for the student files. */
	@TempDir
	private Path root;

	/**
	 * Compiles the student file, keeping only the named class and those nested in
	 * it, so exactly one call can be blamed.
	 *
	 * @param className the class to keep
	 * @param options   further compiler options
	 * @return the folder holding the compiled classes
	 * @throws Exception if the file cannot be written or compiled
	 */
	private Path compiled(String className, String... options) throws Exception {
		Path source = Files.writeString(root.resolve("Main.java"), SOURCE);
		Path all = Files.createDirectories(root.resolve("all"));
		List<String> arguments = new ArrayList<>(Arrays.asList(options));
		arguments.addAll(List.of("-d", all.toString(), source.toString()));
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertThat(compiler.run(null, null, null, arguments.toArray(String[]::new))).isZero();
		Path kept = Files.createDirectories(root.resolve("kept/student/code"));
		try (var files = Files.list(all.resolve("student/code"))) {
			for (Path file : files.filter(name -> name.getFileName().toString().matches(className + "(\\$.*)?\\.class"))
					.toList()) {
				Files.copy(file, kept.resolve(file.getFileName()));
			}
		}
		return root.resolve("kept");
	}

	/**
	 * Both passes of WALA name the file the class was written in and the line of
	 * the first forbidden call, also for a second class of a file and for an
	 * anonymous class.
	 *
	 * @param className the class holding the call
	 * @param line      the line of the call
	 * @throws Exception if the file cannot be written or compiled
	 */
	@ParameterizedTest
	@CsvSource({ "Second, 4", "Outer, 7", "Twice, 10" })
	void namesTheFileAndLineOfTheStudentCall(String className, int line) throws Exception {
		Path classes = compiled(className);
		WalaRule rule = new WalaRule("rule", Set.of(FORBIDDEN));

		assertThatThrownBy(() -> rule.check(new CustomCallgraphBuilder(classes.toString())
				.buildCallGraph(classes.toString()))).isInstanceOf(AssertionError.class)
						.hasMessageContaining("(Main.java:" + line + ")");
		assertThatThrownBy(() -> rule.checkDirectAccesses(new ClassFileImporter().importPath(classes), Set.of()))
				.isInstanceOf(AssertionError.class).hasMessageContaining("(Main.java:" + line + ")");
	}

	/**
	 * A class compiled without debug information names no file or line, so the file
	 * is guessed from the outermost class, and the line is unknown.
	 *
	 * @throws Exception if the file cannot be written or compiled
	 */
	@Test
	void guessesTheFileWithoutDebugInformation() throws Exception {
		Path classes = compiled("Outer", "-g:none");

		assertThatThrownBy(() -> new WalaRule("rule", Set.of(FORBIDDEN))
				.check(new CustomCallgraphBuilder(classes.toString()).buildCallGraph(classes.toString())))
						.isInstanceOf(AssertionError.class).hasMessageContaining("(Outer.java:-1)");
	}
}
