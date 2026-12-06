package de.tum.cit.ase.ares.integration.aop.forbidden.subject.policyprotection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student code that writes a file, used to check that no grant lets it change a
 * security policy of the test run.
 */
public final class PolicyWriter {

	/**
	 * Not to be called: this class only holds static methods.
	 *
	 * @throws SecurityException always
	 */
	private PolicyWriter() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): PolicyWriter is a utility class and should not be instantiated.");
	}

	/**
	 * Replaces the content of a file, creating it when it is missing.
	 *
	 * @param path the file
	 * @throws IOException if the file cannot be written
	 */
	public static void write(String path) throws IOException {
		Files.writeString(Path.of(path), "changed by the student");
	}
}
