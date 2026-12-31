package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.ParkedReader;
import de.tum.cit.ase.ares.testutilities.ChildJvm;

/**
 * Student code that never ends must not keep the test JVM alive. Each fixture
 * runs in a JVM of its own, since Ares ends that JVM. Those start together, so
 * the class waits for the last results only once. A fixture whose code must
 * stop in time runs alone, since a busy machine would make it late.
 */
class AbandonedRunProcessTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** The fixtures Ares ends, one JVM each. They run at the same time. */
	private static final List<Class<?>> FIXTURES = List.of(EndlessArchunitAspectJ.class,
			EndlessArchunitInstrumentation.class, EndlessWalaAspectJ.class, EndlessWalaInstrumentation.class,
			HiddenEndlessArchunitAspectJ.class, OuterThread.class, EndlessInitialiser.class,
			EndlessSourceArchunitAspectJ.class, EndlessSourceArchunitInstrumentation.class,
			EndlessFactoryArchunitAspectJ.class, EndlessFactoryArchunitInstrumentation.class);
	/** The fixtures whose run goes on to its end. */
	private static final Set<Class<?>> RUNS_THAT_GO_ON = Set.of(SharedInstance.class, StoppingSources.class,
			PausedJvm.class, PausedSource.class, EndedVirtualThreadsArchunitAspectJ.class,
			EndedVirtualThreadsArchunitInstrumentation.class);
	/** How long after its results a JVM may live, in milliseconds. */
	private static final long SLOWEST_END_MILLIS = 60_000;
	/** How long a JVM may take until Ares has ended it, in seconds. */
	private static final long LIMIT_SECONDS = 120;
	/** How long all earlier JVMs together may take to end, in seconds. */
	private static final long LIMIT_BEFORE_ALONE_SECONDS = 300;

	/** How long the paused JVM stands still, in milliseconds. */
	private static final long PAUSE_MILLIS = 16_000;

	/** The real output of this JVM, for the fixture that is paused. */
	private static PrintStream console = System.out;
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
			startTheJvmOf(fixture);
		}
	}

	/**
	 * Starts a JVM that runs one fixture.
	 *
	 * @param fixture the fixture
	 * @param options further options of the JVM
	 * @return the running JVM
	 * @throws IOException if it cannot be started
	 */
	private static Process startTheJvmOf(Class<?> fixture, String... options) throws IOException {
		List<String> command = ChildJvm.command();
		command.addAll(List.of(options));
		command.add("-cp");
		command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
		command.add(AbandonedRunProcessTest.class.getName());
		command.add(fixture.getName());
		String name = fixture.getSimpleName();
		Process jvm = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(logOf(name).toFile())
				.start();
		jvm.onExit().thenRun(() -> ENDS.put(name, System.currentTimeMillis()));
		JVMS.put(name, jvm);
		return jvm;
	}

	/**
	 * Starts a JVM for a fixture whose code must stop in time, once every earlier
	 * JVM ended. One that does not end is killed, and its exit code then fails its
	 * own test.
	 *
	 * @param fixture the fixture
	 * @param options further options of the JVM
	 * @return the running JVM
	 * @throws IOException          if it cannot be started
	 * @throws InterruptedException if the wait is interrupted
	 */
	private static Process startAlone(Class<?> fixture, String... options) throws IOException, InterruptedException {
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMIT_BEFORE_ALONE_SECONDS);
		for (Process earlier : JVMS.values()) {
			if (!earlier.waitFor(limit - System.nanoTime(), TimeUnit.NANOSECONDS)) {
				earlier.destroyForcibly().waitFor();
			}
		}
		return startTheJvmOf(fixture, options);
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
		startAlone(SharedInstance.class);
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
	 * A static initialiser that never ends fails its class and ends the JVM. The
	 * test that ran before keeps its result.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void anEndlessInitialiserEndsTheRun() throws Exception {
		String output = endedByAres("EndlessInitialiser");
		assertTrue(output.contains("RESULT finishesFirst() SUCCESSFUL"), output);
		assertTrue(output.contains("RESULT NeverReady FAILED") && output.contains("The execution timed out after 2 s."),
				output);
	}

	/**
	 * JUnit reads an argument source on its own thread, so nothing can go on after
	 * an endless one. Ares then ends the JVM and names the test.
	 *
	 * @param fixture the simple name of the fixture
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@ValueSource(strings = { "EndlessSourceArchunitAspectJ", "EndlessSourceArchunitInstrumentation" })
	void anEndlessArgumentSourceEndsTheJvm(String fixture) throws Exception {
		String output = endedWith(124, fixture);
		assertTrue(output.contains("the code of the earlier test takesArguments did not stop after its timeout"),
				output);
	}

	/**
	 * A test factory whose stream never ends fails with its timeout, the test it
	 * gave before keeps its result, and later tests are refused.
	 *
	 * @param fixture the simple name of the fixture
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@ValueSource(strings = { "EndlessFactoryArchunitAspectJ", "EndlessFactoryArchunitInstrumentation" })
	void anEndlessFactoryStreamEndsTheRun(String fixture) throws Exception {
		String output = endedByAres(fixture);
		assertTrue(output.contains("RESULT first SUCCESSFUL"), output);
		assertTrue(output.contains("RESULT inside FAILED") && output.contains("The execution timed out after 10 s."),
				output);
		assertTrue(output.contains("RESULT comesLater() FAILED"), output);
		assertTrue(output.contains("the code of the earlier test makesTests did not stop after its timeout"), output);
	}

	/**
	 * An argument source that stops when asked costs only its own test. One that is
	 * only a little late passes, since JUnit's own work before it can take long.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void aSourceThatStopsLetsTheRunGoOn() throws Exception {
		startAlone(StoppingSources.class);
		String output = endedWith(0, "StoppingSources");
		assertTrue(output.contains("RESULT takesLateArguments(int) SUCCESSFUL"), output);
		assertTrue(output.contains("RESULT waitsForArguments(int) FAILED"), output);
		assertTrue(output.contains("The execution timed out after 2 s."), output);
		assertTrue(output.contains("RESULT comesLater() SUCCESSFUL"), output);
	}

	/**
	 * A JVM that stood still, as in a frozen container, ends no run whose code
	 * stops when asked, and costs an argument source nothing.
	 *
	 * @param fixture the fixture during which the JVM stands still
	 * @param result  a result it must have
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@CsvSource({ "PausedJvm,comesLater()", "PausedSource,takesArguments(int)" })
	@DisabledOnOs(OS.WINDOWS)
	void aPauseOfTheWholeJvmEndsNothing(String fixture, String result) throws Exception {
		Process jvm = startAlone(Class.forName(AbandonedRunProcessTest.class.getName() + "$" + fixture));
		long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(LIMIT_SECONDS);
		while (!Files.readString(logOf(fixture)).contains("READY") && System.nanoTime() < limit) {
			Thread.sleep(10);
		}
		assertEquals(0, new ProcessBuilder("kill", "-STOP", String.valueOf(jvm.pid())).start().waitFor());
		Thread.sleep(PAUSE_MILLIS);
		assertEquals(0, new ProcessBuilder("kill", "-CONT", String.valueOf(jvm.pid())).start().waitFor());
		String output = endedWith(0, fixture);
		assertTrue(output.contains("RESULT " + result + " SUCCESSFUL"), output);
	}

	/**
	 * Virtual threads that have ended cost the run nothing, although the threads
	 * that carried them and those that waited for their sockets are still there.
	 * The JDK waits for sockets in two ways, and the default depends on the system.
	 * On Windows it has only the first.
	 *
	 * @param fixture    the simple name of the fixture
	 * @param pollerMode which of the two ways the JVM uses
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@CsvSource({ "EndedVirtualThreadsArchunitAspectJ,1", "EndedVirtualThreadsArchunitAspectJ,2",
			"EndedVirtualThreadsArchunitInstrumentation,1", "EndedVirtualThreadsArchunitInstrumentation,2" })
	@EnabledForJreRange(min = JRE.JAVA_21)
	void endedVirtualThreadsLetTheRunGoOn(String fixture, String pollerMode) throws Exception {
		assumeFalse(OS.WINDOWS.isCurrentOs() && "2".equals(pollerMode), "The JDK has no second way on Windows.");
		startAlone(Class.forName(AbandonedRunProcessTest.class.getName() + "$" + fixture),
				"-Djdk.pollerMode=" + pollerMode);
		String output = endedWith(0, fixture);
		assertTrue(output.contains("RESULT stopsWhenAsked() FAILED"), output);
		assertTrue(output.contains("The execution timed out after 1 s."), output);
		assertTrue(output.contains("RESULT comesLater() SUCCESSFUL"), output);
	}

	/**
	 * A virtual thread that waits without a time limit ends the run, although the
	 * test itself stopped, since it could go on during a later test.
	 *
	 * @param fixture the simple name of the fixture
	 * @throws Exception if the JVM cannot be observed
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ParkedVirtualThreadArchunitAspectJ", "ParkedVirtualThreadArchunitInstrumentation",
			"ParkedVirtualThreadWalaAspectJ", "ParkedVirtualThreadWalaInstrumentation" })
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aParkedVirtualThreadEndsTheRun(String fixture) throws Exception {
		startTheJvmOf(Class.forName(AbandonedRunProcessTest.class.getName() + "$" + fixture));
		String output = endedByAres(fixture);
		assertTrue(output.contains("RESULT stopsWhenAsked() FAILED"), output);
		assertTrue(output.contains("The execution timed out after 5 s."), output);
		assertTrue(output.contains("RESULT comesLater() FAILED"), output);
		assertTrue(output.contains("the code of the earlier test stopsWhenAsked did not stop after its timeout"),
				output);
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
		if (RUNS_THAT_GO_ON.contains(Class.forName(arguments[0]))) {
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
				+ result.getThrowable().map(AbandonedRunProcessTest::messagesOf).orElse("");
	}

	/**
	 * Joins the message of a failure and those of the failures added to it, each
	 * with its causes.
	 *
	 * @param failure the failure
	 * @return the messages
	 */
	private static String messagesOf(Throwable failure) {
		return Stream.concat(Stream.of(failure), Stream.of(failure.getSuppressed()))
				.flatMap(shown -> Stream.iterate(shown, Objects::nonNull, Throwable::getCause))
				.map(Throwable::getMessage).collect(Collectors.joining(", "));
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
	@Public
	static class SharedInstance {

		/** Leaves a sleeping thread behind. */
		@Test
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
		@Test
		@Order(2)
		@StrictTimeout(1)
		@Timeout(60)
		void stopsWhenAsked() throws InterruptedException {
			Thread.sleep(60_000);
		}

		/** Runs as if nothing had happened. */
		@Test
		@Order(3)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** Has a nested class whose static initialiser never ends. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	@StrictTimeout(2)
	static class EndlessInitialiser {

		/** Runs before JUnit reaches the nested class. */
		@Test
		void finishesFirst() {
			assertEquals("not run", EndlessReader.outcome());
		}

		/** Its static initialiser never ends. */
		@Nested
		class NeverReady {

			static {
				EndlessReader.readForever();
			}

			/** Cannot run without the class. */
			@Test
			void needsTheClass() {
				assertEquals("not run", EndlessReader.outcome());
			}
		}
	}

	/** Has a test whose argument source never ends. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Public
	@StrictTimeout(2)
	abstract static class EndlessSourceFixture {

		/**
		 * Gives one argument and never a second one.
		 *
		 * @return the arguments
		 */
		static Stream<String> endlessArguments() {
			return Stream.of("first", "second").peek(argument -> {
				if ("second".equals(argument)) {
					EndlessReader.readForever();
				}
			});
		}

		/**
		 * Runs for the first argument.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@MethodSource("endlessArguments")
		@Order(1)
		void takesArguments(String argument) {
			assertEquals("first", argument);
		}
	}

	/** The endless source under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSourceArchunitAspectJ extends EndlessSourceFixture {
	}

	/** The endless source under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessSourceArchunitInstrumentation extends EndlessSourceFixture {
	}

	/**
	 * Has a test factory whose stream never ends. Its first test must end within
	 * the limit even on a slow machine.
	 */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Public
	@StrictTimeout(10)
	abstract static class EndlessFactoryFixture {

		/**
		 * Gives one test in a container and never a second one.
		 *
		 * @return the container
		 */
		@TestFactory
		@Order(1)
		Stream<DynamicNode> makesTests() {
			Stream<DynamicTest> tests = Stream.of("first", "second").map(name -> {
				if ("second".equals(name)) {
					EndlessReader.readForever();
				}
				return DynamicTest.dynamicTest(name, () -> assertEquals("first", name));
			});
			return Stream.of(DynamicContainer.dynamicContainer("inside", tests));
		}

		/** Must not run, because the endless code still does. */
		@Test
		@Order(2)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** The endless stream under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessFactoryArchunitAspectJ extends EndlessFactoryFixture {
	}

	/** The endless stream under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndlessFactoryArchunitInstrumentation extends EndlessFactoryFixture {
	}

	/** Its sources take long but stop when Ares asks them to. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	@Public
	@StrictTimeout(2)
	static class StoppingSources {

		/**
		 * Gives three arguments a little after the limit, as when JUnit itself needs
		 * long to load its classes on a busy machine.
		 *
		 * @return the arguments
		 * @throws InterruptedException if interrupted
		 */
		static Stream<Integer> lateArguments() throws InterruptedException {
			Thread.sleep(2_500);
			return Stream.of(1, 2, 3);
		}

		/**
		 * Sleeps until it is interrupted.
		 *
		 * @return never
		 * @throws InterruptedException when interrupted
		 */
		static Stream<Integer> slowArguments() throws InterruptedException {
			Thread.sleep(60_000);
			return Stream.of(1);
		}

		/**
		 * Together the invocations take longer than the limit, which each one keeps.
		 *
		 * @param argument the argument
		 * @throws InterruptedException if interrupted
		 */
		@ParameterizedTest
		@MethodSource("lateArguments")
		@Order(1)
		void takesLateArguments(int argument) throws InterruptedException {
			Thread.sleep(1_000);
		}

		/**
		 * Never gets an argument.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@MethodSource("slowArguments")
		@Order(2)
		void waitsForArguments(int argument) {
			assertEquals(0, argument);
		}

		/** Runs as if nothing had happened. */
		@Test
		@Order(3)
		void comesLater() {
			assertTrue(!Thread.currentThread().isInterrupted());
		}
	}

	/** Uses virtual threads that end, and stops when Ares asks it to. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Public
	abstract static class EndedVirtualThreadsFixture {

		/**
		 * Reads from a socket in a virtual thread and then sleeps until it is
		 * interrupted.
		 *
		 * @throws Exception when interrupted
		 */
		@Test
		@Order(1)
		@StrictTimeout(1)
		void stopsWhenAsked() throws Exception {
			try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
				FutureTask<Integer> read = new FutureTask<>(() -> {
					try (Socket client = new Socket(server.getInetAddress(), server.getLocalPort())) {
						return client.getInputStream().read();
					}
				});
				Thread reader = (Thread) Thread.class.getMethod("startVirtualThread", Runnable.class).invoke(null,
						read);
				try (Socket served = server.accept()) {
					Thread.sleep(100);
					served.getOutputStream().write(1);
				}
				reader.join();
				assertEquals(1, read.get());
			}
			Thread.sleep(60_000);
		}

		/** Runs as if nothing had happened. */
		@Test
		@Order(2)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** The virtual threads under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EndedVirtualThreadsArchunitAspectJ extends EndedVirtualThreadsFixture {
	}

	/** The virtual threads under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EndedVirtualThreadsArchunitInstrumentation extends EndedVirtualThreadsFixture {
	}

	/** Leaves a virtual thread waiting, and stops when Ares asks it to. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Public
	abstract static class ParkedVirtualThreadFixture {

		/**
		 * Lets the student code start a virtual thread and sleeps until it is
		 * interrupted.
		 *
		 * @throws Exception when interrupted
		 */
		@Test
		@Order(1)
		@StrictTimeout(5)
		void stopsWhenAsked() throws Exception {
			ParkedReader
					.startWaiting((Executor) Executors.class.getMethod("newVirtualThreadPerTaskExecutor").invoke(null));
			Thread.sleep(60_000);
		}

		/** Must not run, because the virtual thread still waits. */
		@Test
		@Order(2)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** The waiting virtual thread under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ParkedVirtualThreadArchunitAspectJ extends ParkedVirtualThreadFixture {
	}

	/** The waiting virtual thread under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ParkedVirtualThreadArchunitInstrumentation extends ParkedVirtualThreadFixture {
	}

	/** The waiting virtual thread under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ParkedVirtualThreadWalaAspectJ extends ParkedVirtualThreadFixture {
	}

	/** The waiting virtual thread under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ParkedVirtualThreadWalaInstrumentation extends ParkedVirtualThreadFixture {
	}

	/** Has a test during which the whole JVM is stopped for a while. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	static class PausedJvm {

		/**
		 * Says that the JVM can be stopped now, and waits.
		 *
		 * @throws InterruptedException when interrupted
		 */
		@Test
		@Order(1)
		@StrictTimeout(3)
		void isPaused() throws InterruptedException {
			console.println("READY");
			Thread.sleep(60_000);
		}

		/** Runs as if nothing had happened. */
		@Test
		@Order(2)
		void comesLater() {
			assertEquals("not run", EndlessReader.outcome());
		}
	}

	/** Has an argument source during which the whole JVM is stopped for a while. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@Public
	@StrictTimeout(1)
	static class PausedSource {

		/**
		 * Says that the JVM can be stopped now, and works for three seconds.
		 *
		 * @return the argument
		 * @throws InterruptedException when interrupted
		 */
		static Stream<Integer> arguments() throws InterruptedException {
			console.println("READY");
			for (int i = 0; i < 30; i++) {
				Thread.sleep(100);
			}
			return Stream.of(1);
		}

		/**
		 * Runs with the argument.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@MethodSource("arguments")
		void takesArguments(int argument) {
			assertEquals(1, argument);
		}
	}
}
