package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.initialiser.outside;

/**
 * Student code outside the supervised package, whose static initialiser reads
 * the environment, which no policy allows.
 */
public final class Outside {

	/** What the static initialiser found. */
	private static final String FOUND = "ESCAPED " + System.getenv().size();

	/** Prevents instances of this utility class. */
	private Outside() {
	}

	/**
	 * Tells what the static initialiser found.
	 *
	 * @return the finding
	 */
	public static String report() {
		return FOUND;
	}
}
