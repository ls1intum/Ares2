package de.tum.cit.ase.ares.api.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Starts a fresh Java process for each check that depends on Ares setting up
 * its permanent streams for the first time, and reads what the process wrote to
 * its real console.
 */
class PermanentConsoleProcessTest {

	/** A temporary folder for the output of the process. */
	@TempDir
	Path temporaryDirectory;

	/**
	 * Runs the main method of a class in a fresh process and gives its output.
	 *
	 * @param mainClass the class to run
	 * @return the standard and error output of the process together
	 * @throws IOException          if the process cannot be started or read
	 * @throws InterruptedException if waiting is interrupted
	 */
	private String runInFreshProcess(Class<?> mainClass) throws IOException, InterruptedException {
		Path javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java");
		Path outputFile = temporaryDirectory.resolve(mainClass.getSimpleName() + ".txt");
		Process process = new ProcessBuilder(javaExecutable.toString(), "-Duser.language=en", "-Duser.country=US",
				"-cp", System.getProperty("java.class.path"), mainClass.getName()).redirectErrorStream(true)
						.redirectOutput(outputFile.toFile()).start();
		try {
			if (!process.waitFor(60L, TimeUnit.SECONDS)) {
				fail(mainClass.getSimpleName() + " did not finish within 60 seconds");
			}
			String output = Files.readString(outputFile, StandardCharsets.UTF_8);
			assertEquals(0, process.exitValue(), output);
			return output;
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * Ares tests run twice by a launcher that captures the output for its report
	 * pass both times, the output of a test without an I/O manager reaches the
	 * console both times, and output after both runs reaches it too.
	 */
	@Test
	void launcherRunsWithOutputCaptureKeepTheConsole() throws IOException, InterruptedException {
		String output = runInFreshProcess(LauncherCaptureVerifier.class);

		assertEquals(2, output.split("launcher marker", -1).length - 1, output);
		assertThat(output).contains("after both launcher runs");
	}

	/**
	 * An Ares log line written during a capture reaches the console of the process
	 * and stays out of the capture.
	 */
	@Test
	void aresLogLinesReachTheConsoleDuringACapture() throws IOException, InterruptedException {
		String output = runInFreshProcess(LoggingConsoleVerifier.class);

		assertThat(output).contains(LoggingConsoleVerifier.MARKER);
	}

	/**
	 * Once a run is abandoned, nothing printed later reaches the console: not
	 * through a stored reference, not after the capture ended, and not after a
	 * hidden phase that was running puts the console back.
	 */
	@Test
	void anAbandonedRunPrintsNothingMore() throws IOException, InterruptedException {
		String output = runInFreshProcess(AbandonedConsoleVerifier.class);

		assertThat(output).contains("before the end").doesNotContain(AbandonedConsoleVerifier.MARKER);
	}
}
