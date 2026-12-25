package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * A pool the student wrote that runs each task at once on the calling thread.
 */
public final class InlinePool extends AbstractExecutorService {

	/** Whether the pool was shut down. */
	private volatile boolean stopped;

	/**
	 * Runs the task on the calling thread.
	 *
	 * @param task the task
	 */
	@Override
	public void execute(Runnable task) {
		task.run();
	}

	/**
	 * Marks the pool as shut down.
	 */
	@Override
	public void shutdown() {
		stopped = true;
	}

	/**
	 * Marks the pool as shut down; no task ever waits.
	 *
	 * @return an empty list
	 */
	@Override
	public List<Runnable> shutdownNow() {
		stopped = true;
		return List.of();
	}

	/**
	 * Tells whether the pool was shut down.
	 *
	 * @return whether it was
	 */
	@Override
	public boolean isShutdown() {
		return stopped;
	}

	/**
	 * Tells whether the pool ended, which it has once it was shut down.
	 *
	 * @return whether it has
	 */
	@Override
	public boolean isTerminated() {
		return stopped;
	}

	/**
	 * Waits for nothing, since no task runs elsewhere.
	 *
	 * @param timeout how long to wait at most
	 * @param unit    the unit of the time
	 * @return whether the pool ended
	 */
	@Override
	public boolean awaitTermination(long timeout, TimeUnit unit) {
		return stopped;
	}
}
