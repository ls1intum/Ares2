package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.archive;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Supervised code that opens a ZIP archive as a file system and works on the
 * files inside it.
 */
public final class ArchiveMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ArchiveMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * What the code does with an open archive.
	 */
	@FunctionalInterface
	public interface Work {

		/**
		 * Works on the archive.
		 *
		 * @param archive the open archive
		 * @throws IOException if it fails
		 */
		void on(FileSystem archive) throws IOException;
	}

	/**
	 * Opens an archive, works on it and closes it, which writes the changes.
	 *
	 * @param file the archive
	 * @param work what to do with it
	 * @throws IOException if it fails
	 */
	private static void with(Path file, Work work) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, Map.of())) {
			work.on(archive);
		}
	}

	/**
	 * Reads a file inside an archive.
	 *
	 * @param file the archive
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String read(Path file) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, (ClassLoader) null)) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/** Opens an archive. */
	private interface Opener {

		/**
		 * Opens it.
		 *
		 * @param file   the archive
		 * @param loader where to look for more providers, or {@code null}
		 * @return the open archive
		 * @throws IOException if it fails
		 */
		FileSystem open(Path file, ClassLoader loader) throws IOException;
	}

	/**
	 * Reads a file inside an archive opened through a method reference.
	 *
	 * @param file the archive
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readThroughReference(Path file) throws IOException {
		Opener opener = FileSystems::newFileSystem;
		try (FileSystem archive = opener.open(file, null)) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Asks how large a file inside an archive is, if it exists.
	 *
	 * @param file the archive
	 * @return the size of {@code inside.txt}, or -1 if it does not exist
	 * @throws IOException if it fails
	 */
	public static long size(Path file) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, Map.of())) {
			Path inside = archive.getPath("/inside.txt");
			return Files.exists(inside) ? Files.size(inside) : -1;
		}
	}

	/**
	 * Reads a file inside an archive opened with settings.
	 *
	 * @param file     the archive
	 * @param settings the settings
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readWith(Path file, Map<String, ?> settings) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, settings)) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Writes a file inside an archive, new or in place of an old one.
	 *
	 * @param file the archive
	 * @param name the file inside
	 * @throws IOException if it fails
	 */
	public static void write(Path file, String name) throws IOException {
		with(file, archive -> Files.writeString(archive.getPath(name), "new"));
	}

	/**
	 * Makes a new archive with one file inside.
	 *
	 * @param file the archive to make
	 * @throws IOException if it fails
	 */
	public static void create(Path file) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, Map.of("create", "true"))) {
			Files.write(archive.getPath("/inside.txt"), "new".getBytes(StandardCharsets.UTF_8));
		}
	}

	/**
	 * Writes a file inside an archive that is too large for the JDK to keep in
	 * memory, so it goes through a temporary file beside the archive.
	 *
	 * @param file    the archive, made if missing
	 * @param content the content
	 * @throws IOException if it fails
	 */
	public static void writeLarge(Path file, byte[] content) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, Map.of("create", "true"))) {
			Files.write(archive.getPath("/large.bin"), content);
		}
	}

	/**
	 * Reads a file inside an archive through a file channel.
	 *
	 * @param file the archive
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readThroughChannel(Path file) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(file, Map.of());
				FileChannel channel = FileChannel.open(archive.getPath("/inside.txt"), StandardOpenOption.READ)) {
			ByteBuffer content = ByteBuffer.allocate((int) channel.size());
			channel.read(content);
			return new String(content.array(), StandardCharsets.UTF_8);
		}
	}

	/**
	 * Opens a file inside an archive for writing through a file channel.
	 *
	 * @param file the archive
	 * @throws IOException if it fails
	 */
	public static void writeThroughChannel(Path file) throws IOException {
		with(file, archive -> FileChannel.open(archive.getPath("/inside.txt"), StandardOpenOption.WRITE).close());
	}

	/**
	 * Writes into an archive whose settings open another file as an archive while
	 * they are read, which fails.
	 *
	 * @param file   the archive to change
	 * @param broken the file that is no archive
	 * @throws IOException if it fails
	 */
	public static void writeWhileAnotherFails(Path file, Path broken) throws IOException {
		Map<String, Object> settings = new HashMap<>() {
			@Override
			public Object get(Object key) {
				try {
					FileSystems.newFileSystem(broken, Map.of()).close();
				} catch (IOException expected) {
					return null;
				}
				return null;
			}
		};
		try (FileSystem archive = FileSystems.newFileSystem(file, settings)) {
			Files.writeString(archive.getPath("/inside.txt"), "new");
		}
	}

	/**
	 * Lists the files inside an archive that a filter accepts.
	 *
	 * @param file   the archive
	 * @param filter the filter
	 * @throws IOException if it fails
	 */
	public static void list(Path file, DirectoryStream.Filter<Path> filter) throws IOException {
		with(file, archive -> {
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(archive.getPath("/"), filter)) {
				entries.forEach(entry -> {
				});
			}
		});
	}

	/**
	 * Deletes a file inside an archive.
	 *
	 * @param file the archive
	 * @throws IOException if it fails
	 */
	public static void delete(Path file) throws IOException {
		with(file, archive -> Files.delete(archive.getPath("/inside.txt")));
	}

	/**
	 * Makes a folder inside an archive and moves a file there.
	 *
	 * @param file the archive
	 * @throws IOException if it fails
	 */
	public static void moveInside(Path file) throws IOException {
		with(file, archive -> {
			Files.createDirectory(archive.getPath("/folder"));
			Files.move(archive.getPath("/inside.txt"), archive.getPath("/folder/moved.txt"));
		});
	}

	/**
	 * Copies a file out of an archive over an existing file.
	 *
	 * @param file   the archive
	 * @param target the file to replace
	 * @throws IOException if it fails
	 */
	public static void copyOut(Path file, Path target) throws IOException {
		with(file, archive -> Files.copy(archive.getPath("/inside.txt"), target, StandardCopyOption.REPLACE_EXISTING));
	}

	/**
	 * Copies a file into an archive, replacing the file inside.
	 *
	 * @param source the file
	 * @param file   the archive
	 * @throws IOException if it fails
	 */
	public static void copyIn(Path source, Path file) throws IOException {
		with(file, archive -> Files.copy(source, archive.getPath("/inside.txt"), StandardCopyOption.REPLACE_EXISTING));
	}

	/**
	 * Opens an archive that lies inside another one and writes into it.
	 *
	 * @param file the outer archive, holding {@code nested.zip}
	 * @throws IOException if it fails
	 */
	public static void writeNested(Path file) throws IOException {
		with(file, archive -> write(archive.getPath("/nested.zip"), "/inside.txt"));
	}

	/**
	 * Opens an archive through its provider and reads a file inside.
	 *
	 * @param file the archive
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readThroughProvider(Path file) throws IOException {
		try (FileSystem known = FileSystems.newFileSystem(file, Map.of());
				FileSystem archive = known.provider().newFileSystem(file, Map.of())) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Sets the times of a file inside through an attribute view, which makes the
	 * JDK write the archive again when it is closed.
	 *
	 * @param file the archive
	 * @throws IOException if it fails
	 */
	public static void setTimes(Path file) throws IOException {
		with(file, archive -> Files.getFileAttributeView(archive.getPath("/inside.txt"), BasicFileAttributeView.class)
				.setTimes(FileTime.fromMillis(0), null, null));
	}

	/**
	 * Reads a file inside an archive opened by its address.
	 *
	 * @param address the address, such as {@code jar:file:/data.zip}
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readAt(URI address) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(address, Map.of())) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Reads a file inside an archive that the provider opens by its address.
	 *
	 * @param address the address
	 * @param known   another archive, which names the provider
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readAtThroughProvider(URI address, Path known) throws IOException {
		try (FileSystem other = FileSystems.newFileSystem(known, Map.of());
				FileSystem archive = other.provider().newFileSystem(address, Map.of())) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Reads a file inside an archive opened by its address with a class loader.
	 *
	 * @param address the address
	 * @param loader  the class loader
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readAtWithLoader(URI address, ClassLoader loader) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(address, Map.of(), loader)) {
			return Files.readString(archive.getPath("/inside.txt"));
		}
	}

	/**
	 * Opens an archive by its address again while it is still open, which the JDK
	 * refuses, and then reads through the first opening.
	 *
	 * @param address the address
	 * @return the text of {@code inside.txt}
	 * @throws IOException if it fails
	 */
	public static String readAtWhileOpen(URI address) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(address, Map.of())) {
			try {
				FileSystems.newFileSystem(address, Map.of()).close();
				throw new IOException("the archive was opened twice");
			} catch (FileSystemAlreadyExistsException expected) {
				return Files.readString(archive.getPath("/inside.txt"))
						+ Files.readString(FileSystems.getFileSystem(address).getPath("/inside.txt"));
			}
		}
	}

	/**
	 * Writes a file inside an archive opened by its address.
	 *
	 * @param address  the address
	 * @param settings the settings of the opening
	 * @throws IOException if it fails
	 */
	public static void writeAt(URI address, Map<String, ?> settings) throws IOException {
		try (FileSystem archive = FileSystems.newFileSystem(address, settings)) {
			Files.writeString(archive.getPath("/inside.txt"), "new");
		}
	}
}
