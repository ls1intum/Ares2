package de.tum.cit.ase.ares.api.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Formattable;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.testutilities.ConsoleStreams;

/**
 * Runs a class of Ares tests whose code keeps references to the standard
 * streams, and checks that such a reference always works where a direct call
 * would: it reads and writes through the console checker of the running test,
 * under its output limit, and never through the console. The console is a
 * stream this test reads. Public, so Ares can create the I/O manager below.
 */
public class StoredConsoleReferenceTest {

	/** The number of tests in the fixture. */
	private static final int FIXTURE_TESTS = 18;

	/** What reached the console while the fixture ran, and afterwards. */
	private static final ByteArrayOutputStream CONSOLE = new ByteArrayOutputStream();

	/** What reached the error console while the fixture ran. */
	private static final ByteArrayOutputStream ERROR_CONSOLE = new ByteArrayOutputStream();

	/** The console standard output stream, to see whether it was closed. */
	private static final PrintStream CONSOLE_STREAM = new PrintStream(CONSOLE, true, StandardCharsets.UTF_8);

	/** The console streams before this class, put back after it. */
	private static ConsoleStreams original;

	/** The standard output console before this class. */
	private static PrintStream previousConsoleOut;

	/** The error output console before this class. */
	private static PrintStream previousConsoleErr;

	/** The test events of the fixture run. */
	private static Events events;

	/**
	 * Makes the two streams this class reads the console, runs the fixture once and
	 * prints one line after its last test.
	 */
	@BeforeAll
	static void runFixture() {
		original = ConsoleStreams.remember();
		PermanentConsoleStreams.install();
		previousConsoleOut = PermanentConsoleStreams.consoleOut();
		previousConsoleErr = PermanentConsoleStreams.consoleErr();
		PermanentConsoleStreams.replaceConsole(CONSOLE_STREAM,
				new PrintStream(ERROR_CONSOLE, true, StandardCharsets.UTF_8));
		events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(StoredReferenceFixture.class)).execute()
				.testEvents();
		System.out.println("after the last test");
	}

	/** Puts the consoles and the console streams of the test run back. */
	@AfterAll
	static void restoreConsole() {
		try {
			PermanentConsoleStreams.replaceConsole(previousConsoleOut, previousConsoleErr);
		} finally {
			original.close();
		}
	}

	/**
	 * Checks that the fixture test of the given name passed.
	 *
	 * @param name the name of the fixture test method
	 */
	private static void assertPassed(String name) {
		assertEquals(1,
				events.succeeded().filter(event -> event.getTestDescriptor().getDisplayName().startsWith(name)).count(),
				() -> name + " did not pass; failed: " + events.failed().stream()
						.map(event -> event.getTestDescriptor().getDisplayName()).collect(Collectors.joining(", ")));
	}

	/**
	 * Gives what reached the console.
	 *
	 * @return the console text
	 */
	private static String console() {
		return CONSOLE.toString(StandardCharsets.UTF_8);
	}

	/** A reference stored before the first test is captured by a later test. */
	@Test
	void aReferenceStoredBeforeTheFirstTestIsCaptured() {
		assertPassed("a2_storedReferencesAreCapturedByALaterTest");
		assertThat(console()).doesNotContain("early");
	}

	/**
	 * A reference stored during one test counts against the output limit of a later
	 * test.
	 */
	@Test
	void aReferenceStoredDuringATestCountsAgainstTheLimitOfALaterTest() {
		assertPassed("a3_storedReferenceCountsAgainstTheCurrentLimit");
	}

	/**
	 * What a later test appends to the destination formatting handed an object
	 * during an earlier test reaches neither its capture nor the console.
	 */
	@Test
	void aFormatterDestinationStoredDuringATestReachesNoStreamLater() {
		assertPassed("a4_storeAFormatterDestinationDuringATest");
		assertPassed("a5_aStoredFormatterDestinationReachesNoStream");
		assertThat(console()).doesNotContain("0123456789");
	}

	/**
	 * A reference stored during a mirrored test neither reaches the console from a
	 * later unmirrored test nor escapes its capture.
	 */
	@Test
	void aReferenceStoredDuringAMirroredTestDoesNotReachTheConsoleLater() {
		assertPassed("b2_storedMirroredReferenceIsCapturedOnly");
		assertThat(console()).doesNotContain("secret");
	}

	/**
	 * Closing a stored reference during a later test closes that test's capture, as
	 * a direct call would, and the test after it captures again.
	 */
	@Test
	void closingAStoredReferenceClosesOnlyTheCurrentCapture() {
		assertPassed("c1_closingAStoredReferenceClosesTheCurrentCapture");
		assertPassed("c2_theNextTestCapturesAgain");
		assertThat(console()).doesNotContain("closed");
	}

	/**
	 * A scanner and a reader kept in a static field each read the input of the
	 * first test and that of a later one.
	 */
	@Test
	void readersStoredDuringATestReadTheInputOfALaterTest() {
		assertPassed("e1_storeReadersOfTheStandardInput");
		assertPassed("e2_storedReadersReadTheInputOfALaterTest");
	}

	/**
	 * Closing the stored standard input does not affect the next test, which sees
	 * its own input and not the lines the test before left unread.
	 */
	@Test
	void closingTheStoredInputDoesNotAffectTheNextTest() {
		assertPassed("e3_closeTheStoredInputAndLeaveALineUnread");
		assertPassed("e4_theNextTestReadsOnlyItsOwnInput");
	}

	/** Output printed directly is captured as before. */
	@Test
	void directOutputIsCaptured() {
		assertPassed("p1_directOutputIsCaptured");
		assertThat(console()).doesNotContain("plain");
		assertThat(ERROR_CONSOLE.toString(StandardCharsets.UTF_8)).doesNotContain("plain");
	}

	/** Mirrored output is captured and also reaches the console. */
	@Test
	void mirroredOutputReachesTheConsole() {
		assertPassed("p2_mirroredOutputIsCapturedAndMirrored");
		assertThat(console()).contains("mirrored");
	}

	/** Without an I/O manager, output goes to the console. */
	@Test
	void outputWithoutAnIOManagerReachesTheConsole() {
		assertPassed("p3_outputWithoutAnIOManagerIsNotCaptured");
		assertThat(console()).contains("uncaptured");
	}

	/** A custom I/O manager still captures the standard output. */
	@Test
	void aCustomIOManagerCapturesTheOutput() {
		assertPassed("p4_aCustomIOManagerCapturesTheOutput");
		assertThat(console()).doesNotContain("custom");
	}

	/**
	 * Output after the last test reaches the console, which no close in the fixture
	 * closed, neither in a mirrored test nor through a stored reference after the
	 * last test.
	 */
	@Test
	void outputAfterTheLastTestReachesTheConsole() {
		assertPassed("d1_closingInAMirroredTestKeepsTheConsoleOpen");
		assertThat(console()).contains("after the last test");
		assertFalse(CONSOLE_STREAM.checkError());
		assertEquals(FIXTURE_TESTS, events.succeeded().count());
	}

	/**
	 * After the fixture, {@code System.out} and {@code System.err} are the
	 * permanent streams.
	 */
	@Test
	void theSystemStreamsArePermanentAfterTheLastTest() {
		assertTrue(PermanentConsoleStreams.isPermanent(System.out));
		assertTrue(PermanentConsoleStreams.isPermanent(System.err));
	}

	/**
	 * Two runs of a launcher that captures the output for its report, which puts
	 * its own stream around {@code System.out}, still pass and reach the console,
	 * and each run's report holds the output of a test without an I/O manager.
	 */
	@Test
	void launchersCapturingTheOutputDoNotDisturbTheCapture() {
		List<String> reported = new ArrayList<>();
		TestExecutionListener reports = new TestExecutionListener() {
			@Override
			public void reportingEntryPublished(TestIdentifier testIdentifier, ReportEntry entry) {
				entry.getKeyValuePairs().forEach((key, value) -> reported.add(value.trim()));
			}
		};
		for (int run = 1; run <= 2; run++) {
			LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
					.selectors(selectClass(CaptureFixture.class))
					.configurationParameter("junit.platform.output.capture.stdout", "true")
					.configurationParameter("junit.platform.output.capture.stderr", "true").build();
			SummaryGeneratingListener summary = new SummaryGeneratingListener();
			LauncherFactory.create().execute(request, summary, reports);
			assertEquals(2, summary.getSummary().getTestsSucceededCount(),
					() -> String.valueOf(summary.getSummary().getFailures()));
		}
		assertEquals(2, console().split("launcher marker", -1).length - 1);
		assertEquals(2, reported.stream().filter("launcher marker"::equals).count(), reported::toString);
	}

	/**
	 * An I/O manager that captures the standard output into a text it gives to the
	 * test, the way an instructor would write one.
	 */
	public static final class TextManager implements IOManager<StringBuilder> {

		/** The standard output before the test. */
		private PrintStream previous;

		/** The text the current test printed. */
		private StringBuilder captured;

		/** Creates the manager; I/O managers need a public constructor. */
		public TextManager() {
			captured = null;
		}

		/** {@inheritDoc} */
		@Override
		public void beforeTestExecution(AresIOContext context) {
			StringBuilder text = new StringBuilder();
			captured = text;
			previous = System.out;
			System.setOut(new PrintStream(new ByteArrayOutputStream() {
				@Override
				public void flush() throws IOException {
					text.append(toString(StandardCharsets.UTF_8));
					reset();
				}
			}, true, StandardCharsets.UTF_8));
		}

		/** {@inheritDoc} */
		@Override
		public void afterTestExecution(AresIOContext context) {
			System.setOut(previous);
			captured = null;
		}

		/** {@inheritDoc} */
		@Override
		public StringBuilder getControllerInstance(AresIOContext context) {
			return captured;
		}

		/** {@inheritDoc} */
		@Override
		public Class<StringBuilder> getControllerClass() {
			return StringBuilder.class;
		}
	}

	/**
	 * Ares tests whose code keeps references to the standard streams, in a fixed
	 * order. Run only through {@link EngineTestKit}.
	 */
	@Public
	@Policy(activated = false)
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@TestMethodOrder(MethodOrderer.MethodName.class)
	static class StoredReferenceFixture {

		/** Keeps the standard output it saw before the first test. */
		static final class EarlyHolder {
			/** The standard output when this class was set up. */
			static final PrintStream OUT = System.out;
		}

		/** Keeps the two output streams it saw during the first test. */
		static final class TestHolder {
			/** The standard output when this class was set up. */
			static final PrintStream OUT = System.out;
			/** The error output when this class was set up. */
			static final PrintStream ERR = System.err;
		}

		/** Keeps the standard input it saw during a test, and two readers of it. */
		static final class InputHolder {
			/** The standard input when this class was set up. */
			static final InputStream IN = System.in;
			/** A scanner of the standard input. */
			static final Scanner SCANNER = new Scanner(System.in);
			/** A buffered reader of the standard input. */
			static final BufferedReader READER = new BufferedReader(new InputStreamReader(System.in));
		}

		/** Keeps the destination formatting handed an object during a test. */
		static final class FormatterHolder {
			/** The destination, set by the test that keeps it. */
			static final AtomicReference<Appendable> OUT = new AtomicReference<>();
		}

		/** Keeps the standard output it saw during a mirrored test. */
		static final class MirroredHolder {
			/** The standard output when this class was set up. */
			static final PrintStream OUT = System.out;
		}

		/** Sets up the first holder before any test runs. */
		@BeforeAll
		static void storeBeforeTheFirstTest() {
			EarlyHolder.OUT.flush();
		}

		/** Closes a stored reference after the last test, when no test captures. */
		@AfterAll
		static void closeAStoredReferenceAfterTheLastTest() {
			TestHolder.OUT.close();
		}

		/**
		 * Sets up the second holder during a test.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void a1_storeDuringATest(IOTester tester) {
			TestHolder.OUT.flush();
		}

		/**
		 * Prints through the stored references.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void a2_storedReferencesAreCapturedByALaterTest(IOTester tester) {
			EarlyHolder.OUT.println("early");
			TestHolder.OUT.println("stored");
			TestHolder.ERR.println("storedErr");
			assertEquals("early\nstored", tester.out().getOutputAsString());
			assertEquals("storedErr", tester.err().getOutputAsString());
		}

		/**
		 * Prints more than this test allows through a reference stored earlier.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		@MirrorOutput(value = MirrorOutputPolicy.DISABLED, maxCharCount = 5)
		void a3_storedReferenceCountsAgainstTheCurrentLimit(IOTester tester) {
			assertThrows(SecurityException.class, () -> TestHolder.OUT.print("0123456789"));
		}

		/**
		 * Keeps the destination formatting hands an object that formats itself.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void a4_storeAFormatterDestinationDuringATest(IOTester tester) {
			Formattable keeping = (formatter, flags, width, precision) -> FormatterHolder.OUT.set(formatter.out());
			System.out.printf("%s", keeping);
		}

		/**
		 * Appends more than this test allows to the destination kept before, which
		 * reaches neither this test's capture nor its limit.
		 *
		 * @param tester the console checker of the test
		 * @throws IOException never, the destination is a text buffer
		 */
		@Test
		@MirrorOutput(value = MirrorOutputPolicy.DISABLED, maxCharCount = 5)
		void a5_aStoredFormatterDestinationReachesNoStream(IOTester tester) throws IOException {
			FormatterHolder.OUT.get().append("0123456789");
			System.out.flush();
			assertEquals("", tester.out().getOutputAsString());
		}

		/**
		 * Sets up the third holder during a mirrored test.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		@MirrorOutput(MirrorOutputPolicy.ENABLED)
		void b1_storeDuringAMirroredTest(IOTester tester) {
			MirroredHolder.OUT.flush();
		}

		/**
		 * Prints through the reference stored during the mirrored test.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void b2_storedMirroredReferenceIsCapturedOnly(IOTester tester) {
			MirroredHolder.OUT.println("secret");
			assertEquals("secret", tester.out().getOutputAsString());
		}

		/**
		 * Closes a stored reference, then prints through it.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void c1_closingAStoredReferenceClosesTheCurrentCapture(IOTester tester) {
			TestHolder.OUT.close();
			System.out.println("closed");
			assertTrue(System.out.checkError());
			assertEquals("", tester.out().getOutputAsString());
		}

		/**
		 * Prints after the test before closed its capture.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void c2_theNextTestCapturesAgain(IOTester tester) {
			System.out.println("again");
			assertEquals("again", tester.out().getOutputAsString());
		}

		/**
		 * Closes the standard output in a mirrored test.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		@MirrorOutput(MirrorOutputPolicy.ENABLED)
		void d1_closingInAMirroredTestKeepsTheConsoleOpen(IOTester tester) {
			System.out.close();
			System.out.println("closed");
			assertTrue(System.out.checkError());
		}

		/**
		 * Reads one line with each of two readers set up during this test.
		 *
		 * @param tester the console checker of the test
		 * @throws IOException if reading fails
		 */
		@Test
		void e1_storeReadersOfTheStandardInput(IOTester tester) throws IOException {
			tester.provideInputLines("one", "two");
			assertEquals("one", InputHolder.SCANNER.nextLine());
			assertEquals("two", InputHolder.READER.readLine());
		}

		/**
		 * Reads this test's input with the readers kept before.
		 *
		 * @param tester the console checker of the test
		 * @throws IOException if reading fails
		 */
		@Test
		void e2_storedReadersReadTheInputOfALaterTest(IOTester tester) throws IOException {
			tester.provideInputLines("three", "four", "five");
			assertEquals("three", InputHolder.SCANNER.nextLine());
			assertTrue(InputHolder.READER.ready());
			assertEquals("four", InputHolder.READER.readLine());
			assertEquals("five", InputHolder.SCANNER.nextLine());
			assertFalse(InputHolder.READER.ready());
		}

		/**
		 * Reads part of the input and closes the stored standard input.
		 *
		 * @param tester the console checker of the test
		 * @throws IOException if reading fails
		 */
		@Test
		void e3_closeTheStoredInputAndLeaveALineUnread(IOTester tester) throws IOException {
			tester.provideInputLines("part", "unread");
			assertEquals('p', InputHolder.IN.read());
			InputHolder.IN.close();
		}

		/**
		 * Reads this test's only line and finds nothing after it.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void e4_theNextTestReadsOnlyItsOwnInput(IOTester tester) {
			tester.provideInputLines("own");
			assertEquals("own", InputHolder.SCANNER.nextLine());
			assertThrows(IllegalStateException.class, InputHolder.IN::read);
		}

		/**
		 * Prints directly to both output streams.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void p1_directOutputIsCaptured(IOTester tester) {
			System.out.println("plain");
			System.err.println("plainErr");
			assertEquals("plain", tester.out().getOutputAsString());
			assertEquals("plainErr", tester.err().getOutputAsString());
		}

		/**
		 * Prints directly in a mirrored test.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		@MirrorOutput(MirrorOutputPolicy.ENABLED)
		void p2_mirroredOutputIsCapturedAndMirrored(IOTester tester) {
			System.out.println("mirrored");
			assertEquals("mirrored", tester.out().getOutputAsString());
		}

		/** Prints directly without an I/O manager. */
		@Test
		@WithIOManager(WithIOManager.None.class)
		void p3_outputWithoutAnIOManagerIsNotCaptured() {
			System.out.println("uncaptured");
		}

		/**
		 * Prints directly under a custom I/O manager.
		 *
		 * @param captured the text the manager captured
		 */
		@Test
		@WithIOManager(TextManager.class)
		void p4_aCustomIOManagerCapturesTheOutput(StringBuilder captured) {
			System.out.println("custom");
			assertEquals("custom" + System.lineSeparator(), captured.toString());
		}
	}

	/**
	 * Two Ares tests, one with a console checker and one without, run by a launcher
	 * that captures the output for its report.
	 */
	@Public
	@Policy(activated = false)
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	static class CaptureFixture {

		/**
		 * Prints with a console checker in place.
		 *
		 * @param tester the console checker of the test
		 */
		@Test
		void captured(IOTester tester) {
			System.out.println("checked");
			assertEquals("checked", tester.out().getOutputAsString());
		}

		/** Prints without an I/O manager. */
		@Test
		@WithIOManager(WithIOManager.None.class)
		void uncaptured() {
			System.out.println("launcher marker");
		}
	}
}
