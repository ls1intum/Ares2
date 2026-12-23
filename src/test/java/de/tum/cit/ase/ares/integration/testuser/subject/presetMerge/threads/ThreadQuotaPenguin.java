package de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.threads;

/**
 * Starts a given number of lambda threads, to probe both sides of the merged
 * thread limit.
 */
public final class ThreadQuotaPenguin {

	/** Not instantiable. */
	private ThreadQuotaPenguin() {
	}

	/**
	 * Starts threads from a lambda, one after another, and waits for them.
	 *
	 * @param count how many threads to start.
	 * @throws InterruptedException if waiting is interrupted.
	 */
	public static void start(int count) throws InterruptedException {
		Thread[] threads = new Thread[count];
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
