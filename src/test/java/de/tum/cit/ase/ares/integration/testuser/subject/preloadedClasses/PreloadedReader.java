package de.tum.cit.ase.ares.integration.testuser.subject.preloadedClasses;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Student code that does something allowed and something forbidden. */
public final class PreloadedReader {

	/** When the static initialiser of this class ran. */
	public static final long INITIALISED = System.nanoTime();

	/** Not to be created. */
	private PreloadedReader() {
	}

	/**
	 * Reads a file.
	 *
	 * @param path the path of the file
	 * @return its text
	 * @throws IOException if reading fails
	 */
	public static String read(String path) throws IOException {
		return Files.readString(Path.of(path));
	}

	/** Runs a method of another student class. */
	public static void wake() {
		new PreloadedMonitor().wake();
	}
}
