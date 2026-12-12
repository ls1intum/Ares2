package de.tum.cit.ase.ares.integration.testuser;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

import de.tum.cit.ase.ares.api.ActivateHiddenBefore;
import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.internal.SchedulingClockFixture;
import de.tum.cit.ase.ares.api.jupiter.Hidden;

/**
 * Hidden test classes run with a moved scheduling clock: it starts at
 * {@link #START} and jumps to {@link #LATER} after the first test, past both
 * the early-run date and the deadline the classes use.
 */
public final class ClockedHiddenClassUsers {

	/** Where the clock starts. */
	public static final Instant START = Instant.parse("2500-01-01T00:00:00Z");

	/** Where the clock jumps after the first test. */
	public static final Instant LATER = Instant.parse("2550-01-01T00:00:00Z");

	/** The date between them, used as an early-run date or a deadline. */
	public static final String BETWEEN = "2500-06-01 00:00 UTC";

	/** The deadline of the class refused at the start. */
	public static final String DEADLINE = BETWEEN;

	/** The phases that ran, in order. */
	public static final List<String> PHASES = Collections.synchronizedList(new ArrayList<>());

	/** Prevents construction of this fixture holder. */
	private ClockedHiddenClassUsers() {
	}

	/**
	 * Moves the scheduling clock to {@link #LATER} once the first test has a
	 * result, also when that test failed before its instance was built.
	 */
	public static final class MoveClockAfterFirstTest implements TestWatcher {

		/** Whether the clock has been moved for the current class. */
		private final AtomicBoolean moved = new AtomicBoolean();

		/**
		 * Moves the clock after a passed test.
		 *
		 * @param context the test's context.
		 */
		@Override
		public void testSuccessful(ExtensionContext context) {
			moveOnce();
		}

		/**
		 * Moves the clock after a failed test.
		 *
		 * @param context the test's context.
		 * @param cause   the failure.
		 */
		@Override
		public void testFailed(ExtensionContext context, Throwable cause) {
			moveOnce();
		}

		/** Moves the clock, the first time only. */
		private void moveOnce() {
			if (moved.compareAndSet(false, true)) {
				SchedulingClockFixture.use(Clock.fixed(LATER, ZoneOffset.UTC));
			}
		}
	}

	/** Admitted inside its early-run window, which closes after the first test. */
	@Hidden
	@Deadline("2600-01-01 00:00 UTC")
	@ActivateHiddenBefore(BETWEEN)
	@Policy(activated = false)
	@ExtendWith(MoveClockAfterFirstTest.class)
	@TestMethodOrder(MethodName.class)
	public static class ClosingWindow {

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

		/** Records the first test. */
		@Test
		void a() {
			PHASES.add("first");
		}

		/** Records the second test. */
		@Test
		void b() {
			PHASES.add("second");
		}
	}

	/** The same class without shared setup, so its first test decides. */
	@Hidden
	@Deadline("2600-01-01 00:00 UTC")
	@ActivateHiddenBefore(BETWEEN)
	@Policy(activated = false)
	@ExtendWith(MoveClockAfterFirstTest.class)
	@TestMethodOrder(MethodName.class)
	public static class ClosingWindowWithoutSetup {

		/** Records the shared teardown. */
		@AfterAll
		static void afterAll() {
			PHASES.add("afterAll");
		}

		/** Records the first test. */
		@Test
		void a() {
			PHASES.add("first");
		}

		/** Records the second test. */
		@Test
		void b() {
			PHASES.add("second");
		}
	}

	/** Refused before its deadline, which passes after the first test. */
	@Hidden
	@Deadline(DEADLINE)
	@Policy(activated = false)
	@ExtendWith(MoveClockAfterFirstTest.class)
	@TestMethodOrder(MethodName.class)
	public static class PassingDeadline {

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

		/** Records the first test. */
		@Test
		void a() {
			PHASES.add("first");
		}

		/** Records the second test. */
		@Test
		void b() {
			PHASES.add("second");
		}
	}
}
