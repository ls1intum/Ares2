package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Supervised code that hands allowed tasks to a pool a test chooses, so the
 * test can check that every kind of pool counts them the same.
 */
public final class PoolKindsMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private PoolKindsMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Hands a batch of {@link CountedCall}s to {@code invokeAll}.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks the batch holds
	 * @return how many tasks ran
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static int invokeAll(ExecutorService pool, int tasks) throws InterruptedException {
		try {
			return pool.invokeAll(batch(tasks)).size();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to the {@code invokeAll} for lists that
	 * {@link ExecutingPool} adds.
	 *
	 * @param tasks how many tasks the batch holds
	 * @return how many tasks ran
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static int invokeAllForLists(int tasks) throws InterruptedException {
		ExecutingPool pool = new ExecutingPool();
		try {
			return pool.invokeAll(batch(tasks)).size();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to the {@code invokeAny} for lists that
	 * {@link ExecutingPool} adds.
	 *
	 * @param tasks how many tasks the batch holds
	 * @return the result of one of them
	 * @throws Exception if no task finishes or the wait is interrupted
	 */
	public static int invokeAnyForLists(int tasks) throws Exception {
		ExecutingPool pool = new ExecutingPool();
		try {
			return pool.invokeAny(batch(tasks));
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to {@code invokeAny}.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks the batch holds
	 * @return the result of one of them
	 * @throws Exception if no task finishes or the wait is interrupted
	 */
	public static int invokeAny(ExecutorService pool, int tasks) throws Exception {
		try {
			return pool.invokeAny(batch(tasks));
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Builds a batch.
	 *
	 * @param tasks how many tasks it holds
	 * @return the batch, a plain list
	 */
	private static List<CountedCall> batch(int tasks) {
		return new ArrayList<>(Collections.nCopies(tasks, new CountedCall()));
	}

	/**
	 * Submits {@link CountedCall}s one by one and waits for each.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks to submit
	 * @return how many tasks ran
	 * @throws Exception if a task fails or the wait is interrupted
	 */
	public static int submit(ExecutorService pool, int tasks) throws Exception {
		try {
			for (int i = 0; i < tasks; i++) {
				pool.submit(new CountedCall()).get();
			}
			return tasks;
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands {@link CountedTask}s to {@code execute} one by one.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks to hand over
	 * @return how many tasks were handed over
	 */
	public static int execute(ExecutorService pool, int tasks) {
		try {
			for (int i = 0; i < tasks; i++) {
				pool.execute(new CountedTask());
			}
			return tasks;
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Runs a {@link CountedConsumer} with {@code thenAcceptAsync} and waits.
	 *
	 * @throws Exception if the step fails or the wait is interrupted
	 */
	public static void thenAcceptAsync() throws Exception {
		CompletableFuture.completedFuture(1).thenAcceptAsync(new CountedConsumer()).get();
	}
}
