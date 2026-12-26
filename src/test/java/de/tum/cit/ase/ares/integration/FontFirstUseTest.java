package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.integration.testuser.FontFirstUseUser;

/**
 * Draws text as the first thing in a fresh JVM, as in an exercise. On Linux the
 * JDK then asks whether it has stored its list of fonts in the home folder. An
 * earlier test in the same JVM, or a list stored by an earlier run, hides that
 * question, so every run gets a JVM and a home folder of its own.
 */
@EnabledOnOs(OS.LINUX)
class FontFirstUseTest {

	/**
	 * Text is drawn although no rule names the JDK's stored list of fonts.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output and the home folder
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "drawsArchunitInstrumentation", "drawsWalaInstrumentation" })
	void textIsDrawnOnTheFirstUse(String method, @TempDir Path directory) throws Exception {
		String output = runWithOwnHome(method, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), output);
	}

	/**
	 * Student code may not ask about that folder itself.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output and the home folder
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "asksArchunitInstrumentation", "asksWalaInstrumentation" })
	void studentCodeMayNotAskAboutTheFolder(String method, @TempDir Path directory) throws Exception {
		String output = runWithOwnHome(method, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=0 failed=1"), output);
		assertTrue(output.contains("illegally inspect the file"), output);
	}

	/**
	 * Runs one evidence method in a JVM of its own with an empty home folder. The
	 * local Maven repository stays where it is.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output and the home folder
	 * @return the output
	 * @throws Exception if the JVM cannot be started or does not end
	 */
	private static String runWithOwnHome(String method, Path directory) throws Exception {
		Path home = Files.createDirectory(directory.resolve("home"));
		Path repository = Path.of(System.getProperty("maven.repo.local",
				Path.of(System.getProperty("user.home"), ".m2", "repository").toString()));
		return PresetFirstUseTest.runAlone(FontFirstUseUser.class, method, directory, "-Duser.home=" + home,
				"-Dmaven.repo.local=" + repository, "-Djava.awt.headless=true");
	}
}
