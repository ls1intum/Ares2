package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.StreamingMain;

/**
 * Checks that a parallel stream counts once, however it is made, and that a
 * virtual thread counts once by the class of its task. Ares compiles for Java
 * 17, which has no virtual threads, so these are started by reflection; AspectJ
 * does not see such calls, so only instrumentation is checked for them.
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
}
