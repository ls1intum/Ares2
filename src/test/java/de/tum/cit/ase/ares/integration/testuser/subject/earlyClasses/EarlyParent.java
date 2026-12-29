package de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses;

/**
 * Student code that a class of the test extends.
 */
public class EarlyParent {

	/** Wakes threads that wait for the end of the running one. */
	public void wake() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}
}
