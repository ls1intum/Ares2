package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.EndlessReader;

/**
 * Student code that never ends must not keep the test JVM alive. Each fixture
 * runs in a JVM of its own, since Ares ends that JVM. All start together, so
 * the class waits for the last results only once.
 */
class AbandonedRunProcessTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** The fixtures, one JVM each. */
	private static final List<Class<?>> FIXTURES = List.of(EndlessArchunitAspectJ.class,
			EndlessArchunitInstrumentation.class, EndlessWalaAspectJ.class, EndlessWalaInstrumentation.class,
			HiddenEndlessArchunitAspectJ.class);
	/** How long a JVM may take until Ares has ended it, in seconds. */
	private static final long LIMIT_SECONDS = 120;

	/** Holds what each JVM printed. */
	@TempDir
	private static Path logs;
	/** The running JVMs by the name of their fixture. */
	private static final Map<String, Process> JVMS = new LinkedHashMap<>();

	/**
	 * Starts one JVM for each fixture.
	 *
	 * @throws IOException if one cannot be started
	 */
	@BeforeAll
	static void startTheJvms() throws IOException {
		for (Class<?> fixture : FIXTURES) {
			List<String> command = new ArrayList<>();
			command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
			ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
					.filter(argument -> argument.startsWith("-javaagent:") || argument.startsWith("-Xbootclasspath/a:")
							|| argument.startsWith("--add-opens=") || argument.startsWith("--add-exports="))
					.filter(argument -> !argument.contains("jacoco")).forEach(command::add);
			command.add("-Duser.language=en");
			command.add("-cp");
			command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
			command.add(AbandonedRunProcessTest.class.getName());
			command.add(fixture.getName());
			JVMS.put(fixture.getSimpleName(), new ProcessBuilder(command).redirectErrorStream(true)
					.redirectOutput(logOf(fixture.getSimpleName()).toFile()).start());
		}
	}

	/** Ends every JVM a failed check left running. */
	@AfterAll
	static void endTheJvms() {
		JVMS.values().forEach(Process::destroyForcibly);
	}

	/**
	 * Names the file that holds what a JVM printed.
	 *
	 * @param fixture the simple name of its fixture
	 * @return the file
	 */
	private static Path logOf(String fixture) {
		return logs.resolve(fixture + ".log");
	}

	/**
	 * Waits until Ares ended a JVM and returns what it printed.
	 *
	 * @param fixture the simple name of its fixture
	 * @return the printed text
	 * @throws IOException          if the text cannot be read
	 * @throws InterruptedException if the wait is interrupted
	 */
	private static String endedByAres(String fixture) throws IOException, InterruptedException {
		Process jvm = JVMS.get(fixture);
		boolean ended = jvm.waitFor(LIMIT_SECONDS, TimeUnit.SECONDS);
		String output = Files.readString(logOf(fixture));
		assertTrue(ended, output);
		assertEquals(124, jvm.exitValue(), output);
		return output;
	}

	/**
	 * The finished test keeps its result, the endless one is reported as timed out,
	 * the later one is refused with the name of the endless one, the student code
	 * may read nothing any more, and Ares ends the JVM although its main thread
	 * waits.
	 *
	 * @param fixture the simple name of the fixture
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@ValueSource(strings = { "EndlessArchunitAspectJ", "EndlessArchunitInstrumentation", "EndlessWalaAspectJ",
			"EndlessWalaInstrumentation" })
	void endlessCodeEndsTheJvmAfterTheResults(String fixture) throws Exception {
		String output = endedByAres(fixture);
		assertTrue(output.contains("RESULT finishesFirst() SUCCESSFUL"), output);
		assertTrue(
				output.contains("RESULT neverEnds() FAILED") && output.contains("The execution timed out after 1 s."),
				output);
		assertTrue(output.contains("RESULT comesLater() FAILED"), output);
		assertTrue(output.contains("the code of the earlier test neverEnds did not stop after its timeout"), output);
		assertTrue(output.contains("READS read then refused"), output);
	}

	/**
	 * A hidden endless test is not named to the student.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void aHiddenEndlessTestIsNotNamed() throws Exception {
		String output = endedByAres("HiddenEndlessArchunitAspectJ");
		assertTrue(output.contains("RESULT comesLater() FAILED"), output);
		String later = output.substring(output.indexOf("RESULT comesLater()"));
		assertTrue(later.contains("did not stop after its timeout"), output);
		assertTrue(!later.contains("staysSecret"), output);
	}

	/**
	 * Runs one fixture, prints its results and waits, so only Ares can end the JVM.
	 *
	 * @param arguments the class name of the fixture
	 * @throws Exception if the fixture cannot be run
	 */
	public static void main(String[] arguments) throws Exception {
		PrintStream output = System.out;
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(Class.forName(arguments[0]))).execute().testEvents()
				.finished().stream().forEach(event -> output.println(resultOf(event)));
		String first = EndlessReader.sawARead() ? "read" : "not run";
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (EndlessReader.sawARead() && !"refused".equals(EndlessReader.outcome()) && System.nanoTime() < limit) {
			Thread.sleep(10);
		}
		output.println("READS " + first + " then " + EndlessReader.outcome());
		Thread.sleep(Long.MAX_VALUE);
	}

	/**
	 * Describes the result of one test.
	 *
	 * @param event the event that ended the test
	 * @return its name, its status and why it failed
	 */
	private static String resultOf(Event event) {
		TestExecutionResult result = event.getRequiredPayload(TestExecutionResult.class);
		return "RESULT " + event.getTestDescriptor().getDisplayName() + " " + result.getStatus() + " "
				+ result.getThrowable().map(Throwable::getMessage).orElse("");
	}

	/** Has a test that ends, one that never does and one after it. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class EndlessFixture {

		/** Ends before the endless test starts. */
		@PublicTest
		@Order(1)
		void finishesFirst() {
			assertEquals("not run", EndlessReader.outcome());
		}

		/** Never ends by itself. */
		@PublicTest
		@Order(2)
		@StrictTimeout(1)
		void neverEnds() {
			EndlessReader.readForever();
		}

		/** Must not run, because the endless code still does. */
		@PublicTest
		@Order(3)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** The case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessArchunitAspectJ extends EndlessFixture {
	}

	/** The case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessArchunitInstrumentation extends EndlessFixture {
	}

	/** The case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessWalaAspectJ extends EndlessFixture {
	}

	/** The case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessWalaInstrumentation extends EndlessFixture {
	}

	/** A hidden endless test before a public one. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class HiddenEndlessArchunitAspectJ {

		/** Never ends by itself, and its name must stay unknown. */
		@HiddenTest
		@Order(1)
		@StrictTimeout(1)
		@Deadline("2000-01-01 00:00")
		void staysSecret() {
			EndlessReader.readForever();
		}

		/** Must not run, because the endless code still does. */
		@PublicTest
		@Order(2)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}
}
