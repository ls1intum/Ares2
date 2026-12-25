package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.LockSupport;

/**
 * Student code that a test leaves waiting without a time limit. It would read
 * the file the policy allows once something wakes it.
 */
public final class ParkedReader implements Runnable {

	/** The file the policy allows to be read. */
	private static final Path TRUSTED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt");

	/** Whether the waiting thread may read now, which nothing ever allows. */
	private static volatile boolean released;

	/**
	 * Hands over a task that waits.
	 *
	 * @param threads runs the task
	 */
	public static void startWaiting(Executor threads) {
		threads.execute(new ParkedReader());
	}

	/** Waits for the release, then reads the allowed file. */
	@Override
	public void run() {
		while (!released) {
			LockSupport.park();
		}
		try {
			Files.readAllBytes(TRUSTED_FILE);
		} catch (IOException failed) {
			throw new UncheckedIOException(failed);
		}
	}
}
