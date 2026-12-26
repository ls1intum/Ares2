package de.tum.cit.ase.ares.api.io;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Prints through every reference that is left once Ares discards the output of
 * an abandoned run. Run in a process of its own, since discarding never ends.
 */
final class AbandonedConsoleVerifier {

	/** The text that must not reach the console. */
	static final String MARKER = "printed after the end";

	/** Not to be created. */
	private AbandonedConsoleVerifier() {
	}

	/**
	 * Prints before and after the output is discarded.
	 *
	 * @param arguments not used
	 */
	public static void main(String[] arguments) {
		PrintStream console = System.out;
		PermanentConsoleStreams.install();
		PrintStream stored = System.out;
		stored.println("before the end");
		Runnable endOfAHiddenPhase = PermanentConsoleStreams.redirectConsoleTo(discarding());
		IOTester.installNew(true, 1_000);
		PermanentConsoleStreams.discardFromNowOn(discarding());
		stored.println(MARKER);
		IOTester.uninstallCurrent();
		stored.println(MARKER);
		endOfAHiddenPhase.run();
		stored.println(MARKER);
		System.out.println(MARKER);
		System.err.println(MARKER);
		System.setOut(console);
		IOTester.installNew(true, 1_000);
		stored.println(MARKER);
		IOTester.uninstallCurrent();
	}

	/**
	 * Creates a stream that discards everything.
	 *
	 * @return the stream
	 */
	private static PrintStream discarding() {
		return new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8);
	}
}
