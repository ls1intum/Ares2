package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checks the JVM arguments the plugin adds to a test run. */
class AresJvmArgumentsTest {

	/** A folder for the stand-in agent and runtime JARs. */
	@TempDir
	Path folder;

	/**
	 * The JVM arguments the plugin builds for a test run.
	 *
	 * @param agent whether the agent is switched on
	 * @return the arguments
	 * @throws IOException if the stand-in JARs cannot be written
	 */
	private List<String> arguments(boolean agent) throws IOException {
		Project project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
		AresJvmArguments provider = project.getObjects().newInstance(AresJvmArguments.class);
		provider.getAgentJar().from(Files.createFile(folder.resolve("ares-2.2.2-agent.jar")).toFile());
		provider.getAspectjRuntimeJar().from(Files.createFile(folder.resolve("aspectjrt.jar")).toFile());
		provider.getAgentEnabled().set(agent);
		List<String> arguments = new ArrayList<>();
		provider.asArguments().forEach(arguments::add);
		return arguments;
	}

	/**
	 * A test output folder whose name holds the separator of the folder list is
	 * refused in both languages, since Ares would read it as several folders, while
	 * an ordinary folder is passed on.
	 *
	 * @throws IOException if the folders cannot be made
	 */
	@Test
	void refusesATestOutputFolderNamedWithTheListSeparator() throws IOException {
		Project project = ProjectBuilder.builder().withProjectDir(folder.toFile()).build();
		AresSystemProperties ordinary = project.getObjects().newInstance(AresSystemProperties.class);
		File plain = Files.createDirectories(folder.resolve("plain")).toFile();
		ordinary.getTestClassesDirectories().from(plain);
		assertTrue(ordinary.asArguments().iterator().next().endsWith("=" + plain.getAbsolutePath()));
		AresSystemProperties split = project.getObjects().newInstance(AresSystemProperties.class);
		File joined = Files.createDirectories(folder.resolve("one" + File.pathSeparator + "two")).toFile();
		split.getTestClassesDirectories().from(joined);
		BothLanguages.assertRefused(InvalidUserDataException.class, split::asArguments, BothLanguages.PLUGIN,
				"ares.gradle.testoutput.separator", joined.getAbsolutePath(), File.pathSeparator);
	}

	/**
	 * The arguments equal the ones the manual setup on the documentation page
	 * lists.
	 *
	 * @throws IOException if the stand-in JARs cannot be written
	 */
	@Test
	void argumentsMatchTheManualSetup() throws IOException {
		List<String> expected = new ArrayList<>();
		expected.add("-javaagent:" + folder.resolve("ares-2.2.2-agent.jar").toAbsolutePath());
		expected.add("-Xbootclasspath/a:" + folder.resolve("aspectjrt.jar").toAbsolutePath());
		expected.addAll(AresJvmArguments.MODULE_ARGUMENTS);
		assertEquals(expected, arguments(true));
		assertEquals(34, AresJvmArguments.MODULE_ARGUMENTS.size());
	}

	/**
	 * With the agent switched off, no {@code -javaagent} argument is built.
	 *
	 * @throws IOException if the stand-in JARs cannot be written
	 */
	@Test
	void noAgentWhenTheAgentIsSwitchedOff() throws IOException {
		List<String> arguments = arguments(false);
		assertEquals("-Xbootclasspath/a:" + folder.resolve("aspectjrt.jar").toAbsolutePath(), arguments.get(0));
		assertEquals(AresJvmArguments.MODULE_ARGUMENTS.size() + 1, arguments.size());
	}
}
