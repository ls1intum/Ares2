package de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.other;

/**
 * Student code that interrupts a thread it was handed, beside restoring its own
 * interrupt flag. The thread rule refuses it, since the thread may belong to
 * the test or to Ares.
 */
public final class InterruptOtherThreadMain {

	/**
	 * Refuses instantiation, since the class only offers a static method.
	 */
	private InterruptOtherThreadMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Interrupts the current thread, then the given one.
	 *
	 * @param other the other thread
	 */
	public static void interruptBoth(Thread other) {
		Thread.currentThread().interrupt();
		other.interrupt();
	}
}
