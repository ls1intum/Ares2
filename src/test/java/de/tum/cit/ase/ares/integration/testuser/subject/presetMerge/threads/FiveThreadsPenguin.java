package de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.threads;

/**
 * Starts more lambda threads than the concurrency preset allows, fewer than the
 * file allows.
 */
public final class FiveThreadsPenguin {

	/** Not instantiable. */
	private FiveThreadsPenguin() {
	}

	/**
	 * Starts five threads from a lambda and waits for them.
	 *
	 * @throws InterruptedException if waiting is interrupted.
	 */
	public static void startFive() throws InterruptedException {
		Thread[] threads = new Thread[5];
		for (int index = 0; index < threads.length; index++) {
			threads[index] = new Thread(() -> {
			});
			threads[index].start();
		}
		for (Thread thread : threads) {
			thread.join();
		}
	}
}
