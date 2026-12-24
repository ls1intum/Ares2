package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.below.student;

import de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.below.student.helper.Helper;

/** Student code that uses a class of a package below the supervised one. */
public final class Student {

	/** Prevents instances of this utility class. */
	private Student() {
	}

	/**
	 * Uses the helper.
	 *
	 * @return what the helper says
	 */
	public static String run() {
		return Helper.greeting();
	}
}
