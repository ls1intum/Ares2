package de.tum.cit.ase.ares.testutilities;

import java.io.InputStream;
import java.io.PrintStream;

import de.tum.cit.ase.ares.api.io.IOTester;

/**
 * Remembers the console streams of the test JVM and puts them back on close,
 * after taking away a console checker a test left installed. Use it in a
 * try-with-resources block or from an after-each method.
 */
public final class ConsoleStreams implements AutoCloseable {

	/** The standard input when the streams were remembered. */
	private final InputStream in;

	/** The standard output when the streams were remembered. */
	private final PrintStream out;

	/** The error output when the streams were remembered. */
	private final PrintStream err;

	/**
	 * Keeps the given streams.
	 *
	 * @param in  the standard input
	 * @param out the standard output
	 * @param err the error output
	 */
	private ConsoleStreams(InputStream in, PrintStream out, PrintStream err) {
		this.in = in;
		this.out = out;
		this.err = err;
	}

	/**
	 * Remembers the current console streams.
	 *
	 * @return the remembered streams
	 */
	public static ConsoleStreams remember() {
		return new ConsoleStreams(System.in, System.out, System.err);
	}

	/**
	 * Returns the remembered standard input.
	 *
	 * @return the standard input
	 */
	public InputStream in() {
		return in;
	}

	/**
	 * Returns the remembered standard output.
	 *
	 * @return the standard output
	 */
	public PrintStream out() {
		return out;
	}

	/**
	 * Returns the remembered error output.
	 *
	 * @return the error output
	 */
	public PrintStream err() {
		return err;
	}

	/**
	 * Takes away an installed console checker, then puts the remembered streams
	 * back even if that fails.
	 */
	@Override
	public void close() {
		try {
			if (IOTester.isInstalled()) {
				IOTester.uninstallCurrent();
			}
		} finally {
			System.setIn(in);
			System.setOut(out);
			System.setErr(err);
		}
	}
}
