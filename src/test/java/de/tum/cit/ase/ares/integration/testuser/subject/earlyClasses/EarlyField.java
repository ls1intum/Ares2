package de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses;

/**
 * Student code whose class is the type of a field of the test class.
 */
public class EarlyField {

	/** Wakes threads that wait for the end of the running one. */
	public void wake() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}
}
