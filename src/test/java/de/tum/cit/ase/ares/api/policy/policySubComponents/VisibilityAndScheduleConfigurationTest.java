package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.internal.TestGuardUtils;

/**
 * Checks that the policy's hidden-test category refuses an early-run date that
 * does not come before the deadline, and accepts one that does.
 */
class VisibilityAndScheduleConfigurationTest {

	/** A valid deadline. */
	private static final String DEADLINE = "2026-12-24 23:59 Europe/Berlin";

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
	 * A configuration with only the required fields.
	 *
	 * @return the builder.
	 */
	private static VisibilityAndScheduleConfiguration.Builder base() {
		return VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE).testsNotListedHereAreHidden(false);
	}
}
