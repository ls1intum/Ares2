package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How the plugin sets up a real build: weaving, the agent, sequential test
 * tasks, the checks and the Kotlin DSL.
 */
class WiringFunctionalTest {

	/** The supervised test class every fixture contains. */
	private static final String TEST_CLASS = "org.example.StudentTest";

	/** The fixture's project folder, new for every test. */
	@TempDir
	Path folder;

	/**
	 * Whether the fixture's main classes carry the Ares aspects.
	 *
	 * @param project the fixture's project folder
	 * @return {@code true} when a compiled main class refers to an Ares aspect
	 * @throws IOException if the classes cannot be read
	 */
	private static boolean woven(Path project) throws IOException {
		byte[] bytes = Files.readAllBytes(project.resolve("build/classes/java/main/org/example/Student.class"));
		return new String(bytes, StandardCharsets.ISO_8859_1).contains("JavaAspectJFileSystemAdviceDefinitions");
	}

	/**
	 * With a policy, the student code's forbidden read is blocked and its permitted
	 * read passes.
	 */
	@Test
	void forbiddenReadFailsAndAllowedPasses() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		BuildResult result = fixture.fail("test");
		String report = fixture.report("test", TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
		assertEquals(TaskOutcome.SUCCESS, result.task(":verifyAresReservedPackages").getOutcome());
		assertEquals(TaskOutcome.SUCCESS, result.task(":checkAresPolicy").getOutcome());
		assertFalse(result.getOutput().contains("ares.autoinjection"), result.getOutput());
	}

	/**
	 * An instrumentation policy runs the tests with the Ares agent, which blocks
	 * the forbidden read.
	 */
	@Test
	void attachesAgent() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION");
		BuildResult result = fixture.fail("test", "--info");
		assertTrue(result.getOutput().matches("(?s).*-javaagent:\\S*ares-\\S*-agent\\.jar.*"), result.getOutput());
		assertTrue(Fixture.blocked(fixture.report("test", TEST_CLASS), "readsForbidden()"));
	}

	/**
	 * An AspectJ policy weaves the main classes with the Ares aspects.
	 *
	 * @throws IOException if the classes cannot be read
	 */
	@Test
	void weavesWithAresAspectPath() throws IOException {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
		fixture.fail("test");
		assertTrue(woven(folder));
	}

	/**
	 * Without a policy, the main classes are still woven and the forbidden read is
	 * blocked.
	 *
	 * @throws IOException if the classes cannot be read
	 */
	@Test
	void noPolicyStillWeaves() throws IOException {
		Fixture fixture = new Fixture(folder);
		fixture.fail("test");
		assertTrue(woven(folder));
		assertTrue(Fixture.blocked(fixture.report("test", TEST_CLASS), "readsForbidden()"));
	}

	/**
	 * A WALA and instrumentation policy blocks the forbidden read and lets the
	 * permitted one through.
	 */
	@Test
	void walaInstrumentationPolicyBlocksForbiddenRead() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION");
		fixture.fail("test");
		String report = fixture.report("test", TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
	}

	/**
	 * Whether the fixtures run on Gradle 8, where a registered test task starts
	 * with the class path of the test source set.
	 *
	 * @return true on Gradle 8
	 */
	private static boolean onGradle8() {
		return System.getProperty("ares.functionalTest.gradleVersion", "").startsWith("8.");
	}

	/**
	 * The Artemis template's sequential test tasks, with the class path added (+=,
	 * as the template writes it) or assigned (=).
	 *
	 * @param fixture  the fixture to extend
	 * @param operator how each task's class path is set
	 * @return the fixture
	 */
	private static Fixture sequentialTasks(Fixture fixture, String operator) {
		fixture.write("structural/test/org/example/StructuralTest.java", sequentialTest("StructuralTest"));
		fixture.write("behavior/test/org/example/BehaviorTest.java", sequentialTest("BehaviorTest"));
		return fixture.line("""
				sourceSets {
				    structuralTest {
				        java { srcDir 'structural/test'; compileClasspath += sourceSets.main.runtimeClasspath }
				        runtimeClasspath += sourceSets.main.runtimeClasspath
				    }
				    behaviorTest {
				        java { srcDir 'behavior/test'; compileClasspath += sourceSets.main.runtimeClasspath }
				        runtimeClasspath += sourceSets.main.runtimeClasspath
				    }
				}
				configurations {
				    structuralTestImplementation.extendsFrom testImplementation
				    behaviorTestImplementation.extendsFrom testImplementation
				}
				tasks.register('structuralTests', Test) {
				    testClassesDirs = sourceSets.structuralTest.output.classesDirs
				    classpath OPERATOR sourceSets.structuralTest.runtimeClasspath
				    useJUnitPlatform()
				}
				tasks.register('behaviorTests', Test) {
				    testClassesDirs = sourceSets.behaviorTest.output.classesDirs
				    classpath OPERATOR sourceSets.behaviorTest.runtimeClasspath
				    useJUnitPlatform()
				}
				""".replace("OPERATOR", operator));
	}

	/**
	 * In each sequential task, its own instructor test class is exempt and the
	 * student's forbidden read still fails. Gradle 8 runs the assigned class path,
	 * since a class path added there also holds the test source set.
	 */
	@Test
	void sequentialTestTasksUseTheirOwnClassesDirs() {
		Fixture fixture = sequentialTasks(new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"),
				onGradle8() ? "=" : "+=");
		BuildResult result = fixture.fail("structuralTests", "behaviorTests", "--continue", "--info");
		String sourceRoots = result.getOutput().lines().filter(line -> line.contains("ares.gradle.sourceRoots"))
				.reduce("", (all, line) -> all + "\n" + line);
		for (String[] task : new String[][] { { "structuralTests", "StructuralTest" },
				{ "behaviorTests", "BehaviorTest" } }) {
			String report = fixture.report(task[0], "org.example." + task[1]);
			assertTrue(Fixture.passed(report, "testClassItselfMayReadSecret()"), sourceRoots);
			assertTrue(Fixture.blocked(report, "studentCodeMayNot()"), report);
		}
	}

	/**
	 * On Gradle 8, a sequential task whose class path is added to also runs the
	 * test source set; the report names that problem and no test passes.
	 */
	@Test
	void gradle8AddedClassPathFailsClosed() {
		Assumptions.assumeTrue(onGradle8(), "only Gradle 8 gives a registered test task a class path of its own");
		Fixture fixture = sequentialTasks(new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"), "+=");
		BuildResult result = fixture.fail("structuralTests", "--info");
		assertTrue(result.getOutput().contains("ares.gradle.sourceRoots.problem=this+task+puts+something"),
				result.getOutput());
		String report = fixture.report("structuralTests", "org.example.StructuralTest");
		assertFalse(Fixture.passed(report, "testClassItselfMayReadSecret()"), report);
		assertFalse(Fixture.passed(report, "studentCodeMayNot()"), report);
	}

	/**
	 * A test class for a source set of its own, as in a sequential exercise.
	 *
	 * @param name the class name
	 * @return the source of that class
	 */
	private static String sequentialTest(String name) {
		return """
								package org.example;

								import static org.junit.jupiter.api.Assertions.assertEquals;

								import java.nio.file.Files;
								import java.nio.file.Path;

								import org.junit.jupiter.api.Assumptions;
				import org.junit.jupiter.api.Test;

								class %s {
								    @Test
								    void testClassItselfMayReadSecret() throws Exception {
								        assertEquals("secret", Files.readString(Path.of("secret.txt")).trim());
								    }

								    @Test
								    void studentCodeMayNot() throws Exception {
								        assertEquals("secret", Student.readForbidden());
								    }
								}
								""".formatted(name);
	}

	/**
	 * A test suite of its own, which does not inherit the default test
	 * configuration, still gets Ares and everything it needs: under an
	 * instrumentation policy with the weaver switched off, the suite's tests start,
	 * its own test class is exempt, and the student's forbidden read fails.
	 */
	@Test
	void anIndependentTestSuiteGetsAresItself() {
		Fixture fixture = new Fixture(folder).policy("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION")
				.setting(Fixture.WEAVER, "false")
				.write("src/integrationTest/java/org/example/IntegrationTest.java", sequentialTest("IntegrationTest"))
				.line("""
						testing {
						    suites {
						        integrationTest(JvmTestSuite) {
						            useJUnitJupiter()
						        }
						    }
						}
						dependencies { integrationTestImplementation sourceSets.main.output }
						""");
		fixture.fail("integrationTest");
		String report = fixture.report("integrationTest", "org.example.IntegrationTest");
		assertTrue(Fixture.passed(report, "testClassItselfMayReadSecret()"), report);
		assertTrue(Fixture.blocked(report, "studentCodeMayNot()"), report);
	}

	/**
	 * A test task whose class path is assembled without Ares is refused before any
	 * test runs, since none of them would run under Ares.
	 */
	@Test
	void aTestTaskWithoutAresOnItsClassPathIsRefused() {
		Fixture fixture = new Fixture(folder).line("""
				tasks.register('bareTests', Test) {
				    testClassesDirs = sourceSets.test.output.classesDirs
				    classpath = sourceSets.test.output + sourceSets.main.output +
				        configurations.testRuntimeClasspath.filter { !it.name.startsWith('ares-') }
				}
				""");
		BuildResult result = fixture.fail("bareTests");
		assertTrue(result.getOutput().contains("runs its tests on a class path without Ares"), result.getOutput());
		assertEquals(TaskOutcome.FAILED, result.task(":bareTests").getOutcome());
	}

	/** {@code gradle check} runs the reserved-package check as well. */
	@Test
	void theBoundaryAlsoGatesCheck() {
		BuildResult result = new Fixture(folder).runner("check", "--dry-run").build();
		assertNotNull(result.getOutput());
		assertTrue(result.getOutput().contains(":verifyAresReservedPackages SKIPPED"), result.getOutput());
	}

	/**
	 * In a Kotlin DSL build, with the settings as extra properties, the forbidden
	 * read fails and the allowed one passes.
	 */
	@Test
	void kotlinBuildBlocksForbiddenAndAllowsAllowed() {
		Fixture fixture = new Fixture(folder)
				.write("src/test/resources/SecurityPolicy.yaml",
						Fixture.policyText("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"))
				.kotlin()
				.head("plugins {\n    java\n    id(\"de.tum.cit.ase.ares\")\n}\n\nrepositories {\n    mavenCentral()\n}\n\n")
				.line("extra[\"" + Fixture.POLICY + "\"] = \"src/test/resources/SecurityPolicy.yaml\"");
		fixture.fail("test");
		String report = fixture.report("test", Fixture.TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
	}
}
