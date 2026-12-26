package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Opens a file that may be deleted but not overwritten with {@code WRITE} and
 * {@code DELETE_ON_CLOSE}. The channel can write into the file before it is
 * deleted, so Ares has to check the overwrite as well as the delete.
 */
public final class FilesDeleteOnCloseWrite {

	/** A file that the delete policy allows to be deleted, but not overwritten. */
	private static final Path DELETE_ALLOWED_FILE = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/trusteddir/trusted.txt");

	/**
	 * Refuses to create an instance, since this class only offers static methods.
	 */
	private FilesDeleteOnCloseWrite() {
		throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Test): "
				+ "FilesDeleteOnCloseWrite is a utility class and should not be instantiated.");
	}

	/**
	 * Opens and closes the file with {@code WRITE} and {@code DELETE_ON_CLOSE}.
	 */
	public static void writeAndDeleteOnClose() throws IOException {
		Files.newByteChannel(DELETE_ALLOWED_FILE, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE).close();
	}
}
