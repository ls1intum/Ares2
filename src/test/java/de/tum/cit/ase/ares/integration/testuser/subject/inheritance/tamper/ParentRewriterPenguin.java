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
	 * Writes a file back with its own content, so a failed protection changes
	 * nothing.
	 *
	 * @param file the file to rewrite.
	 * @throws IOException if it cannot be read or written.
	 */
	public static void rewrite(Path file) throws IOException {
		Files.write(file, Files.readAllBytes(file));
	}
}
