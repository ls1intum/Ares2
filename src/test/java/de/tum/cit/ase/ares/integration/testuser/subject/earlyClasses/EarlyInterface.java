package de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses;

/**
 * Student code in an interface that a class of the test implements.
 */
public interface EarlyInterface {

	/** Wakes threads that wait for the end of the running one. */
	default void wake() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}

	/** Wakes the same threads without an object. */
	static void wakeStatically() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}
}
