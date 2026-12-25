package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs a main class in a JVM of its own, set up like the one of the tests. */
public final class FreshJvm {

	/** Prevents creating instances of this utility class. */
	private FreshJvm() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Runs a main class and waits for its end.
	 *
	 * @param directory a folder for the output
	 * @param withAgent whether the JVM gets the Ares agent
	 * @param arguments further options of the JVM, the main class and its arguments
	 * @return the output
	 * @throws Exception if the JVM cannot be started, fails or does not end
	 */
	public static String run(Path directory, boolean withAgent, String... arguments) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(
				argument -> argument.startsWith("-javaagent:") && (withAgent || !argument.endsWith("-agent.jar"))
						|| argument.startsWith("-Xbootclasspath/a:") || argument.startsWith("--add-opens=")
						|| argument.startsWith("--add-exports="))
				.forEach(command::add);
		String repository = System.getProperty("maven.repo.local");
		if (repository != null) {
			command.add("-Dmaven.repo.local=" + repository);
		}
		command.addAll(
				List.of("-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))));
		command.addAll(List.of(arguments));
		Path log = directory.resolve("run.log");
		Process child = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(child.waitFor(3, TimeUnit.MINUTES), () -> "the fresh JVM did not end: " + log);
			String output = Files.readString(log);
			assertEquals(0, child.exitValue(), output);
			return output;
		} finally {
			child.destroyForcibly();
		}
	}
}
