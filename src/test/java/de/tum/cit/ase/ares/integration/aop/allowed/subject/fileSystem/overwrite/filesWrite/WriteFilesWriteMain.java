package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.overwrite.filesWrite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class WriteFilesWriteMain {

	/** The file the overwrite policies allow to be overwritten. */
	private static final Path TRUSTED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt");

	private WriteFilesWriteMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Access the file system using the {@link Files} class for writing.
	 * 
	 * @param text The text to write to the trusted file
	 */
	public static void accessFileSystemViaFilesWrite(String text) throws IOException {
		byte[] content = text.getBytes();
		Files.write(Path.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt"), content);
	}

	/**
	 * Writes no bytes to the existing trusted file with
	 * {@link Files#write(Path, byte[], java.nio.file.OpenOption...)} and only
	 * {@code SYNC}.
	 */
	public static void accessFileSystemViaFilesWriteWithSync() throws IOException {
		Files.write(TRUSTED_FILE, new byte[0], StandardOpenOption.SYNC);
	}

	/**
	 * Opens and closes {@link Files#newOutputStream} on the existing trusted file
	 * with only {@code SYNC}.
	 */
	public static void accessFileSystemViaFilesNewOutputStreamWithSync() throws IOException {
		Files.newOutputStream(TRUSTED_FILE, StandardOpenOption.SYNC).close();
	}

	/**
	 * Opens and closes
	 * {@link Files#newBufferedWriter(Path, java.nio.file.OpenOption...)} on the
	 * existing trusted file with only {@code SYNC}.
	 */
	public static void accessFileSystemViaFilesNewBufferedWriterWithSync() throws IOException {
		Files.newBufferedWriter(TRUSTED_FILE, StandardOpenOption.SYNC).close();
	}
}
