package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that runs each task twice.
 */
public final class RepeatingPool extends ThreadPoolExecutor {

	/**
	 * Builds a pool of two threads.
	 */
	public RepeatingPool() {
		super(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Hands the task to the JDK's own pool twice.
	 *
	 * @param task the task it was given
	 */
	@Override
	public void execute(Runnable task) {
		super.execute(task);
		super.execute(task);
	}
}
