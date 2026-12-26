package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A superclass whose nested tests name policies, inherited only by
 * {@link PolicyFilesOfTheRunNestedLaterFixture}, which only
 * {@link PolicyFilesOfTheRunTest} searches.
 */
class PolicyFilesOfTheRunNestedBaseFixture {

	/** A nested class whose test names its own policy. */
	@Nested
	class Inner {

		/** A test naming its own policy. */
		@Test
		@Policy("nested-fixture/NestedPolicy.yaml")
		void nested() {
		}

		/** A class nested one level deeper, whose test names its own policy. */
		@Nested
		class Deeper {

			/** A test naming its own policy. */
			@Test
			@Policy("nested-fixture/DeeperPolicy.yaml")
			void deeper() {
			}
		}
	}
}
