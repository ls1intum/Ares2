package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.InitialiserReader;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.LanguageChanger;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.LingeringReader;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.ProviderReader;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.SteadyReader;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.WorkerReader;

/**
 * Student code must stay supervised outside the test method too: a thread a
 * test leaves running is refused once that test has ended, and the arguments of
 * a parameterised test are built under its policy. Each case runs a fixture
 * through the JUnit engine, so this class can act after the fixture's tests.
 */
class SupervisionLifecycleTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** The file the policy allows to be read. */
	private static final String TRUSTED_FILE = "src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt";
	/** A file the policy does not allow to be read. */
	private static final String FORBIDDEN_FILE = "pom.xml";
	/** How long a fixture waits for its own thread, in nanoseconds. */
	private static final long WAIT_LIMIT_NANOS = 60_000_000_000L;

	/**
	 * Restores the read fixture, which an earlier allowed delete test may remove.
	 *
	 * @throws IOException if it cannot be created
	 */
	@BeforeAll
	static void restoreReadFixture() throws IOException {
		Path trusted = Path.of(TRUSTED_FILE);
		if (Files.notExists(trusted)) {
			Files.createFile(trusted);
		}
	}

	/**
	 * Runs a fixture with two tests and checks that both passed.
	 *
	 * @param fixture the fixture to run
	 */
	private static void assertBothTestsPass(Class<?> fixture) {
		assertTestsPass(fixture, 2);
	}

	/**
	 * Runs a fixture and checks that all of its tests passed, naming what failed
	 * otherwise.
	 *
	 * @param fixture the fixture to run
	 * @param count   how many tests it has
	 */
	private static void assertTestsPass(Class<?> fixture, int count) {
		Events tests = EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute().testEvents();
		List<String> failures = tests.failed().stream()
				.map(event -> event.getPayload(TestExecutionResult.class).flatMap(TestExecutionResult::getThrowable)
						.map(String::valueOf).orElse(event.getTestDescriptor().getDisplayName()))
				.toList();
		assertEquals(List.of(), failures);
		tests.assertStatistics(statistics -> statistics.started(count).succeeded(count));
	}

	/**
	 * Its first test lets a thread read while the test runs, which the policy
	 * allows; its second test ends while a thread still waits to read.
	 */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class LingeringFixture {

		/** The positive control: during its test, the thread may read. */
		@PublicTest
		@Order(1)
		void threadReadsWhileItsTestRuns() {
			LingeringReader.startWaiting();
			LingeringReader.release();
			long deadline = System.nanoTime() + WAIT_LIMIT_NANOS;
			while ("not run".equals(LingeringReader.outcome()) && System.nanoTime() < deadline) {
				Math.sqrt(deadline);
			}
			assertEquals("read", LingeringReader.outcome());
		}

		/** Leaves a thread waiting when the test ends. */
		@PublicTest
		@Order(2)
		void testEndsWhileItsThreadStillWaits() {
			LingeringReader.startWaiting();
		}
	}

	/** Builds student objects in the argument source of a parameterised test. */
	abstract static class ProviderFixture {

		/**
		 * The argument source, which JUnit calls before any test method runs.
		 *
		 * @return a student object built from each file, with the expected outcome
		 */
		static Stream<Arguments> readers() {
			return Stream.of(Arguments.of(new ProviderReader(TRUSTED_FILE), "read"),
					Arguments.of(new ProviderReader(FORBIDDEN_FILE), "refused"));
		}

		/**
		 * The allowed read succeeded and the forbidden one was refused.
		 *
		 * @param reader   the student object
		 * @param expected its expected outcome
		 */
		@ParameterizedTest
		@MethodSource("readers")
		@Public
		void argumentWasBuiltUnderThePolicy(ProviderReader reader, String expected) {
			assertEquals(expected, reader.outcome());
		}
	}

	/** The lingering case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LingeringArchunitAspectJ extends LingeringFixture {
	}

	/** The lingering case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LingeringArchunitInstrumentation extends LingeringFixture {
	}

	/** The lingering case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LingeringWalaAspectJ extends LingeringFixture {
	}

	/** The lingering case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LingeringWalaInstrumentation extends LingeringFixture {
	}

	/** The argument case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ProviderArchunitAspectJ extends ProviderFixture {
	}

	/** The argument case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ProviderArchunitInstrumentation extends ProviderFixture {
	}

	/** The argument case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ProviderWalaAspectJ extends ProviderFixture {
	}

	/** The argument case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ProviderWalaInstrumentation extends ProviderFixture {
	}

	/**
	 * Loads a student class whose initialiser reads, under ArchUnit and AspectJ.
	 */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class InitialiserArchunitAspectJ {

		/**
		 * The read is refused although its method is named like a woven one.
		 *
		 * @throws ClassNotFoundException if the student class is missing
		 */
		@PublicTest
		void readIsRefused() throws ClassNotFoundException {
			Class.forName(InitialiserReader.UnderAspectJ.class.getName());
			String outcome = InitialiserReader.UnderAspectJ.OUTCOME;
			assertTrue(outcome.startsWith("refused: ") && outcome.contains("ProviderReader.class"), outcome);
		}
	}

	/**
	 * Loads a student class whose initialiser reads, under ArchUnit and
	 * instrumentation.
	 */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class InitialiserArchunitInstrumentation {

		/**
		 * The read is refused although its method is named like a woven one.
		 *
		 * @throws ClassNotFoundException if the student class is missing
		 */
		@PublicTest
		void readIsRefused() throws ClassNotFoundException {
			Class.forName(InitialiserReader.UnderInstrumentation.class.getName());
			String outcome = InitialiserReader.UnderInstrumentation.OUTCOME;
			assertTrue(outcome.startsWith("refused: ") && outcome.contains("ProviderReader.class"), outcome);
		}
	}

	/**
	 * Runs a lingering fixture, then releases the thread its last test left waiting
	 * and checks that the read the policy allowed during the test is now refused.
	 *
	 * @param fixture the fixture to run
	 * @throws InterruptedException if waiting for the thread is interrupted
	 */
	private static void assertLingeringThreadIsRefused(Class<?> fixture) throws InterruptedException {
		assertBothTestsPass(fixture);
		LingeringReader.release();
		LingeringReader.awaitFinished();
		String outcome = LingeringReader.outcome();
		assertTrue(outcome.startsWith("refused: ") && outcome.contains("trusted.txt"), outcome);
	}

	/** A thread left running is refused under ArchUnit and AspectJ. */
	@Test
	void lingeringThreadIsRefusedMavenArchunitAspectJ() throws InterruptedException {
		assertLingeringThreadIsRefused(LingeringArchunitAspectJ.class);
	}

	/** A thread left running is refused under ArchUnit and instrumentation. */
	@Test
	void lingeringThreadIsRefusedMavenArchunitInstrumentation() throws InterruptedException {
		assertLingeringThreadIsRefused(LingeringArchunitInstrumentation.class);
	}

	/** A thread left running is refused under WALA and AspectJ. */
	@Test
	void lingeringThreadIsRefusedMavenWalaAspectJ() throws InterruptedException {
		assertLingeringThreadIsRefused(LingeringWalaAspectJ.class);
	}

	/** A thread left running is refused under WALA and instrumentation. */
	@Test
	void lingeringThreadIsRefusedMavenWalaInstrumentation() throws InterruptedException {
		assertLingeringThreadIsRefused(LingeringWalaInstrumentation.class);
	}

	/**
	 * Runs a fixture, then starts a thread from this unguarded test, as a test
	 * without a policy does, and checks that Ares lets it read.
	 *
	 * @param fixture the fixture to run
	 * @throws InterruptedException if waiting for the thread is interrupted
	 */
	private static void assertLaterThreadIsUnchecked(Class<?> fixture) throws InterruptedException {
		assertBothTestsPass(fixture);
		LingeringReader.release();
		LingeringReader.awaitFinished();
		LingeringReader.startWaiting();
		LingeringReader.release();
		LingeringReader.awaitFinished();
		assertEquals("read", LingeringReader.outcome());
	}

	/** A later unguarded thread is unchecked under ArchUnit and AspectJ. */
	@Test
	void laterThreadIsUncheckedMavenArchunitAspectJ() throws InterruptedException {
		assertLaterThreadIsUnchecked(LingeringArchunitAspectJ.class);
	}

	/** A later unguarded thread is unchecked under ArchUnit and instrumentation. */
	@Test
	void laterThreadIsUncheckedMavenArchunitInstrumentation() throws InterruptedException {
		assertLaterThreadIsUnchecked(LingeringArchunitInstrumentation.class);
	}

	/** A later unguarded thread is unchecked under WALA and AspectJ. */
	@Test
	void laterThreadIsUncheckedMavenWalaAspectJ() throws InterruptedException {
		assertLaterThreadIsUnchecked(LingeringWalaAspectJ.class);
	}

	/** A later unguarded thread is unchecked under WALA and instrumentation. */
	@Test
	void laterThreadIsUncheckedMavenWalaInstrumentation() throws InterruptedException {
		assertLaterThreadIsUnchecked(LingeringWalaInstrumentation.class);
	}

	/** Argument sources are supervised under ArchUnit and AspectJ. */
	@Test
	void argumentSourceIsSupervisedMavenArchunitAspectJ() {
		assertBothTestsPass(ProviderArchunitAspectJ.class);
	}

	/** Argument sources are supervised under ArchUnit and instrumentation. */
	@Test
	void argumentSourceIsSupervisedMavenArchunitInstrumentation() {
		assertBothTestsPass(ProviderArchunitInstrumentation.class);
	}

	/** Argument sources are supervised under WALA and AspectJ. */
	@Test
	void argumentSourceIsSupervisedMavenWalaAspectJ() {
		assertBothTestsPass(ProviderWalaAspectJ.class);
	}

	/** Argument sources are supervised under WALA and instrumentation. */
	@Test
	void argumentSourceIsSupervisedMavenWalaInstrumentation() {
		assertBothTestsPass(ProviderWalaInstrumentation.class);
	}

	/**
	 * A method named like a woven one is refused under ArchUnit and AspectJ.
	 */
	@Test
	void readNamedLikeAWovenMethodIsRefusedMavenArchunitAspectJ() {
		assertTestsPass(InitialiserArchunitAspectJ.class, 1);
	}

	/**
	 * A method named like a woven one is refused under ArchUnit and
	 * instrumentation.
	 */
	@Test
	void readNamedLikeAWovenMethodIsRefusedMavenArchunitInstrumentation() {
		assertTestsPass(InitialiserArchunitInstrumentation.class, 1);
	}

	/** A pool whose only worker exists before a fixture's first test starts. */
	private static ExecutorService earlierPool;

	/**
	 * Lets student code read a forbidden file on the earlier worker.
	 *
	 * @return what the read gave
	 * @throws Exception if the worker cannot run it
	 */
	private static String readOnTheEarlierWorker() throws Exception {
		WorkerReader reader = new WorkerReader(FORBIDDEN_FILE);
		earlierPool.submit(reader).get();
		return reader.outcome();
	}

	/**
	 * An Ares test, a plain JUnit test and a plain parameterised test in one class.
	 * Ares guards only the first; what runs between the tests stays checked.
	 */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class MixedFixture {

		/** The supervised test, which leaves a thread waiting when it ends. */
		@PublicTest
		@Order(1)
		void supervisedTestLeavesAThreadWaiting() {
			LingeringReader.startWaiting();
		}

		/**
		 * A plain test runs with no restrictions, on every thread.
		 *
		 * @throws Exception if the read fails in another way
		 */
		@Test
		@Order(2)
		void plainTestReadsOnAnEarlierWorker() throws Exception {
			assertEquals("read", readOnTheEarlierWorker());
		}

		/**
		 * The argument source of a plain test, which runs with no restrictions too.
		 *
		 * @return what the read gave
		 * @throws Exception if the read fails in another way
		 */
		static Stream<String> readOnAnEarlierWorker() throws Exception {
			return Stream.of(readOnTheEarlierWorker());
		}

		/**
		 * The argument source could read.
		 *
		 * @param outcome what its read gave
		 */
		@ParameterizedTest
		@MethodSource("readOnAnEarlierWorker")
		@Order(3)
		void argumentOfAPlainTestIsReadOnAnEarlierWorker(String outcome) {
			assertEquals("read", outcome);
		}

		/**
		 * The thread the supervised test left running is refused after the plain tests.
		 *
		 * @throws InterruptedException if waiting for the thread is interrupted
		 */
		@AfterAll
		static void leftoverThreadIsRefusedAfterThePlainTests() throws InterruptedException {
			LingeringReader.release();
			LingeringReader.awaitFinished();
			assertTrue(LingeringReader.outcome().startsWith("refused: "), LingeringReader.outcome());
		}
	}

	/** The mixed case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class MixedArchunitAspectJ extends MixedFixture {
	}

	/** The mixed case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class MixedArchunitInstrumentation extends MixedFixture {
	}

	/** The mixed case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class MixedWalaAspectJ extends MixedFixture {
	}

	/** The mixed case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class MixedWalaInstrumentation extends MixedFixture {
	}

	/** A class without any Ares test, which runs with no restrictions at all. */
	static class PlainFixture {

		/** What the class's own set-up could read. */
		private static String setUpOutcome;

		/**
		 * Reads in the set-up of the class.
		 *
		 * @throws Exception if the read fails in another way
		 */
		@BeforeAll
		static void setUpReadsOnAnEarlierWorker() throws Exception {
			setUpOutcome = readOnTheEarlierWorker();
		}

		/** The set-up could read. */
		@Test
		void setUpOfAPlainClassCouldRead() {
			assertEquals("read", setUpOutcome);
		}
	}

	/** A class without any Ares test, whose first test runs Ares tests itself. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	static class PlainFixtureWithANestedRun {

		/** The Ares tests to run. */
		private static Class<?> nested;

		/** Runs the Ares tests, as an instructor's test of a test does. */
		@Test
		@Order(1)
		void plainTestRunsAresTests() {
			assertBothTestsPass(nested);
		}

		/**
		 * The next plain test may read on a worker older than the nested run.
		 *
		 * @throws Exception if the read fails in another way
		 */
		@Test
		@Order(2)
		void laterPlainTestReadsOnAnEarlierWorker() throws Exception {
			assertEquals("read", readOnTheEarlierWorker());
		}
	}

	/**
	 * A plain test that runs Ares tests itself does not leave later plain tests of
	 * its class restricted, on a worker thread that is older than the nested run.
	 *
	 * @param fixture the Ares tests of one mode
	 * @throws Exception if the pool cannot be started
	 */
	@ParameterizedTest
	@ValueSource(classes = { ProviderArchunitAspectJ.class, ProviderArchunitInstrumentation.class,
			ProviderWalaAspectJ.class, ProviderWalaInstrumentation.class })
	void plainTestAfterANestedRunRunsWithoutRestrictions(Class<?> fixture) throws Exception {
		PlainFixtureWithANestedRun.nested = fixture;
		assertRunsWithoutRestrictions(fixture, PlainFixtureWithANestedRun.class);
	}

	/**
	 * After an Ares test, plain JUnit tests run with no restrictions in the same
	 * JVM, on a worker thread that is older than the end of the Ares test too, and
	 * so do the argument source and the set-up class around them. Code the Ares
	 * test left running is refused again once they have ended. The run uses the
	 * JUnit launcher, as a build does, since that loads Ares' listener.
	 *
	 * @param fixture the mixed fixture of one mode
	 * @throws Exception if the pool cannot be started
	 */
	@ParameterizedTest
	@ValueSource(classes = { MixedArchunitAspectJ.class, MixedArchunitInstrumentation.class, MixedWalaAspectJ.class,
			MixedWalaInstrumentation.class })
	void plainTestAfterASupervisedOneRunsWithoutRestrictions(Class<?> fixture) throws Exception {
		assertRunsWithoutRestrictions(fixture, PlainFixture.class);
	}

	/**
	 * Runs two fixtures through the JUnit launcher, with a worker thread that is
	 * older than both, and checks that their four tests passed.
	 *
	 * @param supervised the fixture that runs first, with Ares tests
	 * @param plain      the fixture without Ares tests
	 * @throws Exception if the pool cannot be started
	 */
	private static void assertRunsWithoutRestrictions(Class<?> supervised, Class<?> plain) throws Exception {
		earlierPool = Executors.newSingleThreadExecutor();
		try {
			earlierPool.submit(() -> "started").get();
			SummaryGeneratingListener results = new SummaryGeneratingListener();
			LauncherFactory.create().execute(LauncherDiscoveryRequestBuilder.request()
					.selectors(selectClass(supervised), selectClass(plain)).build(), results);
			assertEquals(List.of(),
					results.getSummary().getFailures().stream().map(
							failure -> failure.getTestIdentifier().getDisplayName() + ": " + failure.getException())
							.toList());
			assertEquals(4, results.getSummary().getTestsSucceededCount());
		} finally {
			earlierPool.shutdownNow();
		}
	}

	/**
	 * The three default locales, general, for texts and for formats.
	 *
	 * @return the current defaults
	 */
	private static List<Locale> defaultLocales() {
		return List.of(Locale.getDefault(), Locale.getDefault(Locale.Category.DISPLAY),
				Locale.getDefault(Locale.Category.FORMAT));
	}

	/** Every test starts in the language of the class, German. */
	private static void assertGerman() {
		assertEquals(List.of(Locale.GERMAN, Locale.GERMAN, Locale.GERMAN), defaultLocales());
	}

	/**
	 * Student code changes the language wherever Ares runs it. The class chose
	 * German itself, which each later test must still find.
	 */
	@Public
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class LanguageFixture {

		/** The first test, in which student code changes the language. */
		@Test
		@Order(1)
		void studentCodeChangesTheLanguage() {
			assertGerman();
			LanguageChanger.chooseItalian();
			assertEquals(Locale.ITALY, Locale.getDefault());
		}

		/** The next test starts in German again. */
		@Test
		@Order(2)
		void laterTestStartsInTheLanguageOfTheClass() {
			assertGerman();
		}

		/**
		 * An argument source in which student code changes the language.
		 *
		 * @return two arguments
		 */
		static Stream<Integer> numbers() {
			return Stream.of(1, 2).peek(number -> LanguageChanger.chooseItalian());
		}

		/**
		 * Each invocation starts in German, whatever the source changed.
		 *
		 * @param number the argument
		 */
		@ParameterizedTest
		@MethodSource("numbers")
		@Order(3)
		void invocationStartsInTheLanguageOfTheClass(int number) {
			assertGerman();
		}

		/**
		 * A dynamic test leaves its language to no later one.
		 *
		 * @return two dynamic tests
		 */
		@TestFactory
		@Order(4)
		Stream<DynamicTest> dynamicTests() {
			return Stream.of(DynamicTest.dynamicTest("changes", LanguageChanger::chooseItalian),
					DynamicTest.dynamicTest("starts in German", SupervisionLifecycleTest::assertGerman));
		}

		/** Student code changes the language once more after the last test. */
		@AfterAll
		static void studentCodeChangesTheLanguageAtTheEnd() {
			LanguageChanger.chooseItalian();
		}
	}

	/** The language case under ArchUnit and AspectJ, German by its own set-up. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LanguageArchunitAspectJ extends LanguageFixture {

		/** The instructor chooses German for the class. */
		@BeforeAll
		static void chooseGerman() {
			Locale.setDefault(Locale.GERMAN);
		}
	}

	/** The language case under ArchUnit and instrumentation. */
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LanguageArchunitInstrumentation extends LanguageFixture {
	}

	/** The language case under WALA and AspectJ. */
	@UseLocale("de")
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LanguageWalaAspectJ extends LanguageFixture {
	}

	/** The language case under WALA and instrumentation. */
	@UseLocale("de")
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LanguageWalaInstrumentation extends LanguageFixture {
	}

	/**
	 * A language student code chooses ends with its test, and one a class chooses,
	 * by {@code @UseLocale} or in its set-up, ends with the class. All three
	 * default locales then have their own former value again.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { LanguageArchunitAspectJ.class, LanguageArchunitInstrumentation.class,
			LanguageWalaAspectJ.class, LanguageWalaInstrumentation.class })
	void languageOfStudentCodeEndsWithItsTest(Class<?> fixture) {
		List<Locale> former = defaultLocales();
		try {
			Locale.setDefault(Locale.UK);
			Locale.setDefault(Locale.Category.FORMAT, Locale.FRANCE);
			assertTestsPass(fixture, 6);
			assertEquals(List.of(Locale.UK, Locale.UK, Locale.FRANCE), defaultLocales());
		} finally {
			Locale.setDefault(former.get(0));
			Locale.setDefault(Locale.Category.DISPLAY, former.get(1));
			Locale.setDefault(Locale.Category.FORMAT, former.get(2));
		}
	}

	/**
	 * Its threads start before their test: one in the set-up of the class, one with
	 * each test instance. Each reads until its test stops it.
	 */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class EarlyThreadFixture {

		/** The thread the set-up of the class starts. */
		private static SteadyReader ofTheClass;

		/** The thread each instance starts. */
		private final SteadyReader ofTheInstance = SteadyReader.begin();

		/** The thread the set-up of each test starts. */
		private SteadyReader ofTheSetUp;

		/** Starts the thread of the class. */
		@BeforeAll
		static void startTheThreadOfTheClass() {
			ofTheClass = SteadyReader.begin();
		}

		/** Starts the thread of the set-up. */
		@BeforeEach
		void startTheThreadOfTheSetUp() {
			ofTheSetUp = SteadyReader.begin();
		}

		/**
		 * No thread was ever refused, up to the first test.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@PublicTest
		@Order(1)
		void threadsStartedBeforeTheTestCouldRead() throws InterruptedException {
			assertEquals("read", ofTheClass.finish());
			assertEquals("read", ofTheInstance.finish());
			assertEquals("read", ofTheSetUp.finish());
		}

		/**
		 * The threads were not refused in a repeated test either.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Public
		@RepeatedTest(2)
		@Order(2)
		void threadsOfARepeatedTestCouldRead() throws InterruptedException {
			assertEquals("read", ofTheInstance.finish());
			assertEquals("read", ofTheSetUp.finish());
		}

		/**
		 * The threads were not refused until a test factory ran either.
		 *
		 * @return a test that checks what the threads read
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Public
		@TestFactory
		@Order(3)
		List<DynamicTest> threadsOfAFactoryCouldRead() throws InterruptedException {
			List<String> outcomes = List.of(ofTheInstance.finish(), ofTheSetUp.finish());
			return List.of(DynamicTest.dynamicTest("both threads could read",
					() -> assertEquals(List.of("read", "read"), outcomes)));
		}
	}

	/** The early thread case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class EarlyThreadArchunitAspectJ extends EarlyThreadFixture {
	}

	/** The early thread case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class EarlyThreadArchunitInstrumentation extends EarlyThreadFixture {
	}

	/** The early thread case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class EarlyThreadWalaAspectJ extends EarlyThreadFixture {
	}

	/** The early thread case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class EarlyThreadWalaInstrumentation extends EarlyThreadFixture {
	}

	/**
	 * The early thread case under ArchUnit and AspectJ, with a set-up Ares does not
	 * guard.
	 */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class OpenSetUpArchunitAspectJ extends EarlyThreadFixture {
	}

	/**
	 * The early thread case under ArchUnit and instrumentation, with a set-up Ares
	 * does not guard.
	 */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class OpenSetUpArchunitInstrumentation extends EarlyThreadFixture {
	}

	/**
	 * The early thread case under WALA and AspectJ, with a set-up Ares does not
	 * guard.
	 */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class OpenSetUpWalaAspectJ extends EarlyThreadFixture {
	}

	/**
	 * The early thread case under WALA and instrumentation, with a set-up Ares does
	 * not guard.
	 */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class OpenSetUpWalaInstrumentation extends EarlyThreadFixture {
	}

	/**
	 * A thread that starts in a field of the test or in the set-up of the class may
	 * read what the policy allows, without a gap before its test. The set-up of a
	 * class without {@code @Public} is not guarded, and its thread is not refused
	 * either.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { EarlyThreadArchunitAspectJ.class, EarlyThreadArchunitInstrumentation.class,
			EarlyThreadWalaAspectJ.class, EarlyThreadWalaInstrumentation.class, OpenSetUpArchunitAspectJ.class,
			OpenSetUpArchunitInstrumentation.class, OpenSetUpWalaAspectJ.class, OpenSetUpWalaInstrumentation.class })
	void threadStartedBeforeItsTestIsNotRefused(Class<?> fixture) {
		assertTestsPass(fixture, 4);
	}

	/** Its threads live on into a later test of the same factory or template. */
	abstract static class ContainerFixture {

		/** The thread of the first invocation of the parameterised test. */
		private static SteadyReader ofTheFirstInvocation;

		/** The thread the set-up starts. */
		private SteadyReader ofTheSetUp;

		/** Starts the thread of the set-up. */
		@BeforeEach
		void startTheThreadOfTheSetUp() {
			ofTheSetUp = SteadyReader.begin();
		}

		/**
		 * Neither the thread of the set-up nor that of the factory is refused up to the
		 * last dynamic test.
		 *
		 * @return two tests, of which the last one stops the threads
		 */
		@Public
		@TestFactory
		List<DynamicTest> threadsOfAFactoryCouldRead() {
			SteadyReader ofTheFactory = SteadyReader.begin();
			return List.of(DynamicTest.dynamicTest("the threads live on", () -> assertTrue(ofTheFactory.isAlive())),
					DynamicTest.dynamicTest("both threads could read", () -> assertEquals(List.of("read", "read"),
							List.of(ofTheSetUp.finish(), ofTheFactory.finish()))));
		}

		/**
		 * The thread of the first invocation is not refused up to the second one.
		 *
		 * @param invocation the number of the invocation
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Public
		@ParameterizedTest
		@ValueSource(ints = { 1, 2 })
		void threadOfAnEarlierInvocationCouldRead(int invocation) throws InterruptedException {
			if (invocation == 1) {
				ofTheFirstInvocation = ofTheSetUp;
				return;
			}
			assertEquals(List.of("read", "read"), List.of(ofTheFirstInvocation.finish(), ofTheSetUp.finish()));
		}
	}

	/** The container case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ContainerArchunitAspectJ extends ContainerFixture {
	}

	/** The container case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ContainerArchunitInstrumentation extends ContainerFixture {
	}

	/** The container case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ContainerWalaAspectJ extends ContainerFixture {
	}

	/** The container case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ContainerWalaInstrumentation extends ContainerFixture {
	}

	/**
	 * A thread keeps the allowances of a test factory or a parameterised test from
	 * one of its tests to the next.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { ContainerArchunitAspectJ.class, ContainerArchunitInstrumentation.class,
			ContainerWalaAspectJ.class, ContainerWalaInstrumentation.class })
	void threadIsNotRefusedBetweenTheTestsOfAContainer(Class<?> fixture) {
		assertTestsPass(fixture, 4);
	}

	/** Its factory starts a thread and then fails. */
	abstract static class FailingFactoryFixture {

		/** The thread the factory starts. */
		private static SteadyReader ofTheFactory;

		/**
		 * Starts the thread and fails.
		 *
		 * @return nothing, as it always fails
		 */
		@Public
		@TestFactory
		List<DynamicTest> failsAfterStartingAThread() {
			ofTheFactory = SteadyReader.begin();
			throw new IllegalStateException("the factory fails on purpose");
		}
	}

	/** The failing factory under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class FailingFactoryArchunitAspectJ extends FailingFactoryFixture {
	}

	/** The failing factory under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class FailingFactoryArchunitInstrumentation extends FailingFactoryFixture {
	}

	/** The failing factory under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class FailingFactoryWalaAspectJ extends FailingFactoryFixture {
	}

	/** The failing factory under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class FailingFactoryWalaInstrumentation extends FailingFactoryFixture {
	}

	/**
	 * A test factory that fails has no test ahead, so its thread is refused.
	 *
	 * @param fixture the fixture of one mode
	 * @throws InterruptedException if waiting for the thread is interrupted
	 */
	@ParameterizedTest
	@ValueSource(classes = { FailingFactoryArchunitAspectJ.class, FailingFactoryArchunitInstrumentation.class,
			FailingFactoryWalaAspectJ.class, FailingFactoryWalaInstrumentation.class })
	void threadOfAFailingFactoryIsRefused(Class<?> fixture) throws InterruptedException {
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute().containerEvents()
				.assertStatistics(statistics -> statistics.failed(1));
		String outcome = FailingFactoryFixture.ofTheFactory.finish();
		assertTrue(outcome.startsWith("refused: "), outcome);
	}

	/** Its threads start in two set-up methods of a class without a policy. */
	abstract static class MethodPolicyFixture {

		/** The threads the set-up methods start. */
		private static final List<SteadyReader> OF_THE_SET_UP = new CopyOnWriteArrayList<>();

		/** Starts a thread. */
		@BeforeAll
		static void startAThread() {
			OF_THE_SET_UP.add(SteadyReader.begin());
		}

		/** Starts another thread. */
		@BeforeAll
		static void startAnotherThread() {
			OF_THE_SET_UP.add(SteadyReader.begin());
		}

		/**
		 * Stops both threads and checks that every read worked.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		static void assertThreadsCouldRead() throws InterruptedException {
			List<String> outcomes = new ArrayList<>();
			for (SteadyReader reader : OF_THE_SET_UP) {
				outcomes.add(reader.finish());
			}
			OF_THE_SET_UP.clear();
			assertEquals(List.of("read", "read"), outcomes);
		}
	}

	/** The unguarded set-up case under ArchUnit and AspectJ. */
	@Public
	static class MethodPolicyArchunitAspectJ extends MethodPolicyFixture {

		/**
		 * Neither thread was refused.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Test
		@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
		void threadsOfTheSetUpCouldRead() throws InterruptedException {
			assertThreadsCouldRead();
		}
	}

	/**
	 * The same under ArchUnit and AspectJ, with a deactivated policy on the class.
	 */
	@Policy(activated = false)
	@Public
	static class DeactivatedClassArchunitAspectJ extends MethodPolicyArchunitAspectJ {
	}

	/** The unguarded set-up case under ArchUnit and instrumentation. */
	@Public
	static class MethodPolicyArchunitInstrumentation extends MethodPolicyFixture {

		/**
		 * Neither thread was refused.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Test
		@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
		void threadsOfTheSetUpCouldRead() throws InterruptedException {
			assertThreadsCouldRead();
		}
	}

	/**
	 * The same under ArchUnit and instrumentation, with a deactivated policy on the
	 * class.
	 */
	@Policy(activated = false)
	@Public
	static class DeactivatedClassArchunitInstrumentation extends MethodPolicyArchunitInstrumentation {
	}

	/** The unguarded set-up case under WALA and AspectJ. */
	@Public
	static class MethodPolicyWalaAspectJ extends MethodPolicyFixture {

		/**
		 * Neither thread was refused.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Test
		@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
		void threadsOfTheSetUpCouldRead() throws InterruptedException {
			assertThreadsCouldRead();
		}
	}

	/** The same under WALA and AspectJ, with a deactivated policy on the class. */
	@Policy(activated = false)
	@Public
	static class DeactivatedClassWalaAspectJ extends MethodPolicyWalaAspectJ {
	}

	/** The unguarded set-up case under WALA and instrumentation. */
	@Public
	static class MethodPolicyWalaInstrumentation extends MethodPolicyFixture {

		/**
		 * Neither thread was refused.
		 *
		 * @throws InterruptedException if waiting for a thread is interrupted
		 */
		@Test
		@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
		void threadsOfTheSetUpCouldRead() throws InterruptedException {
			assertThreadsCouldRead();
		}
	}

	/**
	 * The same under WALA and instrumentation, with a deactivated policy on the
	 * class.
	 */
	@Policy(activated = false)
	@Public
	static class DeactivatedClassWalaInstrumentation extends MethodPolicyWalaInstrumentation {
	}

	/**
	 * A thread that starts in the set-up of a class without a policy is not refused
	 * before its test, also when an Ares test ran earlier, as in the second run.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { MethodPolicyArchunitAspectJ.class, MethodPolicyArchunitInstrumentation.class,
			MethodPolicyWalaAspectJ.class, MethodPolicyWalaInstrumentation.class, DeactivatedClassArchunitAspectJ.class,
			DeactivatedClassArchunitInstrumentation.class, DeactivatedClassWalaAspectJ.class,
			DeactivatedClassWalaInstrumentation.class })
	void threadOfAnUnguardedSetUpIsNotRefused(Class<?> fixture) {
		assertTestsPass(fixture, 1);
		assertTestsPass(fixture, 1);
	}

	/** Its thread outlives its test, and the set-down has no policy. */
	abstract static class ClassPhaseFixture {

		/**
		 * The thread the test left running may read nothing in the set-down.
		 *
		 * @throws InterruptedException if waiting for the thread is interrupted
		 */
		@AfterAll
		static void leftoverThreadIsRefusedInTheSetDown() throws InterruptedException {
			LingeringReader.release();
			LingeringReader.awaitFinished();
			assertTrue(LingeringReader.outcome().startsWith("refused: "), LingeringReader.outcome());
		}
	}

	/**
	 * The set-down case under ArchUnit and AspectJ, with a policy on the test only.
	 */
	@Public
	static class ClassPhaseArchunitAspectJ extends ClassPhaseFixture {

		/** Leaves a thread waiting when the test ends. */
		@Test
		@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
		void testEndsWhileItsThreadStillWaits() {
			LingeringReader.startWaiting();
		}
	}

	/**
	 * The set-down case under ArchUnit and instrumentation, with a policy on the
	 * test only.
	 */
	@Public
	static class ClassPhaseArchunitInstrumentation extends ClassPhaseFixture {

		/** Leaves a thread waiting when the test ends. */
		@Test
		@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
		void testEndsWhileItsThreadStillWaits() {
			LingeringReader.startWaiting();
		}
	}

	/** The set-down case under WALA and AspectJ, with a policy on the test only. */
	@Public
	static class ClassPhaseWalaAspectJ extends ClassPhaseFixture {

		/** Leaves a thread waiting when the test ends. */
		@Test
		@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
		void testEndsWhileItsThreadStillWaits() {
			LingeringReader.startWaiting();
		}
	}

	/**
	 * The set-down case under WALA and instrumentation, with a policy on the test
	 * only.
	 */
	@Public
	static class ClassPhaseWalaInstrumentation extends ClassPhaseFixture {

		/** Leaves a thread waiting when the test ends. */
		@Test
		@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
		void testEndsWhileItsThreadStillWaits() {
			LingeringReader.startWaiting();
		}
	}

	/**
	 * A set-down without a policy lifts nothing for code a test left running.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { ClassPhaseArchunitAspectJ.class, ClassPhaseArchunitInstrumentation.class,
			ClassPhaseWalaAspectJ.class, ClassPhaseWalaInstrumentation.class })
	void leftoverThreadIsRefusedInASetDownWithoutAPolicy(Class<?> fixture) {
		SummaryGeneratingListener results = new SummaryGeneratingListener();
		LauncherFactory.create()
				.execute(LauncherDiscoveryRequestBuilder.request().selectors(selectClass(fixture)).build(), results);
		assertEquals(List.of(), results.getSummary().getFailures().stream()
				.map(failure -> String.valueOf(failure.getException())).toList());
		assertEquals(1, results.getSummary().getTestsSucceededCount());
	}

	/** An instructor's own clean-up, which reads a file. */
	public static class ReadingCleanUp implements AfterEachCallback, AfterAllCallback {

		/** What the clean-up could read, in the order it ran. */
		private static final List<String> OUTCOMES = new CopyOnWriteArrayList<>();

		/** Reads after a test. */
		@Override
		public void afterEach(ExtensionContext context) {
			OUTCOMES.add(new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** Reads after the last test of a class. */
		@Override
		public void afterAll(ExtensionContext context) {
			OUTCOMES.add(new ProviderReader(FORBIDDEN_FILE).outcome());
		}
	}

	/** Its test runs on a thread of its own, as JUnit's timeout can ask for. */
	@ExtendWith(ReadingCleanUp.class)
	abstract static class SeparateThreadFixture {

		/** Ends on the separate thread. */
		@PublicTest
		@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
		void testEndsOnAThreadOfItsOwn() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}
	}

	/** The separate thread case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class SeparateThreadArchunitAspectJ extends SeparateThreadFixture {
	}

	/** The separate thread case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class SeparateThreadArchunitInstrumentation extends SeparateThreadFixture {
	}

	/** The separate thread case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class SeparateThreadWalaAspectJ extends SeparateThreadFixture {
	}

	/** The separate thread case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class SeparateThreadWalaInstrumentation extends SeparateThreadFixture {
	}

	/**
	 * After a test on a thread of its own, the thread JUnit goes on with is
	 * unchecked, so an instructor's clean-up works as after any other test.
	 *
	 * @param fixture the fixture of one mode
	 */
	@ParameterizedTest
	@ValueSource(classes = { SeparateThreadArchunitAspectJ.class, SeparateThreadArchunitInstrumentation.class,
			SeparateThreadWalaAspectJ.class, SeparateThreadWalaInstrumentation.class })
	void cleanUpAfterATestOnAThreadOfItsOwnIsUnchecked(Class<?> fixture) {
		ReadingCleanUp.OUTCOMES.clear();
		assertTestsPass(fixture, 1);
		assertEquals(List.of("read", "read"), ReadingCleanUp.OUTCOMES);
	}

	/**
	 * Lets student code read a file each time it is asked, on the thread that runs
	 * this task.
	 */
	private static final class ReadingOnDemand implements Runnable {

		/** Lets the next read begin. */
		private final Semaphore asked = new Semaphore(0);

		/** Tells that the read is over. */
		private final Semaphore answered = new Semaphore(0);

		/** The student code that reads next. */
		private volatile WorkerReader next;

		/** Reads whenever asked, until its thread is interrupted. */
		@Override
		public void run() {
			try {
				while (true) {
					asked.acquire();
					next.run();
					answered.release();
				}
			} catch (@SuppressWarnings("unused") InterruptedException stopped) {
				Thread.currentThread().interrupt();
			}
		}

		/**
		 * Lets the student code read on the thread of this task.
		 *
		 * @param file the file to read
		 * @return {@code read}, or how the outcome starts otherwise
		 * @throws InterruptedException if waiting for the read is interrupted
		 */
		String read(String file) throws InterruptedException {
			WorkerReader reader = new WorkerReader(file);
			next = reader;
			asked.release();
			assertTrue(answered.tryAcquire(WAIT_LIMIT_NANOS, TimeUnit.NANOSECONDS), "the thread did not read");
			return reader.outcome().replaceFirst("(?s)^refused: .*", "refused");
		}
	}

	/** A thread that hides its number, as student code can. */
	private static final class ThreadWithAFalseNumber extends Thread {

		/**
		 * Creates it without inherited values, so only its number tells its age.
		 *
		 * @param task what it runs
		 */
		ThreadWithAFalseNumber(Runnable task) {
			super(null, task, "false-number", 0, false);
		}

		/** Says a number no thread has. */
		@Override
		@SuppressWarnings("deprecation")
		public long getId() {
			return Long.MAX_VALUE;
		}
	}

	/** The tasks of the threads a fixture left running, by how each was made. */
	private static final Map<String, ReadingOnDemand> LEFT_OVER = new LinkedHashMap<>();

	/** What stops the threads of the fixtures again. */
	private static final List<Runnable> STOPS = new ArrayList<>();

	/**
	 * Starts a thread as a daemon, so it never keeps the test JVM alive.
	 *
	 * @param thread the thread
	 */
	private static void startUntilStopped(Thread thread) {
		thread.setDaemon(true);
		thread.start();
		STOPS.add(thread::interrupt);
	}

	/**
	 * Leaves a plain thread running.
	 *
	 * @param name how the thread was made
	 */
	private static void leaveAThread(String name) {
		ReadingOnDemand task = new ReadingOnDemand();
		LEFT_OVER.put(name, task);
		startUntilStopped(new Thread(task, name));
	}

	/**
	 * Starts a single worker.
	 *
	 * @return its pool
	 */
	private static ExecutorService poolUntilStopped() {
		ExecutorService pool = Executors.newSingleThreadExecutor(task -> {
			Thread worker = new Thread(task, "worker");
			worker.setDaemon(true);
			return worker;
		});
		STOPS.add(pool::shutdownNow);
		return pool;
	}

	/** Stops every thread of the fixtures. */
	private static void stopTheThreads() {
		STOPS.forEach(Runnable::run);
		STOPS.clear();
		LEFT_OVER.clear();
	}

	/**
	 * Lets each left-over thread read the file the policy allows, which none may
	 * once its test has ended.
	 *
	 * @throws InterruptedException if waiting for a read is interrupted
	 */
	private static void assertEveryLeftOverThreadIsRefused() throws InterruptedException {
		Map<String, String> expected = new LinkedHashMap<>();
		Map<String, String> outcomes = new LinkedHashMap<>();
		for (Map.Entry<String, ReadingOnDemand> thread : LEFT_OVER.entrySet()) {
			expected.put(thread.getKey(), "refused");
			outcomes.put(thread.getKey(), thread.getValue().read(TRUSTED_FILE));
		}
		assertEquals(expected, outcomes);
	}

	/**
	 * Lets student code read a forbidden file on threads made just now and on the
	 * common pool, which nothing may refuse outside a supervised test.
	 *
	 * @throws Exception if a read fails in another way
	 */
	private static void assertHelpersMadeNowMayRead() throws Exception {
		ReadingOnDemand thread = new ReadingOnDemand();
		startUntilStopped(new Thread(thread, "helper"));
		ReadingOnDemand withoutInheritance = new ReadingOnDemand();
		startUntilStopped(new Thread(null, withoutInheritance, "helper", 0, false));
		ReadingOnDemand worker = new ReadingOnDemand();
		poolUntilStopped().execute(worker);
		WorkerReader onTheCommonPool = new WorkerReader(FORBIDDEN_FILE);
		CompletableFuture.runAsync(onTheCommonPool).get();
		assertEquals(List.of("read", "read", "read", "read"), List.of(thread.read(FORBIDDEN_FILE),
				withoutInheritance.read(FORBIDDEN_FILE), worker.read(FORBIDDEN_FILE), onTheCommonPool.outcome()));
	}

	/**
	 * Leaves a thread running from each kind of supervised phase, and checks them
	 * in a test with a deactivated policy.
	 */
	@Public
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class LeavingFixture {

		/** Whether an instance of this fixture was already built. */
		private static boolean built;

		/** Lets the first task of the worker end with a failure. */
		private static final Semaphore FAIL_NOW = new Semaphore(0);

		/** Leaves a thread of the constructor of the first test. */
		LeavingFixture() {
			if (!built) {
				built = true;
				leaveAThread("constructor");
			}
		}

		/** Leaves a thread of the set-up. */
		@BeforeAll
		static void setUpLeavesAThread() {
			built = false;
			leaveAThread("set-up");
		}

		/**
		 * Leaves threads of every kind. While the test runs, they may read what the
		 * policy allows.
		 *
		 * @throws Exception if a thread cannot be made
		 */
		@Test
		@Order(1)
		void testLeavesThreads() throws Exception {
			leaveAThread("thread");
			ReadingOnDemand withoutInheritance = new ReadingOnDemand();
			LEFT_OVER.put("without inheritance", withoutInheritance);
			startUntilStopped(new Thread(null, withoutInheritance, "left over", 0, false));
			ReadingOnDemand falseNumber = new ReadingOnDemand();
			LEFT_OVER.put("false number", falseNumber);
			startUntilStopped(new ThreadWithAFalseNumber(falseNumber));
			ReadingOnDemand worker = new ReadingOnDemand();
			LEFT_OVER.put("worker", worker);
			poolUntilStopped().execute(worker);
			if (Runtime.version().feature() >= 21) {
				ReadingOnDemand virtual = new ReadingOnDemand();
				LEFT_OVER.put("virtual", virtual);
				Thread made = (Thread) Thread.class.getMethod("startVirtualThread", Runnable.class).invoke(null,
						virtual);
				STOPS.add(made::interrupt);
			}
			for (ReadingOnDemand thread : LEFT_OVER.values()) {
				assertEquals("read", thread.read(TRUSTED_FILE));
				assertEquals("refused", thread.read(FORBIDDEN_FILE));
			}
		}

		/**
		 * Leaves a worker whose first task fails only after the test, so its pool then
		 * makes another one for the task that waits.
		 */
		@Test
		@Order(2)
		void testLeavesAFailingWorker() {
			ExecutorService pool = poolUntilStopped();
			pool.execute(() -> {
				Thread.currentThread().setUncaughtExceptionHandler((thread, failure) -> thread.interrupt());
				FAIL_NOW.acquireUninterruptibly();
				throw new IllegalStateException("the task fails on purpose");
			});
			ReadingOnDemand waiting = new ReadingOnDemand();
			LEFT_OVER.put("replaced worker", waiting);
			pool.execute(waiting);
		}

		/** Leaves a thread made on the thread of a strict timeout. */
		@Test
		@StrictTimeout(60)
		@Order(3)
		void testWithATimeLimitLeavesAThread() {
			leaveAThread("time limit");
		}

		/**
		 * The argument source, which leaves a thread too.
		 *
		 * @return one argument
		 */
		static Stream<String> source() {
			leaveAThread("argument source");
			return Stream.of("invocation");
		}

		/**
		 * Leaves a thread of one invocation.
		 *
		 * @param name how the thread was made
		 */
		@ParameterizedTest
		@MethodSource("source")
		@Order(4)
		void invocationLeavesAThread(String name) {
			leaveAThread(name);
		}

		/**
		 * With a deactivated policy, left-over threads stay refused, while the test
		 * itself and its helpers run with no restrictions.
		 *
		 * @throws Exception if a read fails in another way
		 */
		@Test
		@Policy(activated = false)
		@Order(5)
		void deactivatedTestLiftsNothingForThem() throws Exception {
			FAIL_NOW.release();
			assertEveryLeftOverThreadIsRefused();
			assertHelpersMadeNowMayRead();
			assertEquals("read", new ProviderReader(FORBIDDEN_FILE).outcome());
		}
	}

	/**
	 * Lets student code run on until the fixtures stop, whatever interrupts it, on
	 * the thread JUnit made for a time limit.
	 *
	 * @param name the phase it runs in
	 */
	private static void ignoreTheTimeLimit(String name) {
		ReadingOnDemand task = new ReadingOnDemand();
		LEFT_OVER.put(name, task);
		Thread thread = Thread.currentThread();
		AtomicBoolean stopped = new AtomicBoolean();
		STOPS.add(() -> {
			stopped.set(true);
			thread.interrupt();
		});
		while (!Thread.interrupted() || !stopped.get()) {
			task.run();
		}
	}

	/** Its set-up and its clean-up run on after their time limits. */
	@Public
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	abstract static class EndlessSetUpFixture {

		/** Ignores its time limit, so the test below never runs. */
		@BeforeEach
		@Timeout(1)
		void setUpGoesOn() {
			ignoreTheTimeLimit("set-up of the test");
		}

		/** Never runs. */
		@Test
		void neverRuns() {
		}

		/** Ignores its time limit too, while the set-up still runs. */
		@AfterEach
		@Timeout(1)
		void cleanUpGoesOn() {
			ignoreTheTimeLimit("clean-up of the test");
		}
	}

	/** The set-up of the class runs on after its time limit. */
	@Public
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	abstract static class EndlessClassSetUpFixture {

		/** Ignores its time limit, so the test below never runs. */
		@BeforeAll
		@Timeout(1)
		static void setUpGoesOn() {
			ignoreTheTimeLimit("set-up of the class");
		}

		/** Never runs. */
		@Test
		void neverRuns() {
		}
	}

	/** A class without Ares, which runs after the fixture above. */
	static class PlainAfterLeftOverThreads {

		/**
		 * A plain test lifts the checks only for itself and what it makes.
		 *
		 * @throws Exception if a read fails in another way
		 */
		@Test
		void plainTestLiftsNothingForThem() throws Exception {
			assertEveryLeftOverThreadIsRefused();
			assertHelpersMadeNowMayRead();
			assertEquals("read", new ProviderReader(FORBIDDEN_FILE).outcome());
		}
	}

	/**
	 * A parameterised class with a policy and a deactivated test, whose set-up runs
	 * on a thread of its own.
	 */
	@Public
	@ParameterizedClass
	@ValueSource(ints = { 1, 2 })
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class DeactivatedInsideFixture {

		/** The number of the run, which JUnit needs. */
		@Parameter
		int run;

		/**
		 * Lets JUnit start the thread that watches its time limits, as it does for the
		 * first one. It lives on, so a test that starts it would seem to leak it.
		 */
		@BeforeAll
		@Timeout(60)
		static void startTheWatchOfJUnit() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** What the set-up could read in the test that runs now. */
		private String setUp;

		/**
		 * Reads on the thread JUnit gives it, and on a helper made there. That is a
		 * thread of its own if the test method or the class asks for one, as JUnit
		 * ignores what a set-up method asks for.
		 *
		 * @throws InterruptedException if waiting for the helper is interrupted
		 */
		@BeforeEach
		@Timeout(60)
		void setUpReads() throws InterruptedException {
			ReadingOnDemand helper = new ReadingOnDemand();
			startUntilStopped(new Thread(helper, "helper of the set-up"));
			setUp = helper.read(FORBIDDEN_FILE) + new ProviderReader(FORBIDDEN_FILE).outcome();
		}

		/** The supervised test leaves a thread running. */
		@Test
		@Order(1)
		void testLeavesAThread() {
			assertEquals("refusedrefused", setUp);
			leaveAThread("test in the class " + run);
		}

		/**
		 * The test may do everything. A left-over thread has what the policy of the
		 * class allows, as between two tests.
		 *
		 * @throws Exception if a read fails in another way
		 */
		@Test
		@Policy(activated = false)
		@Order(2)
		void deactivatedTestMayDoEverything() throws Exception {
			assertEquals("readread", setUp);
			assertEquals("read", new ProviderReader(FORBIDDEN_FILE).outcome());
			assertHelpersMadeNowMayRead();
			for (ReadingOnDemand thread : LEFT_OVER.values()) {
				assertEquals("refused", thread.read(FORBIDDEN_FILE));
				assertEquals("read", thread.read(TRUSTED_FILE));
			}
		}

		/**
		 * The same for a test on a thread of its own, whose set-up has one as well.
		 *
		 * @throws Exception if a read fails in another way
		 */
		@Test
		@Policy(activated = false)
		@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
		@Order(3)
		void deactivatedTestOnAThreadOfItsOwnMayDoEverything() throws Exception {
			deactivatedTestMayDoEverything();
		}

		/**
		 * The policy of the class holds again.
		 *
		 * @throws InterruptedException if waiting for a read is interrupted
		 */
		@Test
		@Order(4)
		void laterTestHasThePolicyOfTheClass() throws InterruptedException {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
			assertEquals("read", new ProviderReader(TRUSTED_FILE).outcome());
			assertEquals("read", LEFT_OVER.get("test in the class " + run).read(TRUSTED_FILE));
		}
	}

	/** A thread of the set-up that is still needed after a deactivated test. */
	@Public
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class ThreadOfTheSetUpFixture {

		/** The task of the thread. */
		private static ReadingOnDemand ofTheSetUp;

		/** Starts the thread. */
		@BeforeAll
		static void startAThread() {
			ofTheSetUp = new ReadingOnDemand();
			startUntilStopped(new Thread(ofTheSetUp, "set-up"));
		}

		/**
		 * The thread keeps what the policy of the class allows, and no more.
		 *
		 * @throws InterruptedException if waiting for a read is interrupted
		 */
		@Test
		@Policy(activated = false)
		@Order(1)
		void threadKeepsItsAllowancesInADeactivatedTest() throws InterruptedException {
			assertEquals("read", ofTheSetUp.read(TRUSTED_FILE));
			assertEquals("refused", ofTheSetUp.read(FORBIDDEN_FILE));
		}

		/**
		 * The thread works in the next supervised test as well.
		 *
		 * @throws InterruptedException if waiting for a read is interrupted
		 */
		@Test
		@Order(2)
		void threadReadsInTheSupervisedTest() throws InterruptedException {
			assertEquals("read", ofTheSetUp.read(TRUSTED_FILE));
		}
	}

	/** The left-over thread case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LeavingArchunitAspectJ extends LeavingFixture {
	}

	/** The left-over thread case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LeavingArchunitInstrumentation extends LeavingFixture {
	}

	/** The left-over thread case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LeavingWalaAspectJ extends LeavingFixture {
	}

	/** The left-over thread case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LeavingWalaInstrumentation extends LeavingFixture {
	}

	/** The deactivated test case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class DeactivatedInsideArchunitAspectJ extends DeactivatedInsideFixture {
	}

	/** The same with every phase on a thread of its own. */
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	static class DeactivatedApartArchunitAspectJ extends DeactivatedInsideArchunitAspectJ {
	}

	/** The deactivated test case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class DeactivatedInsideArchunitInstrumentation extends DeactivatedInsideFixture {
	}

	/** The same with every phase on a thread of its own. */
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	static class DeactivatedApartArchunitInstrumentation extends DeactivatedInsideArchunitInstrumentation {
	}

	/** The deactivated test case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class DeactivatedInsideWalaAspectJ extends DeactivatedInsideFixture {
	}

	/** The same with every phase on a thread of its own. */
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	static class DeactivatedApartWalaAspectJ extends DeactivatedInsideWalaAspectJ {
	}

	/** The deactivated test case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class DeactivatedInsideWalaInstrumentation extends DeactivatedInsideFixture {
	}

	/** The same with every phase on a thread of its own. */
	@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	static class DeactivatedApartWalaInstrumentation extends DeactivatedInsideWalaInstrumentation {
	}

	/** The set-up thread case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ThreadOfTheSetUpArchunitAspectJ extends ThreadOfTheSetUpFixture {
	}

	/** The set-up thread case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ThreadOfTheSetUpArchunitInstrumentation extends ThreadOfTheSetUpFixture {
	}

	/** The set-up thread case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ThreadOfTheSetUpWalaAspectJ extends ThreadOfTheSetUpFixture {
	}

	/** The set-up thread case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ThreadOfTheSetUpWalaInstrumentation extends ThreadOfTheSetUpFixture {
	}

	/**
	 * Runs a fixture whose phases ignore their time limits, and then a plain class.
	 * Only the fixture may fail, as the plain class expects each of these phases to
	 * be refused while it may do everything itself.
	 *
	 * @param fixture the fixture of one mode
	 * @param phases  how many of its phases run on
	 */
	private static void assertPhasesThatGoOnAreRefused(Class<?> fixture, int phases) {
		SummaryGeneratingListener results = new SummaryGeneratingListener();
		int goingOn;
		try {
			LauncherFactory.create()
					.execute(LauncherDiscoveryRequestBuilder.request()
							.selectors(selectClass(fixture), selectClass(PlainAfterLeftOverThreads.class)).build(),
							results);
			goingOn = LEFT_OVER.size();
		} finally {
			stopTheThreads();
		}
		assertEquals(phases, goingOn);
		assertEquals(List.of(TimeoutException.class),
				results.getSummary().getFailures().stream().map(failure -> (Object) failure.getException().getClass())
						.toList(),
				() -> results.getSummary().getFailures().stream().map(failure -> failure.getException().toString())
						.toList().toString());
		assertEquals(1, results.getSummary().getTestsSucceededCount());
	}

	/** The endless set-up case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSetUpArchunitAspectJ extends EndlessSetUpFixture {
	}

	/** The endless class set-up case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessClassSetUpArchunitAspectJ extends EndlessClassSetUpFixture {
	}

	/** A phase that ignores its time limit stays checked, ArchUnit and AspectJ. */
	@Test
	void phaseThatIgnoresItsTimeLimitIsRefusedMavenArchunitAspectJ() {
		assertAll(() -> assertPhasesThatGoOnAreRefused(EndlessSetUpArchunitAspectJ.class, 2),
				() -> assertPhasesThatGoOnAreRefused(EndlessClassSetUpArchunitAspectJ.class, 1));
	}

	/** The endless set-up case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSetUpArchunitInstrumentation extends EndlessSetUpFixture {
	}

	/** The endless class set-up case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessClassSetUpArchunitInstrumentation extends EndlessClassSetUpFixture {
	}

	/**
	 * A phase that ignores its time limit stays checked, ArchUnit and
	 * instrumentation.
	 */
	@Test
	void phaseThatIgnoresItsTimeLimitIsRefusedMavenArchunitInstrumentation() {
		assertAll(() -> assertPhasesThatGoOnAreRefused(EndlessSetUpArchunitInstrumentation.class, 2),
				() -> assertPhasesThatGoOnAreRefused(EndlessClassSetUpArchunitInstrumentation.class, 1));
	}

	/** The endless set-up case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSetUpWalaAspectJ extends EndlessSetUpFixture {
	}

	/** The endless class set-up case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessClassSetUpWalaAspectJ extends EndlessClassSetUpFixture {
	}

	/** A phase that ignores its time limit stays checked, WALA and AspectJ. */
	@Test
	void phaseThatIgnoresItsTimeLimitIsRefusedMavenWalaAspectJ() {
		assertAll(() -> assertPhasesThatGoOnAreRefused(EndlessSetUpWalaAspectJ.class, 2),
				() -> assertPhasesThatGoOnAreRefused(EndlessClassSetUpWalaAspectJ.class, 1));
	}

	/** The endless set-up case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSetUpWalaInstrumentation extends EndlessSetUpFixture {
	}

	/** The endless class set-up case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessClassSetUpWalaInstrumentation extends EndlessClassSetUpFixture {
	}

	/**
	 * A phase that ignores its time limit stays checked, WALA and instrumentation.
	 */
	@Test
	void phaseThatIgnoresItsTimeLimitIsRefusedMavenWalaInstrumentation() {
		assertAll(() -> assertPhasesThatGoOnAreRefused(EndlessSetUpWalaInstrumentation.class, 2),
				() -> assertPhasesThatGoOnAreRefused(EndlessClassSetUpWalaInstrumentation.class, 1));
	}

	/**
	 * Runs a fixture and then a plain class, checks that all of their tests passed,
	 * and stops the threads they left.
	 *
	 * @param fixture the fixture of one mode
	 * @param count   how many tests both have
	 */
	private static void assertPassesWithAPlainClassAfterIt(Class<?> fixture, int count) {
		SummaryGeneratingListener results = new SummaryGeneratingListener();
		try {
			LauncherFactory.create()
					.execute(LauncherDiscoveryRequestBuilder.request()
							.selectors(selectClass(fixture), selectClass(PlainAfterLeftOverThreads.class)).build(),
							results);
		} finally {
			stopTheThreads();
		}
		assertEquals(List.of(), results.getSummary().getFailures().stream()
				.map(failure -> failure.getTestIdentifier().getDisplayName() + ": " + failure.getException()).toList());
		assertEquals(count, results.getSummary().getTestsSucceededCount());
	}

	/**
	 * Left-over threads stay refused in deactivated and plain tests, under ArchUnit
	 * and AspectJ.
	 */
	@Test
	void leftOverThreadsStayRefusedInUnguardedTestsMavenArchunitAspectJ() {
		assertPassesWithAPlainClassAfterIt(LeavingArchunitAspectJ.class, 6);
	}

	/**
	 * Left-over threads stay refused in deactivated and plain tests, under ArchUnit
	 * and instrumentation.
	 */
	@Test
	void leftOverThreadsStayRefusedInUnguardedTestsMavenArchunitInstrumentation() {
		assertPassesWithAPlainClassAfterIt(LeavingArchunitInstrumentation.class, 6);
	}

	/**
	 * Left-over threads stay refused in deactivated and plain tests, under WALA and
	 * AspectJ.
	 */
	@Test
	void leftOverThreadsStayRefusedInUnguardedTestsMavenWalaAspectJ() {
		assertPassesWithAPlainClassAfterIt(LeavingWalaAspectJ.class, 6);
	}

	/**
	 * Left-over threads stay refused in deactivated and plain tests, under WALA and
	 * instrumentation.
	 */
	@Test
	void leftOverThreadsStayRefusedInUnguardedTestsMavenWalaInstrumentation() {
		assertPassesWithAPlainClassAfterIt(LeavingWalaInstrumentation.class, 6);
	}

	/**
	 * A deactivated test in a class with a policy is not refused, under ArchUnit
	 * and AspectJ.
	 */
	@Test
	void deactivatedTestInAnActiveClassMayDoEverythingMavenArchunitAspectJ() {
		assertPassesWithAPlainClassAfterIt(DeactivatedInsideArchunitAspectJ.class, 9);
		assertPassesWithAPlainClassAfterIt(DeactivatedApartArchunitAspectJ.class, 9);
	}

	/**
	 * A deactivated test in a class with a policy is not refused, under ArchUnit
	 * and instrumentation.
	 */
	@Test
	void deactivatedTestInAnActiveClassMayDoEverythingMavenArchunitInstrumentation() {
		assertPassesWithAPlainClassAfterIt(DeactivatedInsideArchunitInstrumentation.class, 9);
		assertPassesWithAPlainClassAfterIt(DeactivatedApartArchunitInstrumentation.class, 9);
	}

	/**
	 * A deactivated test in a class with a policy is not refused, under WALA and
	 * AspectJ.
	 */
	@Test
	void deactivatedTestInAnActiveClassMayDoEverythingMavenWalaAspectJ() {
		assertPassesWithAPlainClassAfterIt(DeactivatedInsideWalaAspectJ.class, 9);
		assertPassesWithAPlainClassAfterIt(DeactivatedApartWalaAspectJ.class, 9);
	}

	/**
	 * A deactivated test in a class with a policy is not refused, under WALA and
	 * instrumentation.
	 */
	@Test
	void deactivatedTestInAnActiveClassMayDoEverythingMavenWalaInstrumentation() {
		assertPassesWithAPlainClassAfterIt(DeactivatedInsideWalaInstrumentation.class, 9);
		assertPassesWithAPlainClassAfterIt(DeactivatedApartWalaInstrumentation.class, 9);
	}

	/** A set-up thread outlives a deactivated test, under ArchUnit and AspectJ. */
	@Test
	void threadOfTheSetUpKeepsItsAllowancesMavenArchunitAspectJ() {
		assertPassesWithAPlainClassAfterIt(ThreadOfTheSetUpArchunitAspectJ.class, 3);
	}

	/**
	 * A set-up thread outlives a deactivated test, under ArchUnit and
	 * instrumentation.
	 */
	@Test
	void threadOfTheSetUpKeepsItsAllowancesMavenArchunitInstrumentation() {
		assertPassesWithAPlainClassAfterIt(ThreadOfTheSetUpArchunitInstrumentation.class, 3);
	}

	/** A set-up thread outlives a deactivated test, under WALA and AspectJ. */
	@Test
	void threadOfTheSetUpKeepsItsAllowancesMavenWalaAspectJ() {
		assertPassesWithAPlainClassAfterIt(ThreadOfTheSetUpWalaAspectJ.class, 3);
	}

	/**
	 * A set-up thread outlives a deactivated test, under WALA and instrumentation.
	 */
	@Test
	void threadOfTheSetUpKeepsItsAllowancesMavenWalaInstrumentation() {
		assertPassesWithAPlainClassAfterIt(ThreadOfTheSetUpWalaInstrumentation.class, 3);
	}
}
