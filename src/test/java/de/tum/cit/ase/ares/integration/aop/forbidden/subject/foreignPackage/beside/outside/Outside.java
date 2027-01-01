package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.beside.outside;

/** A harmless class outside the supervised package. */
public final class Outside {

	/** Prevents instances of this utility class. */
	private Outside() {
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
