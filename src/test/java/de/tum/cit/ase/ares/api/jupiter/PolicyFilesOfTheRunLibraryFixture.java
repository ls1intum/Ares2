package de.tum.cit.ase.ares.api.jupiter;

/**
 * A superclass like one of a library, with an optional nested class that needs
 * a type missing when the tests run. JUnit never runs that nested class.
 */
class PolicyFilesOfTheRunLibraryFixture {

	/** The optional part, which works only with the missing type. */
	static class Optional {

		/**
		 * A method whose parameter needs the missing type.
		 *
		 * @param missing never used
		 */
		void needs(PolicyFilesOfTheRunLinkageFixture missing) {
		}
	}
}
