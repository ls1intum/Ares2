package de.tum.cit.ase.ares.integration.precompile;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns;

/**
 * Runs the strict timeout a precompile run generates, end to end: nested JUnit
 * runs show every timed invocation stopping at the policy's limit, a worker
 * ignoring interruption halts its own JVM, and copying keeps the timeout's
 * thread exemption.
 * <p>
 * Tagged for the part of the core integration jobs in maven.yml whose tests
 * never activate a policy in their own JVM, since that slows every class loader
 * opened later.
 */
@Tag("core-shard-4")
class GeneratedStrictTimeoutTest {

	/** The generated JUnit interceptor's sentinel test. */
	private static final String JUPITER_SENTINEL = "de.tum.cit.ase.ares.generated.GeneratedStrictTimeoutSentinelTest";

	/** The policy's timeout, as the timeout message formats it. */
	private static final String LIMIT = "100 ms";

	/** The generated project, shared by every test of this class. */
	@TempDir
	static Path tempDir;

	/** The compiled generated code and fixtures. */
	private static Path compiled;

	/**
	 * A settings class with an hour's timeout, standing in for one a student
	 * replaced.
	 */
	private static Path shadowSettings;

	/**
	 * The generated hooks compiled with an hour's timeout, with the
	 * interrupted-caller probe, so only an interrupt can end that probe in time.
	 */
	private static Path compiledWithLongTimeout;

	/** The generated code nested runs load ahead of {@link #compiled}. */
	private static Path classes;

	/**
	 * Whether nested runs put {@link #shadowSettings} first on their class path.
	 */
	private static boolean shadowed;

	/** The project's test resources, holding the bundles and registrations. */
	private static Path resources;

	/**
	 * The include value the generator wrote into {@code junit-platform.properties}.
	 */
	private static String include;

	/**
	 * Generates the precompile output for a policy with a 100 ms strict timeout,
	 * then compiles it with the fixtures.
	 *
	 * @throws IOException if writing or compiling fails
	 */
	@BeforeAll
	static void generateAndCompile() throws IOException {
		Path policy = tempDir.resolve("SecurityPolicy.yaml");
		Files.writeString(policy, policyText("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ"));
		Path testSources = generate(tempDir, policy, "project", "<project/>");
		writeHiddenVisibilityFixture(testSources);
		resources = testSources.resolveSibling("resources");
		include = Files.readAllLines(resources.resolve("junit-platform.properties")).stream()
				.filter(line -> line.startsWith("junit.jupiter.extensions.autodetection.include="))
				.map(line -> line.substring(line.indexOf('=') + 1)).findFirst().orElseThrow();
		compiled = Files.createDirectories(tempDir.resolve("compiled"));
		Path fixtures = writeFixtures(tempDir.resolve("fixtures"));
		compile(compiled,
				List.of(testSources.resolve("de/tum/cit/ase/ares/generated"),
						testSources.resolve("com/example/ares/api/localization"), fixtures),
				testSources.resolve("com/example/ares/api/util/LruCache.java"));
		shadowSettings = Files.createDirectories(tempDir.resolve("shadow"));
		Path shadowSource = Files.createDirectories(tempDir.resolve("shadow-source/de/tum/cit/ase/ares/generated"))
				.resolve("GeneratedTestBehaviorSettings.java");
		String settings = Files
				.readString(testSources.resolve("de/tum/cit/ase/ares/generated/GeneratedTestBehaviorSettings.java"));
		String shadow = settings.replaceAll("THE_STRICT_TIMEOUT_NANOS = \\d+L;",
				"THE_STRICT_TIMEOUT_NANOS = 3600000000000L;");
		assertThat(shadow).as("the shadow settings class must differ from the generated one").isNotEqualTo(settings);
		Files.writeString(shadowSource, shadow);
		compile(shadowSettings, List.of(), shadowSource);
		compiledWithLongTimeout = compileWithLongTimeout(testSources, shadow,
				fixtures.resolve("com/example/fixtures/InterruptedCallerProbe.java"));
		classes = compiled;
	}

	/**
	 * Compiles a copy of the generated hooks whose settings carry an hour's
	 * timeout, together with one probe.
	 *
	 * @param testSources the generated project's test source root.
	 * @param settings    the settings source with an hour's timeout.
	 * @param probe       the probe's source.
	 * @return the output folder
	 * @throws IOException if copying or compiling fails
	 */
	private static Path compileWithLongTimeout(Path testSources, String settings, Path probe) throws IOException {
		Path generated = testSources.resolve("de/tum/cit/ase/ares/generated");
		Path copy = Files.createDirectories(tempDir.resolve("long-timeout-source/de/tum/cit/ase/ares/generated"));
		try (java.util.stream.Stream<Path> sources = Files.list(generated)) {
			for (Path source : sources.toList()) {
				Files.copy(source, copy.resolve(source.getFileName().toString()));
			}
		}
		Files.writeString(copy.resolve("GeneratedTestBehaviorSettings.java"), settings);
		Path output = Files.createDirectories(tempDir.resolve("compiled-long-timeout"));
		compile(output, List.of(copy, testSources.resolve("com/example/ares/api/localization")),
				testSources.resolve("com/example/ares/api/util/LruCache.java"), probe);
		return output;
	}

	/** Writes a test-only generated visibility hook for the timeout contract. */
	private static void writeHiddenVisibilityFixture(Path testSources) throws IOException {
		Path folder = Files.createDirectories(testSources.resolve("de/tum/cit/ase/ares/generated"));
		Files.writeString(folder.resolve("GeneratedHiddenTests.java"),
				"""
						package de.tum.cit.ase.ares.generated;

						public final class GeneratedHiddenTests implements org.junit.jupiter.api.extension.InvocationInterceptor {
							public static boolean isHiddenContext(org.junit.jupiter.api.extension.ExtensionContext context) {
								for (var current = context; current != null; current = current.getParent().orElse(null)) {
									if (current.getTestClass().isPresent()) {
										return current.getTestClass().orElseThrow().getSimpleName().startsWith("HiddenTimeout");
									}
								}
								return false;
							}
							@Override public void interceptTestMethod(Invocation<Void> invocation,
									org.junit.jupiter.api.extension.ReflectiveInvocationContext<java.lang.reflect.Method> method,
									org.junit.jupiter.api.extension.ExtensionContext context) throws Throwable {
								try { invocation.proceed(); } catch (Throwable failure) { throw new HiddenTestFailure(); }
							}
							public static final class HiddenTestFailure extends SecurityException {
								public HiddenTestFailure() {
									super("Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.");
									setStackTrace(new StackTraceElement[0]);
								}
							}
						}
						""");
	}

	/**
	 * Runs the real generator on a fresh project.
	 *
	 * @param base       the folder to create the project in.
	 * @param policy     the policy file.
	 * @param folder     the project's folder name.
	 * @param pomContent the project's {@code pom.xml}.
	 * @return the project's test source root
	 * @throws IOException if the project cannot be created
	 */
	static Path generate(Path base, Path policy, String folder, String pomContent) throws IOException {
		Path project = Files.createDirectory(base.resolve(folder));
		Files.writeString(project.resolve("pom.xml"), pomContent);
		Files.createDirectories(project.resolve("src/main/java"));
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		Files.createDirectories(project.resolve("target/classes"));
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
				.createTestCases().writeTestCases(testSources);
		return testSources;
	}

	/**
	 * A policy for the {@code com.example} exercise with a 100 ms timeout and a
	 * one-second grace period.
	 *
	 * @param configuration the programming-language configuration to name.
	 * @return the policy text
	 */
	static String policyText(String configuration) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 2
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: %s
				  theSupervisedCodeUsesTheFollowingPackage: "com.example"
				  theMainClassInsideThisPackageIs: "Main"
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheStrictTimeoutForTheTestCases:
				      theStrictTimeoutIs: "100 MILLISECONDS"
				      theGracePeriodIs: "1 SECONDS"
				""".formatted(configuration);
	}

	/**
	 * Every JUnit invocation kind the interceptor times stops at the limit with the
	 * localised timeout message, also a factory whose tests are produced lazily, in
	 * a nested container too or through a result with only a public
	 * {@code iterator()}. The run has its own deadline, interrupting the looping
	 * fixture, so a missed timeout fails promptly instead of hanging the build.
	 *
	 * @param fixture the fixture whose one timed invocation loops.
	 * @throws Exception if the run cannot be set up
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ConstructorFixture", "BeforeAllFixture", "BeforeEachFixture", "TestMethodFixture",
			"FactoryFixture", "LazyFactoryFixture", "IteratorFactoryFixture", "PackageIteratorFactoryFixture",
			"LazyContainerFixture", "TemplateFixture", "DynamicFixture", "AfterEachFixture", "AfterAllFixture" })
	void everyInvocationKindTimesOut(String fixture) throws Exception {
		EngineExecutionResults results = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
				java.time.Duration.ofSeconds(30), () -> runJupiter(fixture, Locale.ENGLISH),
				"the generated timeout did not stop the looping fixture");

		assertThat(failureMessages(results)).isNotEmpty().allMatch(timeoutMessage(Locale.ENGLISH)::equals);
	}

	/**
	 * A factory returning null keeps JUnit's own refusal of it, instead of failing
	 * inside the timeout's adapter.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aNullFactoryKeepsJUnitsRefusal() throws Exception {
		assertThat(failureMessages(runJupiter("NullFactoryFixture", Locale.ENGLISH))).singleElement().asString()
				.contains("must not return").doesNotContain("NullPointerException");
	}

	/**
	 * A hidden timeout keeps failed status and shows only the fixed hidden text,
	 * without the duration or worker stack.
	 */
	@Test
	void hiddenTimeoutHasNoDiagnosticText() throws Exception {
		EngineExecutionResults results = runJupiter("HiddenTimeoutFixture", Locale.ENGLISH);
		assertThat(results.testEvents().failed().count()).isEqualTo(1);
		assertThat(failureMessages(results)).containsExactly(HIDDEN_FAILURE);
	}

	/**
	 * The timeout and hidden interceptors show only the fixed hidden text in both
	 * registration orders.
	 */
	@Test
	void hiddenTimeoutHookOrdersStayOpaque() throws Exception {
		assertThat(failureMessages(GeneratedCodeRuns.runFresh(nestedRunClassPath(),
				"com.example.fixtures.HiddenTimeoutHiddenFirst", false, include, Locale.ENGLISH)))
						.containsExactly(HIDDEN_FAILURE);
		assertThat(failureMessages(GeneratedCodeRuns.runFresh(nestedRunClassPath(),
				"com.example.fixtures.HiddenTimeoutStrictFirst", false, include, Locale.ENGLISH)))
						.containsExactly(HIDDEN_FAILURE);
	}

	/** The fixed text of a failed hidden test, in English. */
	private static final String HIDDEN_FAILURE = "Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.";

	/**
	 * A timed-out test fails with a {@link SecurityException} carrying exactly the
	 * runtime timeout text, Ares prefix included.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void theTimeoutIsAPrefixedSecurityException() throws Exception {
		assertThat(runJupiter("TestMethodFixture", Locale.ENGLISH).testEvents().failed().stream()
				.map(event -> event.getPayload(TestExecutionResult.class).flatMap(TestExecutionResult::getThrowable)
						.orElse(null))).singleElement().isInstanceOf(SecurityException.class)
								.extracting(Throwable::getMessage).isEqualTo(timeoutMessage(Locale.ENGLISH)).asString()
								.startsWith("Ares Security Error (Reason: Student-Code; Stage: Execution): ");
	}

	/**
	 * The timeout message is localised: in German it is the German bundle's text.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void theTimeoutMessageIsLocalised() throws Exception {
		assertThat(failureMessages(runJupiter("TestMethodFixture", Locale.GERMAN)))
				.containsExactly(timeoutMessage(Locale.GERMAN));
	}

	/**
	 * The timeout message names a limit below one millisecond too, in microseconds
	 * and nanoseconds, instead of naming nothing.
	 *
	 * @param nanos    the limit in nanoseconds.
	 * @param expected the limit as the message names it.
	 * @throws Exception if the generated method cannot be called
	 */
	@ParameterizedTest
	@CsvSource({ "500000, 500 \u00b5s", "250, 250 ns", "1000500, 1 ms 500 ns", "2000003, 2 ms 3 ns",
			"1500, 1 \u00b5s 500 ns", "100000000, 100 ms" })
	void aLimitBelowOneMillisecondIsNamed(long nanos, String expected) throws Exception {
		try (URLClassLoader loader = new URLClassLoader(new URL[] { compiled.toUri().toURL() },
				GeneratedStrictTimeoutTest.class.getClassLoader())) {
			java.lang.reflect.Method format = Class
					.forName("de.tum.cit.ase.ares.generated.GeneratedStrictTimeout", false, loader)
					.getDeclaredMethod("format", java.time.Duration.class);
			format.setAccessible(true);
			assertThat(format.invoke(null, java.time.Duration.ofNanos(nanos))).isEqualTo(expected);
		}
	}

	/**
	 * A fast test, even a plain {@code @Test} without any Ares annotation, passes.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aFastTestPasses() throws Exception {
		EngineExecutionResults results = runJupiter("FastFixture", Locale.ENGLISH);

		assertThat(results.testEvents().succeeded().count()).isEqualTo(1);
		assertThat(results.allEvents().failed().count()).isZero();
	}

	/**
	 * An interrupted caller still halts when its worker ignores cancellation. The
	 * hooks here time out only after an hour, so the ordinary timeout cannot halt
	 * the probe within the five seconds allowed: only the interrupt can.
	 */
	@Test
	void interruptedCallerAppliesTerminationGrace() throws Exception {
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classPath = compiledWithLongTimeout + File.pathSeparator + System.getProperty("java.class.path");
		Process process = new ProcessBuilder(java, "-cp", classPath, "com.example.fixtures.InterruptedCallerProbe")
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		try {
			assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
			assertThat(process.exitValue()).isEqualTo(124);
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * A test that throws a timeout, an execution failure or an interruption of its
	 * own fails with that exception's own message, not as a policy timeout.
	 *
	 * @param fixture the fixture whose test throws immediately.
	 * @param message the message the test threw.
	 * @throws Exception if the run cannot be set up
	 */
	@ParameterizedTest
	@CsvSource({ "OwnTimeoutFixture, client timeout", "OwnExecutionFixture, own failure",
			"OwnInterruptedFixture, own interrupt" })
	void aTestsOwnExceptionIsReportedAsItself(String fixture, String message) throws Exception {
		assertThat(failureMessages(runJupiter(fixture, Locale.ENGLISH))).containsExactly(message);
	}

	/**
	 * The second use of a class whose initialiser failed keeps the JVM's own error
	 * as its cause, since the failure reporting knows a quoted refusal by it.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aLaterUseOfABrokenClassKeepsItsCause() throws Exception {
		Throwable failure = runJupiter("ReusedClassFixture", Locale.ENGLISH).testEvents().failed().stream().findFirst()
				.orElseThrow().getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow();

		assertThat(failure).isExactlyInstanceOf(NoClassDefFoundError.class);
		assertThat(failure.getCause()).isExactlyInstanceOf(ExceptionInInitializerError.class)
				.hasMessageContaining("quoted text");
	}

	/**
	 * A failed JUnit 4 or AssertJ assumption still skips a timed test.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aFailedJUnit4AssumptionStillSkipsATimedTest() throws Exception {
		EngineExecutionResults results = runJupiter("AssumptionFixture", Locale.ENGLISH);
		assertThat(results.testEvents().aborted().count()).isEqualTo(1);
		assertThat(results.testEvents().failed().count()).isZero();
	}

	/**
	 * A test's own interruption does not mark the waiting thread as interrupted.
	 */
	@Test
	void aTestsOwnInterruptionLeavesTheCallerUninterrupted() throws Exception {
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classPath = compiled + File.pathSeparator + System.getProperty("java.class.path");
		Process process = new ProcessBuilder(java, "-cp", classPath, "com.example.fixtures.OwnInterruptProbe")
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		try {
			assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
			assertThat(process.exitValue()).isZero();
		} finally {
			process.destroyForcibly();
		}
	}

	/** An interrupted caller keeps its interrupted flag after a worker stops. */
	@Test
	void interruptedCallerKeepsItsInterruptFlag() throws Exception {
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classPath = compiled + File.pathSeparator + System.getProperty("java.class.path");
		Process process = new ProcessBuilder(java, "-cp", classPath, "com.example.fixtures.InterruptStatusProbe")
				.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		try {
			assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
			assertThat(process.exitValue()).isZero();
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * The sentinel passes when the interceptor timed it.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void theSentinelPassesWithTheInterceptor() throws Exception {
		assertThat(GeneratedCodeRuns.runFresh(nestedRunClassPath(), JUPITER_SENTINEL, true, include, Locale.ENGLISH)
				.testEvents().succeeded().count()).isEqualTo(1);
	}

	/**
	 * The JUnit sentinel fails when JUnit does not load the interceptor.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void theSentinelFailsWithoutTheInterceptor() throws Exception {
		EngineExecutionResults results = GeneratedCodeRuns.runFresh(nestedRunClassPath(), JUPITER_SENTINEL, false,
				include, Locale.ENGLISH);

		GeneratedCodeRuns.assertInactiveHookFailure(results);
	}

	/**
	 * Replacing the generated settings class with an hour's timeout changes
	 * nothing: the interceptor carries the settings as compile-time constants.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aReplacedSettingsClassChangesNothing() throws Exception {
		shadowed = true;
		try {
			assertThat(failureMessages(runJupiter("TestMethodFixture", Locale.ENGLISH)))
					.containsExactly(timeoutMessage(Locale.ENGLISH));
		} finally {
			shadowed = false;
		}
	}

	/**
	 * The timeout message the copied bundle holds for a locale.
	 *
	 * @param locale the locale.
	 * @return the message for the 100 ms limit
	 */
	private static String timeoutMessage(Locale locale) {
		return String.format(GeneratedCodeRuns.bundle(locale).getString("timeout.failure_message"), LIMIT);
	}

	/**
	 * Reusing a class loader cannot make a sentinel pass after its hook is
	 * disabled.
	 *
	 * @throws Exception if either nested run cannot be set up
	 */
	@Test
	void theSentinelNeedsEvidenceFromItsOwnRun() throws Exception {
		try (URLClassLoader loader = new URLClassLoader(nestedRunClassPath(),
				Thread.currentThread().getContextClassLoader())) {
			assertThat(runIn(loader, JUPITER_SENTINEL, true, Locale.ENGLISH).testEvents().succeeded().count())
					.isEqualTo(1);

			EngineExecutionResults withoutExtension = runIn(loader, JUPITER_SENTINEL, false, Locale.ENGLISH);

			GeneratedCodeRuns.assertInactiveHookFailure(withoutExtension);
		}
	}

	/**
	 * Runs a fixture class through a nested JUnit Jupiter session.
	 *
	 * @param fixture the fixture's simple name.
	 * @param locale  the locale messages are shown in.
	 * @return the session's results
	 * @throws Exception if the run cannot be set up
	 */
	private static EngineExecutionResults runJupiter(String fixture, Locale locale) throws Exception {
		return GeneratedCodeRuns.runFresh(nestedRunClassPath(), "com.example.fixtures." + fixture, true, include,
				locale);
	}

	/**
	 * Runs a class using an existing loader, restoring the caller's locale and
	 * loader.
	 *
	 * @param loader        the loader shared by the nested runs
	 * @param className     the test class
	 * @param autodetection whether JUnit loads registered extensions
	 * @param locale        the locale for messages
	 * @return the run's results
	 * @throws Exception if the run cannot be set up
	 */
	private static EngineExecutionResults runIn(ClassLoader loader, String className, boolean autodetection,
			Locale locale) throws Exception {
		return GeneratedCodeRuns.runIn(loader, className, autodetection, include, locale);
	}

	/**
	 * The class path of a nested run: the generated code, the fixtures and the
	 * resources.
	 *
	 * @return the class path entries
	 * @throws IOException if a path cannot be turned into a URL
	 */
	private static URL[] nestedRunClassPath() throws IOException {
		List<URL> urls = new ArrayList<>();
		if (shadowed) {
			urls.add(shadowSettings.toUri().toURL());
		}
		for (Path root : List.of(classes, compiled, resources)) {
			urls.add(root.toUri().toURL());
		}
		return urls.toArray(URL[]::new);
	}

	/**
	 * The failure messages of every failed test and container of a run.
	 *
	 * @param results the run's results.
	 * @return the messages
	 */
	private static List<String> failureMessages(EngineExecutionResults results) {
		return GeneratedCodeRuns.failureMessages(results);
	}

	/**
	 * Writes the fixture tests: one per invocation kind, each looping in exactly
	 * that invocation until interrupted.
	 *
	 * @param root the folder to write them into.
	 * @return the folder
	 * @throws IOException if a file cannot be written
	 */
	private static Path writeFixtures(Path root) throws IOException {
		Path folder = Files.createDirectories(root.resolve("com/example/fixtures"));
		Files.writeString(folder.resolve("Loop.java"), """
				package com.example.fixtures;

				public final class Loop {
					public static int untilInterrupted() {
						while (!Thread.currentThread().isInterrupted()) {
							Thread.onSpinWait();
						}
						return 0;
					}
				}
				""");
		fixture(folder, "ConstructorFixture", "private final int value = Loop.untilInterrupted();",
				"@Test void test() {}");
		fixture(folder, "BeforeAllFixture", "@BeforeAll static void setUp() { Loop.untilInterrupted(); }",
				"@Test void test() {}");
		fixture(folder, "BeforeEachFixture", "@BeforeEach void setUp() { Loop.untilInterrupted(); }",
				"@Test void test() {}");
		fixture(folder, "TestMethodFixture", "", "@Test void loops() { Loop.untilInterrupted(); }");
		fixture(folder, "HiddenTimeoutFixture", "", "@Test void loops() { Loop.untilInterrupted(); }");
		fixture(folder, "HiddenTimeoutHiddenFirst", "",
				"@org.junit.jupiter.api.extension.ExtendWith({ de.tum.cit.ase.ares.generated.GeneratedHiddenTests.class, de.tum.cit.ase.ares.generated.GeneratedStrictTimeout.class }) @Test void loops() { Loop.untilInterrupted(); }");
		fixture(folder, "HiddenTimeoutStrictFirst", "",
				"@org.junit.jupiter.api.extension.ExtendWith({ de.tum.cit.ase.ares.generated.GeneratedStrictTimeout.class, de.tum.cit.ase.ares.generated.GeneratedHiddenTests.class }) @Test void loops() { Loop.untilInterrupted(); }");
		fixture(folder, "FactoryFixture", "",
				"@TestFactory java.util.List<DynamicTest> cases() { Loop.untilInterrupted(); return java.util.List.of(); }");
		fixture(folder, "LazyFactoryFixture", "",
				"@TestFactory java.util.stream.Stream<DynamicTest> cases() { return java.util.stream.Stream.generate(() -> DynamicTest.dynamicTest(\"case\", () -> { })).peek(test -> Loop.untilInterrupted()).limit(1); }");
		fixture(folder, "IteratorFactoryFixture",
				"public static final class Cases { public java.util.Iterator<DynamicTest> iterator() { return java.util.stream.Stream.generate(() -> DynamicTest.dynamicTest(\"case\", () -> { })).peek(test -> Loop.untilInterrupted()).limit(1).iterator(); } }",
				"@TestFactory Cases cases() { return new Cases(); }");
		fixture(folder, "PackageIteratorFactoryFixture",
				"public static final class Cases { java.util.Iterator<DynamicTest> iterator() { return java.util.stream.Stream.generate(() -> DynamicTest.dynamicTest(\"case\", () -> { })).peek(test -> Loop.untilInterrupted()).limit(1).iterator(); } }",
				"@TestFactory Cases cases() { return new Cases(); }");
		fixture(folder, "NullFactoryFixture", "", "@TestFactory java.util.List<DynamicTest> cases() { return null; }");
		fixture(folder, "LazyContainerFixture", "",
				"@TestFactory java.util.stream.Stream<DynamicNode> cases() { return java.util.stream.Stream.of(DynamicContainer.dynamicContainer(\"inner\", java.util.stream.Stream.generate(() -> DynamicTest.dynamicTest(\"case\", () -> { })).peek(test -> Loop.untilInterrupted()).limit(1))); }");
		fixture(folder, "TemplateFixture", "",
				"@org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(ints = { 1 }) void loops(int value) { Loop.untilInterrupted(); }");
		fixture(folder, "DynamicFixture", "",
				"@TestFactory java.util.List<DynamicTest> cases() { return java.util.List.of(DynamicTest.dynamicTest(\"case\", () -> Loop.untilInterrupted())); }");
		fixture(folder, "AfterEachFixture", "@AfterEach void tearDown() { Loop.untilInterrupted(); }",
				"@Test void test() {}");
		fixture(folder, "AfterAllFixture", "@AfterAll static void tearDown() { Loop.untilInterrupted(); }",
				"@Test void test() {}");
		fixture(folder, "AssumptionFixture", "",
				"@Test void skips() { org.junit.Assume.assumeTrue(\"not yet\", false); }");
		fixture(folder, "FastFixture", "", "@Test void fast() throws InterruptedException { Thread.sleep(10); }");
		fixture(folder, "ReusedClassFixture",
				"static class Broken { static int value = fail(); static int fail() { throw new IllegalStateException(\"quoted text\"); } }",
				"@Test void usesItTwice() { try { Broken.value++; } catch (ExceptionInInitializerError first) { Broken.value++; } }");
		fixture(folder, "OwnTimeoutFixture", "",
				"@Test void fails() throws Exception { throw new java.util.concurrent.TimeoutException(\"client timeout\"); }");
		fixture(folder, "OwnExecutionFixture", "",
				"@Test void fails() throws Exception { throw new java.util.concurrent.ExecutionException(\"own failure\", new IllegalStateException(\"inner\")); }");
		fixture(folder, "OwnInterruptedFixture", "",
				"@Test void fails() throws Exception { throw new InterruptedException(\"own interrupt\"); }");
		Files.writeString(folder.resolve("OwnInterruptProbe.java"), """
				package com.example.fixtures;
				import java.time.Duration;
				import de.tum.cit.ase.ares.generated.GeneratedStrictTimeout;
				public final class OwnInterruptProbe {
				%s
					public static void main(String[] args) {
						try {
							run(() -> {
								throw new InterruptedException("own interrupt");
							}, Duration.ofSeconds(1));
							System.exit(21);
						} catch (InterruptedException expected) {
							System.exit(Thread.currentThread().isInterrupted() ? 22 : 0);
						} catch (Throwable failure) {
							System.exit(23);
						}
					}
				}
				""".formatted(TIMEOUT_CALL));
		Files.writeString(folder.resolve("InterruptedCallerProbe.java"), """
				package com.example.fixtures;
				import java.time.Duration;
				import java.util.concurrent.CountDownLatch;
				import de.tum.cit.ase.ares.generated.GeneratedStrictTimeout;
				public final class InterruptedCallerProbe {
				%s
					public static void main(String[] args) throws Exception {
						CountDownLatch started = new CountDownLatch(1);
						Thread caller = new Thread(() -> {
							try {
								run(() -> {
									started.countDown();
									while (true) Thread.onSpinWait();
								}, Duration.ofSeconds(1));
							} catch (Throwable failure) {
								System.exit(20);
							}
						});
						caller.start();
						started.await();
						caller.interrupt();
						caller.join();
						System.exit(21);
					}
				}
				""".formatted(TIMEOUT_CALL));
		Files.writeString(folder.resolve("InterruptStatusProbe.java"), """
				package com.example.fixtures;
				import java.time.Duration;
				import de.tum.cit.ase.ares.generated.GeneratedStrictTimeout;
				public final class InterruptStatusProbe {
				%s
					public static void main(String[] args) {
						Thread.currentThread().interrupt();
						try {
							run(() -> {
								new java.util.concurrent.CountDownLatch(1).await();
								return 1;
							}, Duration.ofSeconds(1));
							System.exit(21);
						} catch (InterruptedException expected) {
							System.exit(Thread.currentThread().isInterrupted() ? 0 : 22);
						} catch (Throwable failure) {
							System.exit(23);
						}
					}
				}
				""".formatted(TIMEOUT_CALL));
		return root;
	}

	/**
	 * Calls the timeout's private worker method, as only the generated interceptors
	 * may, and rethrows what the action threw.
	 */
	private static final String TIMEOUT_CALL = """
			static Object run(GeneratedStrictTimeout.TimedAction<Object> action, Duration grace) throws Throwable {
				java.lang.reflect.Method method = GeneratedStrictTimeout.class.getDeclaredMethod("executeWithTimeout",
						GeneratedStrictTimeout.TimedAction.class, Duration.class, org.junit.jupiter.api.extension.ExtensionContext.class);
				method.setAccessible(true);
				try {
					return method.invoke(null, action, grace, null);
				} catch (java.lang.reflect.InvocationTargetException failure) {
					throw failure.getCause();
				}
			}
					""";

	/**
	 * Writes one JUnit fixture class.
	 *
	 * @param folder the fixtures' package folder.
	 * @param name   the class's simple name.
	 * @param setup  a member to declare first, or an empty string.
	 * @param test   the test member.
	 * @throws IOException if the file cannot be written
	 */
	private static void fixture(Path folder, String name, String setup, String test) throws IOException {
		Files.writeString(folder.resolve(name + ".java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.*;

				class %s {
					%s

					%s
				}
				""".formatted(name, setup, test));
	}

	/**
	 * Compiles every Java file below the given folders, plus single files, against
	 * this test run's own classpath.
	 *
	 * @param output      the folder to compile into.
	 * @param folders     folders whose Java files to compile.
	 * @param singleFiles further files to compile.
	 * @throws IOException if a folder cannot be listed or compiling fails
	 */
	static void compile(Path output, List<Path> folders, Path... singleFiles) throws IOException {
		GeneratedCodeRuns.compile(output, folders, singleFiles);
	}

	/** The exit code of a test process halted because a worker did not stop. */
	private static final int UNRESPONSIVE_EXIT_CODE = 124;

	/** Printed by the probe if the halt returned, which it must never do. */
	private static final String SURVIVED = "ares.probe.survived";

	/**
	 * Generates the strict timeout, compiles a probe whose timed work ignores
	 * interruption, and runs it in a separate JVM.
	 *
	 * @param tempRoot where the project is generated and compiled, in a folder of
	 *                 its own.
	 * @throws Exception if generating, compiling or starting the JVM fails
	 */
	@Test
	void anUnresponsiveWorkerHaltsTheTestProcess(@TempDir Path tempRoot) throws Exception {
		Path projectDir = Files.createDirectories(tempRoot.resolve("halt"));
		Path policy = projectDir.resolve("SecurityPolicy.yaml");
		String text = policyText("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
		String shortGrace = text.replace("theGracePeriodIs: \"1 SECONDS\"", "theGracePeriodIs: \"100 MILLISECONDS\"");
		assertThat(shortGrace).isNotEqualTo(text);
		Files.writeString(policy, shortGrace);
		Path testSources = generate(projectDir, policy, "project", "<project/>");
		Path compiled = Files.createDirectories(projectDir.resolve("compiled"));
		compile(compiled, List.of(testSources.resolve("de/tum/cit/ase/ares/generated"),
				testSources.resolve("com/example/ares/api/localization"), writeProbe(projectDir.resolve("probe"))),
				testSources.resolve("com/example/ares/api/util/LruCache.java"));
		String classPath = String.join(File.pathSeparator, compiled.toString(),
				testSources.resolveSibling("resources").toString(),
				System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
		Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
				classPath, "com.example.probe.HaltProbe").redirectErrorStream(true).start();
		try {
			java.util.concurrent.CompletableFuture<String> drained = GeneratedCodeRuns.drain(process);
			assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
			String output = drained.get(10, TimeUnit.SECONDS);

			assertThat(process.exitValue()).as(output).isEqualTo(UNRESPONSIVE_EXIT_CODE);
			assertThat(output).doesNotContain(SURVIVED);
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * Calls the timeout's private worker method, as only the generated interceptors
	 * may, and rethrows what the action threw.
	 */
	private static final String HELPER = """
			static Object run(GeneratedStrictTimeout.TimedAction<Object> action, Duration grace) throws Throwable {
				java.lang.reflect.Method method = GeneratedStrictTimeout.class.getDeclaredMethod("executeWithTimeout",
						GeneratedStrictTimeout.TimedAction.class, Duration.class, org.junit.jupiter.api.extension.ExtensionContext.class);
				method.setAccessible(true);
				try {
					return method.invoke(null, action, grace, null);
				} catch (java.lang.reflect.InvocationTargetException failure) {
					throw failure.getCause();
				}
			}
					""";

	/**
	 * Writes the probe: it times a loop that ignores interruption.
	 *
	 * @param root the folder to write it into.
	 * @return the folder
	 * @throws IOException if the file cannot be written
	 */
	private static Path writeProbe(Path root) throws IOException {
		Path folder = Files.createDirectories(root.resolve("com/example/probe"));
		Files.writeString(folder.resolve("HaltProbe.java"), """
				package com.example.probe;

				import java.time.Duration;

				import de.tum.cit.ase.ares.generated.GeneratedStrictTimeout;

				public final class HaltProbe {
				%s
					public static void main(String[] arguments) throws Throwable {
						try {
							run(() -> {
								while (true) {
									Thread.onSpinWait();
								}
							}, Duration.ofMillis(50));
						} finally {
							System.out.println("%s");
						}
					}
				}
				""".formatted(HELPER, SURVIVED));
		return root;
	}

	/**
	 * The copied thread advice still names the generated timeout under its real
	 * name, next to the rewritten {@code TimeoutUtils}.
	 *
	 * @param configuration the policy's programming-language configuration.
	 * @param advice        where the copied thread advice lands, below the test
	 *                      sources.
	 * @param tempRoot      where the project is generated, in a folder of its own.
	 * @throws Exception if generating fails
	 */
	@ParameterizedTest
	@CsvSource({
			"JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ, com/example/ares/api/aop/java/aspectj/adviceandpointcut/JavaAspectJThreadSystemAdviceDefinitions.aj",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION, com/example/ares/api/aop/java/instrumentation/advice/JavaInstrumentationAdviceThreadSystemToolbox.java" })
	void theGeneratedTimeoutsExemptionSurvivesCopying(String configuration, String advice, @TempDir Path tempRoot)
			throws Exception {
		Path projectDir = Files.createDirectories(tempRoot.resolve("copied-" + configuration));
		Path policy = projectDir.resolve("SecurityPolicy.yaml");
		Files.writeString(policy, policyText(configuration));

		Path testSources = generate(projectDir, policy, "project", "<project/>");
		String copied = Files.readString(testSources.resolve(advice));

		assertThat(copied).contains("\"de.tum.cit.\" + \"ase.ares.generated.GeneratedStrictTimeout\"")
				.contains("\"com.example.ares.api.internal.TimeoutUtils\"")
				.contains("+ \"ase.ares.generated.GeneratedFailureReporting\"")
				.doesNotContain("com.example.ares.generated.GeneratedStrictTimeout")
				.doesNotContain("com.example.ares.generated.GeneratedFailureReporting");
	}
}
