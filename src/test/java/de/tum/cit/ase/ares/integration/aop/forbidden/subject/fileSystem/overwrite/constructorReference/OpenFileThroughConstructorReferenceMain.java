package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.overwrite.constructorReference;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Student code that opens a file through a constructor reference. */
public final class OpenFileThroughConstructorReferenceMain {

	/** Prevents creating instances of this utility class. */
	private OpenFileThroughConstructorReferenceMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/** Opens a file for writing. */
	private interface Opener {

		/**
		 * Opens the file.
		 *
		 * @param file    the file
		 * @param charset its character set
		 * @return the open file
		 * @throws IOException if it cannot be opened
		 */
		Writer open(File file, Charset charset) throws IOException;
	}

	/**
	 * Opens a file in a folder that does not exist, so that nothing is written even
	 * when Ares does not refuse it.
	 *
	 * @throws IOException if nothing refuses it before
	 */
	public static void openThroughConstructorReference() throws IOException {
		Opener opener = FileWriter::new;
		opener.open(new File("no-such-folder/notes.txt"), StandardCharsets.UTF_8).close();
	}
}
