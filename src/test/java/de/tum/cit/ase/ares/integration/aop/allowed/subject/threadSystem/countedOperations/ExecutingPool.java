package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that passes each task on to the JDK's own pool.
 */
public final class ExecutingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public ExecutingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Runs the task as the JDK does.
	 *
	 * @param task the task it was given
	 */
	@Override
	public void execute(Runnable task) {
		super.execute(task);
	}

	/**
	 * Submits the task as the JDK does.
	 *
	 * @param <T>  the result type
	 * @param task the task
	 * @return its future
	 */
	@Override
	public <T> Future<T> submit(Callable<T> task) {
		return super.submit(task);
	}

	/**
	 * Runs a list of tasks as the JDK does. The JDK's own method takes any
	 * collection, so this is a further one of the same name.
	 *
	 * @param <T>   the result type
	 * @param tasks the tasks
	 * @return their futures
	 * @throws InterruptedException if the wait is interrupted
	 */
	public <T> List<Future<T>> invokeAll(List<? extends Callable<T>> tasks) throws InterruptedException {
		return super.invokeAll(tasks);
	}

	/**
	 * Runs a collection of tasks as the JDK does.
	 *
	 * @param <T>   the result type
	 * @param tasks the tasks
	 * @return their futures
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Override
	public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
		return super.invokeAll(tasks);
	}

	/**
	 * Runs a list of tasks until one finishes, as the JDK does.
	 *
	 * @param <T>   the result type
	 * @param tasks the tasks
	 * @return the result of one of them
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if no task finishes
	 */
	public <T> T invokeAny(List<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException {
		return super.invokeAny(tasks);
	}

	/**
	 * Runs a collection of tasks until one finishes, as the JDK does.
	 *
	 * @param <T>   the result type
	 * @param tasks the tasks
	 * @return the result of one of them
	 * @throws InterruptedException if the wait is interrupted
	 * @throws ExecutionException   if no task finishes
	 */
	@Override
	public <T> T invokeAny(Collection<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException {
		return super.invokeAny(tasks);
	}
}
