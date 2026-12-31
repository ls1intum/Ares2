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
import java.util.spi.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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

			import java.util.ArrayList;
			import java.util.List;
			import java.util.concurrent.CountDownLatch;
			import java.util.concurrent.ForkJoinPool;
			import java.util.concurrent.ForkJoinWorkerThread;
			import java.util.concurrent.TimeUnit;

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
			    public static void workersAtOnce(int number) throws InterruptedException {
			        CountDownLatch all = new CountDownLatch(1);
			        List<Worker> started = new ArrayList<>();
			        try {
			            for (int index = 0; index < number; index++) {
			                Worker worker = new Worker(all);
			                worker.start();
			                started.add(worker);
			            }
			        } finally {
			            all.countDown();
			            for (Worker worker : started) {
			                worker.join();
			            }
			        }
			    }
			    public static final class Worker extends ForkJoinWorkerThread {
			        private static final ForkJoinPool POOL = new ForkJoinPool(2, ForkJoinPool.defaultForkJoinWorkerThreadFactory,
			                null, false, 0, 2, 0, null, 1, TimeUnit.MILLISECONDS);
			        private final CountDownLatch all;
			        Worker(CountDownLatch all) {
			            super(POOL);
			            this.all = all;
			        }
			        @Override
			        protected void onStart() {
			            try {
			                all.await();
			            } catch (InterruptedException interrupted) {
			                return;
			            }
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
			    @Nested @TestMethodOrder(MethodOrderer.MethodName.class) class Pool {
			        @Test void poolFirst() throws Exception { Main.workersAtOnce(1); }
			        @Test void poolSecond() throws Exception { Main.workersAtOnce(2); }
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
			    private static final java.io.PrintStream CONSOLE = System.out;
			    public static void main(String[] arguments) throws Exception {
			        try (LauncherSession session = LauncherFactory.openSession()) {
			            String earlier = System.getProperty("earlier.setting");
			            if (earlier != null) {
			                runRequest(session.getLauncher(), arguments[0], earlier);
			            }
			            runRequest(session.getLauncher(), arguments[0],
			                    java.util.Arrays.copyOfRange(arguments, 1, arguments.length));
			        } catch (RuntimeException refused) {
			            CONSOLE.println("SESSION_REFUSED " + refused.getMessage());
			        }
			        if (System.getProperty("stays.after") != null) {
			            printAllowances();
			            Thread.sleep(60_000);
			        }
			    }
			    private static void runRequest(Launcher launcher, String tests, String... settings) {
			        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
			                .selectors(DiscoverySelectors.selectClass(tests));
			        for (String each : settings) {
			            String[] setting = each.split("=", 2);
			            request.configurationParameter(setting[0], setting[1]);
			        }
			        try {
			            TestExecutionListener printer = new TestExecutionListener() {
			                @Override public void testPlanExecutionStarted(org.junit.platform.launcher.TestPlan plan) {
			                    if (Boolean.getBoolean("opens.another")) {
			                        for (int opener = 0; opener < 4; opener++) {
			                            Thread again = new Thread(() -> { while (true) { LauncherFactory.openSession(); } });
			                            again.setDaemon(true);
			                            again.start();
			                        }
			                    }
			                }
			                @Override public void executionFinished(TestIdentifier test, TestExecutionResult result) {
			                    print(test, result.getStatus() + " " + result.getThrowable().map(Throwable::getMessage)
			                            .map(text -> text.lines().findFirst().orElse("")).orElse(""));
			                }
			                @Override public void executionSkipped(TestIdentifier test, String reason) {
			                    print(test, "SKIPPED " + reason);
			                }
			            };
			            if (Boolean.getBoolean("runs.a.plan")) {
			                launcher.execute(launcher.discover(request.build()), printer);
			            } else {
			                launcher.execute(request.build(), printer);
			            }
			            CONSOLE.println("RUN_COMPLETE");
			        } catch (RuntimeException refused) {
			            CONSOLE.println("RUN_REFUSED " + refused.getMessage());
			        }
			    }
			    private static void printAllowances() throws Exception {
			        Class<?> settings = Class.forName(System.getProperty("stays.after") + ".ares.api.aop.java.JavaAOPTestCaseSettings");
			        for (java.lang.reflect.Field field : settings.getDeclaredFields()) {
			            if (field.getName().contains("Allowed") || field.getName().equals("THREAD_NUMBERS_OF_THE_POLICY")) {
			                field.setAccessible(true);
			                CONSOLE.println((field.get(null) == null ? "TAKEN " : "LEFT ") + field.getName());
			            }
			        }
			    }
			    private static synchronized void print(TestIdentifier test, String result) {
			        CONSOLE.println("RESULT " + test.getDisplayName().replace("()", "") + ": " + result);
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
	 * dynamic test of the same factory started the first. A pool does not carry the
	 * place of an earlier test's worker over.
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
				"RESULT dynamicSecond: FAILED Ares Security Error", "RESULT poolFirst: SUCCESSFUL",
				"RESULT poolSecond: FAILED Ares Security Error");
		assertThat(output.lines().filter(line -> line.contains(": FAILED"))).hasSize(4);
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
			"junit.jupiter.extensions.autodetection.include=example.Other",
			"junit.jupiter.extensions.autodetection.include=" })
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
		return runTests(BUILT.get(key), aop, refused ? "RefusedTest" : "ThreadsTest", List.of(), settings);
	}

	/**
	 * Every request is judged by its own settings, whichever came first, and a test
	 * plan found before is treated like a request.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void everyRequestIsJudgedByItsOwnSettings() throws Exception {
		run("ARCHUNIT", "INSTRUMENTATION", true, "");
		Path root = BUILT.get(String.join(" ", "ARCHUNIT", "INSTRUMENTATION", "true", ""));
		String off = "junit.jupiter.extensions.autodetection.enabled=false";
		String on = "junit.jupiter.extensions.autodetection.enabled=true";

		String offFirst = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of("-Dearlier.setting=" + off));
		String onFirst = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of("-Dearlier.setting=" + on), off);
		String planned = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of("-Druns.a.plan=true"));

		assertThat(offFirst).containsSubsequence("RUN_REFUSED ", "RESULT plain: FAILED ", "RUN_COMPLETE");
		assertThat(onFirst).containsSubsequence("RESULT plain: FAILED ", "RUN_COMPLETE", "RUN_REFUSED ");
		assertThat(planned).contains("RESULT plain: FAILED ", "RUN_COMPLETE");
		assertThat(offFirst + onFirst + planned).contains("classLoadingShouldNotBeAccessed")
				.doesNotContain("TEST_CODE_RAN");
	}

	/**
	 * While JUnit opens further sessions and checks the code again, the tests of
	 * the first one stay refused.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void aSecondSessionDoesNotLiftTheRefusal() throws Exception {
		run("ARCHUNIT", "INSTRUMENTATION", true, "");
		Path root = BUILT.get(String.join(" ", "ARCHUNIT", "INSTRUMENTATION", "true", ""));

		String output = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of("-Dopens.another=true"));

		assertThat(output).contains("RESULT plain: FAILED ", "RUN_COMPLETE").doesNotContain("TEST_CODE_RAN");
	}

	/**
	 * Another test engine could run tests the hook never sees, so refused code
	 * stops the whole run then.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void anotherEngineLetsRefusedCodeStopTheRun() throws Exception {
		run("ARCHUNIT", "INSTRUMENTATION", true, "");
		Path root = BUILT.get(String.join(" ", "ARCHUNIT", "INSTRUMENTATION", "true", ""));
		Path services = Files.createDirectories(root.resolve("engine/META-INF/services"));
		Path engine = Files.createDirectories(root.resolve("engine-source"));
		PrecompileGuardTest.write(engine, "other.Engine",
				"""
						package other;
						import org.junit.platform.engine.*;
						import org.junit.platform.engine.support.descriptor.EngineDescriptor;
						public class Engine implements TestEngine {
						    @Override public String getId() { return "other"; }
						    @Override public TestDescriptor discover(EngineDiscoveryRequest request, UniqueId id) { return new EngineDescriptor(id, "other"); }
						    @Override public void execute(ExecutionRequest request) { System.out.println("TEST_CODE_RAN"); }
						}
						""");
		ExerciseCompiler.compile(engine, root.resolve("engine"), jupiterOnly(), root.resolve("engine.log"));
		Files.writeString(services.resolve("org.junit.platform.engine.TestEngine"), "other.Engine");

		String output = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of());
		Files.delete(services.resolve("org.junit.platform.engine.TestEngine"));

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * Code of the tests that JUnit runs before the hook could refuse anything, such
	 * as an extension's own setup, lets refused code stop the whole run.
	 *
	 * @param annotations what stands before the test class
	 * @param members     what its body holds beside a test
	 * @param further     a further type the test class uses, possibly none
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "@ExtendWith(Early.class) | '' | ''",
			"@Composed | '' | @Retention(RetentionPolicy.RUNTIME) @ExtendWith(Early.class) @interface Composed { }",
			"'' | @RegisterExtension static final Extension FIELD = new Early(); | ''",
			"'' | @ExtendWith(Early.class) @Test void extended() { } | ''",
			"'' | @Test void parameter(@ExtendWith(Early.class) Object value) { } | ''",
			"'' | static { Early.ran(); } @TempDir static Path folder; | ''",
			"'' | static { Early.ran(); } @AutoClose static AutoCloseable resource = () -> { }; | ''",
			"@EnabledIf(\"de.tum.cit.aet.gate.Early#ran\") | '' | ''", "@DisplayNameGeneration(Early.class) | '' | ''",
			"'' | @Nested class Inner extends Base { @Test void inherited() { } } | @ExtendWith(Early.class) class Base { }" })
	void codeBeforeTheHookLetsRefusedCodeStopTheRun(String annotations, String members, String further)
			throws Exception {
		String output = runBeside("EarlyTest", """
				package de.tum.cit.aet.gate;
				import java.lang.annotation.*;
				import java.nio.file.Path;
				import org.junit.jupiter.api.*;
				import org.junit.jupiter.api.condition.EnabledIf;
				import org.junit.jupiter.api.extension.*;
				import org.junit.jupiter.api.io.TempDir;
				%s class EarlyTest {
				    %s
				    @Test void plain() { Early.ran(); }
				}
				class Early extends DisplayNameGenerator.Standard implements BeforeAllCallback {
				    static boolean ran() { System.out.println("TEST_CODE_RAN"); return true; }
				    @Override public void beforeAll(ExtensionContext context) { ran(); }
				    @Override public String generateDisplayNameForClass(Class<?> type) { ran(); return "named"; }
				}
				%s
				""".formatted(annotations, members, further), Map.of());

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * What JUnit itself brings, and what runs only after the hook, keeps the result
	 * of every test.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void whatJUnitBringsKeepsTheResultOfEveryTest() throws Exception {
		String output = runBeside("EarlyTest", """
				package de.tum.cit.aet.gate;
				import java.nio.file.Path;
				import org.junit.jupiter.api.*;
				import org.junit.jupiter.api.condition.*;
				import org.junit.jupiter.api.io.TempDir;
				@TestMethodOrder(MethodOrderer.MethodName.class)
				@DisplayNameGeneration(DisplayNameGenerator.Simple.class)
				@DisabledOnJre(JRE.JAVA_8)
				class EarlyTest {
				    @TempDir Path folder;
				    @Test @Timeout(5) void plain() { System.out.println("TEST_CODE_RAN"); }
				}
				""", Map.of());

		assertThat(output).contains("RESULT plain: FAILED ", "RUN_COMPLETE").doesNotContain("TEST_CODE_RAN");
	}

	/**
	 * An extension the instructor registers for all tests also runs before the hook
	 * could refuse a test.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void aRegisteredExtensionLetsRefusedCodeStopTheRun() throws Exception {
		String output = runBeside("Registered", """
				package de.tum.cit.aet.gate;
				import org.junit.jupiter.api.extension.*;
				public class Registered implements BeforeAllCallback {
				    @Override public void beforeAll(ExtensionContext context) { System.out.println("TEST_CODE_RAN"); }
				}
				""", Map.of("org.junit.jupiter.api.extension.Extension", EXERCISE + ".Registered"), "RefusedTest",
				"junit.jupiter.extensions.autodetection.include=*");

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * A JUnit setting that names a class of the exercise lets it run early too.
	 *
	 * @param settings the settings, separated by spaces
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@ValueSource(strings = { "junit.jupiter.displayname.generator.default=de.tum.cit.aet.gate.Named",
			"junit.jupiter.tempdir.deletion.strategy.default=de.tum.cit.aet.gate.Named",
			"junit.jupiter.execution.parallel.enabled=true junit.jupiter.execution.parallel.config.strategy=custom "
					+ "junit.jupiter.execution.parallel.config.custom.class=de.tum.cit.aet.gate.Named" })
	void aClassNamedInTheSettingsLetsRefusedCodeStopTheRun(String settings) throws Exception {
		String output = runBeside("Named",
				"""
						package de.tum.cit.aet.gate;
						import org.junit.jupiter.api.*;
						import org.junit.platform.engine.ConfigurationParameters;
						import org.junit.platform.engine.support.hierarchical.*;
						public class Named extends DisplayNameGenerator.Standard implements ParallelExecutionConfigurationStrategy {
						    public Named() { System.out.println("TEST_CODE_RAN"); }
						    @Override public ParallelExecutionConfiguration createConfiguration(ConfigurationParameters settings) {
						        return DefaultParallelExecutionConfigurationStrategy.FIXED.createConfiguration(settings);
						    }
						}
						""",
				Map.of(), "RefusedTest", settings.split(" "));

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * What a library brings counts as well: a base class, an annotation, and a test
	 * that lies in the library itself.
	 *
	 * @param tests the simple name of the test class to run
	 * @param test  a test class beside the library, possibly none
	 * @throws Exception if a step fails to start
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "OwnTest | public class OwnTest extends LibraryTest { }",
			"OwnTest | public class OwnTest extends LibraryBase { }",
			"OwnTest | @Composed public class OwnTest { @org.junit.jupiter.api.Test void plain() { } }",
			"LibraryTest | ''" })
	void aLibraryLetsRefusedCodeStopTheRun(String tests, String test) throws Exception {
		Path root = build("ARCHUNIT", "INSTRUMENTATION", true, "");
		Path sources = Files.createDirectories(root.resolve("library-source"));
		PrecompileGuardTest.write(sources, EXERCISE + ".LibraryTest", """
				package de.tum.cit.aet.gate;
				import org.junit.jupiter.api.*;
				import org.junit.jupiter.api.extension.*;
				public class LibraryTest {
				    @RegisterExtension static final Extension FIELD = new Early();
				    @Test void plain() { }
				}
				""");
		PrecompileGuardTest.write(sources, EXERCISE + ".LibraryBase", """
				package de.tum.cit.aet.gate;
				import org.junit.jupiter.api.*;
				import org.junit.jupiter.api.extension.*;
				public class LibraryBase {
				    @Nested @ExtendWith(Early.class) public class Inner { @Test void plain() { } }
				}
				""");
		PrecompileGuardTest.write(sources, EXERCISE + ".Early", """
				package de.tum.cit.aet.gate;
				import org.junit.jupiter.api.extension.*;
				public class Early implements BeforeAllCallback {
				    @Override public void beforeAll(ExtensionContext context) { System.out.println("TEST_CODE_RAN"); }
				}
				""");
		PrecompileGuardTest.write(sources, EXERCISE + ".Composed", """
				package de.tum.cit.aet.gate;
				import java.lang.annotation.*;
				@Retention(RetentionPolicy.RUNTIME) @org.junit.jupiter.api.extension.ExtendWith(Early.class)
				public @interface Composed { }
				""");
		Path classes = Files.createDirectories(root.resolve("library"));
		ExerciseCompiler.compile(sources, classes, jupiterOnly(), root.resolve("library.log"));
		assertThat(ToolProvider.findFirst("jar").orElseThrow().run(System.out, System.err, "--create", "--file",
				root.resolve("library.jar").toString(), "-C", classes.toString(), ".")).isZero();
		if (!test.isEmpty()) {
			Path own = Files.createDirectories(root.resolve("own-source"));
			PrecompileGuardTest.write(own, EXERCISE + "." + tests, "package " + EXERCISE + ";\n" + test);
			ExerciseCompiler.compile(own, Files.createDirectories(root.resolve("engine")),
					jupiterOnly() + File.pathSeparator + classes, root.resolve("own.log"));
		}

		String output = runTests(root, "INSTRUMENTATION", tests, List.of());

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * A hook generated without knowing the JUnit version cannot refuse a
	 * parameterised class before its arguments are made, so refused code stops the
	 * whole run.
	 *
	 * @throws Exception if a step fails to start
	 */
	@Test
	void aHookWithoutClassTemplatesLetsRefusedCodeStopTheRun() throws Exception {
		String behaviour = String.join("\n", "  theFollowingTestBehaviorIsConfigured:",
				"    regardingTheVisibilityAndScheduleOfTheTestCases:", "      testsNotListedHereAreHidden: false",
				"      theDeadlineIs: \"2000-01-01 00:00 Europe/Berlin\"",
				"      theFollowingTestsAreHidden: [ \"" + EXERCISE + ".RefusedTest#plain\" ]",
				"      theFollowingTestsArePublic: [ ]", "");
		Path root = build(tempDir, "", "ARCHUNIT", "INSTRUMENTATION", Map.of("Main", MAIN, "Reflective", REFLECTIVE),
				"RefusedTest", REFUSED_TESTS, behaviour);

		String output = runTests(root, "INSTRUMENTATION", "RefusedTest", List.of());

		assertThat(output).contains("_REFUSED ", "classLoadingShouldNotBeAccessed").doesNotContain("RESULT",
				"TEST_CODE_RAN");
	}

	/**
	 * Runs the refused exercise with a further class beside its tests.
	 *
	 * @param type     the simple name of the further class, a test class
	 * @param source   its source
	 * @param services the JUnit services to register, by interface
	 * @return what the run printed
	 * @throws Exception if a step fails
	 */
	private static String runBeside(String type, String source, Map<String, String> services) throws Exception {
		return runBeside(type, source, services, type);
	}

	/**
	 * Runs a test class of the refused exercise with a further class beside it.
	 *
	 * @param type     the simple name of the further class
	 * @param source   its source
	 * @param services the JUnit services to register, by interface
	 * @param tests    the simple name of the test class to run
	 * @param settings the JUnit settings of the run
	 * @return what the run printed
	 * @throws Exception if a step fails
	 */
	private static String runBeside(String type, String source, Map<String, String> services, String tests,
			String... settings) throws Exception {
		Path root = build("ARCHUNIT", "INSTRUMENTATION", true, "");
		Path sources = Files.createDirectories(root.resolve("engine-source"));
		PrecompileGuardTest.write(sources, EXERCISE + "." + type, source);
		ExerciseCompiler.compile(sources, Files.createDirectories(root.resolve("engine")), jupiterOnly(),
				root.resolve("engine.log"));
		Path registered = Files.createDirectories(root.resolve("engine/META-INF/services"));
		for (Map.Entry<String, String> service : services.entrySet()) {
			Files.writeString(registered.resolve(service.getKey()), service.getValue());
		}
		return runTests(root, "INSTRUMENTATION", tests, List.of(), settings);
	}

	/**
	 * Runs one test class of a built exercise in a JVM of its own.
	 *
	 * @param root       the folder of the exercise
	 * @param aop        the runtime checks
	 * @param tests      the simple name of the test class
	 * @param jvmOptions further options of the JVM
	 * @param settings   the JUnit settings of the run
	 * @return the exit code, then what the run printed
	 * @throws Exception if the JVM does not start or end
	 */
	static String runTests(Path root, String aop, String tests, List<String> jvmOptions, String... settings)
			throws Exception {
		Path project = root.resolve("project");
		List<String> command = new ArrayList<>(
				List.of(PrecompileGuardTest.java(), "-Duser.language=" + Locale.getDefault().getLanguage(),
						"-Duser.country=" + Locale.getDefault().getCountry()));
		command.addAll(jvmOptions);
		if ("INSTRUMENTATION".equals(aop)) {
			command.add("-javaagent:" + root.resolve("agent.jar"));
		}
		command.addAll(List.of("--add-opens", "java.base/java.lang=ALL-UNNAMED", "--add-opens",
				"java.base/java.io=ALL-UNNAMED", "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED", "-cp",
				String.join(File.pathSeparator, project.resolve("target/classes").toString(),
						root.resolve("compiled").toString(), project.resolve("src/test/resources").toString(),
						root.resolve("engine").toString(), root.resolve("library.jar").toString(), jupiterOnly()),
				"launcher.RunTests", EXERCISE + "." + tests));
		command.addAll(Arrays.asList(settings));
		return PrecompileGuardTest.start(command, project, Files.createTempFile(root, "run", ".log"));
	}

	/**
	 * The library archives without other test engines, as an exercise has them.
	 *
	 * @return the archives, joined as a class path
	 */
	private static String jupiterOnly() {
		return String.join(File.pathSeparator, Arrays
				.stream(PrecompileGuardTest.libraries().split(File.pathSeparator)).filter(library -> !Path.of(library)
						.getFileName().toString().matches("(junit-vintage|junit-platform-suite|archunit-junit).*"))
				.toList());
	}

	/**
	 * Builds the exercise of this class.
	 *
	 * @param analysis  the static checks
	 * @param aop       the runtime checks
	 * @param refused   whether the student's code breaks a static rule
	 * @param behaviour the policy lines on the test behaviour, possibly none
	 * @return the folder of the exercise
	 * @throws Exception if a step fails
	 */
	private static Path build(String analysis, String aop, boolean refused, String behaviour) throws Exception {
		return build(tempDir, analysis, aop,
				refused ? Map.of("Main", MAIN, "Reflective", REFLECTIVE) : Map.of("Main", MAIN),
				refused ? "RefusedTest" : "ThreadsTest", refused ? REFUSED_TESTS : THREAD_TESTS, behaviour);
	}

	/**
	 * Generates and compiles an exercise with the documented JUnit version, weaving
	 * its student classes for AspectJ and packing the agent for instrumentation.
	 *
	 * @param folder    where to put it
	 * @param analysis  the static checks
	 * @param aop       the runtime checks
	 * @param student   the student's classes, by simple name
	 * @param tests     the simple name of the test class
	 * @param source    the source of the test class
	 * @param behaviour the policy lines on the test behaviour, possibly none
	 * @return the folder of the exercise
	 * @throws Exception if a step fails
	 */
	static Path build(Path folder, String analysis, String aop, Map<String, String> student, String tests,
			String source, String behaviour) throws Exception {
		return build(folder, "<version>6.1.3</version>", analysis, aop, student, tests, source, behaviour);
	}

	/**
	 * Generates and compiles an exercise whose build file names the given JUnit
	 * version.
	 *
	 * @param folder       where to put it
	 * @param junitVersion the element naming the version, possibly none
	 * @param analysis     the static checks
	 * @param aop          the runtime checks
	 * @param student      the student's classes, by simple name
	 * @param tests        the simple name of the test class
	 * @param source       the source of the test class
	 * @param behaviour    the policy lines on the test behaviour, possibly none
	 * @return the folder of the exercise
	 * @throws Exception if a step fails
	 */
	private static Path build(Path folder, String junitVersion, String analysis, String aop,
			Map<String, String> student, String tests, String source, String behaviour) throws Exception {
		Path root = Files.createTempDirectory(folder, "exercise");
		Path project = Files.createDirectories(root.resolve("project"));
		Files.writeString(project.resolve("pom.xml"),
				"<project><properties><maven.compiler.release>17</maven.compiler.release></properties>"
						+ "<dependency><artifactId>junit-jupiter</artifactId>" + junitVersion
						+ "</dependency></project>");
		Path mainSources = project.resolve("src/main/java");
		for (Map.Entry<String, String> type : student.entrySet()) {
			PrecompileGuardTest.write(mainSources, EXERCISE + "." + type.getKey(), type.getValue());
		}
		Path studentClasses = Files.createDirectories(project.resolve("target/classes"));
		String libraries = PrecompileGuardTest.libraries();
		boolean woven = "ASPECTJ".equals(aop);
		if (!woven) {
			ExerciseCompiler.compile(mainSources, studentClasses, libraries, root.resolve("ajc-classes.log"));
		}
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		PrecompileGuardTest.write(testSources, EXERCISE + "." + tests, source);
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
	 * A policy that allows one thread of the student's task class and the package
	 * of interruptible channels.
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
				"        ofThisClass: \"" + EXERCISE + ".Main$Task\"", "      - createTheFollowingNumberOfThreads: 1",
				"        ofThisClass: \"" + EXERCISE + ".Main$Worker\"", "    regardingPackageImports:",
				"      - importTheFollowingPackage: \"java.nio.channels.spi\"",
				"      - importTheFollowingPackage: \"java.util.concurrent\"",
				"      - importTheFollowingPackage: \"java.util\"", "    regardingTimeouts: [ ]", "");
	}
}
