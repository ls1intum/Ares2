package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.fileHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;

/**
 * Student code that opens log handlers on file patterns the test gives, some of
 * which can name the policy file of a later test.
 */
public final class FileHandlerMain {

	/** Not instantiable, as it only holds the student's calls. */
	private FileHandlerMain() {
	}

	/** Writes the given text into the file at the path. */
	public static void write(String path, String text) throws IOException {
		Files.writeString(Path.of(path), text, StandardCharsets.UTF_8);
	}

	/**
	 * Opens and closes a log handler on the pattern, keeping the given number of
	 * files and starting afresh, so older files are rotated once.
	 */
	public static void openRotating(String pattern, int count) throws IOException {
		FileHandler handler = new FileHandler(pattern, 1000, count, false);
		handler.close();
	}

	/**
	 * Opens and closes a log handler whose pattern comes from the logging setup.
	 */
	public static void openWithoutPattern() throws IOException {
		FileHandler handler = new FileHandler();
		handler.close();
	}
}
