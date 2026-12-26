package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.assertionStatus;

/**
 * Supervised code that changes a setting of the class loader for all classes.
 */
public final class AssertionStatusMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private AssertionStatusMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Switches the assertions of all classes loaded later on.
	 */
	public static void enableAssertions() {
		AssertionStatusMain.class.getClassLoader().setDefaultAssertionStatus(true);
	}
}
