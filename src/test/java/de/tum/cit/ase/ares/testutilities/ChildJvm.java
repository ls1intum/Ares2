package de.tum.cit.ase.ares.testutilities;

import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Prepares the start of a further JVM for tests that need one of their own, for
 * example because Ares ends it.
 */
public final class ChildJvm {

	/** Prevents creating instances of this helper. */
	private ChildJvm() {
	}

	/**
	 * Begins the command of a JVM that has the Java version, the agents and the
	 * opened packages of this one, but no coverage agent, and speaks English.
	 *
	 * @return the command, to which the caller adds the class path and the main
	 *         class
	 */
	public static List<String> command() {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
				.filter(argument -> argument.startsWith("-javaagent:") || argument.startsWith("-Xbootclasspath/a:")
						|| argument.startsWith("--add-opens=") || argument.startsWith("--add-exports="))
				.filter(argument -> !argument.contains("jacoco")).forEach(command::add);
		command.add("-Duser.language=en");
		return command;
	}
}
