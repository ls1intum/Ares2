package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.TimeUnit;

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
	 * @param ownStart whether they override how they start
	 * @return a new pool
	 */
	public static ForkJoinPool poolOfOwnWorkers(boolean ownStart) {
		return new ForkJoinPool(1, pool -> ownStart ? new OwnStart(pool) : new OwnWorker(pool), null, false);
	}

	/**
	 * Lets the workers of a pool wait, for which the pool wants others instead, and
	 * counts them. Then lets all tasks end.
	 *
	 * @param pool  the pool
	 * @param tasks how many tasks wait
	 * @return the largest number of workers seen
	 * @throws Exception if a task does not end
	 */
	public static int waitInside(ForkJoinPool pool, int tasks) throws Exception {
		CompletableFuture<Void> gate = new CompletableFuture<>();
		ForkJoinTask<?>[] left = new ForkJoinTask<?>[tasks];
		pool.invoke(new Waiting(gate, left));
		int most = 0;
		for (int i = 0; i < 50; i++) {
			most = Math.max(most, pool.getPoolSize());
			Thread.sleep(10);
		}
		gate.complete(null);
		for (ForkJoinTask<?> task : left) {
			task.get(10, TimeUnit.SECONDS);
		}
		return most;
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
	 * Runs tasks one after the other on a pool whose worker ends in between.
	 *
	 * @param rounds how many tasks
	 * @return how many workers the pool started
	 * @throws Exception if a task fails
	 */
	public static int runWithPauses(int rounds) throws Exception {
		ForkJoinPool pool = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, false, 0, 1, 0,
				null, 20, TimeUnit.MILLISECONDS);
		int started = 0;
		for (int i = 0; i < rounds; i++) {
			pool.invoke(new Waiting(CompletableFuture.completedFuture(null), new ForkJoinTask<?>[1]));
			started++;
			while (pool.getPoolSize() > 0) {
				Thread.sleep(10);
			}
		}
		end(pool);
		return started;
	}
}
