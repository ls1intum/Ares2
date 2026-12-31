package de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Student code that uses files and commands the way many exercises ask for.
 */
public final class OrdinaryUseMain {

	/** Not instantiable, as it only holds the student's calls. */
	private OrdinaryUseMain() {
	}

	/**
	 * Makes a temporary folder.
	 *
	 * @param folder the folder to make it in
	 * @return the new folder
	 * @throws IOException if it cannot be made
	 */
	public static Path makeTempFolder(Path folder) throws IOException {
		return Files.createTempDirectory(folder, "run");
	}

	/**
	 * Sets when a file was last changed.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be changed
	 */
	public static void touch(Path file) throws IOException {
		Files.setAttribute(file, "lastModifiedTime", FileTime.fromMillis(0));
	}

	/**
	 * Renames a file.
	 *
	 * @param from its old place
	 * @param to   its new place
	 * @return whether it worked
	 */
	public static boolean rename(File from, File to) {
		return from.renameTo(to);
	}

	/**
	 * Writes a few messages into a log and closes it.
	 *
	 * @param pattern the pattern of the file names
	 * @throws IOException if the log cannot be opened
	 */
	public static void log(String pattern) throws IOException {
		publishAndClose(new FileHandler(pattern));
	}

	/**
	 * Writes a few messages into a log that starts a new file after each and keeps
	 * three of them.
	 *
	 * @param pattern the pattern of the file names
	 * @throws IOException if the log cannot be opened
	 */
	public static void logInTurns(String pattern) throws IOException {
		publishAndClose(new FileHandler(pattern, 1, 3, false));
	}

	/**
	 * Writes five messages and closes the handler.
	 *
	 * @param handler the handler
	 */
	public static void publishAndClose(FileHandler handler) {
		for (int i = 0; i < 5; i++) {
			handler.publish(new LogRecord(Level.INFO, "message " + i));
		}
		handler.close();
	}

	/**
	 * Deletes a file.
	 *
	 * @param file the file
	 * @return whether it worked
	 */
	public static boolean delete(File file) {
		return file.delete();
	}

	/**
	 * Makes a folder and those above it.
	 *
	 * @param folder the folder
	 * @return whether it worked
	 */
	public static boolean makeFolders(File folder) {
		return folder.mkdirs();
	}

	/**
	 * Makes a folder and those above it through {@code Files}.
	 *
	 * @param folder the folder
	 * @throws IOException if it cannot be made
	 */
	public static void makeFolders(Path folder) throws IOException {
		Files.createDirectories(folder);
	}

	/**
	 * Makes one folder.
	 *
	 * @param folder the folder
	 * @throws IOException if it cannot be made
	 */
	public static void makeOneFolder(Path folder) throws IOException {
		Files.createDirectory(folder);
	}

	/**
	 * Runs a command and throws its output away.
	 *
	 * @param command the command and its arguments
	 * @return its exit code
	 * @throws IOException          if it cannot be started
	 * @throws InterruptedException if waiting is interrupted
	 */
	public static int runQuietly(String... command) throws IOException, InterruptedException {
		return new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
				.redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor();
	}

	/**
	 * Runs a command whose arguments are added after the builder is made.
	 *
	 * @param command   the command
	 * @param arguments its arguments
	 * @return its exit code
	 * @throws IOException          if it cannot be started
	 * @throws InterruptedException if waiting is interrupted
	 */
	public static int runStepByStep(String command, String... arguments) throws IOException, InterruptedException {
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.command().addAll(List.of(arguments));
		return builder.start().waitFor();
	}

	/**
	 * Opens a file for writing.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be opened
	 */
	public static void openForWriting(String file) throws IOException {
		new FileOutputStream(file).close();
	}

	/**
	 * Reads an XML file.
	 *
	 * @param file the file
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String readXml(File file) throws Exception {
		return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getDocumentElement()
				.getTextContent();
	}

	/**
	 * Reads an XML file through a stream.
	 *
	 * @param file the file
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String readXmlStream(File file) throws Exception {
		try (InputStream stream = new FileInputStream(file)) {
			return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream).getDocumentElement()
					.getTextContent();
		}
	}

	/**
	 * Reads an XML file event by event.
	 *
	 * @param file the file
	 * @throws Exception if it cannot be read
	 */
	public static void readXmlEvents(File file) throws Exception {
		SAXParserFactory.newInstance().newSAXParser().parse(file, new DefaultHandler());
	}

	/**
	 * Reads an XML file with a reader.
	 *
	 * @param file the file
	 * @throws Exception if it cannot be read
	 */
	public static void readXmlWithAReader(File file) throws Exception {
		try (InputStream stream = new FileInputStream(file)) {
			SAXParserFactory.newInstance().newSAXParser().getXMLReader().parse(new InputSource(stream));
		}
	}

	/**
	 * Reads a picture held in memory.
	 *
	 * @param picture its bytes
	 * @return its width
	 * @throws IOException if it cannot be read
	 */
	public static int widthOf(byte[] picture) throws IOException {
		return ImageIO.read(new ByteArrayInputStream(picture)).getWidth();
	}

	/**
	 * Reads a picture from a file.
	 *
	 * @param picture the file
	 * @return its width
	 * @throws IOException if it cannot be read
	 */
	public static int widthOf(File picture) throws IOException {
		return ImageIO.read(picture).getWidth();
	}
}
