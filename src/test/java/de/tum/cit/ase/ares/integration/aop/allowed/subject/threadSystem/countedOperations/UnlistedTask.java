package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

/**
 * A runnable task class the student wrote that no thread allowance names.
 */
public final class UnlistedTask implements Runnable {

	/**
	 * Does a little arithmetic.
	 */
	@Override
	public void run() {
		Math.sqrt(3);
	}
}
