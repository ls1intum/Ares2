package de.tum.cit.ase.ares.integration.testuser.subject.structural.astTestFiles.recursions.constructor;

/**
 * A chain whose constructor builds the next link by calling itself, which only
 * a call graph that counts object creations sees as recursion.
 */
public class Chain {

	/**
	 * The next link, or null at the end.
	 */
	private final Chain next;

	/**
	 * Builds a chain of the given length.
	 *
	 * @param length the number of links still to build
	 */
	public Chain(int length) {
		next = length > 1 ? new Chain(length - 1) : null;
	}

	/**
	 * The next link.
	 *
	 * @return the next link, or null at the end
	 */
	public Chain getNext() {
		return next;
	}
}
