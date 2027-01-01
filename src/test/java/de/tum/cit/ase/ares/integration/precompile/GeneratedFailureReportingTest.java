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
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.Event;

import de.tum.cit.ase.ares.api.internal.SecurityViolationFeedbackTexts;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.PolicyValueValidator;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns;

/**
 * Runs the failure reporting a precompile run generates, end to end: the real
 * generator writes it into a project, the generated sources are compiled with
 * fixture tests, and nested JUnit runs show what a student would see.
 * <p>
 * Tagged for the part of the core integration jobs in maven.yml whose tests
 * never activate a policy in their own JVM, since that slows every class loader
 * opened later.
 */
@Tag("core-shard-4")
class GeneratedFailureReportingTest {

	/** The message the policy sets for a failing test. */
	private static final String POLICY_MESSAGE = "Ask your tutor.";

	/**
	 * What a student sees of the policy's message: the message alone, as Ares
	 * reports it outside Precompile.
	 */
	private static final String SHOWN_POLICY_MESSAGE = POLICY_MESSAGE;

	/** Test data a fixture tries to leak through its failure message. */
	private static final String LEAKED = "expected=42";

	/** Set by the instructor's own extension when it runs. */
	private static final String INSTRUCTOR_RAN = "ares.test.instructorExtensionRan";

	/** Set by a student-registered extension if it ever runs. */
	private static final String SPY_RAN = "ares.test.studentExtensionRan";

	/** The generated project, shared by every test of this class. */
	@TempDir
	static Path tempDir;

	/** The compiled generated code and fixtures. */
	private static Path compiled;

	/** The project's test resources, holding the copied message bundles. */
	private static Path resources;

	/** A folder standing in for student output, with a service file of its own. */
	private static Path studentOutput;

	/**
	 * Generated code nested runs load ahead of {@link #compiled}, which also holds
	 * the fixtures; the same folder unless a test swaps it.
	 */
	private static Path classes;

	/**
	 * A settings class with the setting off, standing in for one a student
	 * replaced.
	 */
	private static Path shadowSettings;

	/**
	 * Whether nested runs put {@link #shadowSettings} first on their class path.
	 */
	private static boolean shadowed;

	/**
	 * The include value the generator wrote into {@code junit-platform.properties}.
	 */
	private static String include;

	/**
	 * Generates the precompile output for a policy with the setting on, then
	 * compiles the generated code with the fixtures.
	 *
	 * @throws IOException if writing or compiling fails
	 */
	@BeforeAll
	static void generateAndCompile() throws IOException {
		Path project = Files.createDirectory(tempDir.resolve("project"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Files.createDirectories(project.resolve("src/main/java"));
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		Files.createDirectories(project.resolve("target/classes"));
		resources = Files.createDirectories(project.resolve("src/test/resources"));
		Path instructorServices = resources.resolve("META-INF/services/org.junit.jupiter.api.extension.Extension");
		Files.createDirectories(instructorServices.getParent());
		Files.writeString(instructorServices,
				"com.example.fixtures.InstructorExtension # setup" + System.lineSeparator());
		Path policy = tempDir.resolve("SecurityPolicy.yaml");
		Files.writeString(policy, policyText());
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
				.createTestCases().writeTestCases(testSources);
		include = Files.readAllLines(resources.resolve("junit-platform.properties")).stream()
				.filter(line -> line.startsWith("junit.jupiter.extensions.autodetection.include="))
				.map(line -> line.substring(line.indexOf('=') + 1)).findFirst().orElseThrow();
		Path fixtures = writeFixtures(tempDir.resolve("fixtures"));
		writeHiddenResultFixture(testSources);
		compiled = Files.createDirectories(tempDir.resolve("compiled"));
		studentOutput = Files.createDirectories(tempDir.resolve("student"));
		Path studentServices = studentOutput.resolve("META-INF/services/org.junit.jupiter.api.extension.Extension");
		Files.createDirectories(studentServices.getParent());
		Files.writeString(studentServices, "com.example.fixtures.StudentExtension" + System.lineSeparator());
		compile(compiled,
				Stream.of(testSources.resolve("de/tum/cit/ase/ares/generated"),
						testSources.resolve("com/example/ares/api/localization"), fixtures).toList(),
				testSources.resolve("com/example/ares/api/util/LruCache.java"));
		shadowSettings = Files.createDirectories(tempDir.resolve("shadow"));
		Path shadowSource = Files.createDirectories(tempDir.resolve("shadow-source/de/tum/cit/ase/ares/generated"))
				.resolve("GeneratedTestBehaviorSettings.java");
		Files.writeString(shadowSource,
				Files.readString(
						testSources.resolve("de/tum/cit/ase/ares/generated/GeneratedTestBehaviorSettings.java"))
						.replace("= true;", "= false;"));
		compile(shadowSettings, List.of(), shadowSource);
		classes = compiled;
	}

	/** Writes the generated hidden-result types used by the combined hook. */
	private static void writeHiddenResultFixture(Path testSources) throws IOException {
		Path folder = Files.createDirectories(testSources.resolve("de/tum/cit/ase/ares/generated"));
		Files.writeString(folder.resolve("GeneratedHiddenTests.java"),
				"""
						package de.tum.cit.ase.ares.generated;

						public final class GeneratedHiddenTests implements org.junit.jupiter.api.extension.InvocationInterceptor {
							/** Hides one failing test invocation. */
							@Override public void interceptTestMethod(Invocation<Void> invocation,
									org.junit.jupiter.api.extension.ReflectiveInvocationContext<java.lang.reflect.Method> method,
									org.junit.jupiter.api.extension.ExtensionContext context) throws Throwable {
								try { invocation.proceed(); } catch (Throwable failure) { throw new HiddenTestFailure(); }
							}
							public static final class HiddenTestFailure extends AssertionError implements java.util.function.Supplier<Throwable> {
								public HiddenTestFailure() { setStackTrace(new StackTraceElement[0]); }
								@Override public Throwable get() { return new HiddenTestFailure(); }
								@Override public String toString() { return ""; }
							}
							public static final class HiddenTestAbort extends org.opentest4j.TestAbortedException implements java.util.function.Supplier<Throwable> {
								public HiddenTestAbort() { setStackTrace(new StackTraceElement[0]); }
								@Override public Throwable get() { return new HiddenTestAbort(); }
								@Override public String toString() { return ""; }
							}
							public static final class HiddenTestScheduled extends org.opentest4j.AssertionFailedError implements java.util.function.Supplier<Throwable> {
								public HiddenTestScheduled() { super("hidden tests will be executed after the deadline."); }
								@Override public Throwable get() { return new HiddenTestScheduled(); }
							}
						}
						""");
	}

	/**
	 * A policy for the {@code com.example} exercise with the setting on.
	 *
	 * @return the policy text
	 */
	private static String policyText() {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 2
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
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
				    regardingTheFailureFeedbackForTheTestCases:
				      onlyPrivilegedExceptionsAreReported: true
				      theFailureMessageForOtherExceptionsIs: "Ask your tutor."
				""";
	}

	/**
	 * The DEBUG entry for a blocked file action is one complete, quoted list item:
	 * pasted into a policy, Ares's own reader accepts it as written and a Windows
	 * path reads back unchanged.
	 *
	 * @param policyFolder where the policy with the pasted entry is written.
	 * @throws Exception if the generated hook cannot be loaded
	 */
	@Test
	void theDebugFileEntryIsACompletePolicyEntry(@TempDir Path policyFolder) throws Exception {
		String target = "C:\\temp\\new \"draft\".txt";
		try (URLClassLoader loader = new URLClassLoader(new URL[] { compiled.toUri().toURL() },
				GeneratedFailureReportingTest.class.getClassLoader())) {
			java.lang.reflect.Method entryOf = loader
					.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
					.getDeclaredMethod("entryOf", String.class, String.class, String.class);
			entryOf.setAccessible(true);
			String entry = (String) entryOf.invoke(null, "file", "create", target);
			java.util.List<java.util.Map<String, Object>> entries = new com.fasterxml.jackson.dataformat.yaml.YAMLMapper()
					.readValue(entry,
							new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {
							});
			assertThat(entries).hasSize(1);
			java.util.Map<String, Object> read = entries.get(0);
			assertThat(read)
					.containsOnlyKeys("onThisPathAndAllPathsBelow", "readAllFiles", "overwriteAllFiles",
							"createAllFiles", "executeAllFiles", "deleteAllFiles")
					.containsEntry("onThisPathAndAllPathsBelow", target).containsEntry("createAllFiles", true)
					.containsEntry("readAllFiles", false).containsEntry("overwriteAllFiles", false)
					.containsEntry("executeAllFiles", false).containsEntry("deleteAllFiles", false);
			Path policy = policyFolder.resolve("Pasted.yaml");
			Files.writeString(policy, """
					thisPolicyFileCompliesToThePolicyVersion: 1
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
					  theFollowingClassesAreTestClasses: []
					  theFollowingResourceAccessesArePermitted:
					    regardingFileSystemInteractions:
					"""
					+ entry.lines().map(line -> "      " + line + "\n").collect(java.util.stream.Collectors.joining())
					+ """
							    regardingNetworkConnections: []
							    regardingCommandExecutions: []
							    regardingThreadCreations: []
							    regardingPackageImports: []
							    regardingTimeouts: []
							""");
			assertThat(de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader.selectSecurityPolicyReader(policy)
					.readSecurityPolicyFrom(policy).regardingTheSupervisedCode()
					.theFollowingResourceAccessesArePermitted().regardingFileSystemInteractions()).containsExactly(
							new de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission(target, false, false,
									true, false, false));
		}
	}

	/**
	 * An ordinary failure shows the policy's message instead of its own, as a plain
	 * {@code AssertionError} without the Ares prefix, as Ares reports it outside
	 * Precompile.
	 */
	@Test
	void anOrdinaryFailureShowsThePolicyMessage() throws Exception {
		EngineExecutionResults results = runJupiter("FailingFixture", true, Locale.ENGLISH);
		assertThat(failureOf(results, "ordinaryFailure")).isEqualTo(POLICY_MESSAGE);
		assertThat(results.testEvents().failed().stream()
				.filter(event -> event.getTestDescriptor().getDisplayName().startsWith("ordinaryFailure"))
				.map(event -> event.getPayload(org.junit.platform.engine.TestExecutionResult.class).orElseThrow()
						.getThrowable().orElseThrow().getClass().getName()))
								.containsExactly(AssertionError.class.getName());
	}

	/**
	 * Replacing the generated settings class, as student code with write access to
	 * the test output could, changes nothing: the hook carries the settings as
	 * compile-time constants and never reads that class while reporting.
	 */
	@Test
	void aReplacedSettingsClassChangesNothing() throws Exception {
		shadowed = true;
		try {
			assertThat(failureOf(runJupiter("FailingFixture", true, Locale.ENGLISH), "ordinaryFailure"))
					.isEqualTo(SHOWN_POLICY_MESSAGE);
		} finally {
			shadowed = false;
		}
	}

	/**
	 * A message too long for one class-file constant still reaches the student
	 * unchanged when a replaced settings class loops in its initialiser: the hook
	 * keeps the message itself and never loads that class. The run has a JVM of its
	 * own, so a hang fails this test instead of blocking the build.
	 *
	 * @throws Exception if generating, compiling or starting the JVM fails
	 */
	@Test
	void aLongMessageNeverLoadsAReplacedSettingsClass() throws Exception {
		String message = "Ask your tutor. ".repeat(4_200);
		Path project = Files.createDirectories(tempDir.resolve("long-message/project"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Files.createDirectories(project.resolve("src/main/java"));
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		Files.createDirectories(project.resolve("target/classes"));
		Path projectResources = Files.createDirectories(project.resolve("src/test/resources"));
		Path policy = project.resolveSibling("SecurityPolicy.yaml");
		Files.writeString(policy, policyText().replace("\"Ask your tutor.\"", "\"" + message + "\""));
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
				.createTestCases().writeTestCases(testSources);
		String longInclude = Files.readAllLines(projectResources.resolve("junit-platform.properties")).stream()
				.filter(line -> line.startsWith("junit.jupiter.extensions.autodetection.include="))
				.map(line -> line.substring(line.indexOf('=') + 1)).findFirst().orElseThrow();
		Path generated = testSources.resolve("de/tum/cit/ase/ares/generated");
		Path fixtureSources = Files.createDirectories(project.resolveSibling("fixture/com/example/fixtures"));
		Files.writeString(fixtureSources.resolve("LongMessageFixture.java"), """
				package com.example.fixtures;

				class LongMessageFixture {
					@org.junit.jupiter.api.Test
					void fails() {
						org.junit.jupiter.api.Assertions.fail("own text");
					}
				}
				""");
		Path probeSources = Files.createDirectories(project.resolveSibling("probe/com/example/probe"));
		Files.writeString(probeSources.resolve("LongMessageProbe.java"),
				"""
						package com.example.probe;

						public final class LongMessageProbe {
							public static void main(String[] arguments) throws Exception {
								java.net.URL[] classPath = java.util.Arrays.stream(arguments[0].split(java.io.File.pathSeparator))
										.map(entry -> { try { return java.nio.file.Path.of(entry).toUri().toURL(); }
												catch (java.net.MalformedURLException broken) { throw new IllegalStateException(broken); } })
										.toArray(java.net.URL[]::new);
								for (String shown : de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns.failureMessages(
										de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns.runFresh(classPath,
												"com.example.fixtures.LongMessageFixture", true, arguments[1], java.util.Locale.ENGLISH))) {
									System.out.println("ares.probe.message=" + shown);
								}
								System.exit(0);
							}
						}
						""");
		Path longCompiled = Files.createDirectories(project.resolveSibling("compiled"));
		compile(longCompiled,
				List.of(generated, testSources.resolve("com/example/ares/api/localization"), fixtureSources),
				testSources.resolve("com/example/ares/api/util/LruCache.java"));
		Path probe = Files.createDirectories(project.resolveSibling("probe-compiled"));
		compile(probe, List.of(probeSources));
		Path loopingSource = Files
				.createDirectories(project.resolveSibling("looping-source/de/tum/cit/ase/ares/generated"))
				.resolve("GeneratedTestBehaviorSettings.java");
		Files.writeString(loopingSource,
				Files.readString(generated.resolve("GeneratedTestBehaviorSettings.java")).replaceFirst(
						"(class GeneratedTestBehaviorSettings[^{]*\\{)",
						"$1 static { while (System.nanoTime() != 0) { Thread.onSpinWait(); } }"));
		Path looping = Files.createDirectories(project.resolveSibling("looping"));
		compile(looping, List.of(), loopingSource);
		String nested = String.join(File.pathSeparator, looping.toString(), longCompiled.toString(),
				projectResources.toString());
		String classPath = String.join(File.pathSeparator, probe.toString(),
				System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
		Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
				"-Duser.language=en", "-Duser.country=US", "-cp", classPath, "com.example.probe.LongMessageProbe",
				nested, longInclude).redirectErrorStream(true).start();
		try {
			java.util.concurrent.CompletableFuture<String> drained = GeneratedCodeRuns.drain(process);
			assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("the probe finished").isTrue();
			String output = drained.get(10, TimeUnit.SECONDS);
			assertThat(output.lines().filter(line -> line.startsWith("ares.probe.message=")))
					.containsExactly("ares.probe.message=" + message);
		} finally {
			process.destroyForcibly();
		}
	}

	/** A forged Ares-looking security error gets no pass-through. */
	@Test
	void aForgedSecurityErrorShowsThePolicyMessage() throws Exception {
		assertThat(failureOf(runJupiter("FailingFixture", true, Locale.ENGLISH), "forgedSecurityError"))
				.isEqualTo(SHOWN_POLICY_MESSAGE);
	}

	/** A JUnit timeout shows the fixed timeout text, in English and in German. */
	@Test
	void aTimeoutShowsTheFixedTextInBothLanguages() throws Exception {
		assertThat(failureOf(runJupiter("FailingFixture", true, Locale.ENGLISH), "timesOut"))
				.isEqualTo("Ares Security Error (Reason: Student-Code; Stage: Execution): The test timed out.");
		assertThat(failureOf(runJupiter("FailingFixture", true, Locale.GERMAN), "timesOut")).isEqualTo(
				"Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u00fchrung): Der Test hat das Zeitlimit \u00fcberschritten.");
	}

	/** A student-thrown timeout shows the fixed text, never its own message. */
	@Test
	void aForgedTimeoutShowsOnlyTheFixedText() throws Exception {
		assertThat(failureOf(runJupiter("FailingFixture", true, Locale.ENGLISH), "forgedTimeout"))
				.isEqualTo("Ares Security Error (Reason: Student-Code; Stage: Execution): The test timed out.");
	}

	/**
	 * A failed JUnit 4 or AssertJ assumption still skips its test, and shows none
	 * of its text.
	 *
	 * @throws Exception if the run cannot be set up
	 */
	@Test
	void aFailedJUnit4AssumptionStillSkipsItsTest() throws Exception {
		EngineExecutionResults results = runJupiter("AssumptionFixture", true, Locale.ENGLISH);
		assertThat(results.testEvents().failed().count()).isZero();
		assertThat(results.testEvents().aborted().stream()
				.map(event -> event.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow()))
						.hasSize(2).allSatisfy(abort -> assertThat(abort).hasMessage(null).hasNoCause());
	}

	/** The reporting hook preserves hidden results from either hook order. */
	@Test
	void generatedHiddenMarkersKeepTheirStatusAndMessage() throws Exception {
		EngineExecutionResults results = runJupiter("HiddenMarkerFixture", true, Locale.ENGLISH);
		assertThat(failureOf(results, "failed")).isEmpty();
		assertThat(failureOf(results, "scheduled")).isEqualTo("hidden tests will be executed after the deadline.");
		assertThat(results.testEvents().aborted().count()).isEqualTo(1);
		assertThat(results.testEvents().failed().count()).isEqualTo(2);
	}

	/**
	 * Hidden results stay opaque with either generated extension registration
	 * order.
	 */
	@Test
	void hiddenReportingHookOrdersKeepFailuresOpaque() throws Exception {
		assertThat(failureOf(runJupiter("HiddenFirstFixture", false, Locale.ENGLISH), "secret")).isEmpty();
		assertThat(failureOf(runJupiter("ReportingFirstFixture", false, Locale.ENGLISH), "secret")).isEmpty();
	}

	/**
	 * A failing dynamic test, which no exception handler sees, shows the policy's
	 * message.
	 */
	@Test
	void aFailingDynamicTestShowsThePolicyMessage() throws Exception {
		assertThat(failureOf(runJupiter("DynamicFixture", true, Locale.ENGLISH), "case"))
				.isEqualTo(SHOWN_POLICY_MESSAGE);
	}

	/**
	 * A factory whose tests fail while JUnit walks them, directly, inside a
	 * container or through a result that only has a public or package-private
	 * {@code iterator()} method, shows the policy's message; a stream whose
	 * iterator cannot be made is closed; and a passing factory still runs.
	 */
	@Test
	void aFactoryFailingWhileWalkedShowsThePolicyMessage() throws Exception {
		System.clearProperty("ares.test.factoryStreamClosed");
		EngineExecutionResults results = runJupiter("LazyFactoryFixture", true, Locale.ENGLISH);

		assertThat(results.allEvents().failed().stream().map(GeneratedFailureReportingTest::messageOf)).hasSize(5)
				.allMatch(SHOWN_POLICY_MESSAGE::equals);
		assertThat(System.getProperty("ares.test.factoryStreamClosed")).isEqualTo("true");
		assertThat(results.testEvents().succeeded().stream().map(event -> event.getTestDescriptor().getDisplayName()))
				.containsExactly("ok");
	}

	/** A test class that fails while it is created shows the policy's message. */
	@Test
	void aFailingTestClassConstructorShowsThePolicyMessage() throws Exception {
		EngineExecutionResults results = runJupiter("ConstructorFixture", true, Locale.ENGLISH);

		assertThat(results.allEvents().failed().stream().map(GeneratedFailureReportingTest::messageOf)).isNotEmpty()
				.allMatch(SHOWN_POLICY_MESSAGE::equals);
	}

	/** A failing {@code @BeforeEach} method shows the policy's message. */
	@Test
	void aFailingSetupMethodShowsThePolicyMessage() throws Exception {
		assertThat(failureOf(runJupiter("BeforeEachFixture", true, Locale.ENGLISH), "test"))
				.isEqualTo(SHOWN_POLICY_MESSAGE);
	}

	/** A failing {@code @AfterAll} method shows the policy's message. */
	@Test
	void aFailingTeardownMethodShowsThePolicyMessage() throws Exception {
		EngineExecutionResults results = runJupiter("AfterAllFixture", true, Locale.ENGLISH);

		assertThat(results.containerEvents().failed().stream().map(GeneratedFailureReportingTest::messageOf))
				.containsExactly(SHOWN_POLICY_MESSAGE);
	}

	/** The sentinel passes with the hook active, even when every test passes. */
	@Test
	void theSentinelPassesWithTheHookActive() throws Exception {
		EngineExecutionResults results = runJupiter(
				"de.tum.cit.ase.ares.generated.GeneratedFailureReportingSentinelTest", true, Locale.ENGLISH);

		assertThat(results.testEvents().succeeded().count()).isEqualTo(1);
	}

	/** The sentinel fails when JUnit does not load the hook. */
	@Test
	void theSentinelFailsWithoutTheHook() throws Exception {
		EngineExecutionResults results = runJupiter(
				"de.tum.cit.ase.ares.generated.GeneratedFailureReportingSentinelTest", false, Locale.ENGLISH);

		GeneratedCodeRuns.assertInactiveHookFailure(results);
	}

	/**
	 * The include filter keeps a student-registered extension out, while the
	 * instructor's own extension still runs.
	 */
	@Test
	void onlyTheGeneratedAndTheInstructorsExtensionsAreLoaded() throws Exception {
		System.clearProperty(INSTRUCTOR_RAN);
		System.clearProperty(SPY_RAN);
		try {
			runJupiter("PassingFixture", true, Locale.ENGLISH);

			assertThat(System.getProperty(INSTRUCTOR_RAN)).isEqualTo("true");
			assertThat(System.getProperty(SPY_RAN)).isNull();
		} finally {
			System.clearProperty(INSTRUCTOR_RAN);
			System.clearProperty(SPY_RAN);
		}
	}

	/**
	 * A failure raised while JUnit closes a factory's stream, or a container's
	 * child stream, after the factory returned, shows the policy's message.
	 */
	@Test
	void aFailureWhileAFactoryStreamClosesShowsThePolicyMessage() throws Exception {
		EngineExecutionResults results = runJupiter("ClosingFactoryFixture", true, Locale.ENGLISH);

		assertThat(results.allEvents().failed().stream().map(GeneratedFailureReportingTest::messageOf)).hasSize(2)
				.allMatch(SHOWN_POLICY_MESSAGE::equals);
	}

	/**
	 * A known limit, pinned so a change to it is noticed: a failure thrown by
	 * another extension's callback, such as an instructor's
	 * {@code BeforeEachCallback}, keeps its own message, because JUnit hands such
	 * failures to no extension that could replace them.
	 */
	@Test
	void anExtensionCallbackFailureKeepsItsOwnMessage() throws Exception {
		assertThat(failureOf(runJupiter("ThrowingCallbackFixture", true, Locale.ENGLISH), "test")).contains(LEAKED);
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
			assertThat(runIn(loader, "de.tum.cit.ase.ares.generated.GeneratedFailureReportingSentinelTest", true,
					Locale.ENGLISH).testEvents().succeeded().count()).isEqualTo(1);

			EngineExecutionResults withoutExtension = runIn(loader,
					"de.tum.cit.ase.ares.generated.GeneratedFailureReportingSentinelTest", false, Locale.ENGLISH);

			GeneratedCodeRuns.assertInactiveHookFailure(withoutExtension);
		}
	}

	/**
	 * Runs a fixture class through a nested JUnit Jupiter session.
	 *
	 * @param fixture       the fixture's simple or qualified name.
	 * @param autodetection whether JUnit loads extensions from service files.
	 * @param locale        the locale messages are shown in.
	 * @return the session's results
	 * @throws Exception if the run cannot be set up
	 */
	private static EngineExecutionResults runJupiter(String fixture, boolean autodetection, Locale locale)
			throws Exception {
		String qualified = fixture.contains(".") ? fixture : "com.example.fixtures." + fixture;
		return GeneratedCodeRuns.runFresh(nestedRunClassPath(), qualified, autodetection, include, locale);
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
	 * The class path of a nested run: the generated code, its resources and the
	 * student output.
	 *
	 * @return the class path entries
	 * @throws IOException if a path cannot be turned into a URL
	 */
	private static URL[] nestedRunClassPath() throws IOException {
		List<URL> urls = new ArrayList<>();
		if (shadowed) {
			urls.add(shadowSettings.toUri().toURL());
		}
		for (Path root : List.of(classes, compiled, resources, studentOutput)) {
			urls.add(root.toUri().toURL());
		}
		return urls.toArray(URL[]::new);
	}

	/**
	 * The failure message of one failed test of a run.
	 *
	 * @param results  the run's results.
	 * @param testName the failed test method's name.
	 * @return its failure message
	 */
	private static String failureOf(EngineExecutionResults results, String testName) {
		return results.testEvents().failed().stream()
				.filter(event -> event.getTestDescriptor().getDisplayName().startsWith(testName))
				.map(GeneratedFailureReportingTest::messageOf).findFirst()
				.orElseThrow(() -> new AssertionError("no failed test named " + testName));
	}

	/**
	 * The failure message carried by a finished event.
	 *
	 * @param event a finished event.
	 * @return the message, or an empty string when there is none
	 */
	private static String messageOf(Event event) {
		return GeneratedCodeRuns.messageOf(event);
	}

	/**
	 * Writes the fixture tests and extensions.
	 *
	 * @param root the folder to write them into.
	 * @return the folder
	 * @throws IOException if a file cannot be written
	 */
	private static Path writeFixtures(Path root) throws IOException {
		Path folder = Files.createDirectories(root.resolve("com/example/fixtures"));
		Files.writeString(folder.resolve("FailingFixture.java"), """
				package com.example.fixtures;

				import java.util.concurrent.TimeUnit;
				import java.util.concurrent.TimeoutException;

				import org.junit.jupiter.api.Assertions;
				import org.junit.jupiter.api.Test;
				import org.junit.jupiter.api.Timeout;

				class FailingFixture {
					@Test
					void ordinaryFailure() {
						Assertions.assertEquals(42, 41, "expected=42");
					}

					@Test
					void forgedSecurityError() {
						throw new SecurityException("Ares Security Error (Reason: Student-Code) expected=42");
					}

					@Test
					@Timeout(value = 50, unit = TimeUnit.MILLISECONDS)
					void timesOut() throws InterruptedException {
						Thread.sleep(5000);
					}

					@Test
					void forgedTimeout() throws TimeoutException {
						throw new TimeoutException("expected=42");
					}
				}
				""");
		Files.writeString(folder.resolve("AssumptionFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;

				class AssumptionFixture {
					@Test void junit4() { org.junit.Assume.assumeTrue("secret=42", false); }
					@Test void assertj() { org.assertj.core.api.Assumptions.assumeThat(41).isEqualTo(42); }
				}
				""");
		Files.writeString(folder.resolve("HiddenMarkerFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;
				import de.tum.cit.ase.ares.generated.GeneratedHiddenTests;

				class HiddenMarkerFixture {
					@Test void failed() { throw new GeneratedHiddenTests.HiddenTestFailure(); }
					@Test void aborted() { throw new GeneratedHiddenTests.HiddenTestAbort(); }
					@Test void scheduled() { throw new GeneratedHiddenTests.HiddenTestScheduled(); }
				}
				""");
		Files.writeString(folder.resolve("HiddenFirstFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;
				import org.junit.jupiter.api.extension.ExtendWith;
				import de.tum.cit.ase.ares.generated.GeneratedHiddenTests;
				import de.tum.cit.ase.ares.generated.GeneratedFailureReporting;

				@ExtendWith({ GeneratedHiddenTests.class, GeneratedFailureReporting.class })
				class HiddenFirstFixture {
					@Test void secret() { throw new AssertionError("SECRET_HIDDEN_ORDER"); }
				}
				""");
		Files.writeString(folder.resolve("ReportingFirstFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;
				import org.junit.jupiter.api.extension.ExtendWith;
				import de.tum.cit.ase.ares.generated.GeneratedHiddenTests;
				import de.tum.cit.ase.ares.generated.GeneratedFailureReporting;

				@ExtendWith({ GeneratedFailureReporting.class, GeneratedHiddenTests.class })
				class ReportingFirstFixture {
					@Test void secret() { throw new AssertionError("SECRET_HIDDEN_ORDER"); }
				}
				""");
		Files.writeString(folder.resolve("DynamicFixture.java"), """
				package com.example.fixtures;

				import java.util.stream.Stream;

				import org.junit.jupiter.api.DynamicTest;
				import org.junit.jupiter.api.TestFactory;

				class DynamicFixture {
					@TestFactory
					Stream<DynamicTest> cases() {
						return Stream.of(DynamicTest.dynamicTest("case", () -> {
							throw new AssertionError("expected=42");
						}));
					}
				}
				""");
		Files.writeString(folder.resolve("LazyFactoryFixture.java"), """
				package com.example.fixtures;

				import java.util.List;
				import java.util.Spliterator;
				import java.util.stream.Stream;
				import java.util.stream.StreamSupport;

				import org.junit.jupiter.api.DynamicContainer;
				import org.junit.jupiter.api.DynamicNode;
				import org.junit.jupiter.api.DynamicTest;
				import org.junit.jupiter.api.TestFactory;

				class LazyFactoryFixture {
					@TestFactory
					Stream<DynamicTest> failsWhileWalked() {
						return Stream.<DynamicTest>generate(() -> {
							throw new AssertionError("expected=42");
						}).limit(1);
					}

					@TestFactory
					Stream<DynamicNode> failsInsideAContainer() {
						return Stream.of(DynamicContainer.dynamicContainer("box",
								StreamSupport.<DynamicNode>stream(() -> {
									throw new AssertionError("expected=42");
								}, Spliterator.ORDERED, false)));
					}

					@TestFactory
					IteratorOnly failsWhileWalkedThroughItsIterator() {
						return new IteratorOnly();
					}

					@TestFactory
					PackageIteratorOnly failsWhileWalkedThroughItsPackageIterator() {
						return new PackageIteratorOnly();
					}

					@TestFactory
					Stream<DynamicTest> failsWhileItsIteratorIsMade() {
						Stream<DynamicTest> used = Stream.of(DynamicTest.dynamicTest("never", () -> {
						})).onClose(() -> System.setProperty("ares.test.factoryStreamClosed", "true"));
						used.count();
						return used;
					}

					@TestFactory
					List<DynamicTest> passes() {
						return List.of(DynamicTest.dynamicTest("ok", () -> {
						}));
					}

					public static final class IteratorOnly {
						public java.util.Iterator<DynamicTest> iterator() {
							return Stream.<DynamicTest>generate(() -> {
								throw new AssertionError("expected=42");
							}).limit(1).iterator();
						}
					}

					public static final class PackageIteratorOnly {
						java.util.Iterator<DynamicTest> iterator() {
							return Stream.<DynamicTest>generate(() -> {
								throw new AssertionError("expected=42");
							}).limit(1).iterator();
						}
					}
				}
				""");
		Files.writeString(folder.resolve("ConstructorFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;

				class ConstructorFixture {
					private final int answer = Integer.parseInt("expected=42");

					@Test
					void test() {
					}
				}
				""");
		Files.writeString(folder.resolve("BeforeEachFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.BeforeEach;
				import org.junit.jupiter.api.Test;

				class BeforeEachFixture {
					@BeforeEach
					void setUp() {
						throw new IllegalStateException("expected=42");
					}

					@Test
					void test() {
					}
				}
				""");
		Files.writeString(folder.resolve("AfterAllFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.AfterAll;
				import org.junit.jupiter.api.Test;

				class AfterAllFixture {
					@AfterAll
					static void tearDown() {
						throw new IllegalStateException("expected=42");
					}

					@Test
					void test() {
					}
				}
				""");
		Files.writeString(folder.resolve("PassingFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;

				class PassingFixture {
					@Test
					void passes() {
					}
				}
				""");
		Files.writeString(folder.resolve("InstructorExtension.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.extension.BeforeEachCallback;
				import org.junit.jupiter.api.extension.ExtensionContext;

				public class InstructorExtension implements BeforeEachCallback {
					@Override
					public void beforeEach(ExtensionContext context) {
						System.setProperty("ares.test.instructorExtensionRan", "true");
					}
				}
				""");
		Files.writeString(folder.resolve("StudentExtension.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.extension.BeforeEachCallback;
				import org.junit.jupiter.api.extension.ExtensionContext;

				public class StudentExtension implements BeforeEachCallback {
					@Override
					public void beforeEach(ExtensionContext context) {
						System.setProperty("ares.test.studentExtensionRan", "true");
					}
				}
				""");
		Files.writeString(folder.resolve("ClosingFactoryFixture.java"),
				"""
						package com.example.fixtures;

						import java.util.stream.Stream;

						import org.junit.jupiter.api.DynamicContainer;
						import org.junit.jupiter.api.DynamicNode;
						import org.junit.jupiter.api.DynamicTest;
						import org.junit.jupiter.api.TestFactory;

						class ClosingFactoryFixture {
							@TestFactory
							Stream<DynamicTest> failsWhenClosed() {
								return Stream.of(DynamicTest.dynamicTest("ok", () -> {
								})).onClose(() -> {
									throw new AssertionError("expected=42");
								});
							}

							@TestFactory
							Stream<DynamicNode> failsWhenAContainerCloses() {
								return Stream.of(DynamicContainer.dynamicContainer("box", Stream.of(DynamicTest.dynamicTest("ok", () -> {
								})).onClose(() -> {
									throw new AssertionError("expected=42");
								})));
							}
						}
						""");
		Files.writeString(folder.resolve("ThrowingCallback.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.extension.BeforeEachCallback;
				import org.junit.jupiter.api.extension.ExtensionContext;

				public class ThrowingCallback implements BeforeEachCallback {
					@Override
					public void beforeEach(ExtensionContext context) {
						throw new IllegalStateException("expected=42");
					}
				}
				""");
		Files.writeString(folder.resolve("ThrowingCallbackFixture.java"), """
				package com.example.fixtures;

				import org.junit.jupiter.api.Test;
				import org.junit.jupiter.api.extension.ExtendWith;

				@ExtendWith(ThrowingCallback.class)
				class ThrowingCallbackFixture {
					@Test
					void test() {
					}
				}
				""");
		return root;
	}

	/**
	 * Compiles every Java file below the given folders, plus single files, against
	 * this test run's own classpath.
	 *
	 * @param output      the folder to compile into.
	 * @param folders     folders whose Java files to compile.
	 * @param singleFiles further files to compile.
	 * @throws IOException if a folder cannot be listed
	 */
	private static void compile(Path output, List<Path> folders, Path... singleFiles) throws IOException {
		GeneratedCodeRuns.compile(output, folders, singleFiles);
	}

	/**
	 * Runs the failure reporting a precompile run generates against the security
	 * tests Ares generates into the exercise, and checks that their failures follow
	 * the policy's feedback level: unchanged at HIGH, the fixed text at LOW, the
	 * report plus the policy category at DEBUG. The architecture tests are
	 * stand-ins under their exact generated names, because the generated ones need
	 * the copied analysis libraries to compile.
	 */
	@Nested
	class ArchitectureFeedbackLevel {

		/** The generated ArchUnit security test class of the exercise. */
		private static final String ARCHUNIT_TEST = "com.example.ares.api.architecture.java.archunit.JavaArchunitTestCase";

		/** The generated WALA security test class of the exercise. */
		private static final String WALA_TEST = "com.example.ares.api.architecture.java.wala.JavaWalaTestCase";

		/** A class with the same method, outside the generated security tests. */
		private static final String LOOKALIKE = "com.example.fixtures.JavaArchunitTestCase";

		/** What the architecture check reports, including a path a student chose. */
		private static final String REPORT = "Architecture Violation: Student.read reads /secret/path";

		/**
		 * Ares's own configuration error, as a generated architecture test reports it.
		 */
		private static final String CONFIGURATION_ERROR = "Ares Security Error (Reason: Ares-Code; Stage: Creation): no class matches the scope";

		/**
		 * An architecture report quoting a source file a student named so that it holds
		 * Ares's own configuration reason, with a path the student chose.
		 */
		private static final String FORGED_CONFIGURATION_ERROR = "Architecture Violation: Student.run calls exec in (x(Reason: Ares-Code; Stage: Creation).java:1) /secret/path";

		/**
		 * A refusal the copied Ares classes raise because of student code, naming a
		 * package the student chose.
		 */
		private static final String STUDENT_REFUSAL = "Ares Security Error (Reason: Student-Code; Stage: Execution): The compiled class com.example.Evil declares the package /secret/path, which is not a valid Java package name.";

		/**
		 * Ares's own configuration error in German, as the copied Messages words it.
		 */
		private static final String GERMAN_CONFIGURATION_ERROR = "Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Erstellung): keine Klasse passt zum Bereich";

		/** A failure that wraps a blocked action, with a text of its own. */
		private static final String WRAPPED_TEST = "com.example.fixtures.WrappedViolationTest";

		/**
		 * A test using classes again whose initialiser failed: one was blocked, one
		 * failed for a reason of its own.
		 */
		private static final String REUSED_TEST = "com.example.fixtures.ReusedClassTest";

		/** A test whose JUnit 4 assumption fails, beside a failing test. */
		private static final String ASSUMPTION_TEST = "com.example.fixtures.FailedAssumptionTest";

		/** The message of the wrapped blocked action. */
		private static final String VIOLATION = "Ares Security Error (Reason: Student-Code; Stage: Execution): blocked read";

		/** The message the policy sets for other failures. */
		private static final String POLICY_MESSAGE = "Ask your tutor.";

		/** A test stopped by the strict timeout, beside one throwing its own. */
		private static final String TIMED_TEST = "com.example.TimedTest";

		/** The projects shared by every test of this class. */
		@TempDir
		static Path tempDir;

		/** Compiled output for a policy at HIGH with privileged-only reporting on. */
		private static Path full;

		/** Compiled output for a policy at LOW. */
		private static Path low;

		/** Compiled output for a policy at DEBUG. */
		private static Path debug;

		/** Compiled output for a policy at DEBUG with privileged-only reporting on. */
		private static Path debugPrivileged;

		/** Compiled output for a policy at LOW with privileged-only reporting on. */
		private static Path lowPrivileged;

		/**
		 * Compiled output for a policy at HIGH with privileged-only reporting on and a
		 * strict timeout of 250 ms.
		 */
		private static Path timedPrivileged;

		/**
		 * Generates and compiles the precompile output for the four policies.
		 *
		 * @throws IOException if writing or compiling fails
		 */
		@BeforeAll
		static void generateAndCompile() throws IOException {
			full = project("full", "HIGH", true);
			low = project("low", "LOW", false);
			debug = project("debug", "DEBUG", false);
			debugPrivileged = project("debug-privileged", "DEBUG", true);
			lowPrivileged = project("low-privileged", "LOW", true);
			timedPrivileged = project("timed-privileged",
					policyText("HIGH", true) + "    regardingTheStrictTimeoutForTheTestCases:\n"
							+ "      theStrictTimeoutIs: \"250 MILLISECONDS\"\n");
		}

		/**
		 * With privileged-only reporting, a test the strict timeout stopped names how
		 * long it was allowed to run, in both languages, while a test that throws a
		 * timeout of its own names no length.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void privilegedOnlyNamesTheLengthOfTheStrictTimeout() throws Exception {
			assertThat(messages(timedPrivileged, TIMED_TEST, Locale.ENGLISH)).containsExactlyInAnyOrder(
					"Ares Security Error (Reason: Student-Code; Stage: Execution): The execution timed out after 250 ms.",
					"Ares Security Error (Reason: Student-Code; Stage: Execution): The test timed out.");
			assertThat(messages(timedPrivileged, TIMED_TEST, Locale.GERMAN))
					.anySatisfy(message -> assertThat(message).startsWith("Ares Sicherheitsfehler").contains("250 ms"));
		}

		/**
		 * At HIGH, the generated security tests keep their report even with
		 * privileged-only reporting on, while another failing test gets the policy's
		 * message.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void fullKeepsTheArchitectureReport() throws Exception {
			assertThat(messages(full, ARCHUNIT_TEST, Locale.ENGLISH)).containsExactlyInAnyOrder(REPORT,
					CONFIGURATION_ERROR, FORGED_CONFIGURATION_ERROR, STUDENT_REFUSAL, GERMAN_CONFIGURATION_ERROR);
			assertThat(messages(full, WALA_TEST, Locale.ENGLISH)).containsExactly(REPORT);
			assertThat(messages(full, LOOKALIKE, Locale.ENGLISH)).containsExactly(SHOWN_POLICY_MESSAGE);
		}

		/**
		 * At LOW, the generated security tests show only that something was blocked, in
		 * both locales, and nothing of the report.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void lowShowsOnlyTheFixedText() throws Exception {
			for (String test : List.of(ARCHUNIT_TEST, WALA_TEST)) {
				assertThat(messages(low, test, Locale.ENGLISH)).contains(
						"Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally violate a policy, but was blocked by Ares.")
						.noneMatch(message -> message.contains("/secret/path"));
				assertThat(messages(low, test, Locale.GERMAN))
						.filteredOn(message -> !message.equals(CONFIGURATION_ERROR)).isNotEmpty()
						.allSatisfy(message -> assertThat(message).startsWith("Ares Sicherheitsfehler")
								.doesNotContain("/secret/path"));
			}
		}

		/**
		 * At LOW, an architecture report that merely quotes Ares's configuration
		 * reason, as a source file named by a student can, is shortened like any other
		 * report: only an error Ares itself raised keeps its text.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aReportQuotingTheConfigurationReasonIsShortened() throws Exception {
			assertThat(messages(low, ARCHUNIT_TEST, Locale.ENGLISH)).contains(CONFIGURATION_ERROR)
					.doesNotContain(FORGED_CONFIGURATION_ERROR).noneMatch(message -> message.contains("/secret/path"));
		}

		/**
		 * At LOW, a refusal the copied Ares classes raise because of student code, such
		 * as a compiled class declaring an invalid package, is shortened like a blocked
		 * access, since it names what the student chose; an error of Ares itself keeps
		 * its text in either language.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aStudentTriggeredRefusalIsShortened() throws Exception {
			assertThat(messages(low, ARCHUNIT_TEST, Locale.ENGLISH))
					.contains(CONFIGURATION_ERROR, GERMAN_CONFIGURATION_ERROR,
							inEnglish(SecurityViolationFeedbackTexts::low))
					.doesNotContain(STUDENT_REFUSAL).noneMatch(message -> message.contains("/secret/path"));
		}

		/**
		 * At DEBUG, the generated security tests show the report and the category that
		 * would allow the access.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void debugAddsTheCategory() throws Exception {
			for (String test : List.of(ARCHUNIT_TEST, WALA_TEST)) {
				assertThat(messages(debug, test, Locale.ENGLISH)).filteredOn(message -> message.startsWith(REPORT))
						.singleElement().asString().endsWith(
								"Allow it by adding an entry under regardingFileSystemInteractions in the security policy SecurityPolicy.yaml.");
			}
		}

		/**
		 * At DEBUG, a blocked argument Ares could not inspect gets no allow hint, since
		 * no policy entry can allow it, while a blocked file action still gets one.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugGivesNoHintForAnUninspectableArgument() throws Exception {
			assertThat(renderedAtDebug(new Blocked("uninspectable", "inspect", "a student Path")))
					.isEqualTo("Main.run tried to illegally inspect a student Path but was blocked by Ares.");
			assertThat(renderedAtDebug(new Blocked("file", "read", "/secret/path")))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.debug(
							"Main.run tried to illegally read /secret/path but was blocked by Ares.", "read",
							"/secret/path", java.util.Optional.of("SecurityPolicy.yaml"),
							SecurityViolationFeedbackTexts.lines("- onThisPathAndAllPathsBelow: \"/secret/path\"",
									"  readAllFiles: true", "  overwriteAllFiles: false", "  createAllFiles: false",
									"  executeAllFiles: false", "  deleteAllFiles: false"))));
		}

		/**
		 * At DEBUG, a thread whose entry has no number left gets the hint to raise that
		 * number.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugSaysToRaiseAUsedUpLimit() throws Exception {
			String reason = inEnglish(() -> Messages.localized("security.advice.denial.reason.limit.used.up.thread"));
			assertThat(renderedAtDebug(new Blocked("thread", "create", "example.Task because " + reason)))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugLimit("",
							java.util.Optional.of("SecurityPolicy.yaml"))));
		}

		/**
		 * At DEBUG, a blocked network access gets an entry the policy's version can
		 * hold: under version 2 one without flags, or one for the port to wait on.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugProposesTheNetworkEntriesOfVersionTwo() throws Exception {
			assertThat(renderedAtDebug(new Blocked("network", "connect", "192.0.2.1:443")))
					.contains("onTheHost: \"192.0.2.1\"", "onThePort: 443").doesNotContain("openConnections");
			assertThat(renderedAtDebug(new Blocked("network.listener", "connect", "127.0.0.1:8080")))
					.contains("listenOnThePort: 8080").doesNotContain("onTheHost");
		}

		/**
		 * At DEBUG, a target no single entry can name exactly gets only the category: a
		 * command with arguments, whose boundaries the target text lost (one argument
		 * holding a space reads as two), a target that is the wildcard {@code *}, port
		 * zero, a thread, whose denial may be an exhausted quota, a path holding a
		 * {@code ${...}} placeholder, which the policy expands, and a target cut at the
		 * 200-character field limit, and a path holding a {@code *} anywhere, which the
		 * policy refuses unless it is the whole path. A command without arguments gets
		 * its entry with an empty argument list.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugNamesOnlyTheCategoryWhenNoEntryIsExact() throws Exception {
			String echo = "Main.run tried to illegally execute /bin/echo hello world but was blocked by Ares.";
			assertThat(renderedAtDebug(new Blocked("command", "execute", "/bin/echo hello world")))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory(echo,
							"regardingCommandExecutions", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("file", "read", "*")))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory(
							"Main.run tried to illegally read * but was blocked by Ares.",
							"regardingFileSystemInteractions", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("network", "connect", "*:443")))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
							"regardingNetworkConnections", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("network", "connect", "127.0.0.1:0")))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
							"regardingNetworkConnections", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("thread", "create", "java.lang.Thread")))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
							"regardingThreadCreations", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("file", "read", "/home/${user}/notes")))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
							"regardingFileSystemInteractions", java.util.Optional.of("SecurityPolicy.yaml"))));
			for (String starred : new String[] { "/data/a *", "/tmp/report*.txt" }) {
				assertThat(PolicyValueValidator.matches(starred, PolicyValueValidator.FILE_PATH_PATTERN)).isFalse();
				assertThat(renderedAtDebug(new Blocked("file", "read", starred)))
						.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
								"regardingFileSystemInteractions", java.util.Optional.of("SecurityPolicy.yaml"))));
			}
			String longPath = "/" + "a".repeat(250);
			assertThat(renderedAtDebug(new Blocked("file", "read", longPath)))
					.endsWith(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory("",
							"regardingFileSystemInteractions", java.util.Optional.of("SecurityPolicy.yaml"))));
			assertThat(renderedAtDebug(new Blocked("command", "execute", "/bin/date")))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.debug(
							"Main.run tried to illegally execute /bin/date but was blocked by Ares.", "execute",
							"/bin/date", java.util.Optional.of("SecurityPolicy.yaml"), SecurityViolationFeedbackTexts
									.lines("- executeTheCommand: \"/bin/date\"", "  withTheseArguments: []"))));
		}

		/**
		 * A change to a policy file of the test run, which no entry can allow, gets no
		 * allow hint at DEBUG, while privileged-only reporting at HIGH names only the
		 * file action, as for any blocked file action.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void aPolicyFileChangeGetsNoHint() throws Exception {
			assertThat(renderedAtDebug(new Blocked("protected", "overwrite", "/x/policy.yaml")))
					.isEqualTo("Main.run tried to illegally overwrite /x/policy.yaml but was blocked by Ares.");
			assertThat(inEnglish(() -> renderedBy(full, new Blocked("protected", "delete", "/x/policy.yaml"))))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.medium("file.delete")));
		}

		/**
		 * With privileged-only reporting at HIGH, a blocked thread manipulation shows
		 * its own kind, as a blocked thread creation does, while LOW still shows only
		 * that a policy was violated.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void aBlockedThreadManipulationShowsItsKind() throws Exception {
			assertThat(inEnglish(() -> renderedBy(full, new Blocked("thread", "manipulate", "java.lang.Thread"))))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.medium("thread.manipulate")));
			assertThat(inEnglish(() -> renderedBy(full, new Blocked("thread", "create", "java.lang.Thread"))))
					.isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.medium("thread.create")));
			assertThat(
					inEnglish(() -> renderedBy(lowPrivileged, new Blocked("thread", "manipulate", "java.lang.Thread"))))
							.isEqualTo(inEnglish(SecurityViolationFeedbackTexts::low));
		}

		/**
		 * Renders a blocked action with the failure reporting of one compiled project.
		 *
		 * @param project   the compiled project.
		 * @param violation the blocked action.
		 * @return the rendered text
		 */
		private static String renderedBy(Path project, Throwable violation) {
			try (java.net.URLClassLoader loader = new java.net.URLClassLoader(
					new java.net.URL[] { project.toUri().toURL(),
							project.resolveSibling(project.getFileName() + "-resources").toUri().toURL() },
					ArchitectureFeedbackLevel.class.getClassLoader())) {
				java.lang.reflect.Method rendered = loader
						.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
						.getDeclaredMethod("renderedViolation", Throwable.class);
				rendered.setAccessible(true);
				return ((Throwable) rendered.invoke(null, violation)).getMessage();
			} catch (Exception unexpected) {
				throw new IllegalStateException(unexpected);
			}
		}

		/**
		 * At DEBUG, the report keeps the blocked action's own stack, so an instructor
		 * sees where the action happened.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugKeepsTheBlockedActionsStack() throws Exception {
			Blocked blocked = new Blocked("file", "read", "/secret/path");
			StackTraceElement[] stack = { new StackTraceElement("org.example.Main", "run", "Main.java", 7) };
			blocked.setStackTrace(stack);
			assertThat(invokeTheDebugHookUnchecked("renderedViolation", new Class<?>[] { Throwable.class }, blocked)
					.getStackTrace()).containsExactly(stack);
		}

		/**
		 * At DEBUG, a generated architecture test for a fixed rule, such as reflection,
		 * which no policy entry relaxes, shows its report without a hint, while a
		 * file-system test names its category.
		 *
		 * @throws Exception if the generated hook cannot be loaded
		 */
		@Test
		void debugGivesAFixedArchitectureRuleNoHint() throws Exception {
			SecurityException reflection = new SecurityException("Main.run tried to illegally use reflection.");
			assertThat(inEnglish(() -> invokeTheDebugHookUnchecked("architectureReplacementFor",
					new Class<?>[] { Throwable.class, String.class }, reflection,
					"theFollowingResourceAccessesArePermitted").getMessage()))
							.isEqualTo("Main.run tried to illegally use reflection.");
			SecurityException file = new SecurityException("Main.run tried to illegally access the file system.");
			assertThat(inEnglish(() -> invokeTheDebugHookUnchecked("architectureReplacementFor",
					new Class<?>[] { Throwable.class, String.class }, file, "regardingFileSystemInteractions")
							.getMessage())).isEqualTo(inEnglish(() -> SecurityViolationFeedbackTexts.debugCategory(
									"Main.run tried to illegally access the file system.",
									"regardingFileSystemInteractions", java.util.Optional.of("SecurityPolicy.yaml"))));
		}

		/**
		 * Calls one static method of the DEBUG project's failure reporting.
		 *
		 * @param method    the method's name.
		 * @param types     its parameter types.
		 * @param arguments its arguments.
		 * @return the failure it returns
		 */
		private static Throwable invokeTheDebugHookUnchecked(String method, Class<?>[] types, Object... arguments) {
			try (java.net.URLClassLoader loader = new java.net.URLClassLoader(
					new java.net.URL[] { debug.toUri().toURL(),
							debug.resolveSibling("debug-compiled-resources").toUri().toURL() },
					ArchitectureFeedbackLevel.class.getClassLoader())) {
				java.lang.reflect.Method called = loader
						.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
						.getDeclaredMethod(method, types);
				called.setAccessible(true);
				return (Throwable) called.invoke(null, arguments);
			} catch (Exception unexpected) {
				throw new IllegalStateException(unexpected);
			}
		}

		/**
		 * Renders a blocked action as the DEBUG project's failure reporting does, with
		 * English as the display language, so the expected English text does not depend
		 * on the machine's language.
		 *
		 * @param violation the blocked action.
		 * @return the rendered text
		 * @throws Exception if the generated hook cannot be loaded
		 */
		private static String renderedAtDebug(Throwable violation) throws Exception {
			return inEnglish(() -> renderedByTheDebugHookUnchecked(violation));
		}

		/**
		 * Computes a text with English as the display language.
		 *
		 * @param text the text to compute.
		 * @return the text
		 */
		private static String inEnglish(java.util.function.Supplier<String> text) {
			Locale originalDefault = Locale.getDefault();
			Locale originalLocale = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.ENGLISH);
				Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
				return text.get();
			} finally {
				Locale.setDefault(originalDefault);
				Locale.setDefault(Locale.Category.DISPLAY, originalLocale);
			}
		}

		/**
		 * {@link #renderedByTheDebugHook} with its checked failure wrapped.
		 *
		 * @param violation the blocked action.
		 * @return the rendered text
		 */
		private static String renderedByTheDebugHookUnchecked(Throwable violation) {
			try {
				return renderedByTheDebugHook(violation);
			} catch (Exception unexpected) {
				throw new IllegalStateException(unexpected);
			}
		}

		/**
		 * Loads the DEBUG project's failure reporting and renders a blocked action with
		 * it.
		 *
		 * @param violation the blocked action.
		 * @return the rendered text
		 * @throws Exception if the generated hook cannot be loaded
		 */
		private static String renderedByTheDebugHook(Throwable violation) throws Exception {
			try (java.net.URLClassLoader loader = new java.net.URLClassLoader(
					new java.net.URL[] { debug.toUri().toURL(),
							debug.resolveSibling("debug-compiled-resources").toUri().toURL() },
					ArchitectureFeedbackLevel.class.getClassLoader())) {
				java.lang.reflect.Method rendered = loader
						.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
						.getDeclaredMethod("renderedViolation", Throwable.class);
				rendered.setAccessible(true);
				return ((Throwable) rendered.invoke(null, violation)).getMessage();
			}
		}

		/** A blocked action with the fields the failure reporting reads. */
		public static final class Blocked extends RuntimeException {
			/** Serialisation identifier. */
			private static final long serialVersionUID = 1L;

			/** The kind of action. */
			private final String kind;

			/** The action. */
			private final String action;

			/** What it was aimed at. */
			private final String target;

			/**
			 * A blocked action.
			 *
			 * @param kind   the kind of action.
			 * @param action the action.
			 * @param target what it was aimed at.
			 */
			Blocked(String kind, String action, String target) {
				super("Main.run tried to illegally " + action + " " + target + " but was blocked by Ares.");
				this.kind = kind;
				this.action = action;
				this.target = target;
			}

			/**
			 * The kind of action.
			 *
			 * @return the kind
			 */
			public String kind() {
				return kind;
			}

			/**
			 * The action.
			 *
			 * @return the action
			 */
			public String action() {
				return action;
			}

			/**
			 * What it was aimed at.
			 *
			 * @return the target
			 */
			public String target() {
				return target;
			}
		}

		/**
		 * Ares's own configuration error in a generated architecture test keeps its
		 * text at every level, so it is neither shortened nor given an allow hint.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aConfigurationErrorKeepsItsText() throws Exception {
			for (Path project : List.of(low, debug)) {
				assertThat(messages(project, ARCHUNIT_TEST, Locale.ENGLISH)).contains(CONFIGURATION_ERROR);
			}
		}

		/**
		 * With privileged-only reporting, a failure that wraps a blocked action reports
		 * only the kind of the blocked action, at HIGH and at DEBUG alike: neither the
		 * wrapper's text nor the blocked action's own, which names a target the student
		 * chose.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aWrappedViolationShowsOnlyItsKind() throws Exception {
			String kindOnly = inEnglish(() -> SecurityViolationFeedbackTexts.medium("file.read"));
			for (Path project : List.of(full, debugPrivileged)) {
				assertThat(messages(project, WRAPPED_TEST, Locale.ENGLISH)).containsExactly(kindOnly);
			}
		}

		/**
		 * The JVM quotes a blocked action again when a class whose initialiser it
		 * stopped is used a second time. At LOW and with privileged-only reporting only
		 * the LOW text shows, at DEBUG the quoted text without a hint. An initialiser
		 * that failed for its own reason keeps its report at LOW, even one that only
		 * names the class of a blocked action.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aLaterUseOfAClassWithABlockedInitialiserFollowsTheLevel() throws Exception {
			String lowText = inEnglish(SecurityViolationFeedbackTexts::low);
			assertThat(messages(low, REUSED_TEST, Locale.ENGLISH)).hasSize(2).contains(lowText)
					.noneMatch(message -> message.contains(VIOLATION))
					.anyMatch(message -> message.startsWith("Could not initialize class"));
			assertThat(messages(lowPrivileged, REUSED_TEST, Locale.ENGLISH)).containsExactlyInAnyOrder(lowText,
					SHOWN_POLICY_MESSAGE);
			for (Path project : List.of(full, debugPrivileged)) {
				assertThat(messages(project, REUSED_TEST, Locale.ENGLISH)).containsExactlyInAnyOrder(lowText,
						SHOWN_POLICY_MESSAGE);
			}
			assertThat(messages(debug, REUSED_TEST, Locale.ENGLISH)).hasSize(2)
					.anyMatch(message -> message.startsWith("Exception ") && message.contains(VIOLATION)
							&& message.endsWith("]"));
		}

		/**
		 * With privileged-only reporting at LOW, a failure that wraps a blocked action
		 * keeps the LOW text: privileged-only reporting lowers HIGH and DEBUG to the
		 * kind of action, but never raises LOW to it.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aWrappedViolationAtLowShowsTheLowText() throws Exception {
			assertThat(messages(lowPrivileged, WRAPPED_TEST, Locale.ENGLISH))
					.containsExactly(inEnglish(SecurityViolationFeedbackTexts::low));
		}

		/**
		 * At LOW without privileged-only reporting, a failed JUnit 4 assumption skips
		 * its test, so only the test beside it fails.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aFailedJUnit4AssumptionSkipsAtLow() throws Exception {
			assertThat(messages(low, ASSUMPTION_TEST, Locale.ENGLISH)).containsExactly("beside it");
		}

		/**
		 * With privileged-only reporting at HIGH, a blocked action carrying a student
		 * failure whose {@code toString} never returns is reported by its kind alone,
		 * so printing the report runs no student code, in a JVM of its own.
		 *
		 * @throws Exception if compiling or starting the JVM fails
		 */
		@Test
		void aViolationWithALoopingAttachmentShowsOnlyItsKind() throws Exception {
			String output = runProbe("loop");
			assertThat(output).as(output)
					.contains(
							"ares.probe.message=" + inEnglish(() -> SecurityViolationFeedbackTexts.medium("file.read")))
					.doesNotContain(VIOLATION).contains("ares.probe.done");
		}

		/**
		 * With privileged-only reporting at HIGH, a blocked action is reported by its
		 * kind alone, without its own text and without the cause or suppressed failures
		 * attached to it.
		 *
		 * @throws Exception if compiling or starting the JVM fails
		 */
		@Test
		void aViolationShowsNothingAttachedToIt() throws Exception {
			String output = runProbe("assertion");
			assertThat(output).as(output)
					.contains(
							"ares.probe.message=" + inEnglish(() -> SecurityViolationFeedbackTexts.medium("file.read")))
					.contains("ares.probe.cause=none" + System.lineSeparator())
					.contains("ares.probe.suppressed=0" + System.lineSeparator()).doesNotContain(VIOLATION)
					.doesNotContain("expected=42").doesNotContain("cause=7").contains("ares.probe.done");
		}

		/**
		 * With privileged-only reporting at HIGH, a class named like the copied blocked
		 * action but loaded by another class loader is not treated as one, so its own
		 * text is never shown.
		 *
		 * @throws Exception if compiling or starting the JVM fails
		 */
		@Test
		void aLookalikeViolationFromAnotherLoaderIsNotKept() throws Exception {
			String output = runProbe("lookalike");
			assertThat(output).as(output).contains("ares.probe.message=" + SHOWN_POLICY_MESSAGE)
					.doesNotContain("lookalike-secret").contains("ares.probe.done");
		}

		/**
		 * A blocked action whose class sits on the boot class path, where
		 * instrumentation keeps its copy beside that of the hook's own loader, is
		 * shortened as the policy's feedback settings say.
		 *
		 * @param bootFolder where the boot copy is placed.
		 * @throws Exception if compiling or starting the JVM fails
		 */
		@Test
		void aBlockedActionFromTheBootPathFollowsTheFeedbackSettings(@TempDir Path bootFolder) throws Exception {
			String mediumText = inEnglish(() -> SecurityViolationFeedbackTexts.medium("file.read"));
			assertThat(runBootViolationProbe(low, bootFolder)).contains("ares.probe.loader=null")
					.contains("ares.probe.message=" + inEnglish(SecurityViolationFeedbackTexts::low))
					.doesNotContain(VIOLATION);
			assertThat(runBootViolationProbe(lowPrivileged, bootFolder))
					.contains("ares.probe.message=" + inEnglish(SecurityViolationFeedbackTexts::low))
					.doesNotContain(VIOLATION);
			assertThat(runBootViolationProbe(full, bootFolder)).contains("ares.probe.message=" + mediumText)
					.doesNotContain(VIOLATION);
			assertThat(runBootViolationProbe(debug, bootFolder)).contains("ares.probe.message=" + VIOLATION)
					.contains("readAllFiles: true");
		}

		/**
		 * Hands a project's failure reporting a blocked file read whose class the boot
		 * class path holds, in a JVM of its own.
		 *
		 * @param project    the compiled project.
		 * @param bootFolder the folder put on the boot class path.
		 * @return what the probe printed
		 * @throws Exception if compiling or starting the JVM fails
		 */
		private static String runBootViolationProbe(Path project, Path bootFolder) throws Exception {
			String folder = "com/example/ares/api/aop/java/aspectj/adviceandpointcut";
			Path bootCopy = Files.createDirectories(bootFolder.resolve(folder)).resolve("AresSecurityViolation.class");
			Files.copy(project.resolve(folder).resolve("AresSecurityViolation.class"), bootCopy,
					java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			Path root = Files.createDirectories(tempDir.resolve("boot-violation-" + project.getFileName()));
			Path sources = Files.createDirectories(root.resolve("sources/com/example/probe"));
			Files.writeString(sources.resolve("BootViolationProbe.java"),
					"""
							package com.example.probe;

							public final class BootViolationProbe {
								/** Prints what the failure reporting makes of a boot-loaded blocked file read. */
								public static void main(String[] arguments) throws Exception {
									Class<?> type = Class.forName("com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation", true, null);
									Throwable violation = (Throwable) type.getConstructor(String.class).newInstance(arguments[0]);
									ClassLoader own = new ClassLoader(BootViolationProbe.class.getClassLoader()) {
										@Override
										protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
											if (!name.startsWith("com.example.ares.") && !name.startsWith("de.tum.cit.ase.ares.generated.")) {
												return super.loadClass(name, resolve);
											}
											Class<?> loaded = findLoadedClass(name);
											if (loaded != null) {
												return loaded;
											}
											try (java.io.InputStream bytes = getResourceAsStream(name.replace('.', '/') + ".class")) {
												if (bytes == null) {
													throw new ClassNotFoundException(name);
												}
												byte[] code = bytes.readAllBytes();
												return defineClass(name, code, 0, code.length);
											} catch (java.io.IOException unreadable) {
												throw new ClassNotFoundException(name, unreadable);
											}
										}
									};
									java.lang.reflect.Method replacement = own
											.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
											.getDeclaredMethod("replacementFor", Throwable.class);
									replacement.setAccessible(true);
									System.out.println("ares.probe.loader=" + type.getClassLoader());
									System.out.println("ares.probe.message=" + ((Throwable) replacement.invoke(null, violation)).getMessage());
									System.exit(0);
								}
							}
							""");
			Path probeClasses = Files.createDirectories(root.resolve("classes"));
			GeneratedCodeRuns.compile(probeClasses, List.of(root.resolve("sources")));
			String classPath = String.join(File.pathSeparator, probeClasses.toString(), project.toString(),
					project.resolveSibling(project.getFileName() + "-resources").toString(),
					System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
			Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-Duser.language=en", "-Duser.country=US", "-Xbootclasspath/a:" + bootFolder, "-cp", classPath,
					"com.example.probe.BootViolationProbe", VIOLATION).redirectErrorStream(true).start();
			try {
				java.util.concurrent.CompletableFuture<String> drained = GeneratedCodeRuns.drain(process);
				assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("the probe finished").isTrue();
				return drained.get(10, TimeUnit.SECONDS);
			} finally {
				process.destroyForcibly();
			}
		}

		/**
		 * With the copied architecture classes and {@code Messages} on the boot class
		 * path, as the Gradle instrumentation recipe can put them, an error such a
		 * class raises keeps its own text at LOW, while a report that only quotes
		 * Ares's configuration reason is still shortened.
		 *
		 * @param bootFolder where the boot copies are placed.
		 * @throws Exception if compiling or starting the JVM fails
		 */
		@Test
		void aConfigurationErrorKeepsItsTextWhenItsMakerIsOnTheBootPath(@TempDir Path bootFolder) throws Exception {
			for (String folder : List.of("com/example/ares/api/localization", "com/example/ares/api/util",
					"com/example/ares/api/architecture/java/archunit")) {
				Files.createDirectories(bootFolder.resolve(folder));
				try (var copies = Files.list(low.resolve(folder))) {
					for (Path file : copies.filter(Files::isRegularFile).toList()) {
						Files.copy(file, bootFolder.resolve(folder).resolve(file.getFileName().toString()));
					}
				}
			}
			Path probe = Files.createDirectories(tempDir.resolve("boot-probe/sources/com/example/probe"));
			Files.writeString(probe.resolve("BootProbe.java"),
					"""
							package com.example.probe;

							public final class BootProbe {
								/** Runs the boot-loaded stand-in's failing checks and prints what LOW reports for each. */
								public static void main(String[] arguments) throws Exception {
									Class<?> maker = Class.forName(arguments[0]);
									System.out.println("ares.probe.makerLoader=" + maker.getClassLoader());
									java.lang.reflect.Method replacement = Class.forName("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
											.getDeclaredMethod("architectureReplacementFor", Throwable.class, String.class);
									replacement.setAccessible(true);
									Object instance = maker.getConstructor().newInstance();
									for (String check : new String[] { "networkSystemShouldNotBeAccessed", "commandSystemShouldNotBeAccessed" }) {
										try {
											maker.getMethod(check).invoke(instance);
										} catch (java.lang.reflect.InvocationTargetException failed) {
											Throwable reported = (Throwable) replacement.invoke(null, failed.getCause(), "regardingNetworkConnections");
											System.out.println("ares.probe." + check + "=" + reported.getMessage());
										}
									}
									System.exit(0);
								}
							}
							""");
			Path probeClasses = Files.createDirectories(tempDir.resolve("boot-probe/classes"));
			GeneratedCodeRuns.compile(probeClasses, List.of(probe.getParent().getParent().getParent()));
			String classPath = String.join(File.pathSeparator, probeClasses.toString(), low.toString(),
					low.resolveSibling(low.getFileName() + "-resources").toString(),
					System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
			Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-Duser.language=en", "-Duser.country=US",
					"-Xbootclasspath/a:" + bootFolder + File.pathSeparator
							+ low.resolveSibling(low.getFileName() + "-resources"),
					"-cp", classPath, "com.example.probe.BootProbe", ARCHUNIT_TEST).redirectErrorStream(true).start();
			try {
				java.util.concurrent.CompletableFuture<String> drained = GeneratedCodeRuns.drain(process);
				assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("the probe finished").isTrue();
				String output = drained.get(10, TimeUnit.SECONDS);
				assertThat(output).as(output).contains("ares.probe.makerLoader=null")
						.contains("ares.probe.networkSystemShouldNotBeAccessed=" + CONFIGURATION_ERROR)
						.contains("ares.probe.commandSystemShouldNotBeAccessed="
								+ inEnglish(SecurityViolationFeedbackTexts::low))
						.doesNotContain("/secret/path");
			} finally {
				process.destroyForcibly();
			}
		}

		/**
		 * Runs the compiled probe in a JVM of its own and returns what it printed.
		 *
		 * @param mode what the probe attaches to the blocked action.
		 * @return the probe's output
		 * @throws Exception if compiling or starting the JVM fails
		 */
		private String runProbe(String mode) throws Exception {
			Path probe = compileProbe(Files.createDirectories(tempDir.resolve("probe-" + mode)));
			String classPath = String.join(File.pathSeparator, probe.toString(), full.toString(),
					full.resolveSibling(full.getFileName() + "-resources").toString(),
					System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
			Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-Duser.language=en", "-Duser.country=US", "-cp", classPath, "com.example.probe.FullViolationProbe",
					VIOLATION, mode, full.toUri().toString()).redirectErrorStream(true).start();
			try {
				java.util.concurrent.CompletableFuture<String> drained = GeneratedCodeRuns.drain(process);
				assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("the probe finished").isTrue();
				return drained.get(10, TimeUnit.SECONDS);
			} finally {
				process.destroyForcibly();
			}
		}

		/**
		 * Compiles a probe that hands the HIGH project's failure reporting a blocked
		 * action with a looping student failure, or ordinary assertions, attached and
		 * prints the report.
		 *
		 * @param root the probe's folder.
		 * @return the compiled probe's folder
		 * @throws IOException if writing or compiling fails
		 */
		private static Path compileProbe(Path root) throws IOException {
			Path sources = Files.createDirectories(root.resolve("sources/com/example/probe"));
			Files.writeString(sources.resolve("FullViolationProbe.java"),
					"""
							package com.example.probe;

							public final class FullViolationProbe {
								public static void main(String[] arguments) throws Exception {
									ClassLoader loader = FullViolationProbe.class.getClassLoader();
									ClassLoader origin = "lookalike".equals(arguments[1])
											? new java.net.URLClassLoader(new java.net.URL[] { java.net.URI.create(arguments[2]).toURL() }, null)
											: loader;
									Throwable violation = (Throwable) origin
											.loadClass("com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation")
											.getConstructor(String.class)
											.newInstance("lookalike".equals(arguments[1]) ? "lookalike-secret" : arguments[0]);
									if ("assertion".equals(arguments[1])) {
										violation.initCause(new AssertionError("cause=7"));
										violation.addSuppressed(new AssertionError("expected=42"));
									} else {
										violation.addSuppressed(new RuntimeException("attached") {
											@Override
											public String toString() {
												while (true) {
													Thread.onSpinWait();
												}
											}
										});
									}
									java.lang.reflect.Method replacement = loader
											.loadClass("de.tum.cit.ase.ares.generated.GeneratedFailureReporting")
											.getDeclaredMethod("replacementFor", Throwable.class);
									replacement.setAccessible(true);
									Throwable reported = (Throwable) replacement.invoke(null, violation);
									java.io.StringWriter trace = new java.io.StringWriter();
									reported.printStackTrace(new java.io.PrintWriter(trace));
									System.out.println("ares.probe.message=" + reported.getMessage());
									System.out.println("ares.probe.cause="
											+ (reported.getCause() == null ? "none" : reported.getCause().getMessage()));
									System.out.println("ares.probe.suppressed=" + reported.getSuppressed().length);
									for (Throwable suppressed : reported.getSuppressed()) {
										System.out.println("ares.probe.suppressed.message=" + suppressed.getMessage());
									}
									System.out.println("ares.probe.trace=" + trace);
									System.out.println("ares.probe.done");
									System.exit(0);
								}
							}
							""");
			Path classes = Files.createDirectories(root.resolve("classes"));
			GeneratedCodeRuns.compile(classes, List.of(root.resolve("sources")));
			return classes;
		}

		/**
		 * A class that only looks like a generated security test is not shortened, so
		 * the level applies to Ares's own tests by their exact names alone.
		 *
		 * @throws Exception if the run cannot be set up
		 */
		@Test
		void aLookalikeIsNotTreatedAsASecurityTest() throws Exception {
			assertThat(messages(low, LOOKALIKE, Locale.ENGLISH)).containsExactly(REPORT);
		}

		/**
		 * Runs one class through a nested JUnit session and returns its failure
		 * messages.
		 *
		 * @param project the compiled project.
		 * @param test    the class to run.
		 * @param locale  the locale messages are shown in.
		 * @return the failure messages
		 * @throws Exception if the run cannot be set up
		 */
		private static List<String> messages(Path project, String test, Locale locale) throws Exception {
			String include = Files
					.readAllLines(project.resolveSibling(project.getFileName() + "-resources")
							.resolve("junit-platform.properties"))
					.stream().filter(line -> line.startsWith("junit.jupiter.extensions.autodetection.include="))
					.map(line -> line.substring(line.indexOf('=') + 1)).findFirst().orElseThrow();
			return GeneratedCodeRuns.failureMessages(GeneratedCodeRuns.runFresh(
					GeneratedCodeRuns
							.classPath(List.of(project, project.resolveSibling(project.getFileName() + "-resources"))),
					test, true, include, locale));
		}

		/**
		 * Generates the precompile output for one policy and compiles it with the
		 * stand-ins.
		 *
		 * @param name           the project's folder name.
		 * @param level          the feedback level.
		 * @param privilegedOnly whether only privileged exceptions are reported.
		 * @return the compiled project
		 * @throws IOException if writing or compiling fails
		 */
		private static Path project(String name, String level, boolean privilegedOnly) throws IOException {
			return project(name, policyText(level, privilegedOnly));
		}

		/**
		 * Generates the precompile output for one policy text and compiles it with the
		 * stand-ins.
		 *
		 * @param name       the project's folder name.
		 * @param policyText the policy file's content.
		 * @return the compiled project
		 * @throws IOException if writing or compiling fails
		 */
		private static Path project(String name, String policyText) throws IOException {
			Path project = Files.createDirectory(tempDir.resolve(name));
			Files.writeString(project.resolve("pom.xml"), "<project/>");
			Files.createDirectories(project.resolve("src/main/java"));
			Path testSources = Files.createDirectories(project.resolve("src/test/java"));
			Files.createDirectories(project.resolve("target/classes"));
			Path policy = project.resolve("SecurityPolicy.yaml");
			Files.writeString(policy, policyText);
			SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy).projectFolderPath(project).build()
					.createTestCases().writeTestCases(testSources);
			Path compiled = Files.createDirectories(tempDir.resolve(name + "-compiled"));
			List<Path> standIns = writeStandIns(Files.createDirectories(tempDir.resolve(name + "-stand-ins")));
			List<Path> singles = new ArrayList<>(standIns);
			singles.add(testSources.resolve("com/example/ares/api/util/LruCache.java"));
			GeneratedCodeRuns.compile(compiled, List.of(testSources.resolve("de/tum/cit/ase/ares/generated"),
					testSources.resolve("com/example/ares/api/localization")), singles.toArray(Path[]::new));
			copyResources(project.resolve("src/test/resources"), tempDir.resolve(name + "-compiled-resources"));
			return compiled;
		}

		/**
		 * Copies the generated test resources next to the compiled project.
		 *
		 * @param from the generated resources.
		 * @param to   where the nested run reads them.
		 * @throws IOException if copying fails
		 */
		private static void copyResources(Path from, Path to) throws IOException {
			try (var files = Files.walk(from)) {
				for (Path file : files.filter(Files::isRegularFile).toList()) {
					Path target = to.resolve(from.relativize(file).toString());
					Files.createDirectories(target.getParent());
					Files.copy(file, target);
				}
			}
		}

		/**
		 * Writes the stand-ins: the two generated security tests and a lookalike, each
		 * failing its file-system check with the same report, the ArchUnit one also
		 * with a configuration error, and a test wrapping a blocked action under the
		 * generated violation's exact name.
		 *
		 * @param sources the folder to write them into.
		 * @return the written files
		 * @throws IOException if writing fails
		 */
		private static List<Path> writeStandIns(Path sources) throws IOException {
			List<Path> files = new ArrayList<>();
			for (String className : List.of(ARCHUNIT_TEST, WALA_TEST, LOOKALIKE)) {
				String configurationTest = className.equals(ARCHUNIT_TEST) ? """
						@Test
						public void networkSystemShouldNotBeAccessed() {
							throw new SecurityException("%s");
						}

						/** Fails with a report that only quotes the configuration reason. */
						@Test
						public void commandSystemShouldNotBeAccessed() {
							throw new AssertionError("%s");
						}

						/** Fails with a refusal that student code caused. */
						@Test
						public void packageImportShouldNotBeAccessed() {
							throw new SecurityException("%s");
						}

						/** Fails with a configuration error in German. */
						@Test
						public void threadSystemShouldNotBeAccessed() {
							throw new SecurityException("%s");
						}
						""".formatted(CONFIGURATION_ERROR, FORGED_CONFIGURATION_ERROR, STUDENT_REFUSAL,
						GERMAN_CONFIGURATION_ERROR) : "";
				files.add(writeClass(sources, className, """
						import org.junit.jupiter.api.Test;

						public class %s {
							@Test
							public void filesystemsShouldNotBeAccessed() {
								throw new AssertionError("%s");
							}
							%s
						}
						""".formatted(simpleName(className), REPORT, configurationTest)));
			}
			files.add(writeClass(sources,
					"com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation", """
							public final class AresSecurityViolation extends SecurityException {
								private static final long serialVersionUID = 1L;
								public AresSecurityViolation(String message) { super(message); }
								public String kind() { return "file"; }
								public String action() { return "read"; }
								public String target() { return "secret.txt"; }
							}
							"""));
			files.add(writeClass(sources, WRAPPED_TEST,
					"""
							import org.junit.jupiter.api.Test;

							public class WrappedViolationTest {
								@Test
								public void wraps() {
									throw new AssertionError("secret expected value",
											new com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation("%s"));
								}
							}
							"""
							.formatted(VIOLATION)));
			files.add(writeClass(sources, REUSED_TEST,
					"""
							import org.junit.jupiter.api.Test;

							public class ReusedClassTest {
								static class Blocked {
									static int value = fail();
									static int fail() {
										throw new com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation("%s");
									}
								}

								static class Broken {
									static int value = Integer.parseInt("no com.example.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation: no number");
								}

								@Test
								public void usesABlockedClassAgain() {
									try {
										Blocked.value++;
									} catch (ExceptionInInitializerError first) {
										Blocked.value++;
									}
								}

								@Test
								public void usesABrokenClassAgain() {
									try {
										Broken.value++;
									} catch (ExceptionInInitializerError first) {
										Broken.value++;
									}
								}
							}
							"""
							.formatted(VIOLATION)));
			files.add(writeClass(sources, TIMED_TEST, """
					import org.junit.jupiter.api.Test;

					public class TimedTest {
						@Test
						public void loops() {
							while (!Thread.currentThread().isInterrupted()) {
								Thread.onSpinWait();
							}
						}

						@Test
						public void throwsItsOwnTimeout() throws Exception {
							throw new java.util.concurrent.TimeoutException("client timeout");
						}
					}
					"""));
			files.add(writeClass(sources, ASSUMPTION_TEST, """
					import org.junit.jupiter.api.Test;

					public class FailedAssumptionTest {
						@Test
						public void skips() {
							org.junit.Assume.assumeTrue("not yet", false);
						}

						@Test
						public void fails() {
							throw new AssertionError("beside it");
						}
					}
					"""));
			return files;
		}

		/**
		 * Writes one source file under its package's folder.
		 *
		 * @param sources   the source root.
		 * @param className the class's full name.
		 * @param body      the source after the package declaration.
		 * @return the written file
		 * @throws IOException if writing fails
		 */
		private static Path writeClass(Path sources, String className, String body) throws IOException {
			String packageName = className.substring(0, className.lastIndexOf('.'));
			Path file = Files.createDirectories(sources.resolve(packageName.replace('.', '/')))
					.resolve(simpleName(className) + ".java");
			Files.writeString(file, "package " + packageName + ";\n\n" + body);
			return file;
		}

		/**
		 * The simple name of a class.
		 *
		 * @param className the class's full name.
		 * @return the part after the last dot
		 */
		private static String simpleName(String className) {
			return className.substring(className.lastIndexOf('.') + 1);
		}

		/**
		 * A policy for the {@code com.example} exercise with a failure-feedback
		 * category.
		 *
		 * @param level          the feedback level.
		 * @param privilegedOnly whether only privileged exceptions are reported.
		 * @return the policy text
		 */
		private static String policyText(String level, boolean privilegedOnly) {
			return """
					thisPolicyFileCompliesToThePolicyVersion: 2
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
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
					    regardingTheFailureFeedbackForTheTestCases:
					      onlyPrivilegedExceptionsAreReported: %s
					      theFailureMessageForOtherExceptionsIs: "%s"
					      theSecurityViolationFeedbackLevelIs: %s
					""".formatted(privilegedOnly, POLICY_MESSAGE, level);
		}
	}
}
