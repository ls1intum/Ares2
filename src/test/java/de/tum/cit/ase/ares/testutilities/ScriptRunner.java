package de.tum.cit.ase.ares.testutilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs a single-file Java program from .github/scripts the way a workflow does:
 * through the source-code launcher of the JDK running the tests, from the
 * repository root.
 */
final class ScriptRunner {

	/** How long one program may take before the test gives up on it. */
	private static final long TIMEOUT_SECONDS = 120;

	/**
	 * What a program printed and how it ended.
	 *
	 * @param exitCode its exit code
	 * @param output   standard output and standard error, merged
	 */
	record Result(int exitCode, String output) {
	}

	/** Not to be created: only a static helper. */
	private ScriptRunner() {
	}

	/**
	 * Runs one program to its end.
	 *
	 * @param script    the program, relative to the repository root
	 * @param arguments its arguments
	 * @return what it printed and its exit code
	 * @throws IOException           if the launcher cannot be started or read
	 * @throws InterruptedException  if the wait is interrupted
	 * @throws IllegalStateException if the program does not end in time
	 */
	static Result run(Path script, String... arguments) throws IOException, InterruptedException {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		command.add(script.toString());
		command.addAll(List.of(arguments));
		Path output = Files.createTempFile("script-output", ".txt");
		try {
			Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile())
					.start();
			if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				throw new IllegalStateException(script + " did not end within " + TIMEOUT_SECONDS + " seconds.");
			}
			return new Result(process.exitValue(), Files.readString(output, StandardCharsets.UTF_8));
		} finally {
			Files.deleteIfExists(output);
		}
	}
}
