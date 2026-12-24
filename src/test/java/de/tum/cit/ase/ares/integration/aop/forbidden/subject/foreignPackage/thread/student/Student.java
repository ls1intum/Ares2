package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.thread.student;

import de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.thread.outside.Outside;

/**
 * Student code in the supervised package that has a class of another package
 * read a file in a thread.
 */
public final class Student {

	/** Prevents instances of this utility class. */
	private Student() {
	}

	/**
	 * Lets the class of the other package do what the policy forbids.
	 *
	 * @return what that class reports
	 */
	public static String run() {
		return Outside.readInAThread();
	}
}
