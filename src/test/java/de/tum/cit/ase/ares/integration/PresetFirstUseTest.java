package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import de.tum.cit.ase.ares.integration.testuser.MockitoFirstUseUser;
import de.tum.cit.ase.ares.integration.testuser.PresetEvidenceUser;
import de.tum.cit.ase.ares.testutilities.FreshJvm;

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
	 * Mockito prepares itself on first use. A first mock in a {@code @BeforeAll}
	 * method of the test class does that before the student code needs it, and the
	 * student code can then mock in every mode.
	 *
	 * @param mode      the mode the evidence method is named after
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectj", "ArchunitInstrumentation", "WalaAspectj", "WalaInstrumentation" })
	void aFirstMockInTheTestClassLetsStudentCodeMock(String mode, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(MockitoFirstUseUser.class, "mocks" + mode, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), output);
	}

	/**
	 * That first mock opens nothing else: the build file stays closed.
	 *
	 * @param mode      the mode the evidence method is named after
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectj", "ArchunitInstrumentation", "WalaAspectj", "WalaInstrumentation" })
	void aFirstMockInTheTestClassOpensNothingElse(String mode, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(MockitoFirstUseUser.class, "stopsAtItsEdge" + mode, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=0 failed=1"), output);
		assertTrue(output.contains("illegally") && output.contains("pom.xml") || output.contains("BuildFilePenguin"),
				output);
	}

	/**
	 * Without that first mock, the instrumentation modes refuse the files Mockito
	 * needs when student code is the first to use it. This is the documented limit
	 * the advice above is for.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "mockitoSufficesArchunitInstrumentation", "mockitoSufficesWalaInstrumentation" })
	void mockitoCannotPrepareItselfInsideStudentCode(String method, @TempDir Path directory) throws Exception {
		String output = runAlone(PresetEvidenceUser.class, method, directory);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=0 failed=1"), output);
		assertTrue(output.contains("MockitoPenguin.use tried to illegally"), output);
		assertTrue(output.contains("MockMaker"), output);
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
		List<String> arguments = new ArrayList<>(List.of(options));
		arguments.addAll(List.of(PresetFirstUseTest.class.getName(), evidence.getName(), method));
		return FreshJvm.run(directory, true, arguments.toArray(new String[0]));
	}

	/**
	 * Runs one evidence method and prints how it ended. A refusal that a library
	 * wrapped comes first in the report, with the library's failure suppressed in
	 * it, so both are printed.
	 *
	 * @param arguments the names of the class and of the method
	 * @throws ClassNotFoundException if there is no such class
	 */
	public static void main(String[] arguments) throws ClassNotFoundException {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectMethod(Class.forName(arguments[0]), arguments[1])).build();
		SummaryGeneratingListener listener = new SummaryGeneratingListener();
		LauncherFactory.create().execute(request, listener);
		listener.getSummary().getFailures().forEach(failure -> {
			System.out.println(failure.getException());
			Arrays.stream(failure.getException().getSuppressed()).forEach(System.out::println);
		});
		System.out.println("PRESET_EVIDENCE succeeded=" + listener.getSummary().getTestsSucceededCount() + " failed="
				+ listener.getSummary().getTestsFailedCount());
		System.exit(0);
	}
}
