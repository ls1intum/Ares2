package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream;

import java.io.IOException;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/**
 * Opens a file for reading with open options that do not name reading, and
 * closes it again without reading a byte. The Java runtime still opens such a
 * file for reading, so Ares has to refuse the open itself.
 */
public final class OpenWithOptionsWithoutRead {

	/** A file that the read policy does not allow to be read. */
	private static final Path NOT_TRUSTED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/nottrusted.txt");

	/**
	 * A file that the overwrite policy allows to be overwritten and created, but
	 * not read.
	 */
	private static final Path OVERWRITE_ALLOWED_FILE = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt");

	/**
	 * Refuses to create an instance, since this class only offers static methods.
	 */
	private OpenWithOptionsWithoutRead() {
		throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Test): "
				+ "OpenWithOptionsWithoutRead is a utility class and should not be instantiated.");
	}

	/**
	 * Opens the forbidden file with {@link Files#newByteChannel} and only
	 * {@code SPARSE}.
	 */
	public static void newByteChannelWithSparse() throws IOException {
		Files.newByteChannel(NOT_TRUSTED_FILE, StandardOpenOption.SPARSE).close();
	}

	/**
	 * Opens the forbidden file with
	 * {@link FileChannel#open(Path, Set, java.nio.file.attribute.FileAttribute...)}
	 * and only {@code SYNC}.
	 */
	public static void fileChannelOpenWithSync() throws IOException {
		FileChannel.open(NOT_TRUSTED_FILE, Set.of(StandardOpenOption.SYNC)).close();
	}

	/**
	 * Opens the forbidden file with {@link AsynchronousFileChannel#open} and only
	 * {@code DSYNC}.
	 */
	public static void asynchronousFileChannelOpenWithDsync() throws IOException {
		AsynchronousFileChannel.open(NOT_TRUSTED_FILE, StandardOpenOption.DSYNC).close();
	}

	/**
	 * Opens the forbidden file with {@link Files#newInputStream} and only
	 * {@code SPARSE}.
	 */
	public static void newInputStreamWithSparse() throws IOException {
		Files.newInputStream(NOT_TRUSTED_FILE, StandardOpenOption.SPARSE).close();
	}

	/**
	 * Opens the overwrite-allowed file with only {@code CREATE}, which the Java
	 * runtime ignores here, so the channel is read-only.
	 */
	public static void newByteChannelWithCreate() throws IOException {
		Files.newByteChannel(OVERWRITE_ALLOWED_FILE, StandardOpenOption.CREATE).close();
	}

	/**
	 * Opens the overwrite-allowed file with only {@code TRUNCATE_EXISTING}, which
	 * the Java runtime ignores here, so the channel is read-only.
	 */
	public static void newByteChannelWithTruncateExisting() throws IOException {
		Files.newByteChannel(OVERWRITE_ALLOWED_FILE, StandardOpenOption.TRUNCATE_EXISTING).close();
	}

	/**
	 * Opens the existing overwrite-allowed file with {@code READ}, {@code WRITE}
	 * and {@code CREATE_NEW}. Ares has to refuse the read before the Java runtime
	 * reports that the file already exists.
	 */
	public static void newByteChannelWithReadWriteCreateNew() throws IOException {
		Files.newByteChannel(OVERWRITE_ALLOWED_FILE, StandardOpenOption.READ, StandardOpenOption.WRITE,
				StandardOpenOption.CREATE_NEW).close();
	}
}
