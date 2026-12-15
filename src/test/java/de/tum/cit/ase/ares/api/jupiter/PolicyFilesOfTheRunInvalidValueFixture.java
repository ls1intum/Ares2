package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A test class that only {@link PolicyFilesOfTheRunTest} discovers or searches,
 * naming a policy file whose name holds a character no path may hold.
 */
class PolicyFilesOfTheRunInvalidValueFixture {

	/** The policy file as the annotation names it. */
	static final String INVALID_VALUE = "invalid-fixture/Invalid\0Policy.yaml";

	/** A test naming the policy file that is no valid path. */
	@Test
	@Policy(INVALID_VALUE)
	void invalid() {
	}
}
