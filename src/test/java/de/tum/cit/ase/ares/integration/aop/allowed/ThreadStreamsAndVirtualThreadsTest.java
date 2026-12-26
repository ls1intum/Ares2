package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.channels.Pipe;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.stream.BaseStream;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ReadingTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.StreamingMain;

/**
 * Checks that a parallel stream counts once, however it is made, and that a
 * virtual thread counts once by the class of its task. Ares compiles for Java
 * 17, which has no virtual threads, so these are made by reflection. AspectJ
 * does not see a call made by reflection, so it is checked only where ordinary
 * code starts the thread or hands over the task.
 */
class ThreadStreamsAndVirtualThreadsTest {

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * Where the supervised subject's classes are.
	 */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/**
	 * The policy that allows one {@code parallel} operation and three counted
	 * tasks, below a mode's folder.
	 */
	private static final String PARALLEL = "/PolicyCountedThreadOperations.yaml";

	/**
	 * The policy that allows one {@code parallelStream} operation, but no
	 * {@code parallel} one, below a mode's folder.
	 */
	private static final String PARALLEL_STREAM = "/PolicyCountedThreadOperationsWithoutParallel.yaml";

	/**
	 * Asserts that Ares refuses a call with a message naming the given text.
	 *
	 * @param executable the call
	 * @param named      a part of the message
	 */
	private static void assertRefused(Executable executable, String named) {
		SecurityException refusal = assertThrows(SecurityException.class, executable);
		assertTrue(String.valueOf(refusal.getMessage()).contains(named), refusal.getMessage());
	}

	/**
	 * Calls a method of the JDK by reflection and passes on what it throws.
	 *
	 * @param type      the class or interface declaring it
	 * @param name      its name
	 * @param receiver  the receiver, or {@code null} for a static method
	 * @param arguments its arguments, each a {@code Runnable}
	 * @return what it returns
	 */
	private static Object call(Class<?> type, String name, Object receiver, Object... arguments) {
		try {
			Method method = arguments.length == 0 ? type.getMethod(name) : type.getMethod(name, Runnable.class);
			return method.invoke(receiver, arguments);
		} catch (InvocationTargetException thrown) {
			if (thrown.getCause() instanceof RuntimeException failure) {
				throw failure;
			}
			throw new IllegalStateException(thrown.getCause());
		} catch (ReflectiveOperationException unavailable) {
			throw new IllegalStateException(unavailable);
		}
	}

	/**
	 * Returns the JDK's builder of virtual threads.
	 *
	 * @return the builder
	 */
	private static Object builder() {
		return call(Thread.class, "ofVirtual", null);
	}

	/**
	 * Returns the interface of the JDK's thread builders.
	 *
	 * @return the interface
	 */
	private static Class<?> builderType() {
		try {
			return Class.forName("java.lang.Thread$Builder");
		} catch (ClassNotFoundException unavailable) {
			throw new IllegalStateException(unavailable);
		}
	}

	/**
	 * Waits until a thread ended.
	 *
	 * @param thread the thread
	 */
	private static void join(Object thread) {
		assertDoesNotThrow(() -> ((Thread) thread).join());
	}

	/**
	 * Starts a virtual thread with {@code Thread.ofVirtual().start}.
	 *
	 * @param task its task
	 */
	private static void startWithBuilder(Runnable task) {
		join(call(builderType(), "start", builder(), task));
	}

	/**
	 * Starts a virtual thread with {@code Thread.startVirtualThread}.
	 *
	 * @param task its task
	 */
	private static void startDirectly(Runnable task) {
		join(call(Thread.class, "startVirtualThread", null, task));
	}

	/**
	 * Builds a virtual thread first and starts it afterwards.
	 *
	 * @param task its task
	 */
	private static void startUnstarted(Runnable task) {
		Thread thread = (Thread) call(builderType(), "unstarted", builder(), task);
		thread.start();
		join(thread);
	}

	/**
	 * Hands a task to the JDK's pool with one virtual thread per task.
	 *
	 * @param task the task
	 */
	private static void submitToPool(Runnable task) {
		ExecutorService pool = (ExecutorService) call(Executors.class, "newVirtualThreadPerTaskExecutor", null);
		try {
			pool.submit(task).get();
		} catch (InterruptedException | ExecutionException failed) {
			throw new IllegalStateException(failed);
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * A policy that allows one {@code parallelStream} lets one run and refuses a
	 * second one in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamCountsOnceMavenArchunitAspectJ() {
		assertEquals(200_000L, StreamingMain.parallelStream());
		assertRefused(StreamingMain::parallelStream, "<implicit-thread-op:parallelStream>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one run and refuses a second
	 * one in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelCountsOnceMavenArchunitAspectJ() {
		assertEquals(200_000L, StreamingMain.parallel());
		assertRefused(StreamingMain::parallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} counts as {@code parallel} in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void streamSupportCountsAsParallelMavenArchunitAspectJ() {
		assertEquals(200_000L, StreamingMain.streamSupport(true));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} is refused without the token,
	 * and a sequential one needs none in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void streamSupportNeedsTheParallelTokenMavenArchunitAspectJ() {
		assertEquals(200_000L, StreamingMain.streamSupport(false));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream the supervised code makes while the JDK asks its list for a
	 * {@code Spliterator} is checked on its own in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aStreamInsideASpliteratorCountsOnItsOwnMavenArchunitAspectJ() {
		assertRefused(StreamingMain::parallelStreamOverAStreamingList, "<implicit-thread-op:parallel>");
	}

	/**
	 * A thread the supervised code starts inside an allowed parallel stream is
	 * still refused in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aThreadInsideAParallelStreamIsRefusedMavenArchunitAspectJ() {
		assertRefused(StreamingMain::threadInsideAParallelStream, "UnlistedTask");
	}

	/**
	 * A policy that allows one {@code parallelStream} lets one run and refuses a
	 * second one in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamCountsOnceMavenArchunitInstrumentation() {
		assertEquals(200_000L, StreamingMain.parallelStream());
		assertRefused(StreamingMain::parallelStream, "<implicit-thread-op:parallelStream>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one run and refuses a second
	 * one in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelCountsOnceMavenArchunitInstrumentation() {
		assertEquals(200_000L, StreamingMain.parallel());
		assertRefused(StreamingMain::parallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} counts as {@code parallel} in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void streamSupportCountsAsParallelMavenArchunitInstrumentation() {
		assertEquals(200_000L, StreamingMain.streamSupport(true));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} is refused without the token,
	 * and a sequential one needs none in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void streamSupportNeedsTheParallelTokenMavenArchunitInstrumentation() {
		assertEquals(200_000L, StreamingMain.streamSupport(false));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream the supervised code makes while the JDK asks its list for a
	 * {@code Spliterator} is checked on its own in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aStreamInsideASpliteratorCountsOnItsOwnMavenArchunitInstrumentation() {
		assertRefused(StreamingMain::parallelStreamOverAStreamingList, "<implicit-thread-op:parallel>");
	}

	/**
	 * A thread the supervised code starts inside an allowed parallel stream is
	 * still refused in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aThreadInsideAParallelStreamIsRefusedMavenArchunitInstrumentation() {
		assertRefused(StreamingMain::threadInsideAParallelStream, "UnlistedTask");
	}

	/**
	 * A policy that allows one {@code parallelStream} lets one run and refuses a
	 * second one in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamCountsOnceMavenWalaAspectJ() {
		assertEquals(200_000L, StreamingMain.parallelStream());
		assertRefused(StreamingMain::parallelStream, "<implicit-thread-op:parallelStream>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one run and refuses a second
	 * one in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelCountsOnceMavenWalaAspectJ() {
		assertEquals(200_000L, StreamingMain.parallel());
		assertRefused(StreamingMain::parallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} counts as {@code parallel} in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void streamSupportCountsAsParallelMavenWalaAspectJ() {
		assertEquals(200_000L, StreamingMain.streamSupport(true));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} is refused without the token,
	 * and a sequential one needs none in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void streamSupportNeedsTheParallelTokenMavenWalaAspectJ() {
		assertEquals(200_000L, StreamingMain.streamSupport(false));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream the supervised code makes while the JDK asks its list for a
	 * {@code Spliterator} is checked on its own in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aStreamInsideASpliteratorCountsOnItsOwnMavenWalaAspectJ() {
		assertRefused(StreamingMain::parallelStreamOverAStreamingList, "<implicit-thread-op:parallel>");
	}

	/**
	 * A thread the supervised code starts inside an allowed parallel stream is
	 * still refused in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aThreadInsideAParallelStreamIsRefusedMavenWalaAspectJ() {
		assertRefused(StreamingMain::threadInsideAParallelStream, "UnlistedTask");
	}

	/**
	 * A policy that allows one {@code parallelStream} lets one run and refuses a
	 * second one in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamCountsOnceMavenWalaInstrumentation() {
		assertEquals(200_000L, StreamingMain.parallelStream());
		assertRefused(StreamingMain::parallelStream, "<implicit-thread-op:parallelStream>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one run and refuses a second
	 * one in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelCountsOnceMavenWalaInstrumentation() {
		assertEquals(200_000L, StreamingMain.parallel());
		assertRefused(StreamingMain::parallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} counts as {@code parallel} in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void streamSupportCountsAsParallelMavenWalaInstrumentation() {
		assertEquals(200_000L, StreamingMain.streamSupport(true));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream made by {@code StreamSupport} is refused without the token,
	 * and a sequential one needs none in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void streamSupportNeedsTheParallelTokenMavenWalaInstrumentation() {
		assertEquals(200_000L, StreamingMain.streamSupport(false));
		assertRefused(() -> StreamingMain.streamSupport(true), "<implicit-thread-op:parallel>");
	}

	/**
	 * A parallel stream the supervised code makes while the JDK asks its list for a
	 * {@code Spliterator} is checked on its own in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aStreamInsideASpliteratorCountsOnItsOwnMavenWalaInstrumentation() {
		assertRefused(StreamingMain::parallelStreamOverAStreamingList, "<implicit-thread-op:parallel>");
	}

	/**
	 * A thread the supervised code starts inside an allowed parallel stream is
	 * still refused in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aThreadInsideAParallelStreamIsRefusedMavenWalaInstrumentation() {
		assertRefused(StreamingMain::threadInsideAParallelStream, "UnlistedTask");
	}

	/**
	 * A virtual thread started by its builder counts once by its task in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void builderCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startWithBuilder;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread started by {@code Thread.startVirtualThread} counts once by
	 * its task in ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void startVirtualThreadCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startDirectly;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread built first and started later counts once by its task in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void unstartedCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startUnstarted;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread of a pool with one per task counts once by its task in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void virtualPoolCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::submitToPool;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread started by its builder counts once by its task in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void builderCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startWithBuilder;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread started by {@code Thread.startVirtualThread} counts once by
	 * its task in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void startVirtualThreadCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startDirectly;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread built first and started later counts once by its task in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void unstartedCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startUnstarted;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread of a pool with one per task counts once by its task in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void virtualPoolCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::submitToPool;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * Joining a parallel stream with another one counts no second operation in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedParallelStreamCountsOnceMavenArchunitAspectJ() {
		assertEquals(400_000L, StreamingMain.joinedParallelStreams());
	}

	/**
	 * Joining a parallel stream with another one counts no second operation in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedParallelStreamCountsOnceMavenArchunitInstrumentation() {
		assertEquals(400_000L, StreamingMain.joinedParallelStreams());
	}

	/**
	 * A parallel stream the JDK makes by calling a method the supervised code
	 * handed it is refused without the token in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aHandedOverParallelStreamIsRefusedMavenArchunitInstrumentation() {
		assertRefused(StreamingMain::handedOverParallelStream, "<implicit-thread-op:parallel>");
	}

	/**
	 * Joining a parallel stream with another one counts no second operation in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedParallelStreamCountsOnceMavenWalaAspectJ() {
		assertEquals(400_000L, StreamingMain.joinedParallelStreams());
	}

	/**
	 * Joining a parallel stream with another one counts no second operation in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedParallelStreamCountsOnceMavenWalaInstrumentation() {
		assertEquals(400_000L, StreamingMain.joinedParallelStreams());
	}

	/**
	 * A parallel stream the JDK makes by calling a method the supervised code
	 * handed it is refused without the token in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aHandedOverParallelStreamIsRefusedMavenWalaInstrumentation() {
		assertRefused(StreamingMain::handedOverParallelStream, "<implicit-thread-op:parallel>");
	}

	/**
	 * Asserts that each other method of {@code StreamSupport} may make a sequential
	 * stream but no parallel one.
	 */
	private static void assertOnlySequentialStreams() {
		for (String method : List.of("supplier", "int", "intSupplier", "long", "longSupplier", "double",
				"doubleSupplier")) {
			assertEquals(3L, StreamingMain.otherStreamSupport(method, false), method);
			assertRefused(() -> StreamingMain.otherStreamSupport(method, true), "<implicit-thread-op:parallel>");
		}
	}

	/**
	 * Every other method of {@code StreamSupport} needs the token for a parallel
	 * stream, and none for a sequential one, in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void everyStreamSupportMethodNeedsTheParallelTokenMavenArchunitAspectJ() {
		assertOnlySequentialStreams();
	}

	/**
	 * Every other method of {@code StreamSupport} needs the token for a parallel
	 * stream, and none for a sequential one, in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void everyStreamSupportMethodNeedsTheParallelTokenMavenArchunitInstrumentation() {
		assertOnlySequentialStreams();
	}

	/**
	 * Every other method of {@code StreamSupport} needs the token for a parallel
	 * stream, and none for a sequential one, in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void everyStreamSupportMethodNeedsTheParallelTokenMavenWalaAspectJ() {
		assertOnlySequentialStreams();
	}

	/**
	 * Every other method of {@code StreamSupport} needs the token for a parallel
	 * stream, and none for a sequential one, in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void everyStreamSupportMethodNeedsTheParallelTokenMavenWalaInstrumentation() {
		assertOnlySequentialStreams();
	}

	/**
	 * A virtual thread built first and started later counts once by its task in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void unstartedCountsEachVirtualThreadOnceMavenArchunitAspectJ() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startUnstarted;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread of a pool with one per task counts once by its task in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void virtualPoolCountsEachVirtualThreadOnceMavenArchunitAspectJ() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::submitToPool;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread built first and started later counts once by its task in
	 * WalaAspectJ.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void unstartedCountsEachVirtualThreadOnceMavenWalaAspectJ() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::startUnstarted;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A virtual thread of a pool with one per task counts once by its task in
	 * WalaAspectJ.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void virtualPoolCountsEachVirtualThreadOnceMavenWalaAspectJ() {
		Consumer<Runnable> starter = ThreadStreamsAndVirtualThreadsTest::submitToPool;
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * Hands a task to a pool with one virtual thread per task and waits for its
	 * end.
	 *
	 * @param handOver hands the task to the pool
	 */
	private static void inVirtualPool(Consumer<ExecutorService> handOver) {
		ExecutorService pool = (ExecutorService) call(Executors.class, "newVirtualThreadPerTaskExecutor", null);
		try {
			handOver.accept(pool);
		} finally {
			pool.shutdown();
		}
		assertDoesNotThrow(() -> assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS)));
	}

	/**
	 * Starts a stream on a fork-join pool that has only one thread yet, so the JDK
	 * must start more.
	 *
	 * @param stream evaluates the stream
	 * @return its result
	 */
	private static long onAColdPool(LongSupplier stream) {
		CompletableFuture<Long> result = new CompletableFuture<>();
		COLD_POOLS.poll().accept(() -> {
			try {
				result.complete(stream.getAsLong());
			} catch (RuntimeException | Error failed) {
				result.completeExceptionally(failed);
			}
		});
		return assertDoesNotThrow(() -> result.get(60, TimeUnit.SECONDS));
	}

	/**
	 * Checks that a virtual thread waits for input and then reads it.
	 *
	 * @throws IOException if the pipe cannot be used
	 */
	private static void assertAVirtualThreadWaitsForInput() throws IOException {
		Pipe pipe = Pipe.open();
		AtomicInteger read = new AtomicInteger();
		ReadingTask task = new ReadingTask(
				() -> assertDoesNotThrow(() -> read.set(pipe.source().read(ByteBuffer.allocate(1)))));
		Object thread = call(Thread.class, "startVirtualThread", null, task);
		assertDoesNotThrow(() -> Thread.sleep(200));
		pipe.sink().write(ByteBuffer.wrap(new byte[1]));
		join(thread);
		assertEquals(1, read.get());
	}

	/**
	 * Makes a stream of a class of its own that only claims to be parallel.
	 *
	 * @param kind   the interface it implements
	 * @param stream the stream that does the work
	 * @return the stream
	 */
	private static BaseStream<?, ?> claimingStream(Class<?> kind, BaseStream<?, ?> stream) {
		return (BaseStream<?, ?>) Proxy.newProxyInstance(StreamingMain.class.getClassLoader(), new Class<?>[] { kind },
				(proxy, method, arguments) -> "isParallel".equals(method.getName()) ? Boolean.TRUE
						: method.invoke(stream, arguments));
	}

	/**
	 * Returns one claiming stream of each kind.
	 *
	 * @return the four streams
	 */
	private static List<BaseStream<?, ?>> claimingStreams() {
		return List.of(claimingStream(Stream.class, List.of(1, 2).stream()),
				claimingStream(IntStream.class, IntStream.of(1, 2)),
				claimingStream(LongStream.class, LongStream.of(1, 2)),
				claimingStream(DoubleStream.class, DoubleStream.of(1, 2)));
	}

	/** Each hands work to a pool that has only one thread yet. */
	private static final Queue<Consumer<Runnable>> COLD_POOLS = new ConcurrentLinkedQueue<>();

	/**
	 * Starts one thread each of some fork-join pools, which waits for its work. It
	 * waits with a latch, since a blocking queue makes the pool start another
	 * thread, which Ares refuses once an earlier test class was supervised.
	 */
	@BeforeAll
	static void prepareColdPools() {
		for (int i = 0; i < 6; i++) {
			AtomicReference<Runnable> work = new AtomicReference<>();
			CountDownLatch handedOver = new CountDownLatch(1);
			new ForkJoinPool(4).execute(() -> {
				try {
					handedOver.await();
					work.get().run();
				} catch (InterruptedException stopped) {
					Thread.currentThread().interrupt();
				}
			});
			COLD_POOLS.add(task -> {
				work.set(task);
				handedOver.countDown();
			});
		}
	}

	/**
	 * A stream of the exercise's own class that claims to be parallel needs the
	 * token when it is joined in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassNeedsTheTokenMavenArchunitAspectJ() {
		for (BaseStream<?, ?> stream : claimingStreams()) {
			assertRefused(() -> StreamingMain.joinedWith(stream), "<implicit-thread-op:parallel>");
		}
	}

	/**
	 * A stream made parallel after a step counts as {@code parallel} and not as the
	 * function of that step in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelAfterAStepCountsOnceMavenArchunitAspectJ() {
		assertEquals(200_000L, StreamingMain.mappedParallel());
		assertRefused(StreamingMain::mappedParallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * Sorting an allowed parallel stream needs no second allowance in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aSortedParallelStreamCountsOnceMavenArchunitAspectJ() {
		assertEquals(1L, StreamingMain.sortedParallelStream());
	}

	/**
	 * A stream of the exercise's own class that claims to be parallel needs the
	 * token when it is joined in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassNeedsTheTokenMavenArchunitInstrumentation() {
		for (BaseStream<?, ?> stream : claimingStreams()) {
			assertRefused(() -> StreamingMain.joinedWith(stream), "<implicit-thread-op:parallel>");
		}
	}

	/**
	 * A stream made parallel after a step counts as {@code parallel} and not as the
	 * function of that step in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelAfterAStepCountsOnceMavenArchunitInstrumentation() {
		assertEquals(200_000L, StreamingMain.mappedParallel());
		assertRefused(StreamingMain::mappedParallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * Sorting an allowed parallel stream needs no second allowance in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aSortedParallelStreamCountsOnceMavenArchunitInstrumentation() {
		assertEquals(1L, StreamingMain.sortedParallelStream());
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in ArchunitInstrumentation, shown with {@code parallelStream}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamRunsOnAColdPoolMavenArchunitInstrumentation() {
		assertEquals(200_000L, onAColdPool(StreamingMain::parallelStream));
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in ArchunitInstrumentation, shown with {@code parallel}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelRunsOnAColdPoolMavenArchunitInstrumentation() {
		assertEquals(200_000L, onAColdPool(StreamingMain::parallel));
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in ArchunitInstrumentation, shown with {@code sortedParallelStream}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void sortedRunsOnAColdPoolMavenArchunitInstrumentation() {
		assertEquals(1L, onAColdPool(StreamingMain::sortedParallelStream));
	}

	/**
	 * A task handed to {@code execute} of a pool of virtual threads counts once in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void executedTaskCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(pool -> pool.execute(task));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A task of a {@code CompletableFuture} of a pool of virtual threads counts
	 * once in ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void completableTaskCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(pool -> CompletableFuture.runAsync(task, pool));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A task of a completion service of a pool of virtual threads counts once in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void completedTaskCountsEachVirtualThreadOnceMavenArchunitInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(
				pool -> new ExecutorCompletionService<>(pool).submit(task, null));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A {@code FutureTask} on a virtual thread counts once in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aFutureTaskOnAVirtualThreadCountsOnceMavenArchunitInstrumentation() {
		startDirectly(new FutureTask<>(() -> 1));
		assertRefused(() -> startDirectly(new FutureTask<>(() -> 1)), "FutureTask");
	}

	/**
	 * The threads the JDK starts to wait for input for a virtual thread need no
	 * allowance in ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aVirtualThreadMayWaitForInputMavenArchunitInstrumentation() throws IOException {
		assertAVirtualThreadWaitsForInput();
	}

	/**
	 * A stream of the exercise's own class that claims to be parallel needs the
	 * token when it is joined in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassNeedsTheTokenMavenWalaAspectJ() {
		for (BaseStream<?, ?> stream : claimingStreams()) {
			assertRefused(() -> StreamingMain.joinedWith(stream), "<implicit-thread-op:parallel>");
		}
	}

	/**
	 * A stream made parallel after a step counts as {@code parallel} and not as the
	 * function of that step in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelAfterAStepCountsOnceMavenWalaAspectJ() {
		assertEquals(200_000L, StreamingMain.mappedParallel());
		assertRefused(StreamingMain::mappedParallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * Sorting an allowed parallel stream needs no second allowance in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aSortedParallelStreamCountsOnceMavenWalaAspectJ() {
		assertEquals(1L, StreamingMain.sortedParallelStream());
	}

	/**
	 * A stream of the exercise's own class that claims to be parallel needs the
	 * token when it is joined in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassNeedsTheTokenMavenWalaInstrumentation() {
		for (BaseStream<?, ?> stream : claimingStreams()) {
			assertRefused(() -> StreamingMain.joinedWith(stream), "<implicit-thread-op:parallel>");
		}
	}

	/**
	 * A stream made parallel after a step counts as {@code parallel} and not as the
	 * function of that step in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelAfterAStepCountsOnceMavenWalaInstrumentation() {
		assertEquals(200_000L, StreamingMain.mappedParallel());
		assertRefused(StreamingMain::mappedParallel, "<implicit-thread-op:parallel>");
	}

	/**
	 * Sorting an allowed parallel stream needs no second allowance in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aSortedParallelStreamCountsOnceMavenWalaInstrumentation() {
		assertEquals(1L, StreamingMain.sortedParallelStream());
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in WalaInstrumentation, shown with {@code parallelStream}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void parallelStreamRunsOnAColdPoolMavenWalaInstrumentation() {
		assertEquals(200_000L, onAColdPool(StreamingMain::parallelStream));
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in WalaInstrumentation, shown with {@code parallel}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void parallelRunsOnAColdPoolMavenWalaInstrumentation() {
		assertEquals(200_000L, onAColdPool(StreamingMain::parallel));
	}

	/**
	 * The threads the JDK must first start for an allowed stream need no allowance
	 * in WalaInstrumentation, shown with {@code sortedParallelStream}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void sortedRunsOnAColdPoolMavenWalaInstrumentation() {
		assertEquals(1L, onAColdPool(StreamingMain::sortedParallelStream));
	}

	/**
	 * A task handed to {@code execute} of a pool of virtual threads counts once in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void executedTaskCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(pool -> pool.execute(task));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A task of a {@code CompletableFuture} of a pool of virtual threads counts
	 * once in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void completableTaskCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(pool -> CompletableFuture.runAsync(task, pool));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A task of a completion service of a pool of virtual threads counts once in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void completedTaskCountsEachVirtualThreadOnceMavenWalaInstrumentation() {
		Consumer<Runnable> starter = task -> inVirtualPool(
				pool -> new ExecutorCompletionService<>(pool).submit(task, null));
		StreamingMain.startCounted(starter, 3);
		assertRefused(() -> StreamingMain.startCounted(starter, 1), "CountedTask");
		assertRefused(() -> StreamingMain.startUnlisted(starter), "UnlistedTask");
	}

	/**
	 * A {@code FutureTask} on a virtual thread counts once in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aFutureTaskOnAVirtualThreadCountsOnceMavenWalaInstrumentation() {
		startDirectly(new FutureTask<>(() -> 1));
		assertRefused(() -> startDirectly(new FutureTask<>(() -> 1)), "FutureTask");
	}

	/**
	 * The threads the JDK starts to wait for input for a virtual thread need no
	 * allowance in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL_STREAM, withinPath = WITHIN_PATH)
	void aVirtualThreadMayWaitForInputMavenWalaInstrumentation() throws IOException {
		assertAVirtualThreadWaitsForInput();
	}

	/**
	 * A policy that allows one {@code parallel} lets one stream of the exercise's
	 * own class be joined in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassCountsOnceMavenArchunitAspectJ() {
		assertTrue(StreamingMain.joinedWith(claimingStreams().get(0)));
		assertRefused(() -> StreamingMain.joinedWith(claimingStreams().get(1)), "<implicit-thread-op:parallel>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one stream of the exercise's
	 * own class be joined in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassCountsOnceMavenArchunitInstrumentation() {
		assertTrue(StreamingMain.joinedWith(claimingStreams().get(0)));
		assertRefused(() -> StreamingMain.joinedWith(claimingStreams().get(1)), "<implicit-thread-op:parallel>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one stream of the exercise's
	 * own class be joined in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassCountsOnceMavenWalaAspectJ() {
		assertTrue(StreamingMain.joinedWith(claimingStreams().get(0)));
		assertRefused(() -> StreamingMain.joinedWith(claimingStreams().get(1)), "<implicit-thread-op:parallel>");
	}

	/**
	 * A policy that allows one {@code parallel} lets one stream of the exercise's
	 * own class be joined in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PARALLEL, withinPath = WITHIN_PATH)
	void aJoinedStreamOfAnotherClassCountsOnceMavenWalaInstrumentation() {
		assertTrue(StreamingMain.joinedWith(claimingStreams().get(0)));
		assertRefused(() -> StreamingMain.joinedWith(claimingStreams().get(1)), "<implicit-thread-op:parallel>");
	}
}
