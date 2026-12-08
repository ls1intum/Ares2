package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.suitePolicies;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that writes files at paths the test gives, among them the policy
 * file of a test that has not run yet.
 */
public final class SuitePolicyFilesMain {

	/** Not instantiable, as it only holds the student's calls. */
	private SuitePolicyFilesMain() {
	}

	/** Replaces the text of the file at the path with the given text. */
	public static void overwrite(String path, String text) throws IOException {
		Files.writeString(Path.of(path), text, StandardCharsets.UTF_8);
	}
}
