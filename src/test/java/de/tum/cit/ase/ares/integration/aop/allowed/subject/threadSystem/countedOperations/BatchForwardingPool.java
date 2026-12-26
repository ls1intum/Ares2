package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that hands each batch to another pool.
 */
public final class BatchForwardingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public BatchForwardingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Hands the batch to a new {@link ExecutingPool}.
	 *
	 * @param <T>   the result type
	 * @param tasks the tasks
	 * @return their futures
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Override
	public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
		ExecutingPool next = new ExecutingPool();
		try {
			return next.invokeAll(tasks);
		} finally {
			next.shutdown();
		}
	}
}
