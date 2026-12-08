package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote whose {@code invokeAll} hands the batch it was given
 * on to another pool.
 */
public final class RelayingPool extends ThreadPoolExecutor {

	/** The pool that runs the batches. */
	private final ExecutorService target = Executors.newFixedThreadPool(2);

	/**
	 * Builds a pool of two threads.
	 */
	public RelayingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Runs the batch on the other pool.
	 *
	 * @param <T>   the result type
	 * @param tasks the batch
	 * @return the futures of the tasks
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Override
	public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
		return target.invokeAll(tasks);
	}

	/**
	 * Stops this pool and the other one.
	 *
	 * @return the tasks of this pool that never ran
	 */
	@Override
	public List<Runnable> shutdownNow() {
		target.shutdownNow();
		return super.shutdownNow();
	}
}
