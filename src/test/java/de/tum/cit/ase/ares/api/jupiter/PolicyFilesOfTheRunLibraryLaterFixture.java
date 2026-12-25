package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A test class that inherits from {@link PolicyFilesOfTheRunLibraryFixture},
 * which only {@link PolicyFilesOfTheRunTest} searches.
 */
class PolicyFilesOfTheRunLibraryLaterFixture extends PolicyFilesOfTheRunLibraryFixture {

	/** A test naming its own policy. */
	@Test
	@Policy("library-fixture/LaterPolicy.yaml")
	void later() {
	}
}
