package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Phaser;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.WorkersMain;

/**
 * Checks that a fork-join pool gets no more workers than the policy allows when
 * it starts them on its own, and that its tasks still end. The policy allows
 * two. The methods run by name, since one test uses the pool of the one before.
 */
@TestMethodOrder(MethodOrderer.MethodName.class)
class ThreadWorkerLimitTest {

	/** The folder holding the policies. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy, below a mode's folder. */
	private static final String POLICY = "/PolicyWorkerLimit.yaml";

	/** The policy that allows as many threads of any class as there are tasks. */
	private static final String POLICY_WILDCARD = "/PolicyWorkerWildcard.yaml";

	/** The policy that allows as many of any task as there are tasks. */
	private static final String POLICY_RUNNABLE = "/PolicyWorkerRunnable.yaml";

	/** The policy without an entry for workers. */
	private static final String POLICY_WITHOUT_NUMBER = "/PolicyWorkerWithoutNumber.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/** A pool whose worker ends in one test, for the next one. */
	private static final ForkJoinPool EMPTY = WorkersMain.poolOfAShortLivedWorker();

	/** The pool two tests share. */
	private static ForkJoinPool shared;

	/**
	 * Waiting tasks let a pool grow to two workers, not further.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void waitingTasks() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(1);
		assertEquals(2, WorkersMain.waitInside(pool, 8));
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * A second pool gets none once both are used up.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void secondPool() throws Exception {
		WorkersMain.waitInside(WorkersMain.pool(1), 8);
		ForkJoinPool second = WorkersMain.pool(1);
		String message = assertThrows(SecurityException.class, () -> WorkersMain.waitInside(second, 1)).getMessage();
		assertTrue(message.contains("ForkJoinWorkerThread"), message);
	}

	/**
	 * A worker class of the supervised code is limited by its own entry.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void ownWorkers() throws Exception {
		ForkJoinPool pool = WorkersMain.poolOfOwnWorkers(1, false);
		assertEquals(2, WorkersMain.waitInside(pool, 8));
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * A pool that keeps many workers is limited like any other.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void manyKept() throws Exception {
		ForkJoinPool pool = WorkersMain.poolThatKeeps(20);
		assertEquals(2, WorkersMain.waitInside(pool, 40, () -> livingWorkersOf(pool)));
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * A worker that lives on without its pool keeps its place, whoever hands the
	 * pool a task.
	 *
	 * @throws Exception if a task fails
	 */
	private static void lingering() throws Exception {
		CompletableFuture<Void> end = new CompletableFuture<>();
		ForkJoinPool pool = WorkersMain.poolOfLingeringWorkers(end);
		try {
			WorkersMain.runUntilTheWorkerEnds(pool);
			for (int i = 0; i < 5; i++) {
				CompletableFuture.delayedExecutor(10, TimeUnit.MILLISECONDS, pool).execute(() -> {
				});
				Thread.sleep(100);
			}
			assertEquals(1, livingWorkersOf(pool));
		} finally {
			end.complete(null);
			pool.shutdownNow();
		}
	}

	/**
	 * Tasks that come while the last worker is ending run as soon as that one has
	 * ended, without a further task, also if several threads hand them over.
	 *
	 * @throws Exception if a task does not run
	 */
	private static void endingSoon() throws Exception {
		CompletableFuture<Void> end = new CompletableFuture<>();
		CountDownLatch ran = new CountDownLatch(8);
		ForkJoinPool pool = WorkersMain.poolOfLingeringWorkers(end);
		ExecutorService asking = Executors.newFixedThreadPool(8);
		try {
			WorkersMain.runUntilTheWorkerEnds(pool);
			Phaser together = new Phaser(9);
			for (int i = 0; i < 8; i++) {
				CompletableFuture.runAsync(together::arriveAndAwaitAdvance, asking).thenRunAsync(ran::countDown, pool);
			}
			together.arrive();
			waitUntilAresHoldsUpAWorker();
			assertEquals(8, ran.getCount());
			end.complete(null);
			assertTrue(ran.await(5, TimeUnit.SECONDS), () -> ran.getCount() + " tasks left");
		} finally {
			end.complete(null);
			asking.shutdownNow();
			pool.shutdownNow();
		}
	}

	/**
	 * A worker whose class overrides {@code run()} keeps all its tasks when the
	 * pool wants another worker from inside it. The other one is still not started.
	 * The pool may put tasks from one thread into one queue and finish them without
	 * wanting a worker, so five threads hand the tasks over.
	 *
	 * @throws Exception if a task does not run
	 */
	private static void ownRun() throws Exception {
		CompletableFuture<Void> gate = new CompletableFuture<>();
		CompletableFuture<Void> free = new CompletableFuture<>();
		CompletableFuture<Void> more = new CompletableFuture<>();
		CountDownLatch busy = new CountDownLatch(1);
		CountDownLatch ran = new CountDownLatch(8);
		List<Integer> workers = Collections.synchronizedList(new ArrayList<>());
		ForkJoinPool pool = WorkersMain.poolOfLingeringWorkers(CompletableFuture.completedFuture(null));
		ExecutorService asking = Executors.newFixedThreadPool(5);
		try {
			WorkersMain.runUntilTheWorkerEnds(pool);
			CompletableFuture.runAsync(gate::join, asking).thenRunAsync(() -> {
				busy.countDown();
				while (!free.isDone()) {
					LockSupport.parkNanos(1_000_000);
				}
			}, pool);
			gate.complete(null);
			assertTrue(busy.await(5, TimeUnit.SECONDS), "no worker");
			for (int i = 0; i < 4; i++) {
				CompletableFuture<Void> handingOver = CompletableFuture.runAsync(more::join, asking);
				for (int j = 0; j < 2; j++) {
					handingOver.thenRunAsync(() -> {
						workers.add(livingWorkersOf(pool));
						ran.countDown();
					}, pool);
				}
			}
			more.complete(null);
			waitUntilTasksWait(pool, 8);
			free.complete(null);
			assertTrue(ran.await(5, TimeUnit.SECONDS), () -> ran.getCount() + " tasks left");
			assertEquals(Collections.nCopies(8, 1), workers);
		} finally {
			more.complete(null);
			free.complete(null);
			asking.shutdownNow();
			pool.shutdownNow();
		}
	}

	/**
	 * Waits until a pool has a number of tasks no worker has taken yet.
	 *
	 * @param pool  the pool
	 * @param tasks how many
	 * @throws InterruptedException if interrupted
	 */
	private static void waitUntilTasksWait(ForkJoinPool pool, int tasks) throws InterruptedException {
		long start = System.nanoTime();
		while (pool.getQueuedSubmissionCount() < tasks) {
			assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5), "too few tasks wait");
			Thread.sleep(1);
		}
	}

	/**
	 * A pool that works on gets no further worker at once, so the thread behind all
	 * delays goes on. Three attempts allow for a slow machine.
	 *
	 * @throws Exception if the wait fails
	 */
	private static void refusedAtOnce() throws Exception {
		long shortest = Long.MAX_VALUE;
		for (int i = 0; i < 3; i++) {
			shortest = Math.min(shortest, millisOfATimeoutBesideABusyPool(i == 0 ? 2 : 0));
		}
		assertTrue(shortest < 400, shortest + " ms");
	}

	/**
	 * Measures how long a timeout of 50 ms takes while a busy pool that has used up
	 * its number is handed delayed tasks.
	 *
	 * @param allowed how many further workers the policy still allows, which are
	 *                kept busy first
	 * @return the milliseconds
	 * @throws Exception if the wait fails
	 */
	private static long millisOfATimeoutBesideABusyPool(int allowed) throws Exception {
		CompletableFuture<Void> gate = new CompletableFuture<>();
		ForkJoinPool pool = WorkersMain.pool(8);
		try {
			WorkersMain.keepBusyUntil(gate, pool, 1);
			for (int i = 0; i < allowed; i++) {
				CompletableFuture.delayedExecutor(1, TimeUnit.MILLISECONDS, pool).execute(() -> {
					while (!gate.isDone()) {
						LockSupport.parkNanos(1_000_000);
					}
				});
				Thread.sleep(200);
			}
			long start = System.nanoTime();
			for (int i = 0; i < 8; i++) {
				CompletableFuture.delayedExecutor(1, TimeUnit.MILLISECONDS, pool).execute(() -> {
				});
			}
			new CompletableFuture<Void>().orTimeout(50, TimeUnit.MILLISECONDS).handle((value, late) -> late).get(20,
					TimeUnit.SECONDS);
			return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
		} finally {
			gate.complete(null);
			pool.shutdownNow();
		}
	}

	/**
	 * Waits until a thread that asks for a worker waits in the check of Ares.
	 *
	 * @throws InterruptedException if interrupted
	 */
	private static void waitUntilAresHoldsUpAWorker() throws InterruptedException {
		long start = System.nanoTime();
		while (Thread.getAllStackTraces().values().stream().flatMap(Arrays::stream)
				.noneMatch(frame -> "limitAWorkerThePoolWants".equals(frame.getMethodName()))) {
			assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5), "no thread waits");
			Thread.sleep(1);
		}
	}

	/**
	 * Workers of another pool count for the pool that starts them.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	private static void foreign() throws Exception {
		ForkJoinPool other = WorkersMain.pool(1);
		ForkJoinPool pool = WorkersMain.poolOfForeignWorkers(other);
		try {
			assertEquals(2,
					WorkersMain.waitInTurn(pool, false, 12, () -> livingWorkersOf(pool) + livingWorkersOf(other)));
		} finally {
			pool.shutdownNow();
			other.shutdownNow();
		}
	}

	/**
	 * A worker that failed and lives on is replaced once, not again and again.
	 *
	 * @param pools makes the pool, given what its workers wait for
	 * @throws Exception if the wait is interrupted
	 */
	private static void failing(Function<CompletableFuture<?>, ForkJoinPool> pools) throws Exception {
		CompletableFuture<Void> end = new CompletableFuture<>();
		ForkJoinPool pool = pools.apply(end);
		try {
			WorkersMain.handOver(pool);
			Thread.sleep(1000);
			int workers = (int) Thread.getAllStackTraces().keySet().stream()
					.filter(WorkersMain.Failing.class::isInstance).count();
			assertTrue(workers == 1 || workers == 2, () -> workers + " workers");
		} finally {
			pool.shutdownNow();
			end.complete(null);
		}
	}

	/**
	 * Counts the workers of a pool that gets its first task with {@code execute}
	 * and then wants another worker each time one waits.
	 *
	 * @return the number of workers
	 * @throws Exception if the wait is interrupted
	 */
	private static int workersAfterExecute() throws Exception {
		ForkJoinPool pool = WorkersMain.poolThatKeeps(1);
		try {
			return WorkersMain.waitInTurn(pool, true, 12, () -> livingWorkersOf(pool));
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * Counts the threads of a pool, not what the pool says.
	 *
	 * @param pool the pool
	 * @return how many are alive
	 */
	private static int livingWorkersOf(ForkJoinPool pool) {
		return (int) Thread.getAllStackTraces().keySet().stream()
				.filter(thread -> thread instanceof ForkJoinWorkerThread worker && worker.getPool() == pool).count();
	}

	/**
	 * A third worker the supervised code's own call wants is refused, though the
	 * others claim to have ended.
	 */
	private static void ownWorkersByCall() {
		ForkJoinPool pool = WorkersMain.poolOfOwnWorkers(8, false);
		String message = assertThrows(SecurityException.class, () -> WorkersMain.keepBusy(pool, 8)).getMessage();
		assertTrue(message.contains("WorkersMain$OwnWorker"), message);
		assertEquals(2, pool.getPoolSize());
	}

	/**
	 * A worker that overrides how it starts is limited too. Up to Java 18 the JDK
	 * calls the override, so supervised code is on the call stack, and the task
	 * that wants a third worker fails with the refusal.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void ownStart() throws Exception {
		ForkJoinPool pool = WorkersMain.poolOfOwnWorkers(1, true);
		if (Runtime.version().feature() > 18) {
			assertEquals(2, WorkersMain.waitInside(pool, 8));
			assertTrue(WorkersMain.end(pool));
			return;
		}
		String refused = assertThrows(ExecutionException.class, () -> WorkersMain.waitInside(pool, 8)).toString();
		assertTrue(refused.contains("WorkersMain$OwnStart"), refused);
	}

	/**
	 * A worker that ended leaves its place to the next one.
	 *
	 * @throws Exception if a task fails
	 */
	private static void endedWorkers() throws Exception {
		ForkJoinPool pool = WorkersMain.poolOfAShortLivedWorker();
		for (int i = 0; i < 5; i++) {
			WorkersMain.runUntilTheWorkerEnds(pool);
		}
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * Gives the next test a pool with two workers, a limited one without any, and
	 * the common pool after the supervised code used it.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void beforeTheNextTest() throws Exception {
		WorkersMain.runUntilTheWorkerEnds(EMPTY);
		WorkersMain.useTheCommonPool();
	}

	/**
	 * Once both units are used up, a task that Java hands to a limited pool without
	 * a worker still runs, and tasks of the test on the common pool can wait for
	 * each other.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void nextTestWithoutUnits() throws Exception {
		WorkersMain.waitInside(WorkersMain.pool(1), 8);
		CompletableFuture.runAsync(() -> {
		}, CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, EMPTY)).get(5, TimeUnit.SECONDS);
		CompletableFuture<Void> gate = new CompletableFuture<>();
		List<ForkJoinTask<?>> waiting = new ArrayList<>();
		for (int i = 0; i < ForkJoinPool.getCommonPoolParallelism() + 2; i++) {
			waiting.add(ForkJoinPool.commonPool().submit(gate::join));
		}
		ForkJoinPool.commonPool().execute(() -> gate.complete(null));
		for (ForkJoinTask<?> task : waiting) {
			task.get(5, TimeUnit.SECONDS);
		}
	}

	/**
	 * Gives the next test a pool with two workers.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void sharedPoolFirst() throws Exception {
		shared = WorkersMain.pool(1);
		assertEquals(2, WorkersMain.waitInside(shared, 8));
	}

	/**
	 * The workers of the test before stay and do not count, and two more start.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void nextTest() throws Exception {
		assertEquals(4, WorkersMain.waitInside(shared, 12));
		assertTrue(WorkersMain.end(shared));
	}

	/**
	 * See {@link #waitingTasks()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void waitingTasksMavenArchunitInstrumentation() throws Exception {
		waitingTasks();
	}

	/**
	 * See {@link #secondPool()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondPoolMavenArchunitInstrumentation() throws Exception {
		secondPool();
	}

	/**
	 * See {@link #ownWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersMavenArchunitInstrumentation() throws Exception {
		ownWorkers();
	}

	/**
	 * See {@link #ownStart()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownStartMavenArchunitInstrumentation() throws Exception {
		ownStart();
	}

	/**
	 * See {@link #endedWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endedWorkersMavenArchunitInstrumentation() throws Exception {
		endedWorkers();
	}

	/**
	 * See {@link #sharedPoolFirst()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitSharedPoolFirstMavenArchunitInstrumentation() throws Exception {
		sharedPoolFirst();
	}

	/**
	 * See {@link #nextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitSharedPoolNextMavenArchunitInstrumentation() throws Exception {
		nextTest();
	}

	/**
	 * See {@link #waitingTasks()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void waitingTasksMavenWalaInstrumentation() throws Exception {
		waitingTasks();
	}

	/**
	 * See {@link #secondPool()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondPoolMavenWalaInstrumentation() throws Exception {
		secondPool();
	}

	/**
	 * See {@link #ownWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersMavenWalaInstrumentation() throws Exception {
		ownWorkers();
	}

	/**
	 * See {@link #ownStart()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownStartMavenWalaInstrumentation() throws Exception {
		ownStart();
	}

	/**
	 * See {@link #endedWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endedWorkersMavenWalaInstrumentation() throws Exception {
		endedWorkers();
	}

	/**
	 * See {@link #sharedPoolFirst()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaSharedPoolFirstMavenWalaInstrumentation() throws Exception {
		sharedPoolFirst();
	}

	/**
	 * See {@link #nextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaSharedPoolNextMavenWalaInstrumentation() throws Exception {
		nextTest();
	}

	/**
	 * See {@link #ownWorkersByCall()}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersByCallMavenArchunitInstrumentation() {
		ownWorkersByCall();
	}

	/**
	 * See {@link #beforeTheNextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitEmptyPoolFirstMavenArchunitInstrumentation() throws Exception {
		beforeTheNextTest();
	}

	/**
	 * See {@link #nextTestWithoutUnits()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitEmptyPoolNextMavenArchunitInstrumentation() throws Exception {
		nextTestWithoutUnits();
	}

	/**
	 * See {@link #ownWorkersByCall()}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersByCallMavenWalaInstrumentation() {
		ownWorkersByCall();
	}

	/**
	 * See {@link #beforeTheNextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaEmptyPoolFirstMavenWalaInstrumentation() throws Exception {
		beforeTheNextTest();
	}

	/**
	 * See {@link #nextTestWithoutUnits()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaEmptyPoolNextMavenWalaInstrumentation() throws Exception {
		nextTestWithoutUnits();
	}

	/**
	 * See {@link #manyKept()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void manyKeptMavenArchunitInstrumentation() throws Exception {
		manyKept();
	}

	/**
	 * See {@link #lingering()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void lingeringMavenArchunitInstrumentation() throws Exception {
		lingering();
	}

	/**
	 * See {@link #manyKept()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void manyKeptMavenWalaInstrumentation() throws Exception {
		manyKept();
	}

	/**
	 * See {@link #lingering()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void lingeringMavenWalaInstrumentation() throws Exception {
		lingering();
	}

	/**
	 * See {@link #foreign()}.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void foreignMavenArchunitInstrumentation() throws Exception {
		foreign();
	}

	/**
	 * See {@link #failing(Function)}.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void failingMavenArchunitInstrumentation() throws Exception {
		failing(WorkersMain::poolOfFailingWorkers);
	}

	/**
	 * See {@link #foreign()}.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void foreignMavenWalaInstrumentation() throws Exception {
		foreign();
	}

	/**
	 * See {@link #failing(Function)}.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void failingMavenWalaInstrumentation() throws Exception {
		failing(WorkersMain::poolOfFailingWorkers);
	}

	/**
	 * See {@link #failing(Function)}, with a new pool for each worker.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void failingChainMavenArchunitInstrumentation() throws Exception {
		failing(WorkersMain::chainOfFailingWorkers);
	}

	/**
	 * See {@link #failing(Function)}, with a new pool for each worker.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void failingChainMavenWalaInstrumentation() throws Exception {
		failing(WorkersMain::chainOfFailingWorkers);
	}

	/**
	 * The task pays for the first worker, the number holds for the others.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void executeIsLimitedMavenArchunitInstrumentation() throws Exception {
		assertEquals(3, workersAfterExecute());
	}

	/**
	 * Without an entry for workers, the pool grows as Java wants.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY_WITHOUT_NUMBER, withinPath = WITHIN_PATH)
	void executeWithoutANumberMavenArchunitInstrumentation() throws Exception {
		int workers = workersAfterExecute();
		assertTrue(workers > 8, () -> workers + " workers");
	}

	/**
	 * The task pays for the first worker, the number holds for the others.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void executeIsLimitedMavenWalaInstrumentation() throws Exception {
		assertEquals(3, workersAfterExecute());
	}

	/**
	 * Without an entry for workers, the pool grows as Java wants.
	 *
	 * @throws Exception if the wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY_WITHOUT_NUMBER, withinPath = WITHIN_PATH)
	void executeWithoutANumberMavenWalaInstrumentation() throws Exception {
		int workers = workersAfterExecute();
		assertTrue(workers > 8, () -> workers + " workers");
	}

	/**
	 * The workers a pool starts itself take no unit from the entry {@code *}, which
	 * has just enough for the tasks.
	 *
	 * @throws Exception if a task fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY_WILDCARD, withinPath = WITHIN_PATH)
	void wildcardIsForTheTasksMavenArchunitInstrumentation() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(4);
		WorkersMain.submitInRounds(pool, 20, 8);
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * The workers a pool starts itself take no unit from the entry {@code *}, which
	 * has just enough for the tasks.
	 *
	 * @throws Exception if a task fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY_WILDCARD, withinPath = WITHIN_PATH)
	void wildcardIsForTheTasksMavenWalaInstrumentation() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(4);
		WorkersMain.submitInRounds(pool, 20, 8);
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * The workers a pool starts itself take no unit from an entry for
	 * {@code Runnable} either, which tasks match too.
	 *
	 * @throws Exception if a task fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY_RUNNABLE, withinPath = WITHIN_PATH)
	void runnableIsForTheTasksMavenArchunitInstrumentation() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(4);
		WorkersMain.submitInRounds(pool, 20, 8);
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * The workers a pool starts itself take no unit from an entry for
	 * {@code Runnable} either, which tasks match too.
	 *
	 * @throws Exception if a task fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY_RUNNABLE, withinPath = WITHIN_PATH)
	void runnableIsForTheTasksMavenWalaInstrumentation() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(4);
		WorkersMain.submitInRounds(pool, 20, 8);
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * See {@link #endingSoon()}.
	 *
	 * @throws Exception if the task does not run
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endingSoonMavenArchunitInstrumentation() throws Exception {
		endingSoon();
	}

	/**
	 * See {@link #endingSoon()}.
	 *
	 * @throws Exception if the task does not run
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endingSoonMavenWalaInstrumentation() throws Exception {
		endingSoon();
	}

	/**
	 * See {@link #ownRun()}.
	 *
	 * @throws Exception if a task does not run
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownRunMavenArchunitInstrumentation() throws Exception {
		ownRun();
	}

	/**
	 * See {@link #ownRun()}.
	 *
	 * @throws Exception if a task does not run
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownRunMavenWalaInstrumentation() throws Exception {
		ownRun();
	}

	/**
	 * See {@link #refusedAtOnce()}.
	 *
	 * @throws Exception if the wait fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void refusedAtOnceMavenArchunitInstrumentation() throws Exception {
		refusedAtOnce();
	}

	/**
	 * See {@link #refusedAtOnce()}.
	 *
	 * @throws Exception if the wait fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void refusedAtOnceMavenWalaInstrumentation() throws Exception {
		refusedAtOnce();
	}
}
