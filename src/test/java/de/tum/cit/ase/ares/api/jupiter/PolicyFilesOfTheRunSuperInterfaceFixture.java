package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * An interface whose default test names a policy, inherited only through
 * {@link PolicyFilesOfTheRunInterfaceFixture}, which only
 * {@link PolicyFilesOfTheRunTest} searches.
 */
interface PolicyFilesOfTheRunSuperInterfaceFixture {

	/** A default test naming its own policy. */
	@Test
	@Policy("interface-fixture/InheritedPolicy.yaml")
	default void inherited() {
	}
}
