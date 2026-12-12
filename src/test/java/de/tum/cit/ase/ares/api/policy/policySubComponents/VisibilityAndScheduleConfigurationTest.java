package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;

import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks the policy's hidden-test category: its required deadline and
 * visibility switch, the time zone it insists on, which visibility it gives a
 * test, and that it refuses values and entries it could not apply, including
 * dates the generated settings cannot store.
 */
class VisibilityAndScheduleConfigurationTest {

	/** A valid deadline. */
	private static final String DEADLINE = "2026-12-24 23:59 Europe/Berlin";

	/** The last whole minute the generated settings can store as milliseconds. */
	private static final String LATEST_STORABLE_DEADLINE = "+292278994-08-17 07:12 UTC";

	/** The default locale before the test, restored afterwards. */
	private Locale defaultLocale;

	/** The display locale before the test, restored afterwards. */
	private Locale displayLocale;

	/** The format locale before the test, restored afterwards. */
	private Locale formatLocale;

	/**
	 * Shows messages in English, so the English assertions hold on any machine. It
	 * sets the default locale too: English texts have no bundle of their own, so a
	 * German default would otherwise be found before them.
	 */
	@BeforeEach
	void showMessagesInEnglish() {
		defaultLocale = Locale.getDefault();
		displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
		formatLocale = Locale.getDefault(Locale.Category.FORMAT);
		Locale.setDefault(Locale.ENGLISH);
	}

	/** Restores the locales the test found. */
	@AfterEach
	void restoreTheLocales() {
		Locale.setDefault(defaultLocale);
		Locale.setDefault(Locale.Category.DISPLAY, displayLocale);
		Locale.setDefault(Locale.Category.FORMAT, formatLocale);
	}

	/**
	 * The deadline and the switch alone give the deadline, no extension, no date
	 * and no lists.
	 */
	@Test
	void theRequiredFieldsAloneAreEnough() {
		VisibilityAndScheduleConfiguration configuration = base().build();

		assertThat(configuration.effectiveDeadline())
				.isEqualTo(ZonedDateTime.parse("2026-12-24T23:59+01:00[Europe/Berlin]"));
		assertThat(configuration.extension()).isEmpty();
		assertThat(configuration.alwaysRunBefore()).isEmpty();
		assertThat(configuration.theFollowingTestsAreHidden()).isEmpty();
		assertThat(configuration.theFollowingTestsArePublic()).isEmpty();
	}

	/** A missing visibility switch is refused, naming it, in English and German. */
	@Test
	void aMissingUnlistedSwitchIsRefused() {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Ares Security Error")
				.hasMessageContaining("testsNotListedHereAreHidden");
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

			assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE).build())
					.hasMessageStartingWith("Ares Sicherheitsfehler")
					.hasMessageContaining("testsNotListedHereAreHidden");
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}

	/** The extension is added to the deadline. */
	@Test
	void theExtensionIsAddedToTheDeadline() {
		VisibilityAndScheduleConfiguration configuration = base().theDeadlineIsExtendedBy("36 HOURS").build();

		assertThat(configuration.extension()).contains(Duration.ofHours(36));
		assertThat(configuration.effectiveDeadline())
				.isEqualTo(ZonedDateTime.parse("2026-12-26T11:59+01:00[Europe/Berlin]"));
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
	 * A local time the clocks skip or repeat in its zone is refused, naming the
	 * field and asking for an offset.
	 *
	 * @param value the date.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "2026-03-29 02:30 Europe/Berlin", "2026-10-25 02:30 Europe/Berlin" })
	void aTimeTheClocksSkipOrRepeatIsRefused(String value) {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(value)
				.testsNotListedHereAreHidden(false).build()).isInstanceOf(IllegalArgumentException.class)
						.hasMessageContaining("theDeadlineIs").hasMessageContaining("UTC offset");
		assertThatThrownBy(() -> base().theHiddenTestsAreRunBefore(value).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theHiddenTestsAreRunBefore");
	}

	/**
	 * The same times given with an offset, and the hours next to a clock change,
	 * are accepted.
	 *
	 * @param value the date.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "2026-03-29 02:30 +01:00", "2026-10-25 02:30 +02:00", "2026-03-29 03:30 Europe/Berlin",
			"2026-10-25 03:30 Europe/Berlin" })
	void aTimeWithASingleOffsetIsAccepted(String value) {
		assertThat(VisibilityAndScheduleConfiguration.builder().theDeadlineIs(value).testsNotListedHereAreHidden(false)
				.build().effectiveDeadline()).isEqualTo(TestGuardUtils.parseDeadline(value));
	}

	/** A missing or blank deadline is refused. */
	@Test
	void aMissingDeadlineIsRefused() {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theDeadlineIs");
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(" ").build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theDeadlineIs");
	}

	/**
	 * A date without a time zone is refused, naming the field.
	 *
	 * @param value a date without a zone.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "2026-12-24 23:59", "2026-12-24T23:59", "2026-12-24 23:59 nowhere/at-all" })
	void aDateWithoutAZoneIsRefused(String value) {
		assertThatThrownBy(() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs(value).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theDeadlineIs");
		assertThatThrownBy(() -> base().theHiddenTestsAreRunBefore(value).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theHiddenTestsAreRunBefore");
	}

	/**
	 * The refusal is localised: in German it is the German text, naming the field.
	 */
	@Test
	void theRefusalIsLocalisedInGerman() {
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

			assertThatThrownBy(
					() -> VisibilityAndScheduleConfiguration.builder().theDeadlineIs("2026-12-24 23:59").build())
							.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining("Zeitzone")
							.hasMessageContaining("theDeadlineIs");
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}

	/**
	 * The {@code @ExtendedDeadline} annotation keeps its own format: {@code 1d 12h}
	 * still extends by 36 hours, and the policy's {@code 36 HOURS} is refused
	 * there.
	 */
	@Test
	void theAnnotationKeepsItsOwnFormat() {
		assertThat(TestGuardUtils.parseDuration("1d 12h")).isEqualTo(Duration.ofHours(36));
		assertThatThrownBy(() -> TestGuardUtils.parseDuration("36 HOURS")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("test_guard.invalid_extended_deadline_format", "36 HOURS"));
	}

	/**
	 * A malformed value is refused, naming its field.
	 *
	 * @param field the field.
	 * @param value the malformed value.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "theDeadlineIs|2026-13-45 23:59 UTC", "theDeadlineIs|tomorrow UTC",
			"theDeadlineIsExtendedBy|soon", "theDeadlineIsExtendedBy|0 DAYS", "theDeadlineIsExtendedBy|1d 12h",
			"theDeadlineIsExtendedBy|36 hours", "theHiddenTestsAreRunBefore|yesterday UTC" })
	void aMalformedValueIsRefused(String field, String value) {
		VisibilityAndScheduleConfiguration.Builder builder = base();
		switch (field) {
		case "theDeadlineIs" -> builder.theDeadlineIs(value);
		case "theDeadlineIsExtendedBy" -> builder.theDeadlineIsExtendedBy(value);
		default -> builder.theHiddenTestsAreRunBefore(value);
		}

		assertThatThrownBy(builder::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(field);
	}

	/**
	 * A malformed entry in either list is refused, naming the list and the entry.
	 *
	 * @param entry the malformed entry.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "org.example.PenguinTest#", "#name", "org example.PenguinTest", "org..PenguinTest",
			"org.example.PenguinTest#a#b" })
	void aMalformedEntryIsRefused(String entry) {
		assertThatThrownBy(() -> base().hiddenTests(entry).build()).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining(entry).hasMessageContaining("theFollowingTestsAreHidden");
		assertThatThrownBy(() -> base().publicTests(entry).build()).isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining(entry).hasMessageContaining("theFollowingTestsArePublic");
	}

	/** An entry in both lists is refused, naming it, in English and German. */
	@Test
	void anEntryInBothListsIsRefused() {
		String entry = Other.class.getCanonicalName();
		assertThatThrownBy(() -> base().hiddenTests(entry).publicTests(entry).build())
				.isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("Ares Security Error")
				.hasMessageContaining(entry);
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

			assertThatThrownBy(() -> base().hiddenTests(entry).publicTests(entry).build())
					.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining(entry);
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}

	/**
	 * A class entry covers the class and its nested classes; a method entry its
	 * method; an unlisted test is untyped while unlisted tests are not hidden.
	 */
	@Test
	void entriesCoverTheirClassesAndMethods() {
		VisibilityAndScheduleConfiguration configuration = base()
				.hiddenTests(Outer.class.getCanonicalName(), Other.class.getCanonicalName() + "#listed").build();

		assertThat(configuration.visibilityOf(Outer.class, Optional.empty())).contains(TestType.HIDDEN);
		assertThat(configuration.visibilityOf(Outer.Inner.class, Optional.of("any"))).contains(TestType.HIDDEN);
		assertThat(configuration.visibilityOf(Other.class, Optional.of("listed"))).contains(TestType.HIDDEN);
		assertThat(configuration.visibilityOf(Other.class, Optional.of("unlisted"))).isEmpty();
		assertThat(configuration.visibilityOf(Other.class, Optional.empty())).isEmpty();
	}

	/**
	 * Under {@code testsNotListedHereAreHidden: true} an unlisted test is hidden.
	 */
	@Test
	void testsNotListedHereAreHiddenWhenTheSwitchSaysSo() {
		VisibilityAndScheduleConfiguration configuration = base().testsNotListedHereAreHidden(true).build();

		assertThat(configuration.visibilityOf(Other.class, Optional.of("any"))).contains(TestType.HIDDEN);
	}

	/**
	 * The nearer entry wins: a method entry over its class entry, in either
	 * direction.
	 */
	@Test
	void aMethodEntryWinsOverItsClassEntry() {
		String other = Other.class.getCanonicalName();
		VisibilityAndScheduleConfiguration publicMethod = base().hiddenTests(other).publicTests(other + "#shown")
				.build();
		VisibilityAndScheduleConfiguration hiddenMethod = base().testsNotListedHereAreHidden(true).publicTests(other)
				.hiddenTests(other + "#secret").build();

		assertThat(publicMethod.visibilityOf(Other.class, Optional.of("shown"))).contains(TestType.PUBLIC);
		assertThat(publicMethod.visibilityOf(Other.class, Optional.of("rest"))).contains(TestType.HIDDEN);
		assertThat(hiddenMethod.visibilityOf(Other.class, Optional.of("secret"))).contains(TestType.HIDDEN);
		assertThat(hiddenMethod.visibilityOf(Other.class, Optional.of("rest"))).contains(TestType.PUBLIC);
	}

	/**
	 * A method entry naming the class that declares an inherited test covers the
	 * subclass's run of it, and the subclass's own method entry wins over it.
	 */
	@Test
	void aMethodEntryOnTheDeclaringClassCoversAnInheritedTest() {
		String base = Base.class.getCanonicalName();
		VisibilityAndScheduleConfiguration inherited = base().hiddenTests(base + "#check").build();
		VisibilityAndScheduleConfiguration nearer = base().hiddenTests(base + "#check")
				.publicTests(Derived.class.getCanonicalName() + "#check").build();

		assertThat(inherited.visibilityOf(Derived.class, Optional.of("check"))).contains(TestType.HIDDEN);
		assertThat(inherited.visibilityOf(Derived.class, Optional.of("other"))).isEmpty();
		assertThat(nearer.visibilityOf(Derived.class, Optional.of("check"))).contains(TestType.PUBLIC);
	}

	/**
	 * An entry on a superclass method does not reach a subclass that overrides it,
	 * so the override falls to the unlisted switch, while a subclass that only
	 * inherits the method keeps the entry.
	 */
	@Test
	void aMethodEntryDoesNotReachAnOverride() {
		String declared = Declaring.class.getCanonicalName() + "#check";
		VisibilityAndScheduleConfiguration unlistedHidden = VisibilityAndScheduleConfiguration.builder()
				.theDeadlineIs(DEADLINE).testsNotListedHereAreHidden(true).publicTests(declared).build();
		VisibilityAndScheduleConfiguration unlistedUntyped = base().publicTests(declared).build();

		assertThat(unlistedHidden.visibilityOf(Inheriting.class, Optional.of("check"))).contains(TestType.PUBLIC);
		assertThat(unlistedHidden.visibilityOf(Overriding.class, Optional.of("check"))).contains(TestType.HIDDEN);
		assertThat(unlistedHidden.visibilityOf(BelowOverriding.class, Optional.of("check"))).contains(TestType.HIDDEN);
		assertThat(unlistedUntyped.visibilityOf(Overriding.class, Optional.of("check"))).isEmpty();
	}

	/** A nested class entry wins over its enclosing class entry. */
	@Test
	void aNestedClassEntryWinsOverItsEnclosingClass() {
		VisibilityAndScheduleConfiguration configuration = base().hiddenTests(Outer.class.getCanonicalName())
				.publicTests(Outer.Inner.class.getCanonicalName()).build();

		assertThat(configuration.visibilityOf(Outer.Inner.class, Optional.of("any"))).contains(TestType.PUBLIC);
		assertThat(configuration.visibilityOf(Outer.class, Optional.of("any"))).contains(TestType.HIDDEN);
	}

	/**
	 * A method entry of an enclosing class does not reach a nested class's method.
	 */
	@Test
	void anEnclosingClassMethodEntryDoesNotReachANestedClass() {
		VisibilityAndScheduleConfiguration configuration = base().hiddenTests(Outer.class.getCanonicalName() + "#same")
				.build();

		assertThat(configuration.visibilityOf(Outer.Inner.class, Optional.of("same"))).isEmpty();
		assertThat(configuration.visibilityOf(Outer.class, Optional.of("same"))).contains(TestType.HIDDEN);
	}

	/**
	 * A class named like a generated one gets no exemption: with unlisted tests
	 * hidden, it is hidden like any other unlisted class, since student code could
	 * choose that name.
	 */
	@Test
	void aClassInTheGeneratedPackageGetsNoExemption() {
		VisibilityAndScheduleConfiguration configuration = base().testsNotListedHereAreHidden(true).build();

		assertThat(configuration.visibilityOf(classNamed("de.tum.cit.ase.ares.generated.SomeSentinelTest"),
				Optional.of("check"))).contains(TestType.HIDDEN);
		assertThat(configuration.visibilityOf(classNamed("org.example.SomeSentinelTest"), Optional.of("check")))
				.contains(TestType.HIDDEN);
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
	 * A builder with the required deadline and unlisted tests not hidden.
	 *
	 * @return the builder
	 */
	private static VisibilityAndScheduleConfiguration.Builder base() {
		return VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE).testsNotListedHereAreHidden(false);
	}

	/**
	 * An empty class of the given name, defined in its own class loader.
	 *
	 * @param name the fully qualified name.
	 * @return the class
	 */
	private static Class<?> classNamed(String name) {
		return new ByteBuddy().subclass(Object.class).name(name).make()
				.load(VisibilityAndScheduleConfigurationTest.class.getClassLoader(),
						ClassLoadingStrategy.Default.WRAPPER)
				.getLoaded();
	}

	/** A listed fixture class with a nested class. */
	static class Outer {
		/** A nested class of the listed one. */
		static class Inner {
		}
	}

	/** A fixture class one of whose methods is listed. */
	static class Other {
	}

	/** A fixture class that declares a test its subclass inherits. */
	static class Base {
	}

	/** A fixture class inheriting the tests of {@link Base}. */
	static class Derived extends Base {
	}

	/** A fixture class declaring a test method. */
	static class Declaring {
		/** Read reflectively. */
		void check() {
		}
	}

	/** A fixture class inheriting {@link Declaring}'s test unchanged. */
	static class Inheriting extends Declaring {
	}

	/** A fixture class overriding {@link Declaring}'s test. */
	static class Overriding extends Declaring {
		/** Read reflectively. */
		@Override
		void check() {
		}
	}

	/** A fixture class inheriting the override of {@link Overriding}. */
	static class BelowOverriding extends Overriding {
	}
}
