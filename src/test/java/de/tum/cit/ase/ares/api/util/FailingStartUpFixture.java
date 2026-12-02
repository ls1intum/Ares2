package de.tum.cit.ase.ares.api.util;

/**
 * A class whose start-up code always fails. It stands on its own rather than
 * inside a test, so a fresh copy of it in another class loader needs no access
 * to the test class.
 */
public final class FailingStartUpFixture {

	/** A value computed at start-up, which fails. */
	public static final int VALUE = failAtStartUp();

	/** Creates the object; never reached, as start-up fails first. */
	public FailingStartUpFixture() {
	}

	/**
	 * Gives back the start-up value.
	 *
	 * @return the value
	 */
	public static int value() {
		return VALUE;
	}

	/**
	 * Gives back the start-up value through an object, so the class is more than a
	 * holder of static members.
	 *
	 * @return the value
	 */
	public int instanceValue() {
		return VALUE;
	}

	/**
	 * Fails, so the start-up code of the class fails.
	 *
	 * @return never
	 */
	private static int failAtStartUp() {
		throw new IllegalStateException("start-up failed");
	}
}
