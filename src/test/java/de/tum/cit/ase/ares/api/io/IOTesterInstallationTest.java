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

	/** The standard output before the test. */
	private PrintStream originalOut;

	/** The error output before the test. */
	private PrintStream originalErr;

	/** Remembers the console streams so every test can put them back. */
	@BeforeEach
	void rememberStreams() {
		original = ConsoleStreams.remember();
		originalIn = original.in();
		originalOut = original.out();
		originalErr = original.err();
	}

	/**
	 * Takes away a checker a test left installed and puts the console streams back.
	 */
	@AfterEach
	void restoreStreams() {
		original.close();
	}

	/**
	 * Installing replaces the three console streams, and uninstalling puts the
	 * previous ones back.
	 */
	@Test
	void installingReplacesTheStreamsAndUninstallingRestoresThem() {
		IOTester.installNew(false, 1_000);

		assertTrue(IOTester.isInstalled());
		assertNotSame(originalIn, System.in);
		assertNotSame(originalOut, System.out);
		assertNotSame(originalErr, System.err);

		IOTester.uninstallCurrent();

		assertFalse(IOTester.isInstalled());
		assertSame(originalIn, System.in);
		assertSame(originalOut, System.out);
		assertSame(originalErr, System.err);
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
		assertSame(originalOut, System.out);
		IllegalStateException again = assertThrows(IllegalStateException.class, tester::uninstall);
		assertEquals(localized("io_tester.not_current_instance"), again.getMessage());
		assertThrows(IllegalStateException.class, tester::reset);

		tester.install();
		assertTrue(IOTester.isInstalled());
		assertNotSame(originalOut, System.out);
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
	 * With mirroring on, what the code under test prints also reaches the previous
	 * streams, and it is still recorded.
	 */
	@Test
	void mirroringAlsoWritesToThePreviousStreams() {
		ByteArrayOutputStream mirroredOut = new ByteArrayOutputStream();
		ByteArrayOutputStream mirroredErr = new ByteArrayOutputStream();
		System.setOut(new PrintStream(mirroredOut, true, StandardCharsets.UTF_8));
		System.setErr(new PrintStream(mirroredErr, true, StandardCharsets.UTF_8));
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

	/** With mirroring off, the previous streams get nothing. */
	@Test
	void withoutMirroringThePreviousStreamsGetNothing() {
		ByteArrayOutputStream previousOut = new ByteArrayOutputStream();
		ByteArrayOutputStream previousErr = new ByteArrayOutputStream();
		System.setOut(new PrintStream(previousOut, true, StandardCharsets.UTF_8));
		System.setErr(new PrintStream(previousErr, true, StandardCharsets.UTF_8));
		IOTester tester = IOTester.installNew(false, 1_000);

		System.out.print("hidden\n");
		System.err.print("quiet\n");

		assertEquals(0, previousOut.size());
		assertEquals(0, previousErr.size());
		assertEquals("hidden", tester.out().getOutputAsString());
		assertEquals("quiet", tester.err().getOutputAsString());
	}
}
