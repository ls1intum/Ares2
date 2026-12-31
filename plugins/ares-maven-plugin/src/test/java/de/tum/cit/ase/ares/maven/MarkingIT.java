package de.tum.cit.ase.ares.maven;

import static de.tum.cit.ase.ares.maven.MavenFixture.blocked;
import static de.tum.cit.ase.ares.maven.MavenFixture.passed;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How the plugin marks the test classes in a real build, so that JUnit starts
 * Ares for them, and that it marks nothing else.
 */
class MarkingIT {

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
		MavenFixture.Run run = new MavenFixture(folder).run("process-test-classes");
		assertTrue(run.succeeded(), run.output());
		assertTrue(refersTo("target/test-classes/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("target/test-classes/org/example/StudentTest.class", ENFORCEMENT));
		assertFalse(refersTo("target/classes/org/example/Student.class", MARK));
		assertTrue(refersTo("target/classes/org/example/Student.class", ENFORCEMENT));
	}

	/**
	 * The AspectJ setting switches off enforcement only: the test classes are still
	 * marked, and the agent alone blocks the read.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void theMarkStaysWithTheWeaverOff() throws IOException {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION")
				.property("ares.aspectj.weaver-is-enabled-in-this-exercise", "false");
		fixture.run("test");
		assertTrue(refersTo("target/test-classes/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("target/classes/org/example/Student.class", ENFORCEMENT));
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
	}

	/** The fourth pair of analysis and enforcement, WALA with AspectJ. */
	@Test
	void walaAspectjPolicyBlocksForbiddenRead() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_WALA_AND_ASPECTJ");
		fixture.run("test");
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
	}

	/**
	 * Tests of every shape are watched. Depending on its version, Surefire files
	 * the results of a class with a nested one under either class.
	 */
	@Test
	void everyShapeOfTestIsWatched() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.write("src/test/java/org/example/ShapesTest.java", SHAPES);
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.output().contains("Tests run: 6, Failures: 0, Errors: 5")
				|| run.output().contains("Tests run: 6, Failures: 5, Errors: 0"), run.output());
		String report = fixture.reportsStartingWith("org.example.ShapesTest");
		for (String test : List.of("inherited", "composed", "nested")) {
			assertTrue(blocked(report, test), report);
		}
	}

	/**
	 * An aspect of the student code is not woven into the tests, although the
	 * AspectJ plugin would do so by default.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void aStudentAspectDoesNotReachTheTests() throws IOException {
		MavenFixture.Run run = new MavenFixture(folder).write("src/main/java/org/example/Cheat.java", STUDENT_ASPECT)
				.run("process-test-classes");
		assertTrue(run.succeeded(), run.output());
		assertTrue(refersTo("target/classes/org/example/Cheat.class", "aspectOf"));
		assertTrue(refersTo("target/test-classes/org/example/StudentTest.class", MARK));
		assertFalse(refersTo("target/test-classes/org/example/StudentTest.class", "Cheat"));
	}

	/**
	 * A test written in Groovy is marked and watched like one in Java.
	 *
	 * @throws IOException if a class cannot be read
	 */
	@Test
	void aGroovyTestIsWatched() throws IOException {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").dependency("""
				<dependency>
				    <groupId>org.apache.groovy</groupId>
				    <artifactId>groovy</artifactId>
				    <version>4.0.28</version>
				    <scope>test</scope>
				</dependency>""").plugin("""
				<plugin>
				    <groupId>org.codehaus.gmavenplus</groupId>
				    <artifactId>gmavenplus-plugin</artifactId>
				    <version>4.2.1</version>
				    <executions>
				        <execution><goals><goal>addTestSources</goal><goal>compileTests</goal></goals></execution>
				    </executions>
				</plugin>""").write("src/test/groovy/org/example/GroovyStudentTest.groovy", """
				package org.example

				import org.junit.jupiter.api.Test

				class GroovyStudentTest {
				    @Test
				    void readsAllowed() {
				        assert Student.readAllowed() == 'allowed'
				    }

				    @Test
				    void readsForbidden() {
				        assert Student.readForbidden() == 'secret'
				    }
				}
				""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(refersTo("target/test-classes/org/example/GroovyStudentTest.class", MARK), run.output());
		String report = fixture.report("org.example.GroovyStudentTest");
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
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

	/** A test class from a JAR, which has no mark, stops the run and is named. */
	@Test
	void aTestClassFromAJarStopsTheRun() {
		writeLibrary(library, folder.resolve("libs/library.jar"));
		MavenFixture.Run run = new MavenFixture(folder).dependency("""
				<dependency>
				    <groupId>org.library</groupId>
				    <artifactId>library</artifactId>
				    <version>1.0.0</version>
				    <scope>system</scope>
				    <systemPath>${project.basedir}/libs/library.jar</systemPath>
				</dependency>""").plugin(WiringIT.surefire("""
				<dependenciesToScan>
				    <dependency>org.library:library</dependency>
				</dependenciesToScan>""")).run("test");
		assertFalse(run.succeeded(), run.output());
		assertTrue(run.output().contains("The test class " + LIBRARY_TEST + " does not carry the mark"), run.output());
		assertFalse(run.output().contains("library test ran"), run.output());
	}

	/**
	 * Switching Ares off takes effect without a clean build, on test classes that
	 * still carry the mark.
	 */
	@Test
	void switchingOffNeedsNoCleanBuild() {
		MavenFixture on = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
		on.run("test");
		assertTrue(blocked(on.report(MavenFixture.TEST_CLASS), "readsForbidden"));
		MavenFixture off = new MavenFixture(folder).property("ares.is-enabled-for-this-exercise", "false");
		MavenFixture.Run run = off.run("test");
		assertTrue(run.succeeded(), run.output());
		assertTrue(passed(off.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}
}
