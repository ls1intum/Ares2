package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.unreadableName;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.UserDefinedFileAttributeView;

/** Student code that names files in ways Java cannot turn into a path. */
public final class UnreadableNameMain {

	/** Prevents creating instances of this utility class. */
	private UnreadableNameMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/** A reader of the student's own that opens the file it is given by name. */
	private static final class NamedReader extends FileReader {

		/**
		 * Opens the file.
		 *
		 * @param name the name of the file
		 * @throws IOException if it cannot be opened
		 */
		NamedReader(String name) throws IOException {
			super(name);
		}
	}

	/**
	 * Reads a file by its name as text.
	 *
	 * @param name the name
	 * @return the text of the file
	 * @throws IOException if reading fails
	 */
	public static String readByText(String name) throws IOException {
		try (InputStream stream = new FileInputStream(name)) {
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/**
	 * Reads a file by a {@code File}.
	 *
	 * @param name the name
	 * @return the text of the file
	 * @throws IOException if reading fails
	 */
	public static String readByFile(String name) throws IOException {
		try (InputStream stream = new FileInputStream(new File(name))) {
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/**
	 * Reads the first character through a reader class of its own.
	 *
	 * @param name the name
	 * @return the character
	 * @throws IOException if reading fails
	 */
	public static int readByOwnReader(String name) throws IOException {
		try (NamedReader reader = new NamedReader(name)) {
			return reader.read();
		}
	}

	/**
	 * Replaces the text of a file.
	 *
	 * @param name the name
	 * @param text the new text
	 * @throws IOException if writing fails
	 */
	public static void write(String name, String text) throws IOException {
		try (OutputStream stream = new FileOutputStream(name)) {
			stream.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}

	/**
	 * Opens a file for reading and writing and closes it again.
	 *
	 * @param name the name
	 * @throws IOException if opening fails
	 */
	public static void openForBoth(String name) throws IOException {
		new RandomAccessFile(name, "rw").close();
	}

	/**
	 * Makes a new file.
	 *
	 * @param name the name
	 * @return whether it was made
	 * @throws IOException if making it fails
	 */
	public static boolean create(String name) throws IOException {
		return new File(name).createNewFile();
	}

	/**
	 * Deletes a file.
	 *
	 * @param name the name
	 * @return whether it was deleted
	 */
	public static boolean delete(String name) {
		return new File(name).delete();
	}

	/**
	 * Asks whether a file exists.
	 *
	 * @param name the name
	 * @return whether it exists
	 */
	public static boolean exists(String name) {
		return new File(name).exists();
	}

	/**
	 * Sets the time of the last change through the name of the attribute, which is
	 * no path.
	 *
	 * @param file the file
	 * @throws IOException if setting it fails
	 */
	public static void setTimeByAttributeName(String file) throws IOException {
		Files.setAttribute(Path.of(file), "basic:lastModifiedTime", FileTime.fromMillis(0));
	}

	/**
	 * Writes a user-defined attribute, whose name is no path.
	 *
	 * @param file the file
	 * @throws IOException if writing it fails
	 */
	public static void writeOwnAttribute(String file) throws IOException {
		Files.getFileAttributeView(Path.of(file), UserDefinedFileAttributeView.class).write("tag",
				ByteBuffer.wrap(new byte[] { 1 }));
	}
}
