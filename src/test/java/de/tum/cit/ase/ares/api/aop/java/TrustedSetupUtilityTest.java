package de.tum.cit.ase.ares.api.aop.java;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.testutilities.SetupUtilityQuestion;

/**
 * Checks when both runtime backends count Ares' own file reading tool as at
 * work for Ares: only while the tool runs and only when an Ares class started
 * it. A reading tool started by anyone else gets no pass.
 */
class TrustedSetupUtilityTest {

	/**
	 * Writes a settings file naming a backend.
	 *
	 * @param directory the test folder
	 * @param backend   the backend's name
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private static File settings(Path directory, String backend) throws IOException {
		return Files.writeString(directory.resolve("settings.yaml"), "backend: " + backend + "\n").toFile();
	}

	/**
	 * The tool started by an Ares class is at work for Ares while it reads.
	 *
	 * @param backend   the backend's name
	 * @param directory the test folder
	 * @throws IOException if the settings file cannot be written or read
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ASPECTJ", "INSTRUMENTATION" })
	void theToolStartedByAresIsAtWorkForAres(String backend, @TempDir Path directory) throws IOException {
		SetupUtilityQuestion.Answer answer = FileTools.readYamlFile(settings(directory, backend),
				SetupUtilityQuestion.Answer.class);
		assertThat(answer.inProgress()).isTrue();
	}

	/**
	 * The tool started from outside Ares' own packages gets no pass, and neither
	 * does a question asked while the tool is not running.
	 *
	 * @param backend   the backend's name
	 * @param directory the test folder
	 * @throws IOException if the settings file cannot be written or read
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ASPECTJ", "INSTRUMENTATION" })
	void theToolStartedElsewhereOrIdleGetsNoPass(String backend, @TempDir Path directory) throws IOException {
		assertThat(SetupUtilityQuestion.askFromOutsideAres(settings(directory, backend))).isFalse();
		assertThat(SetupUtilityQuestion.ask(backend)).isFalse();
	}
}
