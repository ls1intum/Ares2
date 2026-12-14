package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.overwrite.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Opens an existing forbidden file for writing with only {@code SYNC} or
 * {@code DSYNC} and writes nothing. The Java runtime still opens the file for
 * writing, so Ares has to refuse the open as an overwrite.
 */
public final class WriteWithSyncOnly {

	/** A file that the overwrite policy does not allow to be overwritten. */
	private static final Path NOT_TRUSTED_FILE = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/overwrite/nottrusteddir/nottrusted.txt");

	/**
	 * Refuses to create an instance, since this class only offers static methods.
	 */
	private WriteWithSyncOnly() {
		throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Test): "
				+ "WriteWithSyncOnly is a utility class and should not be instantiated.");
	}

	/**
	 * Writes no bytes with
	 * {@link Files#write(Path, byte[], java.nio.file.OpenOption...)} and only
	 * {@code SYNC}.
	 */
	public static void filesWriteWithSync() throws IOException {
		Files.write(NOT_TRUSTED_FILE, new byte[0], StandardOpenOption.SYNC);
	}

	/**
	 * Opens and closes {@link Files#newOutputStream} with only {@code DSYNC}.
	 */
	public static void newOutputStreamWithDsync() throws IOException {
		Files.newOutputStream(NOT_TRUSTED_FILE, StandardOpenOption.DSYNC).close();
	}

	/**
	 * Opens and closes
	 * {@link Files#newBufferedWriter(Path, java.nio.file.OpenOption...)} with only
	 * {@code SYNC}.
	 */
	public static void newBufferedWriterWithSync() throws IOException {
		Files.newBufferedWriter(NOT_TRUSTED_FILE, StandardOpenOption.SYNC).close();
	}
}
