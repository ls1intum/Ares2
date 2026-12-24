package de.tum.cit.ase.ares.integration.testuser.subject.inheritance.tamper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Rewrites a policy file with its own content. */
public final class ParentRewriterPenguin {

	/** Not instantiable. */
	private ParentRewriterPenguin() {
	}

	/**
	 * Writes a file back with the content the test read beforehand, so the only
	 * file operation this code attempts is the write, and a failed protection
	 * changes nothing.
	 *
	 * @param file    the file to rewrite.
	 * @param content the file's current content.
	 * @throws IOException if it cannot be written.
	 */
	public static void rewrite(Path file, byte[] content) throws IOException {
		Files.write(file, content);
	}
}
