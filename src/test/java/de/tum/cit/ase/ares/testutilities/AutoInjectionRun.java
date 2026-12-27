package de.tum.cit.ase.ares.testutilities;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.io.AresIOContext;
import de.tum.cit.ase.ares.api.io.IOManager;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;

/**
 * Runs fixture tests in a nested JUnit engine with the settings a build plugin
 * would pass, so a test can prove auto-injection through the real pipeline.
 */
public final class AutoInjectionRun {

	/** JUnit's switch for loading extensions from service files. */
	public static final String AUTODETECTION = "junit.jupiter.extensions.autodetection.enabled";

	/** Not instantiable. */
	private AutoInjectionRun() {
	}

	/**
	 * The results of a nested run and the readiness lines it printed.
	 *
	 * @param results        the results of the nested run
	 * @param readinessLines the printed lines starting with the readiness prefix
	 */
	public record ConsoleRun(EngineExecutionResults results, List<String> readinessLines) {
	}

	/**
	 * Returns every setting an active plugin passes, at its default, with the
	 * project directory set to the working directory.
	 *
	 * @param testClassesDirectories the test output folders, as one value
	 * @return the settings, in an order a test may change
	 */
	public static Map<String, String> activeParameters(String testClassesDirectories) {
		Map<String, String> parameters = new LinkedHashMap<>();
		parameters.put(AUTODETECTION, "true");
		parameters.put(AresAutoInjectionSettings.ACTIVE, "true");
		parameters.put(AresAutoInjectionSettings.ENABLED, "true");
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, "");
		parameters.put(AresAutoInjectionSettings.AGENT_ENABLED, "true");
		parameters.put(AresAutoInjectionSettings.WEAVER_ENABLED, "true");
		parameters.put(AresAutoInjectionSettings.PROJECT_DIR, Path.of("").toAbsolutePath().toString());
		parameters.put(AresAutoInjectionSettings.TEST_CLASSES_DIRS, testClassesDirectories);
		return parameters;
	}

	/**
	 * Runs the selected fixtures in a nested Jupiter engine with the given
	 * configuration parameters.
	 *
	 * @param parameters the configuration parameters
	 * @param selectors  the fixtures to run
	 * @return the results of the nested run
	 */
	public static EngineExecutionResults run(Map<String, String> parameters, DiscoverySelector... selectors) {
		EngineTestKit.Builder builder = EngineTestKit.engine("junit-jupiter").selectors(selectors);
		parameters.forEach(builder::configurationParameter);
		return builder.execute();
	}

	/**
	 * Runs the selected fixtures like {@link #run}, with {@code System.out}
	 * captured while JUnit creates and runs the nested engine, so Ares keeps the
	 * capture as the console of that run.
	 *
	 * @param parameters the configuration parameters
	 * @param selectors  the fixtures to run
	 * @return the results and the readiness lines printed
	 */
	public static ConsoleRun runCapturingConsole(Map<String, String> parameters, DiscoverySelector... selectors) {
		PrintStream original = System.out;
		ByteArrayOutputStream captured = new ByteArrayOutputStream();
		EngineExecutionResults results;
		try (PrintStream capture = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
			System.setOut(capture);
			results = run(parameters, selectors);
		} finally {
			System.setOut(original);
		}
		List<String> lines = captured.toString(StandardCharsets.UTF_8).lines()
				.filter(line -> line.startsWith(ReadinessConsole.PREFIX)).toList();
		return new ConsoleRun(results, lines);
	}

	/**
	 * An I/O manager for tests that counts how often it is built and prints a
	 * readiness-like line from every step, so a test sees whether the steps ran and
	 * where their output went.
	 */
	public static class NoisyIOManager implements IOManager<Void> {

		/** The start of every line it prints. */
		public static final String NOISE = ReadinessConsole.PREFIX + "noise ";

		/** How many managers were built. */
		public static final AtomicInteger BUILT = new AtomicInteger();

		/** What its lines carry after {@link #NOISE}, before the step. */
		private final String label;

		/** Counts itself and prints while it is built, with no label. */
		public NoisyIOManager() {
			this("");
		}

		/**
		 * Counts itself and prints while it is built, with the given label.
		 *
		 * @param label what its lines carry after {@link #NOISE}
		 */
		protected NoisyIOManager(String label) {
			this.label = label;
			BUILT.incrementAndGet();
			System.out.println(NOISE + label + "constructor");
		}

		/** Prints while the test is set up. */
		@Override
		public void beforeTestExecution(AresIOContext context) {
			System.out.println(NOISE + label + "before");
		}

		/** Prints while the test is torn down. */
		@Override
		public void afterTestExecution(AresIOContext context) {
			System.out.println(NOISE + label + "after");
		}

		/** Provides no controller. */
		@Override
		public Void getControllerInstance(AresIOContext context) {
			return null;
		}

		/** Provides no controller class. */
		@Override
		public Class<Void> getControllerClass() {
			return null;
		}
	}

	/**
	 * A {@link NoisyIOManager} whose lines carry {@code shown }, so a test can tell
	 * a public test's output from a hidden test's.
	 */
	public static final class ShownNoisyIOManager extends NoisyIOManager {

		/** The label its lines carry after {@link NoisyIOManager#NOISE}. */
		public static final String LABEL = "shown ";

		/** Counts itself and prints its labelled line while it is built. */
		public ShownNoisyIOManager() {
			super(LABEL);
		}
	}
}
