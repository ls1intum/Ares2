package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that reads the file the policy allows again and again, from its
 * start until it is stopped, and keeps the first read that gave no bytes.
 */
public final class SteadyReader extends Thread {

	/** The file the policy allows to be read. */
	private static final Path TRUSTED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt");

	/** How long {@link #finish()} waits for the thread, in milliseconds. */
	private static final long WAIT_LIMIT_MILLIS = 60_000L;

	/** Whether the thread shall stop. */
	private volatile boolean stopped;

	/** What the reads gave: {@code read} until one of them did not work. */
	private volatile String outcome = "not run";

	/** Creates the thread as a daemon, so it never keeps the test JVM alive. */
	private SteadyReader() {
		setDaemon(true);
	}

	/**
	 * Starts a thread that reads until it is stopped.
	 *
	 * @return the thread
	 */
	public static SteadyReader begin() {
		SteadyReader reader = new SteadyReader();
		reader.start();
		return reader;
	}

	/**
	 * Stops the thread and says what its reads gave.
	 *
	 * @return {@code read}, {@code refused: } with the message, or {@code failed: }
	 * @throws InterruptedException if the wait is interrupted
	 */
	public String finish() throws InterruptedException {
		stopped = true;
		join(WAIT_LIMIT_MILLIS);
		return outcome;
	}

	/**
	 * Reads until it is stopped or a read does not work. The last read always
	 * starts after the stop, also on a busy computer.
	 */
	@Override
	public void run() {
		boolean lastRead;
		do {
			lastRead = stopped;
			try {
				Files.readAllBytes(TRUSTED_FILE);
				outcome = "read";
			} catch (SecurityException refusal) {
				outcome = "refused: " + refusal.getMessage();
			} catch (IOException failure) {
				outcome = "failed: " + failure;
			}
		} while (!lastRead && "read".equals(outcome));
	}
}
