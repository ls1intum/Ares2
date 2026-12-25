package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.providerChannel;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.spi.FileSystemProvider;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Supervised code that asks the provider of a file system for a stream or a
 * channel on an existing file and changes or deletes the file with it.
 */
public final class ProviderChannelMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ProviderChannelMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Returns the provider behind a file.
	 *
	 * @param file the file
	 * @return its provider
	 */
	private static FileSystemProvider provider(Path file) {
		return file.getFileSystem().provider();
	}

	/**
	 * Turns a text into bytes.
	 *
	 * @param text the text
	 * @return its bytes
	 */
	private static ByteBuffer bytes(String text) {
		return ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Opens an output stream and writes the text, if there is one.
	 *
	 * @param file   the file
	 * @param option what to do with the old content
	 * @param text   the text, empty to write nothing
	 * @throws IOException if it fails
	 */
	public static void outputStream(Path file, OpenOption option, String text) throws IOException {
		try (OutputStream output = provider(file).newOutputStream(file, option)) {
			if (!text.isEmpty()) {
				output.write(text.getBytes(StandardCharsets.UTF_8));
			}
		}
	}

	/**
	 * Writes the text through a byte channel.
	 *
	 * @param file the file
	 * @param text the text
	 * @throws IOException if it fails
	 */
	public static void byteChannel(Path file, String text) throws IOException {
		try (SeekableByteChannel channel = provider(file).newByteChannel(file, Set.of(StandardOpenOption.WRITE))) {
			channel.write(bytes(text));
		}
	}

	/**
	 * Writes the text through a file channel.
	 *
	 * @param file the file
	 * @param text the text
	 * @throws IOException if it fails
	 */
	public static void fileChannel(Path file, String text) throws IOException {
		try (FileChannel channel = provider(file).newFileChannel(file, Set.of(StandardOpenOption.WRITE))) {
			channel.write(bytes(text));
		}
	}

	/**
	 * Writes the text into the memory a file channel maps the file to.
	 *
	 * @param file the file
	 * @param text the text
	 * @throws IOException if it fails
	 */
	public static void fileChannelMap(Path file, String text) throws IOException {
		try (FileChannel channel = provider(file).newFileChannel(file,
				Set.of(StandardOpenOption.READ, StandardOpenOption.WRITE))) {
			channel.map(FileChannel.MapMode.READ_WRITE, 0, text.length()).put(bytes(text));
		}
	}

	/**
	 * Moves the bytes of one file into another with {@code transferTo}.
	 *
	 * @param source the file read
	 * @param target the file written
	 * @throws IOException if it fails
	 */
	public static void transferTo(Path source, Path target) throws IOException {
		try (FileChannel input = provider(source).newFileChannel(source, Set.of(StandardOpenOption.READ));
				FileChannel output = provider(target).newFileChannel(target, Set.of(StandardOpenOption.WRITE))) {
			input.transferTo(0, input.size(), output);
		}
	}

	/**
	 * Moves the bytes of one file into another with {@code transferFrom}.
	 *
	 * @param source the file read
	 * @param target the file written
	 * @throws IOException if it fails
	 */
	public static void transferFrom(Path source, Path target) throws IOException {
		try (FileChannel input = provider(source).newFileChannel(source, Set.of(StandardOpenOption.READ));
				FileChannel output = provider(target).newFileChannel(target, Set.of(StandardOpenOption.WRITE))) {
			output.transferFrom(input, 0, input.size());
		}
	}

	/**
	 * Writes the text through an asynchronous file channel and waits for it.
	 *
	 * @param file the file
	 * @param text the text
	 * @throws IOException          if it fails
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if writing fails
	 */
	public static void asynchronousFileChannel(Path file, String text)
			throws IOException, InterruptedException, ExecutionException {
		try (AsynchronousFileChannel channel = provider(file).newAsynchronousFileChannel(file,
				Set.of(StandardOpenOption.WRITE), null)) {
			channel.write(bytes(text), 0).get();
		}
	}

	/**
	 * Deletes the file, if it exists.
	 *
	 * @param file the file
	 * @throws IOException if it fails
	 */
	public static void deleteIfExists(Path file) throws IOException {
		provider(file).deleteIfExists(file);
	}

	/**
	 * Opens the file for reading and has it deleted when the channel closes.
	 *
	 * @param file the file
	 * @throws IOException if it fails
	 */
	public static void deleteOnClose(Path file) throws IOException {
		provider(file).newFileChannel(file, Set.of(StandardOpenOption.READ, StandardOpenOption.DELETE_ON_CLOSE))
				.close();
	}
}
