package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote whose {@code invokeAll} only passes the batch on to
 * the JDK's own.
 */
public final class ForwardingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public ForwardingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Runs the batch as the JDK does.
	 *
	 * @param <T>   the result type
	 * @param tasks the batch
	 * @return the futures of the tasks
	 * @throws InterruptedException if the wait is interrupted
	 */
	@Override
	public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
		return super.invokeAll(tasks);
	}
}
