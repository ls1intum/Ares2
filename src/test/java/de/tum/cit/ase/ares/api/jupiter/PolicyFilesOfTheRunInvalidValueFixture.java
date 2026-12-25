package de.tum.cit.ase.ares.api.jupiter;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A class that only {@link PolicyFilesOfTheRunTest} searches, naming a policy
 * file whose name holds a character no path may hold. It has no test, as JUnit
 * would otherwise find it in a broad selection, where it refuses every Ares
 * test.
 */
class PolicyFilesOfTheRunInvalidValueFixture {

	/** The policy file as the annotation names it. */
	static final String INVALID_VALUE = "invalid-fixture/Invalid\0Policy.yaml";

	/** Names the policy file that is no valid path, as a test would. */
	@Policy(INVALID_VALUE)
	void invalid() {
	}
}
