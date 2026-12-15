package de.tum.cit.ase.ares.api.jupiter;

/**
 * A class that only {@link PolicyFilesOfTheRunTest} searches, loaded by a class
 * loader that hides {@link Missing}. Reading its methods then fails, as it does
 * for a class built against a library that is missing when the tests run.
 */
class PolicyFilesOfTheRunLinkageFixture {

	/**
	 * A method whose parameter needs the hidden type.
	 *
	 * @param missing never used
	 */
	void uses(Missing missing) {
	}

	/** The type the hiding class loader refuses to load. */
	static class Missing {
	}
}
