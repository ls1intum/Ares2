package de.tum.cit.ase.ares.maven;

/**
 * The reason the plugin stops a build, with a message for the instructor. The
 * lifecycle participant and the goals each turn it into the failure Maven
 * expects from them.
 */
final class AresRefusal extends Exception {

	/** Version of the serialised form. */
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the refusal.
	 *
	 * @param message the message for the instructor, already in their language
	 */
	AresRefusal(String message) {
		super(message);
	}

	/**
	 * Creates the refusal with the error that caused it.
	 *
	 * @param message the message for the instructor, already in their language
	 * @param cause   the error that caused it
	 */
	AresRefusal(String message, Throwable cause) {
		super(message, cause);
	}
}
