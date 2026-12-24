package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import de.tum.cit.ase.ares.integration.testuser.PresetEvidenceUser;

/**
 * Runs a preset's evidence as the first thing in a fresh JVM, as in an
 * exercise. A library may read its own settings on first use, which the shared
 * JVM of {@link PresetEvidenceTest} can hide, because there another test may
 * have loaded the library before.
 */
class PresetFirstUseTest {

	/**
	 * EasyMock reads its settings file on first use, and its preset lets it.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "easymockSufficesArchunitAspectj", "easymockSufficesArchunitInstrumentation" })
	void thePresetSufficesForTheFirstUse(String method, @TempDir Path directory) throws Exception {
		String output = runAlone(PresetEvidenceUser.class, method, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), output);
	}

	/**
	 * The preset still refuses reading the build file in a fresh JVM.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "easymockStopsAtItsEdgeArchunitAspectj", "easymockStopsAtItsEdgeArchunitInstrumentation",
			"easymockStopsAtItsEdgeWalaAspectj", "easymockStopsAtItsEdgeWalaInstrumentation" })
	void thePresetStillRefusesTheBuildFile(String method, @TempDir Path directory) throws Exception {
		String output = runAlone(PresetEvidenceUser.class, method, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=0 failed=1"), output);
		assertTrue(output.contains("illegally read the file") && output.contains("pom.xml"), output);
	}

	/**
	 * Runs one evidence method in a JVM of its own, with the agents of this one.
	 * The JVM is told the local Maven repository if it is not the usual one,
	 * because Ares lets libraries be loaded only from there.
	 *
	 * @param evidence  the class with the evidence method
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @param options   further options of the JVM
	 * @return the output
	 * @throws Exception if the JVM cannot be started or does not end
	 */
	static String runAlone(Class<?> evidence, String method, Path directory, String... options) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
				.filter(argument -> argument.startsWith("-javaagent:") || argument.startsWith("-Xbootclasspath/a:")
						|| argument.startsWith("--add-opens=") || argument.startsWith("--add-exports="))
				.forEach(command::add);
		String repository = System.getProperty("maven.repo.local");
		if (repository != null) {
			command.add("-Dmaven.repo.local=" + repository);
		}
		command.addAll(List.of(options));
		command.addAll(
				List.of("-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
						PresetFirstUseTest.class.getName(), evidence.getName(), method));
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

	/**
	 * Runs one evidence method and prints how it ended.
	 *
	 * @param arguments the names of the class and of the method
	 * @throws ClassNotFoundException if there is no such class
	 */
	public static void main(String[] arguments) throws ClassNotFoundException {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectMethod(Class.forName(arguments[0]), arguments[1])).build();
		SummaryGeneratingListener listener = new SummaryGeneratingListener();
		LauncherFactory.create().execute(request, listener);
		listener.getSummary().getFailures().forEach(failure -> System.out.println(failure.getException()));
		System.out.println("PRESET_EVIDENCE succeeded=" + listener.getSummary().getTestsSucceededCount() + " failed="
				+ listener.getSummary().getTestsFailedCount());
		System.exit(0);
	}
}
