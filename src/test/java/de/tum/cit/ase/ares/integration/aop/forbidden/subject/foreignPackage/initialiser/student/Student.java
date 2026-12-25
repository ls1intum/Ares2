package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.initialiser.student;

import de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.initialiser.outside.Outside;

/**
 * Student code in the supervised package that starts the static initialiser of
 * a class of another package.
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
		return Outside.report();
	}
}
