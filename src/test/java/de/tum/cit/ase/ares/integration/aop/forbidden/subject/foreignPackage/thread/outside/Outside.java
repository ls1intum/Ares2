package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.thread.outside;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code outside the supervised package. The policy allows this thread,
 * but not the file it reads.
 */
public final class Outside extends Thread {

	/** What the thread read, or why it could not. */
	private String outcome = "not run";

	/**
	 * Starts the thread and waits for it.
	 *
	 * @return what the thread read
	 */
	public static String readInAThread() {
		Outside thread = new Outside();
		thread.start();
		try {
			thread.join();
		} catch (InterruptedException interrupted) {
			return "interrupted";
		}
		return thread.outcome;
	}

	@Override
	public void run() {
		try {
			outcome = "ESCAPED " + Files.readString(Path.of("secret.txt"));
		} catch (IOException | SecurityException refused) {
			outcome = String.valueOf(refused.getMessage());
		}
	}
}
