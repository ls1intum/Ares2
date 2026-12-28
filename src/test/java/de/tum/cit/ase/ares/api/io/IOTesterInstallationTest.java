package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.testutilities.ConsoleStreams;

/**
 * Checks how the console checker of a test is put in place and taken away
 * again, what it refuses to do in the wrong state, and its older accessors.
 */
class IOTesterInstallationTest {

	/** The console streams before the test. */
	private ConsoleStreams original;

	/** The standard output console before the test. */
	private PrintStream consoleOut;

	/** The error output console before the test. */
	private PrintStream consoleErr;

	/**
	 * Remembers the console streams and consoles so every test can put them back.
	 */
	@BeforeEach
	void rememberStreams() {
		original = ConsoleStreams.remember();
		PermanentConsoleStreams.install();
		consoleOut = PermanentConsoleStreams.consoleOut();
		consoleErr = PermanentConsoleStreams.consoleErr();
	}

	/**
	 * Takes away a checker a test left installed and puts the consoles and the
	 * console streams back.
	 */
	@AfterEach
	void restoreStreams() {
		try {
			PermanentConsoleStreams.replaceConsole(consoleOut, consoleErr);
		} finally {
			original.close();
		}
	}

	/**
	 * Installing keeps the permanent streams: the input then gives the provided
	 * lines and the outputs write into the checker. Uninstalling keeps them too and
	 * lets the outputs write to the console again.
	 */
	@Test
	void installingSwitchesThePermanentStreamsAndUninstallingSwitchesThemBack() throws IOException {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(console, true, StandardCharsets.UTF_8), consoleErr);
		InputStream permanentIn = System.in;
		IOTester tester = IOTester.installNew(false, 1_000);
		PrintStream permanentOut = System.out;
		PrintStream permanentErr = System.err;
		tester.provideInputLines("x");

		assertTrue(IOTester.isInstalled());
		assertEquals('x', permanentIn.read());
		assertSame(permanentIn, System.in);
		assertTrue(PermanentConsoleStreams.isPermanent(permanentOut));
		assertTrue(PermanentConsoleStreams.isPermanent(permanentErr));
		permanentOut.print("inside\n");

		IOTester.uninstallCurrent();
		permanentOut.print("outside\n");

		assertFalse(IOTester.isInstalled());
		assertSame(permanentIn, System.in);
		assertSame(permanentOut, System.out);
		assertSame(permanentErr, System.err);
		assertEquals("inside", tester.out().getOutputAsString());
		assertEquals("outside\n", console.toString(StandardCharsets.UTF_8));
	}

	/**
	 * An output stream the test set itself is replaced by the permanent one when
	 * the checker is taken away.
	 */
	@Test
	void uninstallingUndoesAnOutputStreamTheTestSet() {
		IOTester.installNew(false, 1_000);
		PrintStream permanentOut = System.out;
		System.setOut(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

		IOTester.uninstallCurrent();

		assertSame(permanentOut, System.out);
		assertSame(consoleOut, PermanentConsoleStreams.consoleOut());
	}

	/**
	 * An input stream set before a test gives way to the provided lines during it,
	 * and is back in place afterwards with nothing read from it. One the test set
	 * itself does not outlive the test.
	 */
	@Test
	void anInputStreamSetBeforeATestIsBackAfterIt() throws IOException {
		InputStream replacement = new ByteArrayInputStream(new byte[] { 'r' });
		System.setIn(replacement);

		IOTester.installNew(false, 1_000).provideInputLines("x");
		assertEquals('x', System.in.read());
		System.setIn(InputStream.nullInputStream());
		IOTester.uninstallCurrent();

		assertSame(replacement, System.in);
		assertEquals('r', System.in.read());
	}

	/**
	 * Hiding the output of a test puts the standard input that was in place back
	 * afterwards.
	 */
	@Test
	void hidingTheOutputPutsTheStandardInputBack() {
		InputStream replacement = InputStream.nullInputStream();
		System.setIn(replacement);

		Runnable putBack = PermanentConsoleStreams.redirectConsoleTo(consoleOut);
		putBack.run();

		assertSame(replacement, System.in);
	}

	/**
	 * A standard input set around the permanent one reads the provided lines of a
	 * test. While the output is hidden and no lines are provided, reading reaches
	 * the console, not the two streams in turn without end.
	 */
	@Test
	void aStandardInputAroundThePermanentOneIsReadInAndOutsideATest() throws IOException {
		InputStream around = new BufferedInputStream(System.in);
		System.setIn(around);

		IOTester.installNew(false, 1_000).provideInputLines("x");
		assertEquals('x', around.read());
		IOTester.uninstallCurrent();
		Runnable putBack = PermanentConsoleStreams.redirectConsoleTo(consoleOut);
		try {
			assertDoesNotThrow(() -> System.in.available());
		} finally {
			putBack.run();
		}

		assertSame(around, System.in);
	}

	/**
	 * A stream that replaced the permanent one between tests, as a launcher that
	 * captures the output for its report does, becomes the console at the next
	 * installation, and the permanent stream is set back.
	 */
	@Test
	void installingTakesAReplacingStreamAsTheConsole() {
		PrintStream permanentOut = System.out;
		ByteArrayOutputStream replacement = new ByteArrayOutputStream();
		PrintStream replacementStream = new PrintStream(replacement, true, StandardCharsets.UTF_8);
		System.setOut(replacementStream);

		PermanentConsoleStreams.install();
		permanentOut.print("reaches the replacement");

		assertSame(permanentOut, System.out);
		assertSame(replacementStream, PermanentConsoleStreams.consoleOut());
		assertSame(consoleErr, PermanentConsoleStreams.consoleErr());
		assertEquals("reaches the replacement", replacement.toString(StandardCharsets.UTF_8));
	}

	/**
	 * A replacing stream that writes back into the permanent one and passes its
	 * flush on gets each text once.
	 */
	@Test
	void aReplacingStreamWritingBackAndPassingFlushOnGetsEachTextOnce() {
		assertEachTextOnce(permanent -> permanent);
	}

	/**
	 * A replacing stream that writes back into the permanent one but never passes
	 * its flush on gets each text once.
	 */
	@Test
	void aReplacingStreamWritingBackWithoutPassingFlushOnGetsEachTextOnce() {
		assertEachTextOnce(permanent -> new OutputStream() {
			@Override
			public void write(int b) {
				permanent.write(b);
			}
		});
	}

	/**
	 * Replaces the standard output with a stream that writes back into the
	 * permanent one, and checks that it becomes the console without the permanent
	 * stream writing into itself: the console before it gets each text once, and a
	 * mirrored test counts each text once against its limit.
	 *
	 * @param writingBack builds the stream below the replacement from the permanent
	 *                    stream
	 */
	private void assertEachTextOnce(Function<PrintStream, OutputStream> writingBack) {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(console, true, StandardCharsets.UTF_8), consoleErr);
		PrintStream permanentOut = System.out;
		PrintStream replacement = new PrintStream(writingBack.apply(permanentOut), true, StandardCharsets.UTF_8);
		System.setOut(replacement);

		PermanentConsoleStreams.install();
		permanentOut.print("between ");
		IOTester tester = IOTester.installNew(true, 5);
		permanentOut.print("abc\n");
		IOTester.uninstallCurrent();

		assertSame(replacement, System.out);
		assertEquals("abc", tester.out().getOutputAsString());
		assertEquals("between abc\n", console.toString(StandardCharsets.UTF_8));
	}

	/**
	 * A stream set only for a while around some tests is the console during them,
	 * is back in place after each, and gets nothing once the stream before it was
	 * put back.
	 */
	@Test
	void aStreamSetForAWhileIsTheConsoleOnlyMeanwhile() {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(console, true, StandardCharsets.UTF_8), consoleErr);
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		PrintStream temporary = new PrintStream(buffer, true, StandardCharsets.UTF_8);
		PrintStream before = System.out;
		System.setOut(temporary);
		PermanentConsoleStreams.create();
		assertSame(temporary, System.out);
		printMirrored("first ");
		assertSame(temporary, System.out);
		printMirrored("second ");
		System.out.print("plain");

		System.setOut(before);
		printMirrored("later ");
		System.out.print("last");

		assertEquals("first second plain", buffer.toString(StandardCharsets.UTF_8));
		assertEquals("later last", console.toString(StandardCharsets.UTF_8));
	}

	/**
	 * Prints in a capture that also writes to the console.
	 *
	 * @param text the text
	 */
	private static void printMirrored(String text) {
		IOTester.installNew(true, 1_000);
		System.out.print(text);
		IOTester.uninstallCurrent();
	}

	/** A second checker cannot be installed while one is installed. */
	@Test
	void aSecondCheckerIsRefusedWhileOneIsInstalled() {
		IOTester.installNew(false, 1_000);

		IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> IOTester.installNew(false, 1_000));

		assertEquals(localized("io_tester.already_installed"), refused.getMessage());
	}

	/** Uninstalling when nothing is installed is refused. */
	@Test
	void uninstallingWithoutACheckerIsRefused() {
		IllegalStateException refused = assertThrows(IllegalStateException.class, IOTester::uninstallCurrent);

		assertEquals(localized("io_tester.not_installed"), refused.getMessage());
		assertFalse(IOTester.isInstalled());
	}

	/**
	 * The current checker refuses to install itself twice, and once it has taken
	 * itself away it refuses to do so again or to reset, but may install itself
	 * again.
	 */
	@Test
	void theCurrentCheckerGuardsItsOwnState() {
		IOTester tester = IOTester.installNew(false, 1_000);

		IllegalStateException twice = assertThrows(IllegalStateException.class, tester::install);
		assertEquals(localized("io_tester.already_installed"), twice.getMessage());

		tester.uninstall();
		assertFalse(IOTester.isInstalled());
		assertTrue(PermanentConsoleStreams.isPermanent(System.out));
		IllegalStateException again = assertThrows(IllegalStateException.class, tester::uninstall);
		assertEquals(localized("io_tester.not_current_instance"), again.getMessage());
		assertThrows(IllegalStateException.class, tester::reset);

		tester.install();
		assertTrue(IOTester.isInstalled());
		assertTrue(PermanentConsoleStreams.isPermanent(System.out));
	}

	/**
	 * Lines given to the checker are what the code under test reads from the
	 * standard input, line end included.
	 */
	@Test
	void providedLinesAreReadFromStandardInput() throws IOException {
		IOTester tester = IOTester.installNew(false, 1_000);

		assertSame(tester, tester.provideInputLines("ab", "c"));
		byte[] buffer = new byte[8];
		int first = System.in.read(buffer, 0, buffer.length);
		int second = System.in.read(buffer, first, buffer.length - first);

		assertEquals("ab\nc\n", new String(buffer, 0, first + second, StandardCharsets.UTF_8));
		assertFalse(tester.in().hasNextLine());
	}

	/**
	 * Resetting drops the rest of a line that was partly read and starts the output
	 * limit of both output streams over.
	 */
	@Test
	void resettingDropsPartlyReadInputAndRestartsTheOutputLimits() throws IOException {
		IOTester tester = IOTester.installNew(false, 5);
		tester.provideInputLines("abc");
		byte[] four = "1234".getBytes(StandardCharsets.UTF_8);
		assertEquals('a', System.in.read());
		System.out.write(four, 0, four.length);
		System.err.write(four, 0, four.length);

		tester.reset();
		tester.provideInputLines("z");

		assertEquals('z', System.in.read());
		System.out.write(four, 0, four.length);
		System.err.write(four, 0, four.length);
		assertEquals("1234", tester.out().getOutputAsString());
		assertEquals("1234", tester.err().getOutputAsString());
	}

	/**
	 * Under the default limit, printing empty lines without end is refused before
	 * the recorded lines can fill the memory of a small JVM. The refusal names the
	 * size with the whole line that went beyond the limit.
	 */
	@Test
	void endlessEmptyLinesReachTheDefaultLimit() {
		IOTester.installNew(false, MirrorOutput.DEFAULT_MAX_STD_OUT);

		SecurityException refused = assertThrows(SecurityException.class, () -> {
			for (int line = 0; line < 6_000_000; line++) {
				System.out.println();
			}
		});

		int lineLength = System.lineSeparator().length();
		assertEquals(localized("output_tester.output_maxExceeded",
				(MirrorOutput.DEFAULT_MAX_STD_OUT / lineLength + 1) * lineLength), refused.getMessage());
	}

	/** A limit of its own above the default lets a test print more. */
	@Test
	void aLimitAboveTheDefaultLetsATestPrintMore() {
		int more = (int) MirrorOutput.DEFAULT_MAX_STD_OUT + 1;
		IOTester tester = IOTester.installNew(false, more);

		System.out.print("a".repeat(more));
		System.out.flush();

		assertEquals(more, tester.out().getOutputAsString().length());
	}

	/**
	 * An umlaut whose two bytes are written one after the other to both output
	 * streams in turn arrives once in each.
	 */
	@Test
	void charactersSplitOverWritesToBothStreamsArriveOnce() {
		IOTester tester = IOTester.installNew(false, 1_000);
		byte[] umlaut = "\u00e4".getBytes(StandardCharsets.UTF_8);

		System.out.write(umlaut, 0, 1);
		System.err.write(umlaut, 0, 1);
		System.out.write(umlaut, 1, 1);
		System.err.write(umlaut, 1, 1);

		assertEquals("\u00e4", tester.out().getOutputAsString());
		assertEquals("\u00e4", tester.err().getOutputAsString());
	}

	/**
	 * A character left unfinished on either output stream is reported when the
	 * checker is taken away, which still puts the console back, and only once.
	 */
	@Test
	void anUnfinishedCharacterIsReportedOnceWhenTheCheckerIsTakenAway() {
		for (boolean onOut : new boolean[] { true, false }) {
			IOTester.installNew(false, 1_000);
			(onOut ? System.out : System.err).write(new byte[] { (byte) 0xC3 }, 0, 1);

			assertThrows(IllegalArgumentException.class, IOTester::uninstallCurrent);

			assertFalse(IOTester.isInstalled());
			IOTester.installNew(false, 1_000);
			IOTester.uninstallCurrent();
		}
	}

	/**
	 * The older accessors give standard output and error output as lines and as
	 * text, each from its own stream and with the last empty line.
	 */
	@Test
	@SuppressWarnings("deprecation")
	void theOlderAccessorsKeepTheTwoStreamsApart() {
		IOTester tester = IOTester.installNew(false, 1_000);
		System.out.println("out");
		System.err.println("err");

		assertEquals("out\n", tester.getOutputAsString());
		assertEquals("err\n", tester.getErrorOutputAsString());
		assertEquals(2, tester.getOutput().size());
		assertEquals("err", tester.getErrorOutput().get(0).text());
	}

	/**
	 * With mirroring on, what the code under test prints also reaches the consoles,
	 * and it is still recorded.
	 */
	@Test
	void mirroringAlsoWritesToTheConsoles() {
		ByteArrayOutputStream mirroredOut = new ByteArrayOutputStream();
		ByteArrayOutputStream mirroredErr = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(mirroredOut, true, StandardCharsets.UTF_8),
				new PrintStream(mirroredErr, true, StandardCharsets.UTF_8));
		IOTester tester = IOTester.installNew(true, 1_000);

		System.out.print("seen\n");
		System.err.print("also\n");

		assertEquals("seen\n", mirroredOut.toString(StandardCharsets.UTF_8));
		assertEquals("also\n", mirroredErr.toString(StandardCharsets.UTF_8));
		assertEquals("seen", tester.out().getOutputAsString());
		assertEquals("also", tester.err().getOutputAsString());
	}

	/**
	 * The console streams found on the first call stay the answer, even after the
	 * standard output and error were replaced, and every answer is a fresh copy.
	 */
	@Test
	void theConsoleStreamsFoundFirstStayTheSame() {
		PrintStream[] first = IOTester.consoleStreamsFoundFirst();
		System.setOut(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
		System.setErr(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

		PrintStream[] later = IOTester.consoleStreamsFoundFirst();

		assertNotSame(first, later);
		assertEquals(2, later.length);
		assertSame(first[0], later[0]);
		assertSame(first[1], later[1]);
		assertNotSame(System.out, later[0]);
		assertNotSame(System.err, later[1]);
	}

	/** With mirroring off, the consoles get nothing. */
	@Test
	void withoutMirroringTheConsolesGetNothing() {
		ByteArrayOutputStream previousOut = new ByteArrayOutputStream();
		ByteArrayOutputStream previousErr = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(previousOut, true, StandardCharsets.UTF_8),
				new PrintStream(previousErr, true, StandardCharsets.UTF_8));
		IOTester tester = IOTester.installNew(false, 1_000);

		System.out.print("hidden\n");
		System.err.print("quiet\n");

		assertEquals(0, previousOut.size());
		assertEquals(0, previousErr.size());
		assertEquals("hidden", tester.out().getOutputAsString());
		assertEquals("quiet", tester.err().getOutputAsString());
	}
}
