package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.futurePolicy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Student code that writes and moves files at paths the test gives, among them
 * the link naming the policy file of a test that has not run yet.
 */
public final class FuturePolicyMain {

	/** Not instantiable, as it only holds the student's calls. */
	private FuturePolicyMain() {
	}

	/** Writes the given text into the file at the path, creating it if missing. */
	public static void write(String path, String text) throws IOException {
		Files.writeString(Path.of(path), text, StandardCharsets.UTF_8);
	}

	/** Moves the file at the source onto the target, replacing what is there. */
	public static void replace(String source, String target) throws IOException {
		Files.move(Path.of(source), Path.of(target), StandardCopyOption.REPLACE_EXISTING);
	}

	/** Creates a link at the path that points to the target. */
	public static void link(String path, String target) throws IOException {
		Files.createSymbolicLink(Path.of(path), Path.of(target).toAbsolutePath());
	}

	/** Creates a folder at the path. */
	public static void makeFolder(String path) throws IOException {
		Files.createDirectory(Path.of(path));
	}
}
