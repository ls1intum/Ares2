package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A class naming a policy around a superclass that only
 * {@link PolicyFilesOfTheRunSurroundedLaterFixture} inherits from. The nested
 * test names no policy itself, so Ares takes the one of this class.
 */
@Policy("surrounding-fixture/SurroundingPolicy.yaml")
class PolicyFilesOfTheRunSurroundingFixture {

	/** The superclass inside the class naming the policy. */
	static class Base {

		/** A nested class without a policy of its own. */
		@Nested
		class Inner {

			/** A test without a policy of its own. */
			@Test
			void surrounded() {
			}
		}
	}
}
