package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.beside.student;

import de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.beside.outside.Outside;

/** Student code that uses a harmless class of another package. */
public final class Student {

	/** Prevents instances of this utility class. */
	private Student() {
	}

	/**
	 * Uses the class of the other package.
	 *
	 * @return what that class says
	 */
	public static String run() {
		return Outside.greeting();
	}
}
