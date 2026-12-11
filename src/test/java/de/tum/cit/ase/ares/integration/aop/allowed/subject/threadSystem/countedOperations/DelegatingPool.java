package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote whose task wrapping only passes the task on to the
 * JDK's own wrapping.
 */
public class DelegatingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public DelegatingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Wraps the given task as the JDK does.
	 *
	 * @param <T>      the result type
	 * @param callable the task to wrap
	 * @return the wrapped task
	 */
	@Override
	protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
		return super.newTaskFor(callable);
	}
}
