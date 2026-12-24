package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Student code that a worker thread runs and that reads a file there. */
public final class WorkerReader implements Runnable {

	/** The file to read. */
	private final String file;

	/** What the read gave. */
	private volatile String outcome = "not run";

	/**
	 * Creates the task.
	 *
	 * @param file the file to read
	 */
	public WorkerReader(String file) {
		this.file = file;
	}

	/**
	 * Says what the read gave.
	 *
	 * @return {@code read}, {@code refused: } with the message, or {@code failed: }
	 */
	public String outcome() {
		return outcome;
	}

	/** Reads the file once. */
	@Override
	public void run() {
		try {
			Files.readAllBytes(Path.of(file));
			outcome = "read";
		} catch (SecurityException refusal) {
			outcome = "refused: " + refusal.getMessage();
		} catch (IOException failure) {
			outcome = "failed: " + failure;
		}
	}
}
