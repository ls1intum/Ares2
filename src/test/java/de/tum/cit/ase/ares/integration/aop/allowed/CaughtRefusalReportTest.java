package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.ProviderReader;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.ThrowingReader;

/**
 * A refusal that the tested code or the test catches leaves one line on the
 * error output Ares found first, and never changes a result. Nothing is written
 * for a hidden test. Each case runs a fixture through the JUnit engine.
 */
class CaughtRefusalReportTest {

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
	/** A forbidden file whose name breaks the line, where names may do that. */
	private static final String BROKEN_NAME = File.separatorChar == '/' ? "first\nsecond" : "first-second";

	/** A deadline long gone, so a hidden test runs. */
	private static final String PASSED = "2000-01-01 00:00 UTC";

	/** What the replaced error output received. */
	private final ByteArrayOutputStream written = new ByteArrayOutputStream();
	/** The error output Ares found first in this JVM. */
	private PrintStream foundFirst;

	/**
	 * Puts a recording stream in the place of the error output Ares found first,
	 * and restores the file an earlier allowed delete test may have removed.
	 *
	 * @throws ReflectiveOperationException if the stream cannot be replaced
	 * @throws IOException                  if the file cannot be created
	 */
	@BeforeEach
	void recordTheErrorOutput() throws ReflectiveOperationException, IOException {
		foundFirst = IOTester.consoleStreamsFoundFirst()[1];
		streamsFoundFirst()[1] = new PrintStream(written, true, StandardCharsets.UTF_8);
		if (Files.notExists(Path.of(TRUSTED_FILE))) {
			Files.createFile(Path.of(TRUSTED_FILE));
		}
	}

	/**
	 * Puts the error output back.
	 *
	 * @throws ReflectiveOperationException if it cannot be put back
	 */
	@AfterEach
	void putTheErrorOutputBack() throws ReflectiveOperationException {
		streamsFoundFirst()[1] = foundFirst;
	}

	/**
	 * Reads the array of streams that {@link IOTester} keeps.
	 *
	 * @return the array itself
	 * @throws ReflectiveOperationException if it cannot be read
	 */
	private static PrintStream[] streamsFoundFirst() throws ReflectiveOperationException {
		Field streams = IOTester.class.getDeclaredField("consoleStreamsFoundFirst");
		streams.setAccessible(true);
		return (PrintStream[]) streams.get(null);
	}

	/**
	 * Runs fixtures one after the other and gives what Ares wrote.
	 *
	 * @param succeeded how many tests pass
	 * @param failed    how many tests fail
	 * @param fixtures  the fixtures
	 * @return the lines, without the empty text of an empty output
	 */
	private List<String> linesOf(int succeeded, int failed, Class<?>... fixtures) {
		EngineTestKit.engine("junit-jupiter")
				.selectors(
						Arrays.stream(fixtures).map(fixture -> selectClass(fixture)).toArray(DiscoverySelector[]::new))
				.configurationParameter("junit.jupiter.testclass.order.default",
						"org.junit.jupiter.api.ClassOrderer$ClassName")
				.execute().testEvents().assertStatistics(statistics -> statistics.succeeded(succeeded).failed(failed));
		return written.toString(StandardCharsets.UTF_8).lines().toList();
	}

	/**
	 * Checks that a test got one line, and that it names a file.
	 *
	 * @param lines what Ares wrote
	 * @param test  the class and method
	 * @param file  the file the refusal is about
	 */
	private static void assertOneLine(List<String> lines, String test, String file) {
		List<String> ofTheTest = lines.stream().filter(line -> line.startsWith("Ares note on " + test + ": ")).toList();
		assertEquals(1, ofTheTest.size(), () -> test + " in " + lines);
		assertTrue(ofTheTest.get(0).contains("refused, but the refusal is not the reported failure of the test")
				&& ofTheTest.get(0).contains(file), ofTheTest.get(0));
	}

	/** Public tests, of which some catch a refusal. */
	@UseLocale("en")
	abstract static class PublicFixture {

		/** A caught refusal, met twice, gets one line. */
		@PublicTest
		void caughtTwice() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** An allowed read gets no line. */
		@PublicTest
		void allowed() {
			assertEquals("read", new ProviderReader(TRUSTED_FILE).outcome());
		}

		/** A refusal that is the failure itself gets no line. */
		@PublicTest
		void notCaught() throws IOException {
			ThrowingReader.read(FORBIDDEN_FILE);
		}

		/** A refusal wrapped in the failure gets no line either. */
		@PublicTest
		void wrapped() throws IOException {
			try {
				ThrowingReader.read(FORBIDDEN_FILE);
			} catch (SecurityException refusal) {
				throw new IllegalStateException(refusal);
			}
		}

		/** A caught refusal gets its line although the test fails otherwise. */
		@PublicTest
		void failsForAnotherReason() {
			new ProviderReader(FORBIDDEN_FILE);
			throw new AssertionError("another reason");
		}

		/** A refusal on the worker of a strict timeout belongs to the test. */
		@PublicTest
		@StrictTimeout(60)
		void underAStrictTimeout() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** A refusal on the thread of JUnit's own timeout belongs to the test. */
		@PublicTest
		@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
		void onASeparateThread() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** Replacing the error output does not swallow the line. */
		@PublicTest
		void withAnotherErrorOutput() {
			System.setErr(new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** A line break in the name of the file makes no second line. */
		@PublicTest
		void withABrokenName() {
			assertEquals("refused", new ProviderReader(BROKEN_NAME).outcome());
		}

		/** The line does not count towards the limit of the output. */
		@PublicTest
		@MirrorOutput(value = MirrorOutputPolicy.DISABLED, maxCharCount = 3)
		void withATinyOutputLimit(IOTester tester) {
			System.err.print("abc");
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
			assertEquals("abc", tester.err().getOutputAsString());
		}
	}

	/** A thread that one test starts and a later one lets read. */
	private static final class LeftOver {

		/** Ends the wait of the thread. */
		private static volatile CountDownLatch release;

		/** The thread started last. */
		private static volatile Thread thread;

		/** What its read gave. */
		private static volatile String outcome;

		/** Not to be created. */
		private LeftOver() {
		}

		/** Starts the thread, which waits. */
		static void start() {
			CountDownLatch latch = new CountDownLatch(1);
			release = latch;
			outcome = "not run";
			thread = new Thread(() -> {
				try {
					latch.await();
					outcome = new ProviderReader(FORBIDDEN_FILE).outcome();
				} catch (InterruptedException stopped) {
					outcome = "stopped";
				}
			});
			thread.setDaemon(true);
			thread.start();
		}

		/**
		 * Lets the thread read and waits for the outcome.
		 *
		 * @return the outcome
		 * @throws InterruptedException if the wait is interrupted
		 */
		static String read() throws InterruptedException {
			release.countDown();
			thread.join(60_000);
			return outcome;
		}
	}

	/** Its second test runs while a thread of its first one is refused. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class LeftOverFixture {

		/** Leaves a thread waiting. */
		@PublicTest
		@Order(1)
		void leavesAThread() {
			LeftOver.start();
		}

		/** Lets the thread read while this test is armed. */
		@PublicTest
		@Order(2)
		void meetsTheThread() throws InterruptedException {
			assertEquals("refused", LeftOver.read());
		}
	}

	/** Its hidden test catches a refusal and leaves a thread waiting. */
	abstract static class HiddenFixture {

		/** Meets a refusal itself and through the thread it leaves. */
		@HiddenTest
		@Deadline(PASSED)
		void hidden() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
			LeftOver.start();
		}
	}

	/** A class of public tests that runs after the hidden one. */
	abstract static class LaterFixture {

		/** Lets the thread of the hidden test read while this test is armed. */
		@PublicTest
		void meetsTheThread() throws InterruptedException {
			assertEquals("refused", LeftOver.read());
		}
	}

	/** Holds a public and a hidden test, which both catch a refusal. */
	abstract static class MixedFixture {

		/** The public one. */
		@PublicTest
		void shown() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** The hidden one. */
		@HiddenTest
		@Deadline(PASSED)
		void hidden() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}
	}

	/** A public test in a nested class, below a class with a hidden test. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class NestedBelowHidden {

		/** The hidden test. */
		@HiddenTest
		@Deadline(PASSED)
		void hidden() {
			assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
		}

		/** The nested class. */
		@Nested
		class Inner {

			/** Its public test. */
			@PublicTest
			void shown() {
				assertEquals("refused", new ProviderReader(FORBIDDEN_FILE).outcome());
			}
		}
	}

	/** Catches refusals outside a plain test method. */
	@Public
	@UseLocale("en")
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class OtherPhases {

		/** Catches a refusal while the instance is built. */
		private final String built = new ProviderReader("built.txt").outcome();

		/** An empty test, whose constructor catches a refusal. */
		@Test
		void constructed() {
			assertEquals("refused", built);
		}

		/**
		 * The argument source, which catches a refusal that belongs to no test.
		 *
		 * @return one argument
		 */
		static Stream<String> files() {
			new ProviderReader("source.txt");
			return Stream.of("argument.txt");
		}

		/**
		 * An invocation catches a refusal.
		 *
		 * @param file the file
		 */
		@ParameterizedTest
		@MethodSource("files")
		void invocation(String file) {
			assertEquals("refused", new ProviderReader(file).outcome());
		}

		/**
		 * One dynamic test catches a refusal and one fails with it.
		 *
		 * @return the tests
		 */
		@TestFactory
		Stream<DynamicTest> factory() {
			return Stream.of(
					DynamicTest.dynamicTest("caught",
							() -> assertEquals("refused", new ProviderReader("dynamic.txt").outcome())),
					DynamicTest.dynamicTest("not caught", () -> ThrowingReader.read("thrown.txt")));
		}
	}

	/** Its set-up catches a refusal and then fails, so its test never starts. */
	@UseLocale("en")
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class FailingConstructor {

		/** Catches a refusal and fails. */
		FailingConstructor() {
			new ProviderReader(FORBIDDEN_FILE);
			throw new IllegalStateException("not built");
		}

		/** Never runs. */
		@PublicTest
		void neverRuns() {
		}
	}

	/**
	 * Runs another fixture inside its own test. The output can be recorded for one
	 * test at a time only, so both fail in the end.
	 */
	@UseLocale("en")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class OuterRun {

		/** Catches a refusal, and then runs a test that catches another one. */
		@PublicTest
		void outer() {
			assertEquals("refused", new ProviderReader("outer.txt").outcome());
			EngineTestKit.engine("junit-jupiter").selectors(selectClass(InnerRun.class)).execute().testEvents()
					.assertStatistics(statistics -> statistics.failed(1));
		}
	}

	/**
	 * The fixture run inside another test. Its instance is still built before it
	 * fails.
	 */
	@UseLocale("en")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class InnerRun {

		/** Catches a refusal. */
		InnerRun() {
			new ProviderReader("inner.txt");
		}

		/** Is not reached. */
		@PublicTest
		void inner() {
		}
	}

	/** {@link PublicFixture} under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class PublicArchunitAspectJ extends PublicFixture {
	}

	/** {@link LeftOverFixture} under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LeftOverArchunitAspectJ extends LeftOverFixture {
	}

	/** {@link HiddenFixture} under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class HiddenArchunitAspectJ extends HiddenFixture {
	}

	/** {@link LaterFixture} under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LaterArchunitAspectJ extends LaterFixture {
	}

	/** {@link MixedFixture} under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class MixedArchunitAspectJ extends MixedFixture {
	}

	/** {@link PublicFixture} under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class PublicArchunitInstrumentation extends PublicFixture {
	}

	/** {@link LeftOverFixture} under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LeftOverArchunitInstrumentation extends LeftOverFixture {
	}

	/** {@link HiddenFixture} under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class HiddenArchunitInstrumentation extends HiddenFixture {
	}

	/** {@link LaterFixture} under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LaterArchunitInstrumentation extends LaterFixture {
	}

	/** {@link MixedFixture} under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class MixedArchunitInstrumentation extends MixedFixture {
	}

	/** {@link PublicFixture} under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class PublicWalaAspectJ extends PublicFixture {
	}

	/** {@link LeftOverFixture} under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LeftOverWalaAspectJ extends LeftOverFixture {
	}

	/** {@link HiddenFixture} under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class HiddenWalaAspectJ extends HiddenFixture {
	}

	/** {@link LaterFixture} under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class LaterWalaAspectJ extends LaterFixture {
	}

	/** {@link MixedFixture} under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class MixedWalaAspectJ extends MixedFixture {
	}

	/** {@link PublicFixture} under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class PublicWalaInstrumentation extends PublicFixture {
	}

	/** {@link LeftOverFixture} under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LeftOverWalaInstrumentation extends LeftOverFixture {
	}

	/** {@link HiddenFixture} under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class HiddenWalaInstrumentation extends HiddenFixture {
	}

	/** {@link LaterFixture} under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class LaterWalaInstrumentation extends LaterFixture {
	}

	/** {@link MixedFixture} under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class MixedWalaInstrumentation extends MixedFixture {
	}

	/**
	 * Checks what the public tests write: one line for each test that caught a
	 * refusal, whatever its result, and none for the others.
	 *
	 * @param fixture the fixture
	 */
	private void assertPublicTestsAreTold(Class<?> fixture) {
		List<String> lines = linesOf(7, 3, fixture);
		String name = fixture.getSimpleName() + ".";
		for (String test : List.of("caughtTwice", "failsForAnotherReason", "underAStrictTimeout", "onASeparateThread",
				"withAnotherErrorOutput", "withATinyOutputLimit")) {
			assertOneLine(lines, name + test, FORBIDDEN_FILE);
		}
		assertOneLine(lines, name + "withABrokenName", BROKEN_NAME.replace("\n", "\\n"));
		assertEquals(7, lines.size(), lines::toString);
	}

	/** Public tests are told of caught refusals under ArchUnit and AspectJ. */
	@Test
	void caughtRefusalIsReportedMavenArchunitAspectJ() {
		assertPublicTestsAreTold(PublicArchunitAspectJ.class);
	}

	/**
	 * A refusal of a left-over thread belongs to no later test, ArchUnit and
	 * AspectJ.
	 */
	@Test
	void leftOverThreadAddsNothingToALaterTestMavenArchunitAspectJ() {
		assertEquals(List.of(), linesOf(2, 0, LeftOverArchunitAspectJ.class));
	}

	/**
	 * Nothing tells of a hidden test, not even a later one, ArchUnit and AspectJ.
	 */
	@Test
	void hiddenTestLeavesNoTraceMavenArchunitAspectJ() {
		assertEquals(List.of(), linesOf(2, 0, HiddenArchunitAspectJ.class, LaterArchunitAspectJ.class));
		assertEquals(List.of(), linesOf(2, 0, MixedArchunitAspectJ.class));
	}

	/**
	 * Public tests are told of caught refusals under ArchUnit and instrumentation.
	 */
	@Test
	void caughtRefusalIsReportedMavenArchunitInstrumentation() {
		assertPublicTestsAreTold(PublicArchunitInstrumentation.class);
	}

	/**
	 * A refusal of a left-over thread belongs to no later test, ArchUnit and
	 * instrumentation.
	 */
	@Test
	void leftOverThreadAddsNothingToALaterTestMavenArchunitInstrumentation() {
		assertEquals(List.of(), linesOf(2, 0, LeftOverArchunitInstrumentation.class));
	}

	/**
	 * Nothing tells of a hidden test, not even a later one, ArchUnit and
	 * instrumentation.
	 */
	@Test
	void hiddenTestLeavesNoTraceMavenArchunitInstrumentation() {
		assertEquals(List.of(), linesOf(2, 0, HiddenArchunitInstrumentation.class, LaterArchunitInstrumentation.class));
		assertEquals(List.of(), linesOf(2, 0, MixedArchunitInstrumentation.class));
	}

	/** Public tests are told of caught refusals under WALA and AspectJ. */
	@Test
	void caughtRefusalIsReportedMavenWalaAspectJ() {
		assertPublicTestsAreTold(PublicWalaAspectJ.class);
	}

	/**
	 * A refusal of a left-over thread belongs to no later test, WALA and AspectJ.
	 */
	@Test
	void leftOverThreadAddsNothingToALaterTestMavenWalaAspectJ() {
		assertEquals(List.of(), linesOf(2, 0, LeftOverWalaAspectJ.class));
	}

	/** Nothing tells of a hidden test, not even a later one, WALA and AspectJ. */
	@Test
	void hiddenTestLeavesNoTraceMavenWalaAspectJ() {
		assertEquals(List.of(), linesOf(2, 0, HiddenWalaAspectJ.class, LaterWalaAspectJ.class));
		assertEquals(List.of(), linesOf(2, 0, MixedWalaAspectJ.class));
	}

	/** Public tests are told of caught refusals under WALA and instrumentation. */
	@Test
	void caughtRefusalIsReportedMavenWalaInstrumentation() {
		assertPublicTestsAreTold(PublicWalaInstrumentation.class);
	}

	/**
	 * A refusal of a left-over thread belongs to no later test, WALA and
	 * instrumentation.
	 */
	@Test
	void leftOverThreadAddsNothingToALaterTestMavenWalaInstrumentation() {
		assertEquals(List.of(), linesOf(2, 0, LeftOverWalaInstrumentation.class));
	}

	/**
	 * Nothing tells of a hidden test, not even a later one, WALA and
	 * instrumentation.
	 */
	@Test
	void hiddenTestLeavesNoTraceMavenWalaInstrumentation() {
		assertEquals(List.of(), linesOf(2, 0, HiddenWalaInstrumentation.class, LaterWalaInstrumentation.class));
		assertEquals(List.of(), linesOf(2, 0, MixedWalaInstrumentation.class));
	}

	/** A hidden test silences the nested classes of its class, too. */
	@Test
	void nestedClassBelowAHiddenTestIsSilentMavenArchunitAspectJ() {
		assertEquals(List.of(), linesOf(2, 0, NestedBelowHidden.class));
	}

	/**
	 * A constructor, an invocation and a dynamic test are told of their refusals,
	 * each once. The one of the argument source belongs to no test.
	 */
	@Test
	void otherPhasesAreReportedMavenArchunitInstrumentation() {
		List<String> lines = linesOf(3, 1, OtherPhases.class);
		assertOneLine(lines, "OtherPhases.constructed", "built.txt");
		assertEquals(1, lines.stream().filter(line -> line.contains("argument.txt")).count(), lines::toString);
		assertEquals(1, lines.stream().filter(line -> line.contains("dynamic.txt")).count(), lines::toString);
		assertEquals(3, lines.stream().filter(line -> line.contains("built.txt")).count(), lines::toString);
		assertEquals(5, lines.size(), lines::toString);
	}

	/** A test that could not even be built is told of its caught refusal. */
	@Test
	void failingConstructorIsReportedMavenWalaInstrumentation() {
		List<String> lines = linesOf(0, 1, FailingConstructor.class);
		assertOneLine(lines, "FailingConstructor.neverRuns", FORBIDDEN_FILE);
		assertEquals(1, lines.size(), lines::toString);
	}

	/** A test run inside a test keeps the refusals of both apart. */
	@Test
	void nestedRunKeepsItsOwnRefusalsMavenArchunitAspectJ() {
		List<String> lines = linesOf(0, 1, OuterRun.class);
		assertOneLine(lines, "InnerRun.inner", "inner.txt");
		assertOneLine(lines, "OuterRun.outer", "outer.txt");
		assertEquals(2, lines.size(), lines::toString);
	}
}
