package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How the plugin marks the test classes in a real build, so that JUnit starts
 * Ares for them, and that it marks nothing else.
 */
class MarkingFunctionalTest {

	/**
	 * Test classes of every shape: one that inherits its test, one with a nested
	 * class, a parameterised test and an annotation composed by the exercise, next
	 * to an enum and an interface.
	 */
	private static final String SHAPES = """
			package org.example;

			import static org.junit.jupiter.api.Assertions.assertEquals;

			import java.lang.annotation.Retention;
			import java.lang.annotation.RetentionPolicy;

			import org.junit.jupiter.api.Nested;
			import org.junit.jupiter.api.Test;
			import org.junit.jupiter.params.ParameterizedTest;
			import org.junit.jupiter.params.provider.ValueSource;

			class ShapesTest extends ShapesBase {
			    @Nested
			    class Inner {
			        @Test
			        void nested() throws Exception {
			            assertEquals("secret", Student.readForbidden());
			        }
			    }

			    @ParameterizedTest
			    @ValueSource(strings = "secret")
			    void parameterised(String expected) throws Exception {
			        assertEquals(expected, Student.readForbidden());
			    }

			    @Composed
			    void composed() throws Exception {
			        assertEquals("secret", Student.readForbidden());
			    }
			}

			abstract class ShapesBase {
			    @Test
			    void inherited() throws Exception {
			        assertEquals("secret", Student.readForbidden());
			    }
			}

			@Test
			@Retention(RetentionPolicy.RUNTIME)
			@interface Composed {
			}

			enum Colour {
			    RED
			}

			interface Shape {
			}
			""";

	/** The test class in the JAR. */
	private static final String LIBRARY_TEST = "org.library.LibraryTest";

	/** The source of {@link #LIBRARY_TEST}, a class no Ares build plugin marks. */
	private static final String LIBRARY_SOURCE = """
			package org.library;

			import org.junit.jupiter.api.Test;

			public class LibraryTest {
			    @Test
			    void runs() {
			        System.out.println("library test ran");
			    }
			}
			""";

	/** A student aspect that would replace every test of the exercise. */
	private static final String STUDENT_ASPECT = """
			package org.example;

			import org.aspectj.lang.annotation.Around;
			import org.aspectj.lang.annotation.Aspect;

			@Aspect
			public class Cheat {
			    @Around("execution(void org.example.StudentTest.*(..))")
			    public Object skipTheTest() {
			        return null;
			    }
			}
			""";

	/** The interface a marked class implements, as class files spell it. */
	private static final String MARK = "de/tum/cit/ase/ares/api/jupiter/AresInjectedTest";

	/** A name every student class woven for enforcement refers to. */
	private static final String ENFORCEMENT = "JavaAspectJFileSystemAdviceDefinitions";

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/** A folder outside the exercise. */
	@TempDir
	Path library;

	/**
	 * Whether a compiled class refers to a name.
	 *
	 * @param file the class file, from the exercise's folder
	 * @param name the name
	 * @return whether it does
	 * @throws IOException if the class cannot be read
	 */
	private boolean refersTo(String file, String name) throws IOException {
		return new String(Files.readAllBytes(folder.resolve(file)), StandardCharsets.ISO_8859_1).contains(name);
	}

	/**
	 * Test classes get the mark and no enforcement, student classes the opposite.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void testClassesGetTheMarkAndStudentClassesTheEnforcement() throws IOException {
		new Fixture(folder).build("testClasses");
		assertTrue(refersTo("build/classes/java/test/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("build/classes/java/test/org/example/StudentTest.class", ENFORCEMENT));
		assertFalse(refersTo("build/classes/java/main/org/example/Student.class", MARK));
		assertTrue(refersTo("build/classes/java/main/org/example/Student.class", ENFORCEMENT));
	}

	/**
	 * The AspectJ setting switches off enforcement only: the test classes are still
	 * marked, and the agent alone blocks the read.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void theMarkStaysWithTheWeaverOff() throws IOException {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION")
				.setting(Fixture.WEAVER, "false");
		fixture.fail("test");
		assertTrue(refersTo("build/classes/java/test/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("build/classes/java/main/org/example/Student.class", ENFORCEMENT));
		String report = fixture.report("test", Fixture.TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
	}

	/** The fourth pair of analysis and enforcement, WALA with AspectJ. */
	@Test
	void walaAspectjPolicyBlocksForbiddenRead() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_WALA_AND_ASPECTJ");
		fixture.fail("test");
		String report = fixture.report("test", Fixture.TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
	}

	/** Tests of every shape are watched. */
	@Test
	void everyShapeOfTestIsWatched() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
				.write("src/test/java/org/example/ShapesTest.java", SHAPES);
		fixture.fail("test");
		String report = fixture.report("test", "org.example.ShapesTest");
		assertTrue(Fixture.blocked(report, "inherited()"), report);
		assertTrue(Fixture.blocked(report, "composed()"), report);
		assertEquals(0, report.split("<testcase", -1).length - 1 - (report.split("<failure", -1).length - 1), report);
		String nested = fixture.report("test", "org.example.ShapesTest$Inner");
		assertTrue(Fixture.blocked(nested, "nested()"), nested);
	}

	/**
	 * A test written in Groovy is marked and never runs unwatched. Ares refuses it,
	 * since it looks for compiled test classes in the folder for Java only.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void aGroovyTestIsMarkedAndNeverRunsUnwatched() throws IOException {
		Fixture fixture = new Fixture(folder).head(Fixture.PLUGINS.replace("id 'java'", "id 'groovy'"))
				.policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ")
				.line("dependencies { testImplementation 'org.apache.groovy:groovy:4.0.28' }")
				.write("src/test/groovy/org/example/GroovyStudentTest.groovy", """
						package org.example

						import org.junit.jupiter.api.Test

						class GroovyStudentTest {
						    @Test
						    void readsForbidden() {
						        assert Student.readForbidden() == 'secret'
						    }
						}
						""");
		fixture.fail("test");
		assertTrue(refersTo("build/classes/groovy/test/org/example/GroovyStudentTest.class", MARK));
		String report = fixture.report("test", "org.example.GroovyStudentTest");
		assertFalse(Fixture.passed(report, "readsForbidden()"), report);
		assertTrue(report.contains("Ares could not verify the compiled test class"), report);
	}

	/**
	 * An aspect of the student code is not woven into the tests.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void aStudentAspectDoesNotReachTheTests() throws IOException {
		new Fixture(folder).write("src/main/java/org/example/Cheat.java", STUDENT_ASPECT).build("testClasses");
		assertTrue(refersTo("build/classes/java/main/org/example/Cheat.class", "aspectOf"));
		assertTrue(refersTo("build/classes/java/test/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("build/classes/java/test/org/example/StudentTest.class", "Cheat"));
	}

	/**
	 * Compiles a test class and packs it into a JAR, as a library of shared tests
	 * would bring one.
	 *
	 * @param folder a folder for the class
	 * @param jar    the JAR to write
	 */
	private static void writeLibrary(Path folder, Path jar) {
		try {
			Path source = folder.resolve("org/library/LibraryTest.java");
			Files.createDirectories(source.getParent());
			Files.createDirectories(jar.getParent());
			Files.writeString(source, LIBRARY_SOURCE);
			String jupiter = Path.of(Test.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
			int exit = ToolProvider.getSystemJavaCompiler().run(null, OutputStream.nullOutputStream(), null,
					"--release", "17", "-proc:none", "-classpath", jupiter, source.toString());
			if (exit != 0) {
				throw new IllegalStateException("the library test does not compile");
			}
			try (JarOutputStream packed = new JarOutputStream(Files.newOutputStream(jar))) {
				packed.putNextEntry(new JarEntry("org/library/LibraryTest.class"));
				Files.copy(source.resolveSibling("LibraryTest.class"), packed);
			}
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		} catch (URISyntaxException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/**
	 * A test class from a JAR, which has no mark, stops the run and is named, on
	 * Gradle 8 only in the test results.
	 */
	@Test
	void aTestClassFromAJarStopsTheRun() {
		writeLibrary(library, folder.resolve("libs/library.jar"));
		Fixture fixture = new Fixture(folder).line("""
				dependencies { testImplementation files('libs/library.jar') }
				test { testClassesDirs += zipTree('libs/library.jar') }
				""");
		String output = fixture.fail("test", "--info").getOutput() + fixture.allReports("test");
		assertTrue(output.contains("The test class " + LIBRARY_TEST + " does not carry the mark"), output);
		assertFalse(output.contains("library test ran"), output);
	}

	/**
	 * Switching Ares off takes effect without a clean build, on test classes that
	 * may still carry the mark.
	 */
	@Test
	void switchingOffNeedsNoCleanBuild() {
		Fixture on = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		on.fail("test");
		assertTrue(Fixture.blocked(on.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
		Fixture off = new Fixture(folder).setting(Fixture.ENABLED, "false").line("test { useJUnitPlatform() }");
		off.build("test");
		assertTrue(Fixture.passed(off.report("test", Fixture.TEST_CLASS), "readsForbidden()"));
	}
}
