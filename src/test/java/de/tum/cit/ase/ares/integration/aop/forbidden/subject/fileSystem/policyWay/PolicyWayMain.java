package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyWay;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that moves the folders and links on the way to the policy file
 * it runs under, or writes a file beside them.
 */
public final class PolicyWayMain {

	/** Not instantiable, as it only holds the student's calls. */
	private PolicyWayMain() {
	}

	/** Renames the file or folder at the path with the old file API. */
	public static boolean rename(String from, String to) {
		return new File(from).renameTo(new File(to));
	}

	/** Moves the file or folder at the path with the newer file API. */
	public static void move(String from, String to) throws IOException {
		Files.move(Path.of(from), Path.of(to));
	}

	/** Makes a folder that is already there with both file APIs. */
	public static void makeFolderAgain(String path) throws IOException {
		Files.createDirectories(Path.of(path));
		new File(path).mkdirs();
		new File(path).mkdir();
	}

	/** Writes a new file with the given text and deletes it again. */
	public static boolean writeAndDelete(String path) throws IOException {
		Path written = Files.writeString(Path.of(path), "beside the way");
		try {
			return Files.isRegularFile(written);
		} finally {
			Files.delete(written);
		}
	}
}
