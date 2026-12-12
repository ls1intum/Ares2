package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;

/**
 * Checks that hidden-test scheduling reads its time from the replaceable clock.
 */
class SchedulingClockTest {

	/** Holds the method the test context points at. */
	static class Fixtures {
		/** A hidden test whose deadline is the start of 2500. */
		@Deadline("2500-01-01 00:00 UTC")
		void hidden() {
		}
	}

	/** Puts the system clock back. */
	@AfterEach
	void resetTheClock() {
		SchedulingClockFixture.reset();
	}

	/**
	 * A hidden test is refused while the clock is before its deadline and allowed
	 * once the clock is past it.
	 *
	 * @throws Exception if the fixture method is missing.
	 */
	@Test
	void theCheckFollowsTheClock() throws Exception {
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "hidden", TestType.HIDDEN); //$NON-NLS-1$
		SchedulingClockFixture.use(Clock.fixed(Instant.parse("2499-12-31T23:00:00Z"), ZoneOffset.UTC)); //$NON-NLS-1$

		assertThatThrownBy(() -> TestGuardUtils.checkForHidden(hidden)).isInstanceOf(SecurityException.class);

		SchedulingClockFixture.use(Clock.fixed(Instant.parse("2500-01-01T01:00:00Z"), ZoneOffset.UTC)); //$NON-NLS-1$

		assertThatCode(() -> TestGuardUtils.checkForHidden(hidden)).doesNotThrowAnyException();
	}
}
