package de.tum.cit.ase.ares.api.io;

interface LineProvider {
	Line getNextLine();

	boolean hasNextLine();

	/**
	 * Gives the next line without using it up. Only valid if there is one.
	 *
	 * @return the line {@link #getNextLine()} would return
	 */
	Line peekNextLine();
}
