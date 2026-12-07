package de.tum.cit.ase.ares.api.io;

import org.slf4j.LoggerFactory;

/**
 * Runs in a fresh Java process, started by {@link PermanentConsoleProcessTest}.
 * It logs one line through the Ares log configuration while a console checker
 * with a small limit is in place. The checker must record nothing and keep its
 * whole limit; the line itself must reach the error output of the process,
 * which the parent test reads. Exits with an error if a check fails.
 */
public final class LoggingConsoleVerifier {

	/** The line logged, which the parent test looks for. */
	static final String MARKER = "ares-console-log-marker";

	/** Not to be created. */
	private LoggingConsoleVerifier() {
	}

	/**
	 * Logs the marker during a capture and checks the capture.
	 *
	 * @param arguments not used
	 */
	public static void main(String[] arguments) {
		IOTester tester = IOTester.installNew(false, 5);
		try {
			LoggerFactory.getLogger("ares-console-check").info(MARKER);
			System.err.print("12345");
			System.err.flush();
			if (!tester.out().getOutputAsString().isEmpty()) {
				throw new AssertionError("The log line reached the captured standard output");
			}
			if (!"12345".equals(tester.err().getOutputAsString())) {
				throw new AssertionError("The log line reached the captured error output");
			}
		} finally {
			IOTester.uninstallCurrent();
		}
	}
}
