package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;

/**
 * Checks that nothing printed while a hidden test runs reaches the console, and
 * that later output reaches it again.
 */
class HiddenOutputCaptureTest {

	/** What reached the console. */
	private final ByteArrayOutputStream console = new ByteArrayOutputStream();

	/** Puts the console of the test run back. */
	private Runnable putConsoleBack;

	/** Makes the stream this test reads the console. */
	@BeforeEach
	void replaceTheConsole() {
		putConsoleBack = PermanentConsoleStreams
				.redirectConsoleTo(new PrintStream(console, true, StandardCharsets.UTF_8));
	}

	/** Puts the console of the test run back. */
	@AfterEach
	void restoreTheConsole() {
		putConsoleBack.run();
	}

	/**
	 * Output of a hidden phase stays hidden, whether printed directly, through a
	 * reference stored earlier or in a mirrored capture, and a visible test after
	 * it prints and mirrors to the console as before.
	 */
	@Test
	void hiddenOutputStaysHiddenAndLaterOutputIsShown() {
		PrintStream stored = System.out;
		try (HiddenOutputCapture ignored = HiddenOutputCapture.start()) {
			System.out.print("hidden");
			stored.print("hidden");
			printMirrored("hidden");
			stored.print("hidden");
		}

		System.out.print("direct ");
		stored.print("stored ");
		printMirrored("mirrored");

		assertEquals("direct stored mirrored", console.toString(StandardCharsets.UTF_8));
	}

	/** A stream the hidden code set does not outlive the phase. */
	@Test
	void aStreamSetByHiddenCodeIsReplaced() {
		PrintStream before = System.out;
		try (HiddenOutputCapture ignored = HiddenOutputCapture.start()) {
			System.setOut(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
		}

		assertEquals(before, System.out);
	}

	/** A stream other software set before the phase is in place again after it. */
	@Test
	void aStreamSetBeforeThePhaseIsBackAfterIt() {
		PrintStream before = System.out;
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		PrintStream temporary = new PrintStream(buffer, true, StandardCharsets.UTF_8);
		System.setOut(temporary);
		try {
			try (HiddenOutputCapture ignored = HiddenOutputCapture.start()) {
				System.out.print("hidden");
				printMirrored("hidden");
			}
			assertEquals(temporary, System.out);
			System.out.print("visible");
		} finally {
			System.setOut(before);
		}

		assertEquals("visible", buffer.toString(StandardCharsets.UTF_8));
	}

	/**
	 * A hidden phase that ends while a visible test runs leaves the capture and the
	 * output limit of that test in place, also with a stream of other software
	 * around it.
	 */
	@Test
	void aPhaseEndingDuringATestKeepsTheCaptureOfTheTest() {
		PrintStream before = System.out;
		PrintStream temporary = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
		System.setOut(temporary);
		try {
			IOTester.installNew(false, 5);
			try {
				PrintStream captured = System.out;
				HiddenOutputCapture.start().close();
				assertEquals(captured, System.out);
				assertThrows(SecurityException.class, () -> System.out.print("0123456789"));
			} finally {
				IOTester.uninstallCurrent();
			}
			assertEquals(temporary, System.out);
		} finally {
			System.setOut(before);
		}
	}

	/**
	 * Prints in a capture that also writes to the console.
	 *
	 * @param text the text
	 */
	private static void printMirrored(String text) {
		IOTester.installNew(true, 1_000);
		try {
			System.out.print(text);
		} finally {
			IOTester.uninstallCurrent();
		}
	}
}
