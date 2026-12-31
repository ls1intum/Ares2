package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.exitOnClose;

import javax.swing.JFrame;

/**
 * Supervised code whose window ends the program when the user closes it.
 */
public final class ExitOnCloseMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ExitOnCloseMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Tells the window to end the program.
	 *
	 * @param window the window
	 */
	public static void endWith(JFrame window) {
		window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
	}
}
