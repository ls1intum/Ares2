package de.tum.cit.ase.ares.integration.precompile;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Runs whole precompile exercises whose policy sets no test behaviour: each
 * test gets the policy's thread numbers of its own, and refused student code
 * lets every test fail with the reason while none of them runs.
 */
class PrecompileTestGateTest {

	/** The package of the made-up exercises. */
	private static final String EXERCISE = "de.tum.cit.aet.gate";

	/** The student's code: starts threads of the one class the policy allows. */
	private static final String MAIN = """
			package de.tum.cit.aet.gate;

			public class Main {
			    public static final class Task implements Runnable {
			        @Override
			        public void run() {
			        }
			    }
			    public static void threads(int number) {
			        try {
			            for (int index = 0; index < number; index++) {
			                Thread thread = new Thread(new Task());
			                thread.start();
			                thread.join();
			            }
			        } catch (InterruptedException interrupted) {
			            throw new IllegalStateException(interrupted);
			        }
			    }
			}
			""";

	/** Student code that loads a class by name, which the policy forbids. */
	private static final String REFLECTIVE = """
			package de.tum.cit.aet.gate;

			public class Reflective {
			    public Object load() throws Exception {
			        return Class.forName("de.tum.cit.aet.gate.Main");
			    }
			}
			""";

	/** Tests that use the one permitted thread in every kind of test. */
	private static final String THREAD_TESTS = """
			package de.tum.cit.aet.gate;

			import java.util.stream.Stream;
			import org.junit.jupiter.api.*;
			import org.junit.jupiter.params.ParameterizedTest;
			import org.junit.jupiter.params.provider.MethodSource;

			class ThreadsTest {
			    @BeforeAll static void beforeAll() { Main.threads(1); }
			    @AfterAll static void afterAll() { Main.threads(1); }
			    @Test void first() { Main.threads(1); }
			    @Test void second() { Main.threads(1); }
			    @Test void tooMany() { Main.threads(2); }
			    @RepeatedTest(2) void repeated() { Main.threads(1); }
			    @ParameterizedTest @MethodSource("numbers") void parameterised(int number) { Main.threads(number); }
			    static Stream<Integer> numbers() { Main.threads(1); return Stream.of(1, 1); }
			    @TestFactory Stream<DynamicTest> factory() {
			        return Stream.of("dynamicFirst", "dynamicSecond")
			                .map(name -> DynamicTest.dynamicTest(name, () -> Main.threads(1)));
			    }
			    @Nested class Inner {
			        @Test void nested() { Main.threads(1); }
			    }
			    @Nested class WithSetup {
			        @BeforeEach void setUp() { Main.threads(1); }
			        @Test void sharesWithItsSetup() { Main.threads(1); }
			    }
			    @Nested @TestInstance(TestInstance.Lifecycle.PER_CLASS) class Shared {
			        @Test void sharedFirst() { Main.threads(1); }
			        @Test void sharedSecond() { Main.threads(1); }
			    }
			}
			""";

	/** Tests of every kind that print a line as soon as any of their code runs. */
	private static final String REFUSED_TESTS = """
			package de.tum.cit.aet.gate;

			import java.util.stream.Stream;
			import org.junit.jupiter.api.*;
			import org.junit.jupiter.params.ParameterizedClass;
			import org.junit.jupiter.params.ParameterizedTest;
			import org.junit.jupiter.params.provider.MethodSource;

			class RefusedTest {
			    RefusedTest() { ran(); }
			    static void ran() { System.out.println("TEST_CODE_RAN " + new Throwable().getStackTrace()[1]); }
			    @BeforeAll static void beforeAll() { ran(); }
			    @AfterAll static void afterAll() { ran(); }
			    @BeforeEach void beforeEach() { ran(); }
			    @AfterEach void afterEach() { ran(); }
			    @Test void plain() { ran(); }
			    @Test @Disabled("not yet") void disabled() { ran(); }
			    @RepeatedTest(2) void repeated() { ran(); }
			    @ParameterizedTest @MethodSource("numbers") void parameterised(int number) { ran(); }
			    static Stream<Integer> numbers() { ran(); return Stream.of(1, 2); }
			    @TestFactory Stream<DynamicTest> factory() { ran(); return Stream.empty(); }
			    @Nested class Inner {
			        @Test void nested() { ran(); }
			    }
			    @Nested @TestInstance(TestInstance.Lifecycle.PER_CLASS) class Shared {
			        Shared() { ran(); }
			        @Test void shared() { ran(); }
			    }
			    @Nested @ParameterizedClass @MethodSource("de.tum.cit.aet.gate.RefusedTest#numbers") class Template {
			        Template(int number) { ran(); }
			        @Test void inTemplate() { ran(); }
			    }
			}
			""";

	/**
	 * Runs the class named first with the JUnit settings named after it, and prints
	 * how every test and container ended, or the error that stopped the run.
	 */
	private static final String LAUNCHER = """
			package launcher;

			import org.junit.platform.engine.TestExecutionResult;
			import org.junit.platform.engine.discovery.DiscoverySelectors;
			import org.junit.platform.launcher.*;
			import org.junit.platform.launcher.core.*;

			public final class RunTests {
			    public static void main(String[] arguments) {
			        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
			                .selectors(DiscoverySelectors.selectClass(arguments[0]));
			        for (int index = 1; index < arguments.length; index++) {
			            String[] setting = arguments[index].split("=", 2);
			            request.configurationParameter(setting[0], setting[1]);
			        }
			        try (LauncherSession session = LauncherFactory.openSession()) {
			            session.getLauncher().execute(request.build(), new TestExecutionListener() {
			                @Override public void executionFinished(TestIdentifier test, TestExecutionResult result) {
			                    print(test, result.getStatus() + " " + result.getThrowable().map(Throwable::getMessage)
			                            .map(text -> text.lines().findFirst().orElse("")).orElse(""));
			                }
			                @Override public void executionSkipped(TestIdentifier test, String reason) {
			                    print(test, "SKIPPED " + reason);
			                }
			            });
			            System.out.println("RUN_COMPLETE");
			        } catch (RuntimeException refused) {
			            System.out.println("RUN_REFUSED " + refused.getMessage());
			        }
			    }
			    private static synchronized void print(TestIdentifier test, String result) {
			        System.out.println("RESULT " + test.getDisplayName().replace("()", "") + ": " + result);
			    }
			}
			""";

	/** The folder of every built exercise, by its parts. */
	private static final Map<String, Path> BUILT = new ConcurrentHashMap<>();

	/** Holds the built exercises. */
	@TempDir
	static Path tempDir;

	/**
	 * Every test, repetition, argument set and class phase may start one thread; a
	 * second one in the same test is refused, also when its setup or an earlier
	 * dynamic test of the same factory started the first.
	 *
	 * @param analysis the static checks
	 * @param aop      the runtime checks
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "ARCHUNIT, INSTRUMENTATION", "WALA, ASPECTJ" })
	void everyTestHasItsOwnThreadNumbers(String analysis, String aop) throws Exception {
		String output = run(analysis, aop, false, "");

		assertThat(output).contains("RUN_COMPLETE", "RESULT ThreadsTest: SUCCESSFUL", "RESULT first: SUCCESSFUL",
				"RESULT second: SUCCESSFUL", "RESULT repetition 1 of 2: SUCCESSFUL",
				"RESULT repetition 2 of 2: SUCCESSFUL", "RESULT nested: SUCCESSFUL", "RESULT sharedFirst: SUCCESSFUL",
				"RESULT sharedSecond: SUCCESSFUL", "RESULT dynamicFirst: SUCCESSFUL");
		assertThat(output).containsPattern("RESULT \\[1\\].*: SUCCESSFUL")
				.containsPattern("RESULT \\[2\\].*: SUCCESSFUL");
		assertThat(output).contains("RESULT tooMany: FAILED Ares Security Error",
				"RESULT sharesWithItsSetup: FAILED Ares Security Error",
				"RESULT dynamicSecond: FAILED Ares Security Error");
		assertThat(output.lines().filter(line -> line.contains(": FAILED"))).hasSize(3);
	}

	/**
	 * With JUnit running tests in parallel nothing is renewed, since the tests of
	 * the moment share the numbers: one thread is all the whole run gets.
	 *
	 * @param analysis the static checks
	 * @param aop      the runtime checks
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "ARCHUNIT, INSTRUMENTATION", "WALA, ASPECTJ" })
	void parallelTestsShareOneSetOfThreadNumbers(String analysis, String aop) throws Exception {
		String output = run(analysis, aop, false, "", "junit.jupiter.execution.parallel.enabled=true",
				"junit.jupiter.execution.parallel.mode.default=concurrent");

		assertThat(output).contains("RUN_COMPLETE", "RESULT first: FAILED Ares Security Error",
				"RESULT second: FAILED Ares Security Error");
	}

	/**
	 * Refused code lets every test fail by itself with the reason, a disabled one
	 * stays skipped, and nothing of the test class runs.
	 *
	 * @param analysis the static checks
	 * @param aop      the runtime checks
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "ARCHUNIT, INSTRUMENTATION", "WALA, ASPECTJ" })
	void refusedCodeFailsEveryTestAlone(String analysis, String aop) throws Exception {
		String output = run(analysis, aop, true, "");

		assertThat(output).contains("RUN_COMPLETE", "RESULT RefusedTest: SUCCESSFUL").doesNotContain("TEST_CODE_RAN");
		String reason = Messages
				.localized("security.precompile.guard.check.failed", "classLoadingShouldNotBeAccessed", "").strip();
		for (String test : List.of("plain", "repeated", "parameterised(int)", "factory", "nested", "Shared",
				"Template")) {
			assertThat(output).contains("RESULT " + test + ": FAILED " + reason);
		}
		assertThat(output).containsPattern("RESULT disabled: (SKIPPED|ABORTED) not yet");
	}

	/**
	 * A hidden test of a refused exercise shows only its fixed text, and before the
	 * deadline only the deadline.
	 *
	 * @param deadline the deadline
	 * @param key      the key of the expected message
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "2000-01-01 00:00 Europe/Berlin, test_guard.hidden_test_failed",
			"2999-01-01 00:00 Europe/Berlin, test_guard.hidden_test_before_deadline_message" })
	void aHiddenTestOfRefusedCodeKeepsItsFixedText(String deadline, String key) throws Exception {
		String behaviour = String.join("\n", "  theFollowingTestBehaviorIsConfigured:",
				"    regardingTheVisibilityAndScheduleOfTheTestCases:", "      testsNotListedHereAreHidden: false",
				"      theDeadlineIs: \"" + deadline + "\"",
				"      theFollowingTestsAreHidden: [ \"" + EXERCISE + ".RefusedTest#plain\" ]",
				"      theFollowingTestsArePublic: [ ]", "");
		String output = run("ARCHUNIT", "INSTRUMENTATION", true, behaviour);

		String shown = output.lines().filter(line -> line.startsWith("RESULT plain: ")).findFirst().orElseThrow();
		assertThat(shown).startsWith("RESULT plain: FAILED " + Messages.localized(key, "@").split("@")[0].strip())
				.doesNotContain("classLoadingShouldNotBeAccessed");
		assertThat(output).contains("RESULT nested: FAILED ").contains("classLoadingShouldNotBeAccessed")
				.doesNotContain("TEST_CODE_RAN");
	}

	/**
	 * Where a run's settings keep the generated hook from loading, refused code
	 * stops the whole run instead, before any test.
	 *
	 * @param setting the JUnit setting
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource({ "junit.jupiter.extensions.autodetection.enabled=false",
			"junit.jupiter.extensions.autodetection.exclude=*",
			"junit.jupiter.extensions.autodetection.include=example.Other" })
	void withoutTheHookRefusedCodeStopsTheRun(String setting) throws Exception {
		String output = run("ARCHUNIT", "INSTRUMENTATION", true, "", setting);

		assertThat(output).contains("RUN_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * Builds an exercise unless it was built before, and runs its tests in a JVM of
	 * its own.
	 *
	 * @param analysis  the static checks
	 * @param aop       the runtime checks
	 * @param refused   whether the student's code breaks a static rule
	 * @param behaviour the policy lines on the test behaviour, possibly none
	 * @param settings  the JUnit settings of the run
	 * @return what the run printed
	 * @throws Exception if a step fails
	 */
	private static String run(String analysis, String aop, boolean refused, String behaviour, String... settings)
			throws Exception {
		String key = String.join(" ", analysis, aop, String.valueOf(refused), behaviour);
		if (!BUILT.containsKey(key)) {
			BUILT.put(key, build(analysis, aop, refused, behaviour));
		}
		Path root = BUILT.get(key);
		Path project = root.resolve("project");
		List<String> command = new ArrayList<>(
				List.of(PrecompileGuardTest.java(), "-Duser.language=" + Locale.getDefault().getLanguage(),
						"-Duser.country=" + Locale.getDefault().getCountry()));
		if ("INSTRUMENTATION".equals(aop)) {
			command.add("-javaagent:" + root.resolve("agent.jar"));
		}
		command.addAll(List.of("--add-opens", "java.base/java.lang=ALL-UNNAMED", "--add-opens",
				"java.base/java.io=ALL-UNNAMED", "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED", "-cp",
				String.join(File.pathSeparator, project.resolve("target/classes").toString(),
						root.resolve("compiled").toString(), project.resolve("src/test/resources").toString(),
						jupiterOnly()),
				"launcher.RunTests", EXERCISE + (refused ? ".RefusedTest" : ".ThreadsTest")));
		command.addAll(Arrays.asList(settings));
		return PrecompileGuardTest.start(command, project, Files.createTempFile(root, "run", ".log"));
	}

	/**
	 * The library archives without other test engines, as an exercise has them.
	 *
	 * @return the archives, joined as a class path
	 */
	private static String jupiterOnly() {
		return String
				.join(File.pathSeparator,
						Arrays.stream(PrecompileGuardTest.libraries().split(File.pathSeparator))
								.filter(library -> !Path.of(library).getFileName().toString()
										.matches("(jqwik|junit-vintage|junit-platform-suite|archunit-junit).*"))
								.toList());
	}

	/**
	 * Generates and compiles an exercise with the documented JUnit version, weaving
	 * its student classes for AspectJ and packing the agent for instrumentation.
	 *
	 * @param analysis  the static checks
	 * @param aop       the runtime checks
	 * @param refused   whether the student's code breaks a static rule
	 * @param behaviour the policy lines on the test behaviour, possibly none
	 * @return the folder of the exercise
	 * @throws Exception if a step fails
	 */
	private static Path build(String analysis, String aop, boolean refused, String behaviour) throws Exception {
		Path root = Files.createTempDirectory(tempDir, "exercise");
		Path project = Files.createDirectories(root.resolve("project"));
		Files.writeString(project.resolve("pom.xml"),
				"<project><properties><maven.compiler.release>17</maven.compiler.release></properties>"
						+ "<dependency><artifactId>junit-jupiter</artifactId><version>6.1.3</version></dependency></project>");
		Path mainSources = project.resolve("src/main/java");
		PrecompileGuardTest.write(mainSources, EXERCISE + ".Main", MAIN);
		if (refused) {
			PrecompileGuardTest.write(mainSources, EXERCISE + ".Reflective", REFLECTIVE);
		}
		Path studentClasses = Files.createDirectories(project.resolve("target/classes"));
		String libraries = PrecompileGuardTest.libraries();
		boolean woven = "ASPECTJ".equals(aop);
		if (!woven) {
			ExerciseCompiler.compile(mainSources, studentClasses, libraries, root.resolve("ajc-classes.log"));
		}
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		String tests = refused ? "RefusedTest" : "ThreadsTest";
		PrecompileGuardTest.write(testSources, EXERCISE + "." + tests, refused ? REFUSED_TESTS : THREAD_TESTS);
		Path stubs = Files.createDirectories(root.resolve("stubs"));
		ExerciseCompiler.compile(mainSources, stubs, libraries, root.resolve("ajc-stubs.log"));
		ExerciseCompiler.compile(testSources, Files.createDirectories(project.resolve("target/test-classes")),
				libraries + File.pathSeparator + stubs, root.resolve("ajc-tests.log"));
		Path policy = Files.writeString(root.resolve("policy.yaml"),
				policy(analysis, aop, tests, behaviour.isEmpty() ? 1 : 2) + behaviour);
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
				.createTestCases().writeTestCases(testSources);
		PrecompileGuardTest.write(testSources, "launcher.RunTests", LAUNCHER);
		Path compiled = Files.createDirectories(root.resolve("compiled"));
		ExerciseCompiler.compile(testSources, compiled, libraries + File.pathSeparator + stubs,
				root.resolve("ajc-compiled.log"));
		PrecompileGuardTest.copyTemplates(testSources, compiled);
		if (woven) {
			PrecompileGuardTest.compileWithAjc(studentClasses, libraries + File.pathSeparator + compiled,
					List.of("-aspectpath", compiled.toString(), "-sourceroots", mainSources.toString()), root);
		} else {
			PrecompileGuardTest.agentJar(testSources, compiled, root.resolve("agent.jar"), EXERCISE);
		}
		return root;
	}

	/**
	 * A policy that allows one thread of the student's task class and nothing else.
	 *
	 * @param analysis the static checks
	 * @param aop      the runtime checks
	 * @param tests    the simple name of the test class
	 * @param version  the version of the policy format
	 * @return the policy text
	 */
	private static String policy(String analysis, String aop, String tests, int version) {
		return String.join("\n", "thisPolicyFileCompliesToThePolicyVersion: " + version, "regardingTheSupervisedCode:",
				"  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_" + analysis + "_AND_" + aop,
				"  theSupervisedCodeUsesTheFollowingPackage: \"" + EXERCISE + "\"",
				"  theMainClassInsideThisPackageIs: \"Main\"",
				"  theFollowingClassesAreTestClasses: [ \"" + EXERCISE + "." + tests + "\" ]",
				"  theFollowingResourceAccessesArePermitted:", "    regardingFileSystemInteractions: [ ]",
				"    regardingNetworkConnections: [ ]", "    regardingCommandExecutions: [ ]",
				"    regardingThreadCreations:", "      - createTheFollowingNumberOfThreads: 1",
				"        ofThisClass: \"" + EXERCISE + ".Main$Task\"", "    regardingPackageImports: [ ]",
				"    regardingTimeouts: [ ]", "");
	}
}
