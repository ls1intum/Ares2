package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.parentStep;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Student code that reads and writes a file at a path exactly as the test gives
 * it, so a {@code ..} after a link stays in the path the call receives.
 */
public final class ParentStepMain {

	/** Not instantiable, as it only holds the student's calls. */
	private ParentStepMain() {
	}

	/** Reads the text of the file at the path through the newer file API. */
	public static String readAtPath(String path) throws IOException {
		return Files.readString(Path.of(path));
	}

	/** Reads the text of the file at the path through the older stream API. */
	public static String readWithStreamAtPath(String path) throws IOException {
		try (InputStream stream = new FileInputStream(path)) {
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** Writes the text to the file at the path, creating the file if missing. */
	public static void writeAtPath(String path, String text) throws IOException {
		Files.writeString(Path.of(path), text);
	}

	/**
	 * Writes the text to the file at the path through a stream opened to create the
	 * file if missing.
	 */
	public static void writeCreatingAtPath(String path, String text) throws IOException {
		try (OutputStream stream = Files.newOutputStream(Path.of(path), StandardOpenOption.CREATE,
				StandardOpenOption.WRITE)) {
			stream.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}
}
