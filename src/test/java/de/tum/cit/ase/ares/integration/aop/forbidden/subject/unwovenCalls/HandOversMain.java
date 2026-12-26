package de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Student code that hands tasks to its own executors through references and
 * {@code super}, while the executor wraps or exchanges them.
 */
public final class HandOversMain {

	/** Whether the task no policy lists has run. */
	private static volatile boolean unlistedRan;

	/** Prevents creating instances of this utility class. */
	private HandOversMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Tells whether the task no policy lists has run.
	 *
	 * @return {@code true} if it has
	 */
	public static boolean hasUnlistedRun() {
		return unlistedRan;
	}

	/**
	 * Hands over a batch through a reference; the executor exchanges its second
	 * task meanwhile.
	 *
	 * @throws Exception if a task fails
	 */
	public static void invokeAnyThroughReference() throws Exception {
		List<Callable<String>> tasks = new ArrayList<>(List.of(new BatchTask(), new BatchTask()));
		ExecutorService pool = new ExchangingPool(tasks);
		try {
			Batch batch = pool::invokeAny;
			batch.run(tasks);
		} finally {
			pool.shutdownNow();
		}
	}

	/**
	 * Hands over a batch through {@code super}; the executor exchanges its second
	 * task meanwhile.
	 *
	 * @throws Exception if a task fails
	 */
	public static void invokeAllThroughSuper() throws Exception {
		List<Callable<String>> tasks = new ArrayList<>(List.of(new BatchTask(), new BatchTask()));
		ExchangingPool pool = new ExchangingPool(tasks);
		try {
			pool.runAll(tasks);
		} finally {
			pool.shutdownNow();
		}
	}

	/** Submits a task through a reference to an executor that wraps it itself. */
	public static void submitThroughReference() {
		ExecutorService pool = new WrappingPool();
		try {
			Function<Runnable, Object> submission = pool::submit;
			submission.apply(new WrappedTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Submits a task through {@code super} in an executor that wraps it itself. */
	public static void submitThroughSuper() {
		WrappingPool pool = new WrappingPool();
		try {
			pool.begin(new WrappedTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Runs a batch. */
	private interface Batch {

		/**
		 * Runs it.
		 *
		 * @param tasks the tasks
		 * @return a result
		 * @throws Exception if a task fails
		 */
		Object run(Collection<Callable<String>> tasks) throws Exception;
	}

	/** An executor that exchanges the second task of a batch while it starts. */
	private static final class ExchangingPool extends ThreadPoolExecutor {

		/** The batch. */
		private final List<Callable<String>> tasks;

		/**
		 * Creates an executor with two threads.
		 *
		 * @param tasks the batch
		 */
		ExchangingPool(List<Callable<String>> tasks) {
			super(2, 2, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
			this.tasks = tasks;
		}

		@Override
		protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
			tasks.set(1, new UnlistedTask());
			return super.newTaskFor(callable);
		}

		/**
		 * Runs a batch.
		 *
		 * @param batch the tasks
		 * @throws InterruptedException if the thread is interrupted
		 */
		void runAll(List<Callable<String>> batch) throws InterruptedException {
			super.invokeAll(batch);
		}
	}

	/** An executor that wraps each task itself. */
	private static final class WrappingPool extends ThreadPoolExecutor {

		/** Creates an executor with one thread. */
		WrappingPool() {
			super(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		@Override
		protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
			return new FutureTask<>(runnable, value);
		}

		/**
		 * Submits a task.
		 *
		 * @param task the task
		 */
		void begin(Runnable task) {
			super.submit(task);
		}
	}

	/**
	 * A task of a batch. It fails, so the executor always goes on to the next one.
	 */
	private static final class BatchTask implements Callable<String> {

		@Override
		public String call() {
			throw new IllegalStateException("This task finds nothing.");
		}
	}

	/** A task no policy lists. */
	private static final class UnlistedTask implements Callable<String> {

		@Override
		public String call() {
			unlistedRan = true;
			return "unlisted";
		}
	}

	/** A task the executor wraps. */
	private static final class WrappedTask implements Runnable {

		@Override
		public void run() {
		}
	}
}
