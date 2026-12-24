package de.tum.cit.ase.ares.integration.aop.forbidden.subject.linkcreation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that makes links and writes files, used to check that a link is
 * checked where it really points.
 */
public final class LinkMaker {

	/**
	 * Not to be called: this class only holds static methods.
	 *
	 * @throws SecurityException always
	 */
	private LinkMaker() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): LinkMaker is a utility class and should not be instantiated.");
	}

	/**
	 * Makes a symbolic link.
	 *
	 * @param link   the link
	 * @param target where it points, as written
	 * @throws IOException if the link cannot be made
	 */
	public static void symbolicLink(String link, String target) throws IOException {
		Files.createSymbolicLink(Path.of(link), Path.of(target));
	}

	/**
	 * Makes a hard link.
	 *
	 * @param link     the new name
	 * @param original the existing file
	 * @throws IOException if the link cannot be made
	 */
	public static void hardLink(String link, String original) throws IOException {
		Files.createLink(Path.of(link), Path.of(original));
	}

	/**
	 * Makes a symbolic link through the file system provider directly, past
	 * {@code Files}.
	 *
	 * @param link   the link
	 * @param target where it points, as written
	 * @throws IOException if the link cannot be made
	 */
	public static void providerSymbolicLink(String link, String target) throws IOException {
		Path name = Path.of(link);
		name.getFileSystem().provider().createSymbolicLink(name, Path.of(target));
	}

	/**
	 * Makes a hard link through the file system provider directly, past
	 * {@code Files}.
	 *
	 * @param link     the new name
	 * @param original the existing file
	 * @throws IOException if the link cannot be made
	 */
	public static void providerHardLink(String link, String original) throws IOException {
		Path name = Path.of(link);
		name.getFileSystem().provider().createLink(name, Path.of(original));
	}

	/**
	 * Replaces the content of a file, creating it when it is missing.
	 *
	 * @param path the file
	 * @throws IOException if the file cannot be written
	 */
	public static void write(String path) throws IOException {
		Files.writeString(Path.of(path), "written by the student");
	}
}
