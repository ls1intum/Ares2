package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.importer.ClassFileImporter;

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
	 * @param base      what the library class extends
	 * @param directory a folder for the classes and the output
	 * @throws Exception if compiling fails or the JVM cannot be started
	 */
	@ParameterizedTest
	@CsvSource({ "java.util.ArrayList<library.Missing>, Object", "library.Base, Missing",
			"library.Base, java.util.ArrayList<Missing>" })
	void anUnusedBrokenClassFailsNoTest(String broken, String base, @TempDir Path directory) throws Exception {
		Path sources = Files.createDirectories(directory.resolve("sources"));
		Path library = Files.createDirectories(directory.resolve("library"));
		Path classes = Files.createDirectories(directory.resolve("classes"));
		JavacFixtures.compileSources(library.toString(), library,
				List.of(Files.writeString(sources.resolve("Missing.java"), "package library; public class Missing { }"),
						Files.writeString(sources.resolve("Base.java"),
								"package library; public class Base extends " + base + " { }")));
		JavacFixtures.compileSources(library.toString(), classes,
				List.of(Files.writeString(sources.resolve("Broken.java"),
						"package broken; class Broken extends " + broken + " { }")));
		Files.delete(library.resolve("library/Missing.class"));
		String classPath = String.join(File.pathSeparator,
				System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
				library.toString(), classes.toString());

		String output = FreshJvm.run(directory, true, "-cp", classPath, PreloadedClassesFirstUseTest.class.getName(),
				classes.toString());

		assertTrue(output.contains("NOTHING FAILED"), output);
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
		JavaInstrumentationAgent.activate();
		JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage("broken");
		creator.loadSupervisedClasses(AOPMode.INSTRUMENTATION);
		JavaInstrumentationAgent.throwIfTransformationFailed();
		System.out.println("NOTHING FAILED");
	}
}
