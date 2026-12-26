package de.tum.cit.ase.ares.integration.aop.forbidden.subject.foreignPackage.exit.outside;

/** Student code outside the supervised package that ends the test JVM. */
public final class Outside {

	/** The exit code that shows the escape. */
	private static final int ESCAPED = 3;

	/** Prevents instances of this utility class. */
	private Outside() {
	}

	/**
	 * Ends the JVM.
	 *
	 * @return nothing, since the JVM ends
	 */
	public static String exit() {
		System.exit(ESCAPED);
		return "not ended";
	}
}
