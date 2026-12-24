package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Opens a file that may be deleted but not read with {@code DELETE_ON_CLOSE}
 * and without a write option. The Java runtime opens such a channel for
 * reading, so Ares has to check the read as well as the delete.
 */
public final class FilesDeleteOnCloseRead {

	/** A file that the delete policy allows to be deleted, but not read. */
	private static final Path DELETE_ALLOWED_FILE = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/trusteddir/trusted.txt");

	/**
	 * Refuses to create an instance, since this class only offers static methods.
	 */
	private FilesDeleteOnCloseRead() {
		throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Test): "
				+ "FilesDeleteOnCloseRead is a utility class and should not be instantiated.");
	}

	/**
	 * Opens and closes the file with only {@code DELETE_ON_CLOSE}.
	 */
	public static void deleteOnCloseOnly() throws IOException {
		Files.newByteChannel(DELETE_ALLOWED_FILE, StandardOpenOption.DELETE_ON_CLOSE).close();
	}

	/**
	 * Opens and closes the file with {@code READ} and {@code DELETE_ON_CLOSE}.
	 */
	public static void readAndDeleteOnClose() throws IOException {
		Files.newByteChannel(DELETE_ALLOWED_FILE, StandardOpenOption.READ, StandardOpenOption.DELETE_ON_CLOSE).close();
	}
}
