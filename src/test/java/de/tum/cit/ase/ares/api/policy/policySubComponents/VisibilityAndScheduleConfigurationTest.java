package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.internal.TestGuardUtils;

/**
 * Checks that the policy's hidden-test category refuses an early-run date that
 * does not come before the deadline, and accepts one that does, and that it
 * refuses dates the generated settings cannot store.
 */
class VisibilityAndScheduleConfigurationTest {

	/** A valid deadline. */
	private static final String DEADLINE = "2026-12-24 23:59 Europe/Berlin";

	/** The last whole minute the generated settings can store as milliseconds. */
	private static final String LATEST_STORABLE_DEADLINE = "+292278994-08-17 07:12 UTC";

	/** The display locale before the test, restored afterwards. */
	private Locale displayLocale;

	/** Shows messages in English, so the English assertions hold on any machine. */
	@BeforeEach
	void showMessagesInEnglish() {
		displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
		Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
	}

	/** Restores the display locale the test found. */
	@AfterEach
	void restoreTheDisplayLocale() {
		Locale.setDefault(Locale.Category.DISPLAY, displayLocale);
	}

	/**
	 * An early-run date on or after the deadline is refused, naming both fields, in
	 * English and German, since hidden tests would then run at nearly every moment.
	 *
	 * @param value the early-run date.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "2027-12-24 23:59 Europe/Berlin", "2026-12-24 23:59 Europe/Berlin",
			"2026-12-24 22:59 UTC" })
	void anEarlyRunDateNotBeforeTheDeadlineIsRefused(String value) {
		assertThatThrownBy(() -> base().theHiddenTestsAreRunBefore(value).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Ares Security Error")
				.hasMessageContaining("theHiddenTestsAreRunBefore").hasMessageContaining("theDeadlineIs");
		Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

		assertThatThrownBy(() -> base().theHiddenTestsAreRunBefore(value).build())
				.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining("theHiddenTestsAreRunBefore")
				.hasMessageContaining("theDeadlineIs");
	}

	/**
	 * An early-run date before the deadline is accepted, also one minute before it
	 * and one before the deadline but within its extension's reach.
	 *
	 * @param value the early-run date.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "2026-11-01 00:00 Europe/Berlin", "2026-12-24 23:58 Europe/Berlin",
			"2026-12-24 22:58 UTC" })
	void anEarlyRunDateBeforeTheDeadlineIsAccepted(String value) {
		VisibilityAndScheduleConfiguration configuration = base().theDeadlineIsExtendedBy("1 DAYS")
				.theHiddenTestsAreRunBefore(value).build();

		assertThat(configuration.alwaysRunBefore()).contains(TestGuardUtils.parseDeadline(value));
	}

	/**
	 * A deadline or early-run date beyond what the generated settings store as
	 * milliseconds is refused, naming the field, before anything is generated.
	 *
	 * @param value the date.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "+999999999-12-31 23:59 UTC", "+292278994-08-17 07:13 UTC" })
	void aDeadlineTheSettingsCannotStoreIsRefused(String value) {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(value)
				.testsNotListedHereAreHidden(false).build()).isInstanceOf(IllegalArgumentException.class)
						.hasMessageContaining("theDeadlineIs").hasMessageContaining(value);
	}

	/**
	 * An early-run date before the earliest storable moment is refused, naming its
	 * field.
	 */
	@Test
	void anEarlyRunDateTheSettingsCannotStoreIsRefused() {
		assertThatThrownBy(() -> base().theHiddenTestsAreRunBefore("-292275055-05-16 16:47 UTC").build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theHiddenTestsAreRunBefore");
	}

	/**
	 * An extension that carries the deadline past the latest storable moment is
	 * refused.
	 */
	@Test
	void anExtensionBeyondTheStorableRangeIsRefused() {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(LATEST_STORABLE_DEADLINE)
				.theDeadlineIsExtendedBy("1 DAYS").testsNotListedHereAreHidden(false).build())
						.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theDeadlineIsExtendedBy");
	}

	/** The latest storable deadline is still accepted and stored. */
	@Test
	void theLatestStorableDeadlineIsAccepted() {
		VisibilityAndScheduleConfiguration configuration = VisibilityAndScheduleConfiguration.builder()
				.theDeadlineIs(LATEST_STORABLE_DEADLINE).testsNotListedHereAreHidden(false).build();

		assertThat(configuration.effectiveDeadline().toInstant().toEpochMilli()).isPositive();
	}

	/**
	 * A configuration with only the required fields.
	 *
	 * @return the builder.
	 */
	private static VisibilityAndScheduleConfiguration.Builder base() {
		return VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE).testsNotListedHereAreHidden(false);
	}
}
