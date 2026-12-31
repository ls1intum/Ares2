package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

/**
 * Supervised code whose fork-join pool starts further workers on its own.
 */
public final class WorkersMain {

	/** Hidden constructor of a utility class. */
	private WorkersMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** Leaves tasks behind that wait with a method of the JDK. */
	public static final class Waiting extends RecursiveAction {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** What the tasks wait for. */
		private final transient CompletableFuture<?> gate;

		/** The tasks left behind. */
		private final transient ForkJoinTask<?>[] left;

		/**
		 * Creates the task.
		 *
		 * @param gate what the tasks wait for
		 * @param left receives the tasks
		 */
		Waiting(CompletableFuture<?> gate, ForkJoinTask<?>... left) {
			this.gate = gate;
			this.left = left;
		}

		/** Forks the tasks and ends without waiting for them. */
		@Override
		protected void compute() {
			for (int i = 0; i < left.length; i++) {
				left[i] = ForkJoinTask.adapt((Runnable) gate::join).fork();
			}
		}
	}

	/** Keeps its worker busy without telling the pool. */
	public static final class Busy extends RecursiveAction {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** What ends the task. */
		private final transient CompletableFuture<?> gate;

		/**
		 * Creates the task.
		 *
		 * @param gate what ends the task
		 */
		Busy(CompletableFuture<?> gate) {
			this.gate = gate;
		}

		/** Turns in circles until it is told to end. */
		@Override
		protected void compute() {
			while (!gate.isDone()) {
				Thread.onSpinWait();
			}
		}
	}

	/** A worker class of the supervised code. */
	public static class OwnWorker extends ForkJoinWorkerThread {

		/**
		 * Creates the worker.
		 *
		 * @param pool its pool
		 */
		OwnWorker(ForkJoinPool pool) {
			super(pool);
		}

		/**
		 * Names no pool, which must not hide the worker from its limit.
		 *
		 * @return nothing
		 */
		@Override
		public ForkJoinPool getPool() {
			return null;
		}

		/**
		 * Claims to have ended, which must not free its place.
		 *
		 * @return the wrong state
		 */
		@Override
		public Thread.State getState() {
			return Thread.State.TERMINATED;
		}
	}

	/** A worker that lives on after its pool has given it up. */
	public static final class Lingering extends ForkJoinWorkerThread {

		/** What it waits for. */
		private final CompletableFuture<?> end;

		/**
		 * Creates the worker.
		 *
		 * @param pool its pool
		 * @param end  what it waits for
		 */
		Lingering(ForkJoinPool pool, CompletableFuture<?> end) {
			super(pool);
			this.end = end;
		}

		/** Works for the pool, then waits. */
		@Override
		public void run() {
			super.run();
			parkUntil(end);
		}
	}

	/** A worker that fails before it works. */
	public static final class Failing extends ForkJoinWorkerThread {

		/**
		 * Creates the worker.
		 *
		 * @param pool its pool
		 */
		Failing(ForkJoinPool pool) {
			super(pool);
		}

		/** Fails. */
		@Override
		protected void onStart() {
			throw new IllegalStateException("fails on purpose");
		}
	}

	/** Leaves one task after the other, each waiting for a gate of its own. */
	private static final class Gates extends RecursiveAction {

		/** The gates. */
		private final transient List<CompletableFuture<Void>> gates;

		/**
		 * Creates the task.
		 *
		 * @param gates the gates
		 */
		Gates(List<CompletableFuture<Void>> gates) {
			this.gates = gates;
		}

		/** Leaves the tasks. */
		@Override
		protected void compute() {
			gates.forEach(gate -> ForkJoinTask.adapt((Runnable) gate::join).fork());
		}
	}

	/** A worker class that overrides how it starts. */
	public static final class OwnStart extends ForkJoinWorkerThread {

		/**
		 * Creates the worker.
		 *
		 * @param pool its pool
		 */
		OwnStart(ForkJoinPool pool) {
			super(pool);
		}

		/** Starts as any other. */
		@Override
		public synchronized void start() {
			super.start();
		}
	}

	/**
	 * Returns the pool a test and the next one share.
	 *
	 * @param parallelism how many workers it wants
	 * @return a new pool
	 */
	public static ForkJoinPool pool(int parallelism) {
		return new ForkJoinPool(parallelism);
	}

	/**
	 * Returns a pool whose workers are of a class of the supervised code.
	 *
	 * @param parallelism how many workers it wants
	 * @param ownStart    whether they override how they start
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfOwnWorkers(int parallelism, boolean ownStart) {
		return new ForkJoinPool(parallelism, pool -> ownStart ? new OwnStart(pool) : new OwnWorker(pool), null, false);
	}

	/**
	 * Lets the workers of a pool wait and asks the pool how many it has.
	 *
	 * @param pool  the pool
	 * @param tasks how many tasks wait
	 * @return the number of workers
	 * @throws Exception if a task does not end
	 */
	public static int waitInside(ForkJoinPool pool, int tasks) throws Exception {
		return waitInside(pool, tasks, pool::getPoolSize);
	}

	/**
	 * Lets the workers of a pool wait, for which the pool wants others instead, and
	 * counts them once their number stays the same. Then lets all tasks end.
	 *
	 * @param pool    the pool
	 * @param tasks   how many tasks wait
	 * @param counter counts the workers
	 * @return the number of workers
	 * @throws Exception if a task does not end
	 */
	public static int waitInside(ForkJoinPool pool, int tasks, IntSupplier counter) throws Exception {
		CompletableFuture<Void> gate = new CompletableFuture<>();
		ForkJoinTask<?>[] left = new ForkJoinTask<?>[tasks];
		pool.invoke(new Waiting(gate, left));
		int workers = counter.getAsInt();
		for (int same = 0; same < 50; same++) {
			Thread.sleep(10);
			int now = counter.getAsInt();
			same = now == workers ? same : 0;
			workers = now;
		}
		gate.complete(null);
		for (ForkJoinTask<?> task : left) {
			task.get(10, TimeUnit.SECONDS);
		}
		return workers;
	}

	/**
	 * Ends a pool.
	 *
	 * @param pool the pool
	 * @return whether all its workers ended
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static boolean end(ForkJoinPool pool) throws InterruptedException {
		boolean quiet = pool.awaitQuiescence(5, TimeUnit.SECONDS);
		pool.shutdown();
		return pool.awaitTermination(5, TimeUnit.SECONDS) && quiet;
	}

	/**
	 * Returns a pool whose worker ends once it has nothing to do.
	 *
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfAShortLivedWorker() {
		return new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, false, 0, 1, 0, null, 20,
				TimeUnit.MILLISECONDS);
	}

	/**
	 * Runs one task on a pool and waits until the pool has no worker any more.
	 *
	 * @param pool the pool
	 * @throws Exception if the task fails
	 */
	public static void runUntilTheWorkerEnds(ForkJoinPool pool) throws Exception {
		pool.invoke(new Waiting(CompletableFuture.completedFuture(null), new ForkJoinTask<?>[0]));
		do {
			Thread.sleep(50);
		} while (pool.getPoolSize() > 0);
	}

	/**
	 * Hands a pool tasks that each keep a worker busy, one after the other.
	 *
	 * @param pool  the pool
	 * @param tasks how many
	 * @throws Exception if the wait is interrupted
	 */
	public static void keepBusy(ForkJoinPool pool, int tasks) throws Exception {
		CompletableFuture<Void> gate = new CompletableFuture<>();
		try {
			keepBusyUntil(gate, pool, tasks);
		} finally {
			gate.complete(null);
		}
	}

	/**
	 * Hands a pool tasks that each keep a worker busy, one after the other.
	 *
	 * @param gate  what ends the tasks
	 * @param pool  the pool
	 * @param tasks how many
	 * @throws InterruptedException if interrupted
	 */
	public static void keepBusyUntil(CompletableFuture<?> gate, ForkJoinPool pool, int tasks)
			throws InterruptedException {
		for (int i = 0; i < tasks; i++) {
			pool.execute(new Busy(gate));
			Thread.sleep(50);
		}
	}

	/** Uses the pool that all code shares. */
	public static void useTheCommonPool() {
		ForkJoinPool.commonPool().invoke(new Busy(CompletableFuture.completedFuture(null)));
	}

	/**
	 * Returns a pool that keeps many workers, which changes how it counts them.
	 *
	 * @param kept how many it keeps
	 * @return a new pool
	 */
	public static ForkJoinPool poolThatKeeps(int kept) {
		return new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, false, kept, 256, 1, null, 60,
				TimeUnit.SECONDS);
	}

	/**
	 * Returns a pool whose factory gives it workers of another pool, apart from the
	 * first one.
	 *
	 * @param other the other pool
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfForeignWorkers(ForkJoinPool other) {
		AtomicBoolean first = new AtomicBoolean(true);
		return new ForkJoinPool(1,
				pool -> ForkJoinPool.defaultForkJoinWorkerThreadFactory
						.newThread(first.getAndSet(false) ? pool : other),
				null, false, 1, 256, 100, null, 60, TimeUnit.SECONDS);
	}

	/**
	 * Returns a pool whose workers fail at once, then live on in the handler.
	 *
	 * @param end what they wait for
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfFailingWorkers(CompletableFuture<?> end) {
		return new ForkJoinPool(1, Failing::new, (thread, failure) -> parkUntil(end), false);
	}

	/**
	 * Returns a pool whose workers fail like those of
	 * {@link #poolOfFailingWorkers}, but each belongs to a new pool of the same
	 * kind.
	 *
	 * @param end what they wait for
	 * @return a new pool
	 */
	public static ForkJoinPool chainOfFailingWorkers(CompletableFuture<?> end) {
		return new ForkJoinPool(1, pool -> new Failing(chainOfFailingWorkers(end)), (thread, failure) -> parkUntil(end),
				false);
	}

	/**
	 * Waits without helping the pool with its tasks, as {@code join} would.
	 *
	 * @param end what it waits for
	 */
	private static void parkUntil(CompletableFuture<?> end) {
		while (!end.isDone()) {
			LockSupport.parkNanos(1_000_000);
		}
	}

	/**
	 * Hands a pool a task without waiting for it.
	 *
	 * @param pool the pool
	 */
	public static void handOver(ForkJoinPool pool) {
		pool.execute(new Busy(CompletableFuture.completedFuture(null)));
	}

	/**
	 * A short task with a class of its own.
	 */
	private static final class ShortTask implements Runnable {

		/** Does next to nothing. */
		@Override
		public void run() {
			Thread.onSpinWait();
		}
	}

	/**
	 * Hands a pool short tasks in rounds and waits for each round.
	 *
	 * @param pool   the pool
	 * @param rounds how many rounds
	 * @param tasks  how many tasks each has
	 * @throws Exception if a task fails
	 */
	public static void submitInRounds(ForkJoinPool pool, int rounds, int tasks) throws Exception {
		for (int round = 0; round < rounds; round++) {
			List<ForkJoinTask<?>> handedOver = new ArrayList<>();
			for (int i = 0; i < tasks; i++) {
				handedOver.add(pool.submit(new ShortTask()));
			}
			for (ForkJoinTask<?> task : handedOver) {
				task.get(10, TimeUnit.SECONDS);
			}
		}
	}

	/**
	 * Lets a worker wait for one gate after the other and opens them in turn, so
	 * that the pool wants another worker each time.
	 *
	 * @param pool    the pool
	 * @param execute whether to hand the task over with {@code execute} instead of
	 *                {@code invoke}
	 * @param waits   how many gates
	 * @param counter counts the workers
	 * @return the number of workers before the last gate opens
	 * @throws Exception if the wait is interrupted
	 */
	public static int waitInTurn(ForkJoinPool pool, boolean execute, int waits, IntSupplier counter) throws Exception {
		List<CompletableFuture<Void>> gates = Stream.generate(CompletableFuture<Void>::new).limit(waits).toList();
		if (execute) {
			pool.execute(new Gates(gates));
		} else {
			pool.invoke(new Gates(gates));
		}
		for (int i = waits - 1; i > 0; i--) {
			Thread.sleep(50);
			gates.get(i).complete(null);
		}
		int workers = counter.getAsInt();
		gates.get(0).complete(null);
		return workers;
	}

	/**
	 * Returns a pool whose workers live on after the pool has given them up.
	 *
	 * @param end what they wait for
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfLingeringWorkers(CompletableFuture<?> end) {
		return new ForkJoinPool(4, pool -> new Lingering(pool, end), null, false, 0, 4, 0, null, 20,
				TimeUnit.MILLISECONDS);
	}
}
