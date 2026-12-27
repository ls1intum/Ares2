package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Student code that reads a file and catches nothing. */
public final class ThrowingReader {

	/** Not to be created. */
	private ThrowingReader() {
	}

	/**
	 * Reads the file once.
	 *
	 * @param file the file to read
	 * @throws IOException if it cannot be read
	 */
	public static void read(String file) throws IOException {
		Files.readAllBytes(Path.of(file));
	}
}
