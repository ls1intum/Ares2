package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.Callable;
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
}
