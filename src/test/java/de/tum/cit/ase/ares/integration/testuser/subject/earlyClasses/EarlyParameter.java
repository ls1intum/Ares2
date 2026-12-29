package de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses;

/**
 * Student code whose class is the type of a parameter in the test class.
 */
public class EarlyParameter {

	/** Wakes threads that wait for the end of the running one. */
	public void wake() {
		Thread thread = Thread.currentThread();
		synchronized (thread) {
			thread.notifyAll();
		}
	}
}
