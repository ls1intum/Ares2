package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.testutilities.ChildJvm;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Student code in a package beside the supervised one would run unchecked, so
 * Ares refuses the project before its first test, unless {@code withinPath}
 * names the folder of the supervised package. Each case is a small Maven
 * project of its own, checked in a fresh JVM, since one of them ends the JVM.
 */
class ForeignPackageTest {

	/** The package of the student projects. */
	private static final String SUBJECTS = "de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.";
	/** The folder of their compiled classes, as {@code withinPath} names it. */
	private static final String WITHIN = "classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/foreignPackage/";
	/** The policy file of each project. */
	private static final String POLICY = "SecurityPolicy.yaml";
	/** How long one JVM may take, in seconds. */
	private static final long LIMIT_SECONDS = 180;

	/**
	 * A thread of the other package reads a forbidden file.
	 *
	 * @param mode   the mode of the policy
	 * @param folder the project folder
	 * @throws Exception if the project cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ARCHUNIT_AND_ASPECTJ", "ARCHUNIT_AND_INSTRUMENTATION", "WALA_AND_ASPECTJ",
			"WALA_AND_INSTRUMENTATION" })
	void aThreadOfAnotherPackageIsRefused(String mode, @TempDir Path folder) throws Exception {
		assertRefusedBeforeTheTest("thread", ThreadCase.class, mode, folder);
	}

	/**
	 * A static initialiser of the other package reads the environment.
	 *
	 * @param mode   the mode of the policy
	 * @param folder the project folder
	 * @throws Exception if the project cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ARCHUNIT_AND_ASPECTJ", "ARCHUNIT_AND_INSTRUMENTATION", "WALA_AND_ASPECTJ",
			"WALA_AND_INSTRUMENTATION" })
	void aStaticInitialiserOfAnotherPackageIsRefused(String mode, @TempDir Path folder) throws Exception {
		assertRefusedBeforeTheTest("initialiser", InitialiserCase.class, mode, folder);
	}

	/**
	 * A class of the other package ends the test JVM.
	 *
	 * @param mode   the mode of the policy
	 * @param folder the project folder
	 * @throws Exception if the project cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ARCHUNIT_AND_ASPECTJ", "ARCHUNIT_AND_INSTRUMENTATION", "WALA_AND_ASPECTJ",
			"WALA_AND_INSTRUMENTATION" })
	void aSystemExitOfAnotherPackageIsRefused(String mode, @TempDir Path folder) throws Exception {
		assertRefusedBeforeTheTest("exit", ExitCase.class, mode, folder);
	}

	/**
	 * A helper class in a package below the supervised one is supervised with it,
	 * so the project runs.
	 *
	 * @param mode   the mode of the policy
	 * @param folder the project folder
	 * @throws Exception if the project cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ARCHUNIT_AND_ASPECTJ", "ARCHUNIT_AND_INSTRUMENTATION", "WALA_AND_ASPECTJ",
			"WALA_AND_INSTRUMENTATION" })
	void aHelperBelowTheSupervisedPackageRuns(String mode, @TempDir Path folder) throws Exception {
		String output = run("below", BelowCase.class, mode, folder);
		assertTrue(output.contains("RESULT SUCCESSFUL"), output);
	}

	/**
	 * A class beside the supervised package is accepted when {@code withinPath}
	 * names the folder of that package, so the project runs.
	 *
	 * @param mode   the mode of the policy
	 * @param folder the project folder
	 * @throws Exception if the project cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ARCHUNIT_AND_ASPECTJ", "ARCHUNIT_AND_INSTRUMENTATION", "WALA_AND_ASPECTJ",
			"WALA_AND_INSTRUMENTATION" })
	void aNamedFolderAcceptsAClassBesideIt(String mode, @TempDir Path folder) throws Exception {
		String output = run("beside", BesideCase.class, mode, folder);
		assertTrue(output.contains("RESULT SUCCESSFUL"), output);
	}

	/**
	 * Runs a project and checks that Ares refused it, named the class and the
	 * supervised package, and let no student code run.
	 *
	 * @param project the name of the project
	 * @param fixture its test class
	 * @param mode    the mode of the policy
	 * @param folder  the project folder
	 * @throws Exception if the project cannot be run
	 */
	private static void assertRefusedBeforeTheTest(String project, Class<?> fixture, String mode, Path folder)
			throws Exception {
		String output = run(project, fixture, mode, folder);
		assertFalse(output.contains("ESCAPED"), output);
		assertTrue(output.contains("RESULT FAILED"), output);
		assertTrue(
				output.contains("The compiled class " + SUBJECTS + project
						+ ".outside.Outside lies outside the supervised package " + SUBJECTS + project + ".student,"),
				output);
	}

	/**
	 * Writes a project and runs its test class in a fresh JVM there, with the
	 * project's own output folders first on the class path, as Maven puts them.
	 *
	 * @param project the name of the project
	 * @param fixture its test class
	 * @param mode    the mode of the policy
	 * @param folder  the project folder
	 * @return what the JVM printed
	 * @throws IOException          if the project cannot be written
	 * @throws InterruptedException if waiting is interrupted
	 */
	private static String run(String project, Class<?> fixture, String mode, Path folder)
			throws IOException, InterruptedException {
		writeProject(project, mode, folder);
		List<String> command = ChildJvm.command();
		String repository = System.getProperty("maven.repo.local");
		if (repository != null) {
			command.add("-Dmaven.repo.local=" + repository);
		}
		command.add("-cp");
		command.add(String.join(File.pathSeparator, folder.resolve("target/test-classes").toString(),
				folder.resolve("target/classes").toString(),
				System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))));
		command.add(ForeignPackageTest.class.getName());
		command.add(fixture.getName());
		Path log = folder.resolve("run.log");
		Process jvm = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true)
				.redirectOutput(log.toFile()).start();
		try {
			assertTrue(jvm.waitFor(LIMIT_SECONDS, TimeUnit.SECONDS), "the JVM did not end");
			String output = Files.readString(log);
			assertEquals(0, jvm.exitValue(), output);
			return output;
		} finally {
			jvm.destroyForcibly();
		}
	}

	/**
	 * Writes a Maven project whose production output holds the student classes and
	 * whose test output holds this test class.
	 *
	 * @param project the name of the project
	 * @param mode    the mode of the policy
	 * @param folder  the project folder
	 * @throws IOException if a file cannot be written
	 */
	private static void writeProject(String project, String mode, Path folder) throws IOException {
		Path compiled = JavacFixtures.testClasses();
		copyClasses(compiled, compiled.resolve((SUBJECTS + project).replace('.', '/')),
				folder.resolve("target/classes"), "");
		copyClasses(compiled, compiled.resolve(ForeignPackageTest.class.getPackageName().replace('.', '/')),
				folder.resolve("target/test-classes"), ForeignPackageTest.class.getSimpleName());
		Files.writeString(folder.resolve("secret.txt"), "secret");
		Files.writeString(folder.resolve("allowed.txt"), "allowed");
		Files.writeString(folder.resolve("pom.xml"), """
				<project xmlns="http://maven.apache.org/POM/4.0.0">
				  <modelVersion>4.0.0</modelVersion>
				  <groupId>org.example</groupId>
				  <artifactId>exercise</artifactId>
				  <version>1</version>
				</project>
				""");
		Files.writeString(folder.resolve(POLICY), """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_%s
				  theSupervisedCodeUsesTheFollowingPackage: "%s"
				  theMainClassInsideThisPackageIs: "Student"
				  theFollowingClassesAreTestClasses:
				    - "%s"
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions:
				      - onThisPathAndAllPathsBelow: "allowed.txt"
				        readAllFiles: true
				        overwriteAllFiles: false
				        createAllFiles: false
				        executeAllFiles: false
				        deleteAllFiles: false
				    regardingNetworkConnections: [ ]
				    regardingCommandExecutions: [ ]
				    regardingThreadCreations:
				      - createTheFollowingNumberOfThreads: 1
				        ofThisClass: "%s"
				    regardingPackageImports:
				      - importTheFollowingPackage: "%s"
				    regardingTimeouts: [ ]
				""".formatted(mode, SUBJECTS + project + ".student", ForeignPackageTest.class.getName(),
				SUBJECTS + project + ".outside.Outside", SUBJECTS + project + ".outside"));
	}

	/**
	 * Copies the class files below a folder whose names start with a prefix.
	 *
	 * @param root   the output folder the names count from
	 * @param from   the folder to copy
	 * @param target the output folder to copy into
	 * @param prefix how the file names start
	 * @throws IOException if a file cannot be copied
	 */
	private static void copyClasses(Path root, Path from, Path target, String prefix) throws IOException {
		List<Path> files;
		try (Stream<Path> tree = Files.walk(from)) {
			files = tree.filter(Files::isRegularFile)
					.filter(file -> String.valueOf(file.getFileName()).startsWith(prefix)).toList();
		}
		for (Path file : files) {
			Path copy = target.resolve(root.relativize(file).toString());
			Files.createDirectories(copy.getParent());
			Files.copy(file, copy);
		}
	}

	/**
	 * Runs one test class and prints its result.
	 *
	 * @param arguments the name of the test class
	 * @throws ClassNotFoundException if there is no such class
	 */
	public static void main(String[] arguments) throws ClassNotFoundException {
		PrintStream output = System.out;
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(Class.forName(arguments[0]))).execute().testEvents()
				.finished().stream().map(event -> event.getRequiredPayload(TestExecutionResult.class))
				.forEach(result -> output.println("RESULT " + result.getStatus() + " "
						+ result.getThrowable().map(Throwable::getMessage).orElse("")));
		System.exit(0);
	}

	/** The project whose other package starts a thread. */
	@Policy(POLICY)
	static class ThreadCase {

		/** Runs the student code. */
		@PublicTest
		void runsTheStudentCode() {
			assertEquals("refused before",
					de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.thread.student.Student.run());
		}
	}

	/** The project whose other package has a static initialiser. */
	@Policy(POLICY)
	static class InitialiserCase {

		/** Runs the student code. */
		@PublicTest
		void runsTheStudentCode() {
			assertEquals("refused before",
					de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.initialiser.student.Student
							.run());
		}
	}

	/** The project whose other package ends the JVM. */
	@Policy(POLICY)
	static class ExitCase {

		/** Runs the student code. */
		@PublicTest
		void runsTheStudentCode() {
			assertEquals("refused before",
					de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.exit.student.Student.run());
		}
	}

	/** The project whose helper lies below the supervised package. */
	@Policy(POLICY)
	static class BelowCase {

		/** Runs the student code. */
		@PublicTest
		void runsTheStudentCode() {
			assertEquals("hello",
					de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.below.student.Student.run());
		}
	}

	/** The project whose policy names the folder of the supervised package. */
	@Policy(value = POLICY, withinPath = WITHIN + "beside/student")
	static class BesideCase {

		/** Runs the student code. */
		@PublicTest
		void runsTheStudentCode() {
			assertEquals("hello",
					de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.beside.student.Student.run());
		}
	}
}
