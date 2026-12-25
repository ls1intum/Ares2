package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that passes a batch of its own making on to the
 * JDK's own pool.
 */
public final class BatchChangingPool extends ThreadPoolExecutor {

	/** Whether the batch passed on holds the tasks the pool was given. */
	private final boolean keepsGivenTasks;

	/** The task added to each batch, or {@code null} for none. */
	private final transient Callable<?> added;

	/** How often each batch is passed on. */
	private final int runs;

	/**
	 * Builds a pool of two threads.
	 *
	 * @param keepsGivenTasks whether the batch passed on holds the given tasks
	 * @param added           the task added to each batch, or {@code null}
	 * @param runs            how often each batch is passed on
	 */
	public BatchChangingPool(boolean keepsGivenTasks, Callable<?> added, int runs) {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
		this.keepsGivenTasks = keepsGivenTasks;
		this.added = added;
		this.runs = runs;
	}

	/**
	 * Builds the batch to pass on.
	 *
	 * @param <T>   the result type
	 * @param tasks the given tasks
	 * @return a new list
	 */
	@SuppressWarnings("unchecked")
	private <T> List<Callable<T>> change(Collection<? extends Callable<T>> tasks) {
		List<Callable<T>> changed = new ArrayList<>();
		if (keepsGivenTasks) {
			changed.addAll(tasks);
		}
		if (added != null) {
			changed.add((Callable<T>) added);
		}
		return changed;
	}

	/**
	 * Passes the changed batch on to the JDK's own pool.
	 *
	 * @param <T>   the result type
	 * @param tasks the given tasks
	 * @return the futures of the last run
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Override
	public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
		List<Callable<T>> changed = change(tasks);
		for (int run = 1; run < runs; run++) {
			super.invokeAll(changed);
		}
		return super.invokeAll(changed);
	}

	/**
	 * Passes the changed batch on to the JDK's own pool until one task finishes.
	 *
	 * @param <T>   the result type
	 * @param tasks the given tasks
	 * @return the result of one of them
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if no task finishes
	 */
	@Override
	public <T> T invokeAny(Collection<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException {
		return super.invokeAny(change(tasks));
	}
}
