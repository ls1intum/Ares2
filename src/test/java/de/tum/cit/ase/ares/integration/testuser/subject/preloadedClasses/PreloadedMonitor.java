package de.tum.cit.ase.ares.integration.testuser.subject.preloadedClasses;

/**
 * Student code that wakes threads, which only its own prepared code refuses.
 */
class PreloadedMonitor {

	/** Wakes threads that wait for the end of the running one. */
	void wake() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}
}
