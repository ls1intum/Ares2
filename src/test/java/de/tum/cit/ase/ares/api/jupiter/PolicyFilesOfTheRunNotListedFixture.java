package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A test class that only {@link PolicyFilesOfTheRunTest} runs, in the same run
 * as {@link PolicyFilesOfTheRunRecordingFixture}, naming a policy that no
 * policy lists.
 */
class PolicyFilesOfTheRunNotListedFixture {

	/** A test naming its own policy. */
	@Test
	@Policy("not-listed-fixture/NotListedPolicy.yaml")
	void notListed() {
	}
}
