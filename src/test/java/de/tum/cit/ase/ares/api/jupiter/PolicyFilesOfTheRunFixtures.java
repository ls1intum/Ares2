package de.tum.cit.ase.ares.api.jupiter;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * Test classes that only {@link PolicyFilesOfTheRunTest} discovers or searches.
 * They live apart from that test, so the run that executes it does not already
 * know their policies.
 */
final class PolicyFilesOfTheRunFixtures {

	/** Not instantiable, as it only holds the fixture classes. */
	private PolicyFilesOfTheRunFixtures() {
	}

	/** A test class discovered only by the first test, naming three policies. */
	@Policy("plan-fixture/ClassPolicy.yaml")
	static class PlanFixture {

		/** A test naming its own policy. */
		@Test
		@Policy("plan-fixture/MethodPolicy.yaml")
		void method() {
		}

		/** A nested class naming its own policy. */
		@Nested
		class Inner {

			/** A test naming its own policy. */
			@Test
			@Policy("plan-fixture/NestedPolicy.yaml")
			void nested() {
			}
		}
	}

	/** A class whose outer class names a policy, searched from the inner one. */
	static class ClassFixture {

		/** A test of the outer class naming its own policy. */
		@Test
		@Policy("class-fixture/OuterPolicy.yaml")
		void outer() {
		}

		/** The inner class the running test belongs to. */
		static class Inner {
		}
	}

	/** A class only a policy lists, naming its own policy. */
	static class ListedFixture {

		/** A test naming its own policy. */
		@Test
		@Policy("listed-fixture/ListedPolicy.yaml")
		void listed() {
		}
	}
}
