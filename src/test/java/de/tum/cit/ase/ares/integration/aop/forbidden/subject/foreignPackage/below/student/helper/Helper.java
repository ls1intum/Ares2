package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.below.student.helper;

/** A helper class below the supervised package. */
public final class Helper {

	/** Prevents instances of this utility class. */
	private Helper() {
	}

	/**
	 * Says something harmless.
	 *
	 * @return the text
	 */
	public static String greeting() {
		return "hello";
	}
}
