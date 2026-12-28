package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.importer.ClassFileImporter;

import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.Opcodes;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.securitytest.java.creator.JavaCreator;
import de.tum.cit.ase.ares.integration.testuser.PreloadedClassesUser;
import de.tum.cit.ase.ares.integration.testuser.PreloadedClassesUserStart;
import de.tum.cit.ase.ares.testutilities.FreshJvm;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks in a fresh JVM, as in an exercise, that instrumentation prepares the
 * student classes before the test that uses them first starts. Preparing them
 * then no longer counts towards the strict timeout of that test.
 */
class PreloadedClassesFirstUseTest {

	/** How the JVM reports that it loaded a class. */
	private static final String LOADED = " source: ";

	/**
	 * The JVM loads every student class before the test method starts. Within the
	 * method, their checks work and their static initialisers have not run yet.
	 *
	 * @param method    the test to run
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "theClassesArePreparedArchunitInstrumentation",
			"theClassesArePreparedWalaInstrumentation" })
	void theStudentClassesAreLoadedBeforeTheTestStarts(String method, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(PreloadedClassesUser.class, method, directory,
				"-Xlog:class+load:stdout");

		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), () -> output.lines()
				.filter(line -> !line.contains("[class,load]") && !line.startsWith("[")).toList().toString());
		int start = output.indexOf(PreloadedClassesUserStart.class.getName() + LOADED);
		assertTrue(start >= 0);
		for (String name : PreloadedClassesUser.STUDENT_CLASSES) {
			int loaded = output.indexOf(name + LOADED);
			assertTrue(loaded >= 0 && loaded < start, name);
		}
	}

	/**
	 * A supervised class that needs a class Java cannot find must not fail the
	 * tests that do not use it, so none of the supervised classes is loaded early.
	 * The missing class may be named by the supervised class itself or only by a
	 * library class it extends.
	 *
	 * @param broken    what the supervised class extends
	 * @param base      the rest of the declaration of the library class
	 * @param directory a folder for the classes and the output
	 * @throws Exception if compiling fails or the JVM cannot be started
	 */
	@ParameterizedTest
	@CsvSource({ "java.util.ArrayList<library.Missing>, { }", "library.Base, extends Missing { }",
			"library.Base, extends java.util.ArrayList<Missing> { }",
			"library.Base, implements Comparable<java.util.List<Missing>> { public int compareTo(java.util.List<Missing> o) { return 0; } }",
			"library.Base, extends Thread { public Missing missing() { return null; } }",
			"library.Base, extends Thread { @Missing.Mark public void run() { new Missing().toString(); } }" })
	void anUnusedBrokenClassFailsNoTest(String broken, String base, @TempDir Path directory) throws Exception {
		Path library = compileBrokenClass(broken, base, directory);
		Files.delete(library.resolve("library/Missing.class"));
		Files.delete(library.resolve("library/Missing$Mark.class"));
		assertNothingFails(directory);
	}

	/**
	 * A library class file Java cannot read, because it is cut short or made for a
	 * later Java, fails no test either.
	 *
	 * @param length    how many of its bytes are left
	 * @param version   the version of Java's class files it claims
	 * @param directory a folder for the classes and the output
	 * @throws Exception if compiling fails or the JVM cannot be started
	 */
	@ParameterizedTest
	@CsvSource({ "2000, 120", "60, 61", "0, 61" })
	void anUnusedClassWithAnUnreadableSupertypeFailsNoTest(int length, byte version, @TempDir Path directory)
			throws Exception {
		Path base = compileBrokenClass("library.Base", "{ }", directory).resolve("library/Base.class");
		byte[] content = Files.readAllBytes(base);
		content[7] = version;
		Files.write(base, Arrays.copyOf(content, Math.min(length, content.length)));
		assertNothingFails(directory);
	}

	/**
	 * An unused chain of supervised classes that extend each other fails no test.
	 * It is loaded early only up to the depth that surely fits on the stack.
	 *
	 * @param length    how many classes extend each other
	 * @param loaded    how many of them are loaded early
	 * @param directory a folder for the classes and the output
	 * @throws Exception if compiling fails or the JVM cannot be started
	 */
	@ParameterizedTest
	@CsvSource({ "31, 31", "32, 0", "500, 0", "5000, 0" })
	void anUnusedChainOfClassesFailsNoTest(int length, int loaded, @TempDir Path directory) throws Exception {
		Files.createDirectories(directory.resolve("library"));
		Path classes = Files.createDirectories(directory.resolve("classes"));
		Path folder = Files.createDirectories(classes.resolve("broken"));
		for (int index = 0; index < length; index++) {
			ClassWriter writer = new ClassWriter(0);
			writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "broken/Chain" + index, null,
					index == 0 ? "java/lang/Object" : "broken/Chain" + (index - 1), null);
			writer.visitEnd();
			Files.write(folder.resolve("Chain" + index + ".class"), writer.toByteArray());
		}

		assertTrue(assertNothingFails(directory, "-Xss1m").contains("LOADED " + loaded + System.lineSeparator()));
	}

	/**
	 * Compiles a supervised class and the library class it may extend.
	 *
	 * @param broken    what the supervised class extends
	 * @param base      the rest of the declaration of the library class
	 * @param directory the folder for the classes
	 * @return the folder of the library
	 * @throws IOException if a file cannot be written
	 */
	private static Path compileBrokenClass(String broken, String base, Path directory) throws IOException {
		Path sources = Files.createDirectories(directory.resolve("sources"));
		Path library = Files.createDirectories(directory.resolve("library"));
		Path classes = Files.createDirectories(directory.resolve("classes"));
		JavacFixtures.compileSources(library.toString(), library,
				List.of(Files.writeString(sources.resolve("Missing.java"),
						"package library; public class Missing { public @interface Mark { } }"),
						Files.writeString(sources.resolve("Base.java"), "package library; public class Base " + base)));
		JavacFixtures.compileSources(library.toString(), classes,
				List.of(Files.writeString(sources.resolve("Broken.java"),
						"package broken; class Broken extends " + broken + " { }")));
		return library;
	}

	/**
	 * Arms instrumentation in a JVM of its own and loads the compiled classes.
	 *
	 * @param directory the folder of the classes
	 * @param options   further options of the JVM
	 * @return the output
	 * @throws Exception if the JVM cannot be started
	 */
	private static String assertNothingFails(Path directory, String... options) throws Exception {
		String classes = directory.resolve("classes").toString();
		String classPath = String.join(File.pathSeparator,
				System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
				directory.resolve("library").toString(), classes);

		List<String> arguments = new ArrayList<>(List.of(options));
		arguments.addAll(List.of("-cp", classPath, PreloadedClassesFirstUseTest.class.getName(), classes));
		String output = FreshJvm.run(directory, true, arguments.toArray(new String[0]));

		assertTrue(output.contains("NOTHING FAILED"), output);
		return output;
	}

	/**
	 * Arms instrumentation, lets a creator load the classes of a folder and fails
	 * if the agent could not prepare one of them.
	 *
	 * @param arguments the folder of the classes
	 */
	public static void main(String[] arguments) {
		Path classes = Path.of(arguments[0]);
		BuildMode buildMode = mock(BuildMode.class);
		when(buildMode.getClasspath(any(), any())).thenReturn(classes.toString());
		when(buildMode.getBuildDirectory()).thenReturn(classes.toString());
		when(buildMode.getTestBuildDirectory()).thenReturn(classes.resolveSibling("test-classes").toString());
		ArchitectureMode architectureMode = mock(ArchitectureMode.class);
		when(architectureMode.getJavaClasses(any())).thenReturn(new ClassFileImporter().importPath(classes));
		ResourceAccesses accesses = mock(ResourceAccesses.class);
		when(accesses.regardingPackageImports()).thenReturn(List.of());
		JavaCreator creator = new JavaCreator();
		creator.createTestCases(buildMode, architectureMode, AOPMode.INSTRUMENTATION, List.of(), List.of(), List.of(),
				"broken", "Broken", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), accesses, classes, true);
		List<String> classesToLoad = creator.supervisedClassesToLoad(AOPMode.INSTRUMENTATION);
		JavaInstrumentationAgent.activate();
		JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage("broken");
		creator.loadSupervisedClasses(classesToLoad);
		JavaInstrumentationAgent.throwIfTransformationFailed();
		System.out.println("LOADED " + classesToLoad.size());
		System.out.println("NOTHING FAILED");
	}
}
