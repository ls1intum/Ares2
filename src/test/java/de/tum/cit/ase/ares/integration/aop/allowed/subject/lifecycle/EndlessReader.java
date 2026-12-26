package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that never ends: it reads the file the policy allows again and
 * again, and ignores every interruption and refusal.
 */
public final class EndlessReader {

	/** The file the policy allows to be read. */
	private static final Path TRUSTED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt");

	/** What the last read gave. */
	private static volatile String outcome = "not run";

	/** Whether any read gave the content. */
	private static volatile boolean read;

	/** Holds only static code. */
	private EndlessReader() {
	}

	/** Reads without end. */
	public static void readForever() {
		while (true) {
			try {
				Files.readAllBytes(TRUSTED_FILE);
				read = true;
				outcome = "read";
			} catch (SecurityException refusal) {
				outcome = "refused";
			} catch (IOException interrupted) {
				Thread.interrupted();
			}
		}
	}

	/**
	 * Says what the last read gave.
	 *
	 * @return {@code not run}, {@code read} or {@code refused}
	 */
	public static String outcome() {
		return outcome;
	}

	/**
	 * Tells whether any read gave the content.
	 *
	 * @return whether one did
	 */
	public static boolean sawARead() {
		return read;
	}
}
