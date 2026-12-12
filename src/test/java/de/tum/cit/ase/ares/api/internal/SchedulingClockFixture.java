package de.tum.cit.ase.ares.api.internal;

import java.time.Clock;

/**
 * Lets Ares's own tests outside this package move the clock hidden tests are
 * scheduled by, and put the system clock back.
 */
public final class SchedulingClockFixture {

	/** Prevents construction of this holder. */
	private SchedulingClockFixture() {
	}

	/**
	 * Makes hidden-test scheduling use the given clock.
	 *
	 * @param clock the clock.
	 */
	public static void use(Clock clock) {
		TestGuardUtils.useClock(clock);
	}

	/** Makes hidden-test scheduling use the system clock again. */
	public static void reset() {
		TestGuardUtils.useClock(Clock.systemDefaultZone());
	}
}
