package de.tum.cit.ase.ares.integration.testuser.subject.presets.outside;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads a file outside every preset. */
public final class BuildFilePenguin {

	/** Not instantiable. */
	private BuildFilePenguin() {
	}

	/**
	 * Reads the build file, which no preset grants.
	 *
	 * @return its length.
	 * @throws IOException if it cannot be read.
	 */
	public static int readBuildFile() throws IOException {
		return Files.readString(Path.of("pom.xml")).length();
	}
}
