package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.ref.Cleaner;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.DelayQueue;
import java.util.concurrent.Delayed;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

import de.tum.cit.ase.ares.testutilities.ChildJvm;

/**
 * Checks when a run is abandoned, what later tests are told, and when the JVM
 * would end. Ending it is only recorded here.
 */
class AbandonedRunTest {

	/** How long a run still lives in these tests once it is abandoned. */
	private static final Duration LAST_RESULTS = Duration.ofMillis(300);

	/** The grace period in these tests. */
	private static final long GRACE = TimeUnit.MILLISECONDS.toNanos(100);

	/** A grace period that code which does stop never uses up. */
	private static final long LONG_GRACE = TimeUnit.SECONDS.toNanos(30);

	/** The exit code the run asked for. */
	private final CompletableFuture<Integer> exitCode = new CompletableFuture<>();

	/** How often every permission was taken. */
	private final AtomicInteger removals = new AtomicInteger();

	/** The run under test. */
	private final AbandonedRun run = new AbandonedRun(exitCode::complete, removals::incrementAndGet,
			LAST_RESULTS.toNanos());

	/** Lets every thread a test left running end. */
	private final CountDownLatch release = new CountDownLatch(1);

	/** Ends what the test left running. */
	@AfterEach
	void releaseThreads() {
		release.countDown();
	}

	/** Starts a daemon thread that ends only when the test is over. */
	private void startHangingThread() {
		Thread hanging = new Thread(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		});
		hanging.setDaemon(true);
		hanging.start();
	}

	/** Streams are put back only as long as the run goes on. */
	@Test
	void anAbandonedRunPutsNoStreamBack() {
		PrintStream stream = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
		assertThat(run.streamToRestore(stream)).isSameAs(stream);
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.streamToRestore(stream)).isNotSameAs(stream);
	}

	/**
	 * The JVM lives on for a moment after Ares wrote why it ends, since a build
	 * tool passes that on with a delay.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void theReasonIsPassedOnBeforeTheEnd() throws Exception {
		CompletableFuture<Long> written = new CompletableFuture<>();
		PrintStream errors = System.err;
		System.setErr(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8) {
			@Override
			public void println(String reason) {
				written.complete(System.nanoTime());
			}
		});
		try {
			run.stop(() -> {
			}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		} finally {
			System.setErr(errors);
		}
		exitCode.get(10, TimeUnit.SECONDS);
		assertThat(System.nanoTime() - written.get(1, TimeUnit.SECONDS))
				.isGreaterThan(TimeUnit.MILLISECONDS.toNanos(300));
	}

	/** Code that ended lifts the deadline, and later tests may run. */
	@Test
	void codeThatStoppedEndsNothing() {
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
		assertThat(removals).hasValue(0);
		assertThatCode(run::refuseLaterTests).doesNotThrowAnyException();
		assertThatThrownBy(() -> exitCode.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	/**
	 * Code that keeps running takes every permission, refuses later tests with the
	 * name of the test, and ends the JVM with code 124.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void codeThatKeepsRunningEndsTheJvm() throws Exception {
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		assertThat(removals).hasValue(1);
		assertThatThrownBy(run::refuseLaterTests).isInstanceOf(SecurityException.class).hasMessageContaining("loops");
		assertThat(exitCode.get(10, TimeUnit.SECONDS)).isEqualTo(124);
	}

	/** A hidden test is not named to later tests. */
	@Test
	void aHiddenTestIsNotNamed() {
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.empty());
		assertThatThrownBy(run::refuseLaterTests).isInstanceOf(SecurityException.class).hasMessageContaining(
				de.tum.cit.ase.ares.api.localization.Messages.localized("timeout.run.abandoned.unnamed"));
	}

	/** A thread the test started and left running counts as code still running. */
	@Test
	void aThreadLeftRunningAbandonsTheRun() {
		LiveThreads before = LiveThreads.now();
		startHangingThread();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/** A thread that ran before the test does not count. */
	@Test
	void anEarlierThreadDoesNotCount() {
		startHangingThread();
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * An interruption that never returns, as code of the test can make it, holds up
	 * neither the caller nor the end of the JVM.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void anInterruptionThatHangsHoldsNothingUp() throws Exception {
		run.stop(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		}, () -> true, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		assertThat(exitCode.get(10, TimeUnit.SECONDS)).isEqualTo(124);
	}

	/** If the permissions cannot be taken, the JVM ends at once. */
	@Test
	void aFailedRemovalEndsTheJvmAtOnce() {
		AbandonedRun failing = new AbandonedRun(exitCode::complete, () -> {
			throw new IllegalStateException("no settings");
		}, TimeUnit.MINUTES.toNanos(5));
		failing.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(exitCode).isCompletedWithValue(124);
	}

	/** A caller that was interrupted stays interrupted and still waits. */
	@Test
	void anInterruptedCallerStillWaits() {
		Thread.currentThread().interrupt();
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(Thread.interrupted()).isTrue();
		assertThat(run.isAbandoned()).isFalse();
	}

	/** Even a full memory while waiting abandons the run. */
	@Test
	void aFailureWhileWaitingAbandonsTheRun() {
		run.stop(() -> {
		}, () -> {
			throw new OutOfMemoryError("full");
		}, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * The JVM ends even if nobody asks to stop the execution, unless its limit was
	 * lifted.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void anExecutionHasALastLimit() throws Exception {
		run.limit(0, 0).run();
		assertThatThrownBy(() -> exitCode.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
		run.limit(0, 0);
		assertThat(exitCode.get(10, TimeUnit.SECONDS)).isEqualTo(124);
	}

	/**
	 * A task of the common pool counts, although its worker is older than the test.
	 *
	 * @throws Exception if the worker cannot be started
	 */
	@Test
	void aTaskOnAnOldWorkerCounts() throws Exception {
		CompletableFuture.runAsync(() -> {
		}, ForkJoinPool.commonPool()).get(10, TimeUnit.SECONDS);
		assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
		LiveThreads before = LiveThreads.now();
		ForkJoinPool.commonPool().execute(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		});
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * A pool that only waits for work runs no code of the test.
	 *
	 * @throws Exception if the pool cannot work
	 */
	@Test
	void anIdlePoolDoesNotCount() throws Exception {
		LiveThreads before = LiveThreads.now();
		ExecutorService pool = Executors.newFixedThreadPool(1);
		try {
			pool.submit(() -> {
			}).get(10, TimeUnit.SECONDS);
			run.stop(() -> {
			}, () -> true, before, LONG_GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isFalse();
		} finally {
			pool.shutdownNow();
		}
	}

	/** A pool with a task planned for later counts, since that task will run. */
	@Test
	void aPlannedTaskCounts() {
		LiveThreads before = LiveThreads.now();
		ScheduledExecutorService pool = Executors.newScheduledThreadPool(1);
		try {
			pool.schedule(() -> {
			}, 1, TimeUnit.HOURS);
			run.stop(() -> {
			}, () -> true, before, GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isTrue();
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * A scheduled pool without a task does not count, although its idle thread
	 * waits with a time limit. With a planned task it does.
	 *
	 * @throws Exception if the pool cannot work
	 */
	@Test
	void anIdleScheduledPoolThatEndsLaterDoesNotCount() throws Exception {
		LiveThreads before = LiveThreads.now();
		ScheduledThreadPoolExecutor pool = new ScheduledThreadPoolExecutor(1);
		pool.setKeepAliveTime(1, TimeUnit.HOURS);
		pool.allowCoreThreadTimeOut(true);
		try {
			pool.submit(() -> {
			}).get(10, TimeUnit.SECONDS);
			run.stop(() -> {
			}, () -> true, before, LONG_GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isFalse();
			pool.schedule(() -> {
			}, 2, TimeUnit.HOURS);
			run.stop(() -> {
			}, () -> true, before, GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isTrue();
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * A pool on an empty delay queue does not count either, although its idle
	 * thread waits with a time limit.
	 */
	@Test
	@SuppressWarnings({ "unchecked", "rawtypes" })
	void anIdlePoolOnADelayQueueDoesNotCount() {
		LiveThreads before = LiveThreads.now();
		ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.HOURS, (BlockingQueue) new DelayQueue<>());
		pool.allowCoreThreadTimeOut(true);
		try {
			pool.execute(() -> {
			});
			run.stop(() -> {
			}, () -> true, before, LONG_GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isFalse();
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * An exercise need not open the packages of the JDK. Ares then still tells an
	 * empty pool from one with one or many planned tasks, and does not harm the
	 * JVM. A JVM of its own checks this, since this one has them opened.
	 *
	 * @throws Exception if the JVM cannot be observed
	 */
	@Test
	void plannedTasksAreFoundWithoutOpenedPackages() throws Exception {
		List<String> command = ChildJvm.command();
		command.removeIf(argument -> argument.startsWith("--add-"));
		command.add("-cp");
		command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
		command.add(PoolsWithoutOpenedPackages.class.getName());
		Process jvm = new ProcessBuilder(command).redirectErrorStream(true).start();
		String output = new String(jvm.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertThat(jvm.waitFor()).as(output).isZero();
		assertThat(output).contains("scheduled empty: false", "scheduled 1: true", "scheduled 1000: true",
				"delayed empty: false", "delayed 1: true", "delayed 1000: true");
	}

	/** Threads that start each other and end at once are found. */
	@Test
	void aChainOfShortThreadsCounts() {
		LiveThreads before = LiveThreads.now();
		startTheNextOne();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/** Starts a thread that starts the next one, until the test is over. */
	private void startTheNextOne() {
		Thread next = new Thread(() -> {
			if (release.getCount() > 0) {
				startTheNextOne();
			}
		});
		next.setDaemon(true);
		next.start();
	}

	/** A thread that started between two phases of a test is none of the test's. */
	@Test
	void aThreadStartedBetweenPhasesDoesNotCount() {
		LiveThreads before = LiveThreads.now();
		LiveThreads endOfThePhase = LiveThreads.now();
		startHangingThread();
		before.addThoseStartedSince(endOfThePhase);
		run.stop(() -> {
		}, () -> true, before, LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/** A task that moves between waiting threads of a pool is found every time. */
	@Test
	void aTaskThatMovesBetweenThreadsCounts() {
		for (int i = 0; i < 20; i++) {
			LiveThreads before = LiveThreads.now();
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				keepSubmitting(pool);
				assertThat(before.hasNewOnesBut(Set.of())).isTrue();
			} finally {
				pool.shutdownNow();
			}
		}
	}

	/**
	 * Submits a task that submits itself again until the pool is shut down.
	 *
	 * @param pool the pool
	 */
	private static void keepSubmitting(ExecutorService pool) {
		if (!pool.isShutdown()) {
			pool.execute(() -> keepSubmitting(pool));
		}
	}

	/** A task that waits in a delay queue counts, since it will run. */
	@Test
	void aTaskInADelayQueueCounts() {
		LiveThreads before = LiveThreads.now();
		DelayQueue<Delayed> tasks = new DelayQueue<>();
		tasks.add(new InAnHour());
		Thread taker = new Thread(new FutureTask<>(tasks::take));
		taker.setDaemon(true);
		taker.start();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		taker.interrupt();
	}

	/** Something that is due in an hour. */
	private static final class InAnHour implements Delayed {

		@Override
		public long getDelay(TimeUnit unit) {
			return unit.convert(1, TimeUnit.HOURS);
		}

		@Override
		public int compareTo(Delayed other) {
			return 0;
		}
	}

	/**
	 * A thread that carried virtual threads before the test does not count while it
	 * only waits.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void anIdleCarrierFromBeforeDoesNotCount() throws Exception {
		startVirtualThread(() -> {
		}).join();
		LiveThreads before = LiveThreads.now();
		run.stop(() -> {
		}, () -> true, before, LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * A virtual thread the test left working counts, although the thread that
	 * carries it is older than the test.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aVirtualThreadOnAnOldCarrierCounts() throws Exception {
		startVirtualThread(() -> {
		}).join();
		LiveThreads before = LiveThreads.now();
		startVirtualThread(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		});
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * A virtual thread that sleeps counts, although it slept through every look and
	 * the threads that carry and wake it are older than the test.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aSleepingVirtualThreadOnOldCarriersCounts() throws Exception {
		Runnable shortSleep = () -> LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
		for (int i = 0; i < 100; i++) {
			startVirtualThread(shortSleep).join();
		}
		LiveThreads before = LiveThreads.now();
		Thread waiting = startVirtualThread(() -> LockSupport.parkNanos(TimeUnit.MINUTES.toNanos(1)));
		try {
			awaitState(waiting, Thread.State.TIMED_WAITING);
			assertThat(AbandonedRun.endOfAPhase(before)).isEmpty();
			run.stop(() -> {
			}, () -> true, before, GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isTrue();
		} finally {
			LockSupport.unpark(waiting);
		}
	}

	/**
	 * A virtual thread from before the test counts as long as it works, since Ares
	 * cannot tell which test started it.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void anOlderVirtualThreadThatWorksCounts() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		startVirtualThread(() -> {
			started.countDown();
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		});
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
		LiveThreads before = LiveThreads.now();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * A virtual thread that waits without a time limit counts, although no other
	 * thread has a task for it.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aVirtualThreadThatWaitsWithoutALimitCounts() throws Exception {
		LiveThreads before = LiveThreads.now();
		Thread waiting = startVirtualThread(() -> awaitQuietly(release));
		awaitState(waiting, Thread.State.WAITING);
		assertThat(AbandonedRun.endOfAPhase(before)).isEmpty();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		assertThat(waiting.isAlive()).isTrue();
	}

	/**
	 * A virtual thread of a pool counts while its task waits, and no longer once
	 * the pool only waits for work.
	 *
	 * @throws Exception if the pool cannot work
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aPoolOfVirtualThreadsCountsWhileATaskWaits() throws Exception {
		LiveThreads before = LiveThreads.now();
		ExecutorService pool = Executors.newFixedThreadPool(2, virtualThreadFactory());
		try {
			CountDownLatch endOfTheTask = new CountDownLatch(1);
			Future<?> task = pool.submit(() -> awaitQuietly(endOfTheTask));
			assertThat(AbandonedRun.endOfAPhase(before)).isEmpty();
			endOfTheTask.countDown();
			task.get(10, TimeUnit.SECONDS);
			run.stop(() -> {
			}, () -> true, before, LONG_GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isFalse();
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * A task that waits in an executor with one virtual thread per task counts.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aWaitingTaskWithAVirtualThreadOfItsOwnCounts() throws Exception {
		LiveThreads before = LiveThreads.now();
		ExecutorService pool = (ExecutorService) Executors.class.getMethod("newVirtualThreadPerTaskExecutor")
				.invoke(null);
		pool.execute(() -> awaitQuietly(release));
		pool.shutdown();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * A virtual thread that waited before the test does not count.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void anOlderVirtualThreadThatWaitsDoesNotCount() throws Exception {
		awaitState(startVirtualThread(() -> awaitQuietly(release)), Thread.State.WAITING);
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * A sleeping virtual thread counts, although another one already slept before
	 * the test and the same thread wakes both.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void aSleepingVirtualThreadBesideAnOlderOneCounts() throws Exception {
		Runnable longSleep = () -> LockSupport.parkNanos(TimeUnit.MINUTES.toNanos(1));
		Thread older = startVirtualThread(longSleep);
		awaitState(older, Thread.State.TIMED_WAITING);
		LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
		LiveThreads before = LiveThreads.now();
		Thread waiting = startVirtualThread(longSleep);
		try {
			awaitState(waiting, Thread.State.TIMED_WAITING);
			run.stop(() -> {
			}, () -> true, before, GRACE, Optional.of("loops"));
			assertThat(run.isAbandoned()).isTrue();
		} finally {
			LockSupport.unpark(older);
			LockSupport.unpark(waiting);
		}
	}

	/**
	 * Returns a factory of virtual threads. Ares compiles for Java 17, which has
	 * none, so this calls the JDK by reflection.
	 *
	 * @return the factory
	 * @throws ReflectiveOperationException if the JDK has no virtual threads
	 */
	private static ThreadFactory virtualThreadFactory() throws ReflectiveOperationException {
		Object builder = Thread.class.getMethod("ofVirtual").invoke(null);
		return (ThreadFactory) Class.forName("java.lang.Thread$Builder").getMethod("factory").invoke(builder);
	}

	/**
	 * Waits until a thread has a state.
	 *
	 * @param thread the thread
	 * @param state  the state
	 */
	private static void awaitState(Thread thread, Thread.State state) {
		while (thread.getState() != state) {
			Thread.onSpinWait();
		}
	}

	/**
	 * A virtual thread that has ended does not count, although the thread that
	 * carried it is new and still there. Many at once make the JDK start new ones.
	 *
	 * @throws Exception if no virtual thread can be started
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void anEndedVirtualThreadOnANewCarrierDoesNotCount() throws Exception {
		LiveThreads before = LiveThreads.now();
		List<Thread> started = new ArrayList<>();
		for (int i = 0; i < 100; i++) {
			started.add(startVirtualThread(() -> {
				long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(20);
				while (System.nanoTime() < end) {
					Thread.onSpinWait();
				}
			}));
		}
		for (Thread thread : started) {
			thread.join();
		}
		run.stop(() -> {
		}, () -> true, before, LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * A task of the common pool counts, although an earlier task kept the pool busy
	 * before the test and still does.
	 *
	 * @throws Exception if the earlier task does not start
	 */
	@Test
	void aTaskInABusyCommonPoolCounts() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch endOfTheEarlierOne = new CountDownLatch(1);
		CompletableFuture<Void> earlier = CompletableFuture.runAsync(() -> {
			started.countDown();
			awaitQuietly(endOfTheEarlierOne);
		}, ForkJoinPool.commonPool());
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
		LiveThreads before = LiveThreads.now();
		ForkJoinPool.commonPool().execute(() -> awaitQuietly(release));
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		endOfTheEarlierOne.countDown();
		earlier.get(10, TimeUnit.SECONDS);
	}

	/**
	 * Waits for a latch and keeps an interruption for later.
	 *
	 * @param latch the latch
	 */
	private static void awaitQuietly(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * The threads the JDK keeps for sockets do not count once a virtual thread has
	 * used one, although they wait in native code and never end.
	 *
	 * @throws Exception if the socket cannot be used
	 */
	@Test
	@EnabledForJreRange(min = JRE.JAVA_21)
	void theThreadsTheJdkKeepsForSocketsDoNotCount() throws Exception {
		LiveThreads before = LiveThreads.now();
		FutureTask<Integer> read = new FutureTask<>(AbandonedRunTest::readOneByte);
		startVirtualThread(read).join();
		assertThat(read.get()).isEqualTo(1);
		run.stop(() -> {
		}, () -> true, before, LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * Reads a byte that another thread sends a little later over a socket.
	 *
	 * @return the byte
	 * @throws IOException if the socket fails
	 */
	private static int readOneByte() throws IOException {
		try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
				Socket client = new Socket(server.getInetAddress(), server.getLocalPort());
				Socket served = server.accept()) {
			Thread sender = new Thread(() -> {
				LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
				try {
					served.getOutputStream().write(1);
				} catch (IOException failed) {
					throw new UncheckedIOException(failed);
				}
			});
			sender.start();
			return client.getInputStream().read();
		}
	}

	/**
	 * An action given to a {@code Cleaner} counts while it runs, although the JDK
	 * made the thread for itself.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@Test
	void anActionOfACleanerCounts() throws Exception {
		LiveThreads before = LiveThreads.now();
		CountDownLatch started = new CountDownLatch(1);
		Cleaner.create().register(new Object(), () -> {
			started.countDown();
			awaitQuietly(release);
		});
		while (!started.await(10, TimeUnit.MILLISECONDS)) {
			System.gc();
		}
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/**
	 * Starts a virtual thread. Ares compiles for Java 17, which has none, so this
	 * calls the JDK by reflection.
	 *
	 * @param task what it runs
	 * @return the thread
	 * @throws ReflectiveOperationException if the JDK has no virtual threads
	 */
	private static Thread startVirtualThread(Runnable task) throws ReflectiveOperationException {
		return (Thread) Thread.class.getMethod("startVirtualThread", Runnable.class).invoke(null, task);
	}

	/** The end of a phase is only noted if the test left nothing that works. */
	@Test
	void aPhaseThatLeavesAThreadHasNoEnd() {
		LiveThreads before = LiveThreads.now();
		assertThat(AbandonedRun.endOfAPhase(before)).isPresent();
		startHangingThread();
		assertThat(AbandonedRun.endOfAPhase(before)).isEmpty();
	}

	/**
	 * Once the run is abandoned, the end of a phase is not waited for, so later
	 * tests are refused quickly.
	 */
	@Test
	void anAbandonedRunDoesNotWaitForAPhase() {
		LiveThreads before = LiveThreads.now();
		startHangingThread();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		long start = System.nanoTime();
		for (int i = 0; i < 100; i++) {
			assertThat(run.endOfPhase(before)).isEmpty();
		}
		assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(2));
	}

	/** Prints whether Ares counts the thread of a pool that waits with a limit. */
	static final class PoolsWithoutOpenedPackages {

		/** Prevents creating instances of this program. */
		private PoolsWithoutOpenedPackages() {
		}

		/**
		 * Looks at both kinds of pools.
		 *
		 * @param arguments unused
		 * @throws Exception if a pool cannot work
		 */
		@SuppressWarnings({ "unchecked", "rawtypes" })
		public static void main(String[] arguments) throws Exception {
			ScheduledThreadPoolExecutor scheduled = new ScheduledThreadPoolExecutor(1);
			look("scheduled", scheduled, () -> scheduled.schedule(() -> {
			}, 2, TimeUnit.HOURS));
			BlockingQueue queue = new DelayQueue<PlannedTask>();
			ThreadPoolExecutor delayed = new ThreadPoolExecutor(1, 1, 1, TimeUnit.HOURS, queue);
			look("delayed", delayed, () -> queue.add(new PlannedTask()));
		}

		/**
		 * Looks at one pool while it is empty, with one task and with many. Its thread
		 * is a daemon, so a failure ends the JVM.
		 *
		 * @param kind what to print
		 * @param pool the pool
		 * @param plan plans one task
		 * @throws Exception if the pool cannot work
		 */
		private static void look(String kind, ThreadPoolExecutor pool, Runnable plan) throws Exception {
			LiveThreads before = LiveThreads.now();
			pool.setThreadFactory(work -> {
				Thread thread = new Thread(work);
				thread.setDaemon(true);
				return thread;
			});
			pool.setKeepAliveTime(1, TimeUnit.HOURS);
			pool.allowCoreThreadTimeOut(true);
			CompletableFuture<Thread> worker = new CompletableFuture<>();
			pool.execute(() -> worker.complete(Thread.currentThread()));
			for (int planned = 0; planned <= 1000; planned++) {
				if (planned > 0) {
					plan.run();
				}
				if (planned == 0 || planned == 1 || planned == 1000) {
					awaitState(worker.get(), Thread.State.TIMED_WAITING);
					System.out.println(
							kind + " " + (planned == 0 ? "empty" : planned) + ": " + before.findsNewOnesBut(Set.of()));
				}
			}
			pool.shutdownNow();
			worker.get().join();
		}
	}

	/** A task for a pool on a delay queue, due in two hours. */
	private static final class PlannedTask implements Delayed, Runnable {

		/** {@inheritDoc} */
		@Override
		public long getDelay(TimeUnit unit) {
			return unit.convert(2, TimeUnit.HOURS);
		}

		/** {@inheritDoc} */
		@Override
		public int compareTo(Delayed other) {
			return 0;
		}

		/** Does nothing, since it is never due. */
		@Override
		public void run() {
		}
	}
}
