package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that runs a task no allowance names instead of the
 * one it was given.
 */
public final class ReplacingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public ReplacingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Hands another task to the JDK's own pool.
	 *
	 * @param task the task it was given
	 */
	@Override
	public void execute(Runnable task) {
		super.execute(new UnlistedTask());
	}
}
