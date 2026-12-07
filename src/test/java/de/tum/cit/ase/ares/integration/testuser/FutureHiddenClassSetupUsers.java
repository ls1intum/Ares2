package de.tum.cit.ase.ares.integration.testuser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;

import de.tum.cit.ase.ares.api.ActivateHiddenBefore;
import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;

/**
 * Hidden test classes with their own shared setup and teardown, so a test can
 * see which shared phases ran before and after the deadline.
 */
public final class FutureHiddenClassSetupUsers {

	/** The phases that ran, in order. */
	public static final List<String> PHASES = Collections.synchronizedList(new ArrayList<>());

	/** Prevents construction of this fixture holder. */
	private FutureHiddenClassSetupUsers() {
	}

	/** A hidden class before its deadline, with static shared phases. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class StaticPhases {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the body. */
		@Test
		void hiddenBody() {
			PHASES.add("body");
		}
	}

	/** A hidden class before its deadline, sharing one test instance. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	@TestInstance(Lifecycle.PER_CLASS)
	public static class SharedInstance {

		/** Records that the shared instance was built. */
		public SharedInstance() {
			PHASES.add("constructor");
		}

		/** Records the shared setup. */
		@BeforeAll
		void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the body. */
		@Test
		void hiddenBody() {
			PHASES.add("body");
		}
	}

	/** A hidden class before its deadline whose nested class is hidden too. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class HiddenNested {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the body. */
		@Test
		void hiddenBody() {
			PHASES.add("body");
		}

		/**
		 * A nested class whose test is hidden as well, with its own deadline, since the
		 * deadline of an enclosing class does not reach it.
		 */
		@Nested
		@Deadline("2999-01-01 00:00 UTC")
		class Inner {

			/** Records the nested body. */
			@Test
			void innerBody() {
				PHASES.add("innerBody");
			}
		}
	}

	/** The same hidden class inside its early-run window, so every phase runs. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@ActivateHiddenBefore("2998-01-01 00:00 UTC")
	@Policy(activated = false)
	@TestInstance(Lifecycle.PER_CLASS)
	public static class EarlyRun {

		/** Records that the shared instance was built. */
		public EarlyRun() {
			PHASES.add("constructor");
		}

		/** Records the shared setup. */
		@BeforeAll
		void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the body. */
		@Test
		void earlyBody() {
			PHASES.add("body");
		}
	}

	/**
	 * A hidden class before its deadline with one hidden test whose own deadline
	 * has passed, so the shared phases run for that test.
	 */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class OneTestDue {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the body of the test whose deadline has passed. */
		@Test
		@Deadline("2000-01-01 00:00 UTC")
		void dueBody() {
			PHASES.add("dueBody");
		}

		/** Records the body of the test still held back. */
		@Test
		void laterBody() {
			PHASES.add("laterBody");
		}
	}

	/**
	 * A hidden class with one hidden test before its deadline and one public test,
	 * so the shared phases run for that public test.
	 */
	@Hidden
	@Policy(activated = false)
	public static class WithPublicCase {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the hidden body. */
		@Test
		@Deadline("2999-01-01 00:00 UTC")
		void hiddenBody() {
			PHASES.add("hiddenBody");
		}

		/** Records the public body. */
		@PublicTest
		void publicBody() {
			PHASES.add("publicBody");
		}
	}

	/**
	 * A hidden class with one hidden test before its deadline and public tests that
	 * JUnit never runs, since they are disabled, so no test may run.
	 */
	@Hidden
	@Policy(activated = false)
	public static class WithDisabledPublicCase {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the hidden body. */
		@Test
		@Deadline("2999-01-01 00:00 UTC")
		void hiddenBody() {
			PHASES.add("hiddenBody");
		}

		/** Records the public body, which JUnit never runs. */
		@PublicTest
		@Disabled
		void publicBody() {
			PHASES.add("publicBody");
		}

		/** A disabled nested class whose public test JUnit never runs. */
		@Nested
		@Disabled
		class DisabledInner {

			/** Records the nested public body, which JUnit never runs. */
			@PublicTest
			void innerPublicBody() {
				PHASES.add("innerPublicBody");
			}
		}
	}

	/**
	 * A hidden class whose nested class has plain JUnit tests, hidden only through
	 * this class, with the nested class's own deadline and shared phases.
	 */
	@Hidden
	@Policy(activated = false)
	public static class HiddenByEnclosingClass {

		/** A nested class sharing one instance, hidden by its enclosing class. */
		@Nested
		@Deadline("2999-01-01 00:00 UTC")
		@TestInstance(Lifecycle.PER_CLASS)
		class Inner {

			/** Records that the shared instance was built. */
			Inner() {
				PHASES.add("constructor");
			}

			/** Records the shared setup. */
			@BeforeAll
			void beforeAll() {
				PHASES.add("beforeAll");
			}

			/** Records the shared teardown. */
			@AfterAll
			void afterAll() {
				PHASES.add("afterAll");
			}

			/** Records the body. */
			@Test
			void innerBody() {
				PHASES.add("innerBody");
			}
		}
	}

	/** A hidden class before its deadline whose every test is disabled. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class AllDisabled {

		/** Records the shared setup. */
		@BeforeAll
		static void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the body, which JUnit never runs. */
		@Test
		@Disabled
		void disabledBody() {
			PHASES.add("disabledBody");
		}
	}

	/** The same class sharing one instance. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	@TestInstance(Lifecycle.PER_CLASS)
	public static class AllDisabledSharedInstance {

		/** Records that the shared instance was built. */
		public AllDisabledSharedInstance() {
			PHASES.add("constructor");
		}

		/** Records the shared setup. */
		@BeforeAll
		void beforeAll() {
			PHASES.add("beforeAll");
		}

		/** Records the body, which JUnit never runs. */
		@Test
		@Disabled
		void disabledBody() {
			PHASES.add("disabledBody");
		}
	}
}
