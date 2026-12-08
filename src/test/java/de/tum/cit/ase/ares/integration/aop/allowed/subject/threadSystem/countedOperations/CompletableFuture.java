package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

/**
 * A class the student wrote that carries the simple name of the JDK's
 * {@code CompletableFuture}, so its nested task is named as the JDK's own steps
 * are, apart from the package.
 */
public final class CompletableFuture {

	/**
	 * Hidden constructor of a holder class.
	 */
	private CompletableFuture() {
		throw new UnsupportedOperationException("Holder class");
	}

	/**
	 * A task no allowance names, whose simple binary name starts with
	 * {@code CompletableFuture$}.
	 */
	public static final class Step implements Runnable {

		/**
		 * Does a little arithmetic.
		 */
		@Override
		public void run() {
			Math.sqrt(5);
		}
	}
}
