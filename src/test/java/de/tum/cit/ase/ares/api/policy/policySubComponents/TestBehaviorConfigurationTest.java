package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;

/**
 * Checks the behavioural wrapper and the literal constants a precompile run
 * generates from each of its four categories.
 */
class TestBehaviorConfigurationTest {

	/** The released no-argument constructor still creates an empty setting. */
	@Test
	void noArgumentConstructorPreservesCompatibility() {
		TestBehaviorConfiguration configuration = new TestBehaviorConfiguration();
		assertThat(configuration.regardingTheStrictTimeoutForTheTestCases()).isNull();
		assertThat(configuration.regardingTheOutputOfTheTestCases()).isNull();
		assertThat(configuration.regardingTheFailureFeedbackForTheTestCases()).isNull();
		assertThat(configuration.regardingTheVisibilityAndScheduleOfTheTestCases()).isNull();
		assertThat(configuration.literalFieldAssignments()).isEmpty();
	}

	/** Without a category, the builder holds none and contributes no constant. */
	@Test
	void anEmptyConfigurationContributesNothing() {
		assertThat(TestBehaviorConfiguration.builder().build().literalFieldAssignments()).isEmpty();
	}

	/** The carrier lives outside the sealed Ares packages, in the reserved one. */
	@Test
	void theCarrierLivesInTheGeneratedPackage() {
		assertThat(TestBehaviorConfiguration.GENERATED_CLASS_NAME)
				.isEqualTo("de.tum.cit.ase.ares.generated.GeneratedTestBehaviorSettings");
	}

	/** Durations are written in nanoseconds; a missing grace is written as -1. */
	@Test
	void theStrictTimeoutIsWrittenInNanoseconds() {
		String withGrace = assignments(TestBehaviorConfiguration.builder()
				.regardingTheStrictTimeoutForTheTestCases(StrictTimeoutConfiguration.builder()
						.theStrictTimeoutIs("2 SECONDS").theGracePeriodIs("500 MILLISECONDS").build())
				.build());
		assertThat(withGrace)
				.contains("REGARDING_THE_STRICT_TIMEOUT_THE_STRICT_TIMEOUT_NANOS = " + Duration.ofSeconds(2).toNanos()
						+ "L;")
				.contains("REGARDING_THE_STRICT_TIMEOUT_THE_GRACE_PERIOD_NANOS = " + Duration.ofMillis(500).toNanos()
						+ "L;");
		String withoutGrace = assignments(TestBehaviorConfiguration.builder().regardingTheStrictTimeoutForTheTestCases(
				StrictTimeoutConfiguration.builder().theStrictTimeoutIs("1 MINUTES").build()).build());
		assertThat(withoutGrace).contains("REGARDING_THE_STRICT_TIMEOUT_THE_GRACE_PERIOD_NANOS = -1L;");
	}

	/** An empty output category writes today's defaults. */
	@Test
	void theOutputCategoryWritesItsDefaults() {
		String written = assignments(TestBehaviorConfiguration.builder()
				.regardingTheOutputOfTheTestCases(OutputConfiguration.builder().build()).build());
		assertThat(written).contains("REGARDING_THE_OUTPUT_THE_OUTPUT_IS_MIRRORED = false;")
				.contains("REGARDING_THE_OUTPUT_THE_MAXIMUM_NUMBER_OF_OUTPUT_CHARACTERS = "
						+ de.tum.cit.ase.ares.api.MirrorOutput.DEFAULT_MAX_STD_OUT + "L;");
	}

	/** An empty failure-feedback category writes off, the default text and HIGH. */
	@Test
	void theFailureFeedbackCategoryWritesItsDefaults() {
		String written = assignments(TestBehaviorConfiguration.builder()
				.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder().build()).build());
		assertThat(written).contains("REGARDING_THE_FAILURE_FEEDBACK_ONLY_PRIVILEGED_EXCEPTIONS_ARE_REPORTED = false;")
				.contains("REGARDING_THE_FAILURE_FEEDBACK_THE_FAILURE_MESSAGE_FOR_OTHER_EXCEPTIONS = \"Test failed.\";")
				.contains("REGARDING_THE_FAILURE_FEEDBACK_THE_SECURITY_VIOLATION_FEEDBACK_LEVEL = \"HIGH\";");
	}

	/** A configured failure-feedback category writes its values. */
	@Test
	void theFailureFeedbackCategoryWritesItsValues() {
		String written = assignments(TestBehaviorConfiguration.builder()
				.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder()
						.onlyPrivilegedExceptionsAreReported(true).theFailureMessageForOtherExceptionsIs("Nope.")
						.theSecurityViolationFeedbackLevelIs(SecurityViolationFeedbackLevel.LOW).build())
				.build());
		assertThat(written).contains("ONLY_PRIVILEGED_EXCEPTIONS_ARE_REPORTED = true;")
				.contains("THE_FAILURE_MESSAGE_FOR_OTHER_EXCEPTIONS = \"Nope.\";")
				.contains("THE_SECURITY_VIOLATION_FEEDBACK_LEVEL = \"LOW\";");
	}

	/**
	 * The extension is folded into the deadline, also in its text for messages, and
	 * the switch is written as given; the test-name lists stay out of the settings
	 * class, whose fields any test can read.
	 */
	@Test
	void theVisibilityCategoryWritesItsValues() {
		String written = assignments(TestBehaviorConfiguration.builder()
				.regardingTheVisibilityAndScheduleOfTheTestCases(VisibilityAndScheduleConfiguration.builder()
						.theDeadlineIs("2000-01-01 00:00 UTC").theDeadlineIsExtendedBy("1 DAYS")
						.theHiddenTestsAreRunBefore("1990-01-01 00:00 UTC").testsNotListedHereAreHidden(true)
						.hiddenTests("org.example.A", "org.example.B#m").publicTests("org.example.C").build())
				.build());
		assertThat(written)
				.contains("REGARDING_THE_VISIBILITY_AND_SCHEDULE_THE_DEADLINE = "
						+ ZonedDateTime.parse("2000-01-02T00:00Z").toInstant().toEpochMilli() + "L;")
				.contains("REGARDING_THE_VISIBILITY_AND_SCHEDULE_THE_DEADLINE_TEXT = \"2000-01-02 00:00 UTC\";")
				.contains("REGARDING_THE_VISIBILITY_AND_SCHEDULE_THE_HIDDEN_TESTS_ARE_RUN_BEFORE = "
						+ ZonedDateTime.parse("1990-01-01T00:00Z").toInstant().toEpochMilli() + "L;")
				.contains("TESTS_NOT_LISTED_HERE_ARE_HIDDEN = true;").doesNotContain("THE_FOLLOWING_TESTS_ARE")
				.doesNotContain("org.example.A").doesNotContain("org.example.C");
	}

	/**
	 * A hidden list too long for one Java string literal still compiles, and the
	 * expression holds every entry in order.
	 *
	 * @param folder where the generated class is written and compiled.
	 * @throws Exception if writing, compiling or loading fails
	 */
	@Test
	void aLongHiddenListStillCompiles(@TempDir Path folder) throws Exception {
		List<String> hidden = IntStream.range(0, 4000)
				.mapToObj(i -> "org.example.longlist.SomeRatherLongTestClassName" + i + "#method").toList();
		String literal = TestBehaviorConfiguration.listLiteral(hidden);
		assertThat(literal).startsWith("String.join(");
		assertThat(String.join("\n", hidden)).hasSizeGreaterThan(65_535);
		Object field = compileAndRead(folder, "public static final String LIST = " + literal + ";", "LIST");
		assertThat(List.of(((String) field).split("\n"))).containsExactlyElementsOf(hidden);
	}

	/**
	 * Compiles the assignments into a class and reads one of its fields.
	 *
	 * @param folder      where the class is written and compiled.
	 * @param assignments the field assignments.
	 * @param fieldName   the field to read.
	 * @return the field's value
	 * @throws Exception if writing, compiling or loading fails
	 */
	private static Object compileAndRead(Path folder, String assignments, String fieldName) throws Exception {
		Path source = Files.writeString(folder.resolve("LongSettings.java"),
				"public final class LongSettings {" + System.lineSeparator() + assignments + "}");
		Path output = Files.createDirectories(folder.resolve("classes"));
		de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns.compile(output, List.of(), source);
		try (URLClassLoader loader = new URLClassLoader(
				de.tum.cit.ase.ares.testutilities.GeneratedCodeRuns.classPath(List.of(output)), null)) {
			return loader.loadClass("LongSettings").getField(fieldName).get(null);
		}
	}

	/** All four categories together write every field once. */
	@Test
	void allFourCategoriesWriteEveryField() {
		TestBehaviorConfiguration configuration = TestBehaviorConfiguration.builder()
				.regardingTheStrictTimeoutForTheTestCases(
						StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build())
				.regardingTheOutputOfTheTestCases(OutputConfiguration.builder().build())
				.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder().build())
				.regardingTheVisibilityAndScheduleOfTheTestCases(VisibilityAndScheduleConfiguration.builder()
						.theDeadlineIs("2000-01-01 00:00 UTC").testsNotListedHereAreHidden(false).build())
				.build();
		assertThat(configuration.literalFieldAssignments()).hasSize(2 + 2 + 3 + 4);
	}

	/**
	 * Joins the configuration's assignments.
	 *
	 * @param configuration the configuration.
	 * @return the assignments as one text.
	 */
	private static String assignments(TestBehaviorConfiguration configuration) {
		return String.join("", configuration.literalFieldAssignments());
	}

	/** An empty configuration names no category. */
	@Test
	void anEmptyConfigurationNamesNoCategory() {
		assertThat(TestBehaviorConfiguration.builder().build().firstConfiguredCategory()).isEmpty();
	}

	/** Each category this branch reads, alone in a configuration. */
	static Stream<Arguments> categories() {
		return Stream.of(
				Arguments.of(TestBehaviorFieldNames.STRICT_TIMEOUT, TestBehaviorConfiguration.builder()
						.regardingTheStrictTimeoutForTheTestCases(
								StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build())
						.build()),
				Arguments.of(TestBehaviorFieldNames.OUTPUT,
						TestBehaviorConfiguration.builder()
								.regardingTheOutputOfTheTestCases(OutputConfiguration.builder().build()).build()),
				Arguments.of(TestBehaviorFieldNames.FAILURE_FEEDBACK,
						TestBehaviorConfiguration.builder()
								.regardingTheFailureFeedbackForTheTestCases(
										FailureFeedbackConfiguration.builder().build())
								.build()),
				Arguments.of(TestBehaviorFieldNames.VISIBILITY_AND_SCHEDULE, TestBehaviorConfiguration.builder()
						.regardingTheVisibilityAndScheduleOfTheTestCases(VisibilityAndScheduleConfiguration.builder()
								.theDeadlineIs("2000-01-01 00:00 UTC").testsNotListedHereAreHidden(false).build())
						.build()));
	}

	/**
	 * A version 1 policy built in code refuses a test-behaviour category, naming
	 * the version, the category and the version it needs.
	 *
	 * @param category the category's policy key.
	 * @param behavior a configuration setting only that category.
	 */
	@ParameterizedTest
	@MethodSource("categories")
	void aVersionOnePolicyRefusesTheCategory(String category, TestBehaviorConfiguration behavior) {
		assertThat(behavior.firstConfiguredCategory()).contains(category);
		assertThatThrownBy(() -> policy(1, behavior)).isInstanceOf(IllegalArgumentException.class).hasMessage(Messages
				.localized("policy.version.test.behavior", 1, category, AresConstants.TEST_BEHAVIOR_POLICY_VERSION));
	}

	/**
	 * A version 2 policy built in code accepts the category.
	 *
	 * @param category the category's policy key.
	 * @param behavior a configuration setting only that category.
	 */
	@ParameterizedTest
	@MethodSource("categories")
	void aVersionTwoPolicyAcceptsTheCategory(String category, TestBehaviorConfiguration behavior) {
		assertThat(policy(2, behavior).thisPolicyFileCompliesToThePolicyVersion()).isEqualTo(2);
	}

	/** A version 1 policy may carry an empty test-behaviour section. */
	@Test
	void aVersionOnePolicyAcceptsAnEmptySection() {
		assertThat(policy(1, TestBehaviorConfiguration.builder().build()).thisPolicyFileCompliesToThePolicyVersion())
				.isEqualTo(1);
	}

	/** A policy built in code without a version declares the newest one. */
	@Test
	void aPolicyBuiltInCodeDeclaresTheNewestVersion() {
		assertThat(
				SecurityPolicy.createRestrictive(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ)
						.thisPolicyFileCompliesToThePolicyVersion()).isEqualTo(AresConstants.MAXIMUM_POLICY_VERSION);
	}

	/**
	 * Builds a policy with the given version and test behaviour.
	 *
	 * @param version  the declared version.
	 * @param behavior the test behaviour.
	 * @return the policy.
	 */
	private static SecurityPolicy policy(int version, TestBehaviorConfiguration behavior) {
		return new SecurityPolicy(version,
				SupervisedCode.builder()
						.theFollowingProgrammingLanguageConfigurationIsUsed(
								ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ)
						.theFollowingClassesAreTestClasses(List.of())
						.theFollowingResourceAccessesArePermitted(ResourceAccesses.createRestrictive())
						.theFollowingTestBehaviorIsConfigured(behavior).build());
	}

	/** Checks the failure-feedback category, whose every field is optional. */
	@Nested
	class FailureFeedbackConfigurationTest {

		/** An empty category means today's behaviour. */
		@Test
		void anEmptyCategoryMeansTodaysBehaviour() {
			FailureFeedbackConfiguration configuration = FailureFeedbackConfiguration.builder().build();

			assertFalse(configuration.privilegedOnly());
			assertEquals(FailureFeedbackConfiguration.DEFAULT_FAILURE_MESSAGE,
					configuration.theFailureMessageForOtherExceptionsIs());
			assertEquals(SecurityViolationFeedbackLevel.HIGH, configuration.feedbackLevel());
		}

		/** A blank message falls back to the default. */
		@Test
		void aBlankMessageDefaults() {
			assertEquals(FailureFeedbackConfiguration.DEFAULT_FAILURE_MESSAGE,
					new FailureFeedbackConfiguration(true, "  ", null).theFailureMessageForOtherExceptionsIs());
		}

		/** Given values are kept as they are. */
		@Test
		void givenValuesAreKept() {
			FailureFeedbackConfiguration configuration = FailureFeedbackConfiguration.builder()
					.onlyPrivilegedExceptionsAreReported(true).theFailureMessageForOtherExceptionsIs("Custom message")
					.theSecurityViolationFeedbackLevelIs(SecurityViolationFeedbackLevel.LOW).build();

			assertTrue(configuration.privilegedOnly());
			assertEquals("Custom message", configuration.theFailureMessageForOtherExceptionsIs());
			assertEquals(SecurityViolationFeedbackLevel.LOW, configuration.feedbackLevel());
		}

		/** Only the level set, privileged-only reporting stays off. */
		@Test
		void theLevelAloneLeavesPrivilegedOnlyOff() {
			FailureFeedbackConfiguration configuration = FailureFeedbackConfiguration.builder()
					.theSecurityViolationFeedbackLevelIs(SecurityViolationFeedbackLevel.DEBUG).build();

			assertFalse(configuration.privilegedOnly());
			assertEquals(SecurityViolationFeedbackLevel.DEBUG, configuration.feedbackLevel());
		}
	}

	/**
	 * Checks the policy's output-mirroring category: its defaults, and that it
	 * refuses a limit Ares could not enforce.
	 */
	@Nested
	class OutputConfigurationTest {

		/**
		 * Without values, output is not mirrored and the annotation's limit applies.
		 */
		@Test
		void defaultsMatchNoAnnotation() {
			OutputConfiguration configuration = OutputConfiguration.builder().build();

			assertThat(configuration.mirrored()).isFalse();
			assertThat(configuration.maximumCharacterCount()).isEqualTo(MirrorOutput.DEFAULT_MAX_STD_OUT);
		}

		/** Configured values are reported. */
		@Test
		void configuredValuesAreReported() {
			OutputConfiguration configuration = OutputConfiguration.builder().theOutputIsMirrored(true)
					.theMaximumNumberOfOutputCharactersIs(10L).build();

			assertThat(configuration.mirrored()).isTrue();
			assertThat(configuration.maximumCharacterCount()).isEqualTo(10);
		}

		/**
		 * A limit that is not positive is refused and named.
		 *
		 * @param limit the limit.
		 */
		@ParameterizedTest
		@ValueSource(longs = { 0, -1 })
		void aLimitThatIsNotPositiveIsRefused(long limit) {
			assertThatThrownBy(() -> OutputConfiguration.builder().theMaximumNumberOfOutputCharactersIs(limit).build())
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("theMaximumNumberOfOutputCharactersIs");
		}

		/** The refusal is localised: in German it still names the field. */
		@Test
		void theRefusalIsLocalisedInGerman() {
			Locale original = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

				assertThatThrownBy(() -> OutputConfiguration.builder().theMaximumNumberOfOutputCharactersIs(0L).build())
						.hasMessageStartingWith("Ares Sicherheitsfehler")
						.hasMessageContaining("theMaximumNumberOfOutputCharactersIs");
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, original);
			}
		}
	}

	/** Checks the one duration grammar the policy uses. */
	@Nested
	class PolicyDurationTest {

		/**
		 * Every {@code TimeUnit} name is read with a whole number before it.
		 *
		 * @param text  the text to read.
		 * @param nanos the expected duration in nanoseconds.
		 */
		@ParameterizedTest
		@CsvSource({ "2 NANOSECONDS, 2", "2 MICROSECONDS, 2000", "2 MILLISECONDS, 2000000", "2 SECONDS, 2000000000",
				"2 MINUTES, 120000000000", "2 HOURS, 7200000000000", "2 DAYS, 172800000000000", "0 SECONDS, 0" })
		void everyTimeUnitIsRead(String text, long nanos) {
			assertThat(PolicyDuration.tryParse(text)).contains(Duration.ofNanos(nanos));
		}

		/**
		 * Text outside the grammar is not a duration.
		 *
		 * @param text the text to refuse.
		 */
		@ParameterizedTest
		@ValueSource(strings = { "", " ", "2s", "2 seconds", "2 SECOND", "2", "SECONDS", "-1 SECONDS", "2  SECONDS",
				" 2 SECONDS", "2 SECONDS ", "1 DAYS 12 HOURS", "1.5 SECONDS", "2 WEEKS", "9223372036854775807 DAYS",
				"99999999999999999999 SECONDS" })
		void invalidTextIsNotADuration(String text) {
			assertThat(PolicyDuration.tryParse(text)).isEmpty();
		}

		/** A null text is not a duration. */
		@Test
		void nullIsNotADuration() {
			assertThat(PolicyDuration.tryParse(null)).isEmpty();
		}

		/** The refusal names the field, the value and the seven units. */
		@Test
		void theRefusalNamesTheFieldAndTheUnits() {
			assertThatThrownBy(() -> PolicyDuration.parse("theStrictTimeoutIs", "2s"))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessage(Messages.localized("policy.behavior.duration.invalid", "theStrictTimeoutIs", "2s"))
					.hasMessageContaining("theStrictTimeoutIs").hasMessageContaining("NANOSECONDS")
					.hasMessageContaining("DAYS");
		}

		/**
		 * Every form {@code @ExtendedDeadline} accepted before still parses the same,
		 * since the annotation keeps its own format.
		 *
		 * @param text    the extension.
		 * @param minutes the expected duration in minutes.
		 */
		@ParameterizedTest
		@CsvSource({ "1d, 1440", "12h, 720", "30m, 30", "1d 2h 3m, 1563", "2D, 2880" })
		void extendedDeadlineFormsStillParse(String text, long minutes) {
			assertThat(TestGuardUtils.parseDuration(text)).isEqualTo(Duration.ofMinutes(minutes));
		}
	}

	/** Checks the strict-timeout record's durations and refusals. */
	@Nested
	class StrictTimeoutConfigurationTest {

		/** The display locale, which Ares's messages read, before a test changed it. */
		private final Locale previous = Locale.getDefault(Locale.Category.DISPLAY);

		/**
		 * Restores the display locale only, leaving the other locale categories alone.
		 */
		@AfterEach
		void restoreLocale() {
			Locale.setDefault(Locale.Category.DISPLAY, previous);
		}

		/** A timeout and a grace period read as durations. */
		@Test
		void durationsAreRead() {
			StrictTimeoutConfiguration configuration = StrictTimeoutConfiguration.builder()
					.theStrictTimeoutIs("90 SECONDS").theGracePeriodIs("250 MILLISECONDS").build();
			assertThat(configuration.timeout()).isEqualTo(Duration.ofSeconds(90));
			assertThat(configuration.terminationGrace()).contains(Duration.ofMillis(250));
		}

		/** Without a grace period the record reports none, not zero. */
		@Test
		void aMissingGraceIsEmpty() {
			assertThat(StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build().terminationGrace())
					.isEmpty();
		}

		/** A grace period of zero is configured, not absent. */
		@Test
		void aZeroGraceIsKept() {
			assertThat(StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS")
					.theGracePeriodIs("0 MILLISECONDS").build().terminationGrace()).contains(Duration.ZERO);
		}

		/**
		 * A missing, malformed or zero timeout is refused.
		 *
		 * @param timeout the timeout to refuse.
		 */
		@ParameterizedTest
		@ValueSource(strings = { "", "soon", "0 SECONDS", "-1 SECONDS", "2s", "2 seconds", "1 DAYS 12 HOURS",
				"99999999999999999999 DAYS", "106752 DAYS" })
		void anInvalidTimeoutIsRefused(String timeout) {
			assertThatThrownBy(() -> StrictTimeoutConfiguration.builder().theStrictTimeoutIs(timeout).build())
					.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theStrictTimeoutIs");
		}

		/** The shortest timeout, one nanosecond, is accepted. */
		@Test
		void aOneNanosecondTimeoutIsAccepted() {
			assertThat(StrictTimeoutConfiguration.builder().theStrictTimeoutIs("1 NANOSECONDS").build().timeout())
					.isEqualTo(Duration.ofNanos(1));
		}

		/** A grace period of exactly one day is accepted. */
		@Test
		void aGraceOfOneDayIsAccepted() {
			assertThat(StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").theGracePeriodIs("1 DAYS")
					.build().terminationGrace()).contains(Duration.ofDays(1));
		}

		/** A grace period of 25 hours is refused. */
		@Test
		void aGraceOf25HoursIsRefused() {
			assertThatThrownBy(() -> StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS")
					.theGracePeriodIs("25 HOURS").build()).isInstanceOf(IllegalArgumentException.class)
							.hasMessageContaining("theGracePeriodIs");
		}

		/** A grace period above one day is refused, naming the field. */
		@Test
		void aGraceAboveOneDayIsRefused() {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
			assertThatThrownBy(() -> StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS")
					.theGracePeriodIs("86400001 MILLISECONDS").build()).isInstanceOf(IllegalArgumentException.class)
							.hasMessageContaining("theGracePeriodIs").hasMessageContaining("at most one day");
		}

		/** The refusal is localised in German too. */
		@Test
		void theRefusalIsLocalisedInGerman() {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);
			assertThatThrownBy(() -> StrictTimeoutConfiguration.builder().theStrictTimeoutIs("0 SECONDS").build())
					.hasMessageContaining("Ares Sicherheitsfehler");
		}
	}

	/**
	 * Checks the policy's hidden-test category: its required deadline and
	 * visibility switch, the time zone it insists on, which visibility it gives a
	 * test, and that it refuses values and entries it could not apply.
	 */
	@Nested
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
		 * An extension that would carry the deadline past the last representable date
		 * is refused when the policy is read, naming the field, not later while a test
		 * is scheduled.
		 */
		@Test
		void anExtensionPastTheLastDateIsRefused() {
			assertThatThrownBy(() -> base().theDeadlineIsExtendedBy("9223372036854775807 SECONDS").build())
					.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("theDeadlineIsExtendedBy");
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
		 * A malformed value is refused, naming its field.
		 *
		 * @param field the field.
		 * @param value the malformed value.
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = { "theDeadlineIs|2026-13-45 23:59 UTC", "theDeadlineIs|tomorrow UTC",
				"theDeadlineIsExtendedBy|soon", "theDeadlineIsExtendedBy|0d",
				"theHiddenTestsAreRunBefore|yesterday UTC" })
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
			VisibilityAndScheduleConfiguration hiddenMethod = base().testsNotListedHereAreHidden(true)
					.publicTests(other).hiddenTests(other + "#secret").build();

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
			VisibilityAndScheduleConfiguration configuration = base()
					.hiddenTests(Outer.class.getCanonicalName() + "#same").build();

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
		 * A builder with the required deadline and unlisted tests not hidden.
		 *
		 * @return the builder
		 */
		private static VisibilityAndScheduleConfiguration.Builder base() {
			return VisibilityAndScheduleConfiguration.builder().theDeadlineIs(DEADLINE)
					.testsNotListedHereAreHidden(false);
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
	}
}
