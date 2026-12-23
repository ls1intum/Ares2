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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.Public;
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
			HiddenEndlessArchunitAspectJ.class, OuterThread.class, SharedInstance.class);
	/** How long after its results a JVM may live, in milliseconds. */
	private static final long SLOWEST_END_MILLIS = 60_000;
	/** How long a JVM may take until Ares has ended it, in seconds. */
	private static final long LIMIT_SECONDS = 120;

	/** Holds what each JVM printed. */
	@TempDir
	private static Path logs;
	/** How often the argument source ran in this JVM. */
	private static final AtomicInteger SOURCES = new AtomicInteger();
	/** The running JVMs by the name of their fixture. */
	private static final Map<String, Process> JVMS = new LinkedHashMap<>();
	/** When each JVM ended, in milliseconds. */
	private static final Map<String, Long> ENDS = new ConcurrentHashMap<>();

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
			String name = fixture.getSimpleName();
			Process jvm = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(logOf(name).toFile())
					.start();
			jvm.onExit().thenRun(() -> ENDS.put(name, System.currentTimeMillis()));
			JVMS.put(name, jvm);
		}
	}

	/**
	 * Ends every JVM a failed check left running, and waits until its log is
	 * closed.
	 */
	@AfterAll
	static void endTheJvms() {
		JVMS.values().forEach(Process::destroyForcibly);
		JVMS.values().forEach(jvm -> jvm.onExit().join());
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
		String output = endedWith(124, fixture);
		String finished = output.substring(output.indexOf("FINISHED ") + 9).lines().findFirst().orElseThrow();
		JVMS.get(fixture).onExit().join();
		long lived = ENDS.get(fixture) - Long.parseLong(finished.strip());
		assertTrue(lived < SLOWEST_END_MILLIS, "lived " + lived + " ms after its results");
		return output;
	}

	/**
	 * Waits until a JVM ended and returns what it printed.
	 *
	 * @param exitCode the exit code it must have
	 * @param fixture  the simple name of its fixture
	 * @return the printed text
	 * @throws IOException          if the text cannot be read
	 * @throws InterruptedException if the wait is interrupted
	 */
	private static String endedWith(int exitCode, String fixture) throws IOException, InterruptedException {
		Process jvm = JVMS.get(fixture);
		boolean ended = jvm.waitFor(LIMIT_SECONDS, TimeUnit.SECONDS);
		String output = Files.readString(logOf(fixture));
		assertTrue(ended, output);
		assertEquals(exitCode, jvm.exitValue(), output);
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
				output.contains("RESULT neverEnds() FAILED") && output.contains("The execution timed out after 5 s."),
				output);
		assertTrue(output.contains("RESULT comesLater() FAILED"), output);
		assertTrue(output.contains("the code of the earlier test neverEnds did not stop after its timeout"), output);
		assertTrue(output.contains("READS read then refused"), output);
		assertTrue(output.contains("SOURCES 0"), output);
	}

	/**
	 * A thread that the constructor of an outer class started belongs to the nested
	 * test, so it ends the run too.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void aThreadOfTheOuterConstructorEndsTheRun() throws Exception {
		String output = endedByAres("OuterThread");
		assertTrue(output.contains("RESULT stopsWhenAsked() FAILED"), output);
		assertTrue(output.contains("the code of the earlier test stopsWhenAsked did not stop"), output);
	}

	/**
	 * A test that stops when asked costs only its own result, although an earlier
	 * test of the same instance left a thread and JUnit watches the test too.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void aTestThatStopsLetsTheRunGoOn() throws Exception {
		String output = endedWith(0, "SharedInstance");
		assertTrue(output.contains("RESULT leavesAThread() SUCCESSFUL"), output);
		assertTrue(output.contains("RESULT stopsWhenAsked() FAILED"), output);
		assertTrue(output.contains("The execution timed out after 1 s."), output);
		assertTrue(output.contains("RESULT comesLater() SUCCESSFUL"), output);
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
	 * Runs one fixture and prints its results. Then it waits, so only Ares can end
	 * the JVM, except for the fixture whose run must go on.
	 *
	 * @param arguments the class name of the fixture
	 * @throws Exception if the fixture cannot be run
	 */
	public static void main(String[] arguments) throws Exception {
		PrintStream output = System.out;
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(Class.forName(arguments[0]))).execute().allEvents()
				.finished().stream().forEach(event -> output.println(resultOf(event)));
		String first = EndlessReader.sawARead() ? "read" : "not run";
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (EndlessReader.sawARead() && !"refused".equals(EndlessReader.outcome()) && System.nanoTime() < limit) {
			Thread.sleep(10);
		}
		output.println("READS " + first + " then " + EndlessReader.outcome());
		output.println("SOURCES " + SOURCES.get());
		output.println("FINISHED " + System.currentTimeMillis());
		if (SharedInstance.class.getName().equals(arguments[0])) {
			System.exit(0);
		}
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
		@StrictTimeout(5)
		void neverEnds() {
			EndlessReader.readForever();
		}

		/** Must not run, because the endless code still does. */
		@PublicTest
		@Order(3)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}

		/**
		 * The argument source of a later test, which must not run either.
		 *
		 * @return one argument
		 */
		static Stream<String> arguments() {
			SOURCES.incrementAndGet();
			return Stream.of("argument");
		}

		/**
		 * Must not run for any argument.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@MethodSource("arguments")
		@Public
		@Order(4)
		void comesLaterWithArguments(String argument) {
			assertEquals("argument", argument);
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

	/** Starts an endless thread before the nested test instance is built. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class OuterThread {

		/** Starts the thread. */
		OuterThread() {
			Thread endless = new Thread(() -> {
				while (true) {
					Thread.onSpinWait();
				}
			});
			endless.setDaemon(true);
			endless.start();
		}

		/** Its tests use the outer instance. */
		@Nested
		@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
		class Inner {

			/**
			 * Stops when Ares interrupts it, but the thread goes on.
			 *
			 * @throws InterruptedException when interrupted
			 */
			@Test
			@Order(1)
			@StrictTimeout(1)
			void stopsWhenAsked() throws InterruptedException {
				Thread.sleep(60_000);
			}

			/** Must not run, because the thread still does. */
			@Test
			@Order(2)
			void comesLater() {
				assertEquals("not run", EndlessReader.outcome());
			}
		}
	}

	/** Its tests share one instance, and one stops when Ares asks it to. */
	@TestInstance(TestInstance.Lifecycle.PER_CLASS)
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class SharedInstance {

		/** Leaves a sleeping thread behind. */
		@PublicTest
		@Order(1)
		void leavesAThread() {
			Thread sleeping = new Thread(() -> LockSupport.park());
			sleeping.setDaemon(true);
			sleeping.start();
		}

		/**
		 * Stops when Ares interrupts it.
		 *
		 * @throws InterruptedException when interrupted
		 */
		@PublicTest
		@Order(2)
		@StrictTimeout(1)
		@Timeout(60)
		void stopsWhenAsked() throws InterruptedException {
			Thread.sleep(60_000);
		}

		/** Runs as if nothing had happened. */
		@PublicTest
		@Order(3)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}
}
