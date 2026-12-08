package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.ConsoleStreams;

/**
 * Checks how the console checker of a test is put in place and taken away
 * again, what it refuses to do in the wrong state, and its older accessors.
 */
class IOTesterInstallationTest {

	/** The console streams before the test. */
	private ConsoleStreams original;

	/** The standard input before the test. */
	private InputStream originalIn;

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
		originalIn = original.in();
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
	 * Installing replaces the standard input and keeps the permanent output
	 * streams, which then write into the checker; uninstalling puts the input back
	 * and lets the permanent streams write to the console again.
	 */
	@Test
	void installingSwitchesThePermanentStreamsAndUninstallingSwitchesThemBack() {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(console, true, StandardCharsets.UTF_8), consoleErr);
		IOTester tester = IOTester.installNew(false, 1_000);
		PrintStream permanentOut = System.out;
		PrintStream permanentErr = System.err;

		assertTrue(IOTester.isInstalled());
		assertNotSame(originalIn, System.in);
		assertTrue(PermanentConsoleStreams.isPermanent(permanentOut));
		assertTrue(PermanentConsoleStreams.isPermanent(permanentErr));
		permanentOut.print("inside\n");

		IOTester.uninstallCurrent();
		permanentOut.print("outside\n");

		assertFalse(IOTester.isInstalled());
		assertSame(originalIn, System.in);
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
	 * A stream other software set in place of the permanent one, such as a new
	 * launcher's output capture, becomes the console the permanent stream writes to
	 * between tests.
	 */
	@Test
	void installingMakesAStreamSetInBetweenTheConsole() {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PrintStream replacement = new PrintStream(console, true, StandardCharsets.UTF_8);
		PrintStream permanentOut = System.out;
		System.setOut(replacement);

		PermanentConsoleStreams.install();
		permanentOut.print("between\n");

		assertSame(permanentOut, System.out);
		assertSame(replacement, PermanentConsoleStreams.consoleOut());
		assertEquals("between\n", console.toString(StandardCharsets.UTF_8));
	}

	/**
	 * A stream set in between that itself writes into the permanent stream stays in
	 * place, also after a test, and output through it reaches the console once.
	 */
	@Test
	void aStreamWritingIntoThePermanentOneStaysInPlace() {
		ByteArrayOutputStream console = new ByteArrayOutputStream();
		PermanentConsoleStreams.replaceConsole(new PrintStream(console, true, StandardCharsets.UTF_8), consoleErr);
		PrintStream wrapper = new PrintStream(System.out, true, StandardCharsets.UTF_8);
		System.setOut(wrapper);

		IOTester tester = IOTester.installNew(false, 1_000);
		System.out.print("inside\n");
		IOTester.uninstallCurrent();
		PermanentConsoleStreams.install();
		System.out.print("outside\n");

		assertSame(wrapper, System.out);
		assertEquals("inside", tester.out().getOutputAsString());
		assertEquals("outside\n", console.toString(StandardCharsets.UTF_8));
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
