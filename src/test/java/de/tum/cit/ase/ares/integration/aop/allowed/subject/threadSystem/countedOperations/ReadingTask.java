package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

/**
 * A task that waits for input, for which the JDK starts threads of its own when
 * the task runs on a virtual thread.
 */
public final class ReadingTask implements Runnable {

	/** Waits for the input. */
	private final Runnable input;

	/**
	 * Creates the task.
	 *
	 * @param input waits for the input
	 */
	public ReadingTask(Runnable input) {
		this.input = input;
	}

	/** Waits for the input. */
	@Override
	public void run() {
		input.run();
	}
}
