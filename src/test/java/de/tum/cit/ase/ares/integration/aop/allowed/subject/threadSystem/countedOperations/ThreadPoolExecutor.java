package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

/**
 * A class the student wrote that carries the simple name of the JDK's
 * {@code ThreadPoolExecutor}, so its nested task is named as the JDK's pool
 * worker is, apart from the package.
 */
public final class ThreadPoolExecutor {

	/**
	 * Hidden constructor of a holder class.
	 */
	private ThreadPoolExecutor() {
		throw new UnsupportedOperationException("Holder class");
	}

	/**
	 * A task no allowance names, whose simple binary name is
	 * {@code ThreadPoolExecutor$Worker}.
	 */
	public static final class Worker implements Runnable {

		/**
		 * Does a little arithmetic.
		 */
		@Override
		public void run() {
			Math.sqrt(7);
		}
	}
}
