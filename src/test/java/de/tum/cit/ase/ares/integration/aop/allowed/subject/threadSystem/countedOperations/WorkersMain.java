package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;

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
			end.join();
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
		pool.invoke(new Waiting(CompletableFuture.completedFuture(null), new ForkJoinTask<?>[1]));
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
			for (int i = 0; i < tasks; i++) {
				pool.execute(new Busy(gate));
				Thread.sleep(50);
			}
		} finally {
			gate.complete(null);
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
	 * Returns a pool whose workers live on after the pool has given them up.
	 *
	 * @param end what they wait for
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfLingeringWorkers(CompletableFuture<?> end) {
		return new ForkJoinPool(1, pool -> new Lingering(pool, end), null, false, 0, 1, 0, null, 20,
				TimeUnit.MILLISECONDS);
	}
}
