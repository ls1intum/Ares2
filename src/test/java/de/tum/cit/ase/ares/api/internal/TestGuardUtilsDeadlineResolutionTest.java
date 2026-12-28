package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.ActivateHiddenBefore;
import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.ExtendedDeadline;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;

class TestGuardUtilsDeadlineResolutionTest {

	/**
	 * The English prefix of a setup error: caused by the Ares setup, while it is
	 * built.
	 */
	private static final String ENGLISH_PREFIX = "Ares Security Error (Reason: Ares-Code; Stage: Creation): "; //$NON-NLS-1$

	/** The German prefix of a setup error. */
	private static final String GERMAN_PREFIX = "Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Erstellung): "; //$NON-NLS-1$

	@Deadline("2030-01-01 00:00 UTC")
	@ExtendedDeadline("10d")
	static class ClassDeadline {
		void classOnly() {
		}

		@Deadline("2040-01-01 00:00 UTC")
		@ExtendedDeadline("2d")
		void methodOverrides() {
		}

		@ExtendedDeadline("3d")
		void methodExtendsClass() {
		}
	}

	static class NoDeadline {
		void test() {
		}
	}

	@Deadline("2999-01-01 00:00 UTC")
	static class PublicFixtures {
		@PublicTest
		void classOnly() {
		}

		@PublicTest
		@Deadline("2998-01-01 00:00 UTC")
		void both() {
		}
	}

	static class MethodFixtures {
		@PublicTest
		@Deadline("2998-01-01 00:00 UTC")
		void publicMethodOnly() {
		}

		@PublicTest
		void publicNone() {
		}

		@HiddenTest
		@Deadline("2998-01-01 00:00 UTC")
		void hiddenMethodOnly() {
		}

		@HiddenTest
		void hiddenNone() {
		}
	}

	@Deadline("2999-01-01 00:00 UTC")
	static class HiddenClassFixtures {
		@HiddenTest
		void classOnly() {
		}

		@HiddenTest
		@Deadline("2998-01-01 00:00 UTC")
		void both() {
		}
	}

	/** Has a deadline extension on the class only. */
	@ExtendedDeadline("1d")
	static class ClassExtensionOnly {
		/** Has no annotation of its own. */
		void plain() {
		}
	}

	/** Holds a method with a deadline extension only. */
	static class MethodExtensionOnly {
		/** Has a deadline extension and nothing else. */
		@ExtendedDeadline("2d")
		void extended() {
		}
	}

	/** Lets hidden tests run before 2998, unless a method says otherwise. */
	@ActivateHiddenBefore("2998-01-01 00:00 UTC")
	static class ClassActivation {
		/** Takes the activation of the class. */
		@HiddenTest
		@Deadline("2999-01-01 00:00 UTC")
		void classOnly() {
		}

		/** Overrides the activation of the class with one in the past. */
		@HiddenTest
		@Deadline("2999-01-01 00:00 UTC")
		@ActivateHiddenBefore("2000-01-01 00:00 UTC")
		void methodWins() {
		}
	}

	/** Holds hidden tests whose deadline or activation lets them run now. */
	static class RunnableHidden {
		/** Its deadline is over. */
		@HiddenTest
		@Deadline("2000-01-01 00:00 UTC")
		void afterDeadline() {
		}

		/** Its deadline is far ahead, but it is still before its activation time. */
		@HiddenTest
		@Deadline("2999-01-01 00:00 UTC")
		@ActivateHiddenBefore("2998-01-01 00:00 UTC")
		void beforeActivation() {
		}
	}

	/** Schedules every test inside it, nested ones included. */
	@Deadline("2030-01-01 00:00 UTC")
	@ExtendedDeadline("10d")
	@ActivateHiddenBefore("2020-01-01 00:00 UTC")
	static class OuterSchedule {

		/** Takes the outer schedule as it is. */
		class Plain {
			/** Has no annotation of its own. */
			void test() {
			}
		}

		/** Extends the outer deadline and activates its tests by its own date. */
		@ExtendedDeadline("1d")
		@ActivateHiddenBefore("2021-01-01 00:00 UTC")
		class Extending {
			/** Extends the deadline once more. */
			@ExtendedDeadline("3d")
			void test() {
			}
		}

		/** Sets a deadline of its own, which cuts off the outer one. */
		@Deadline("2040-01-01 00:00 UTC")
		@ExtendedDeadline("2d")
		class Own {
			/** Has no annotation of its own. */
			void test() {
			}

			/** Lies two levels deep and takes the nearer class deadline. */
			class Deeper {
				/** Has no annotation of its own. */
				void test() {
				}
			}
		}
	}

	/** Extends whatever deadline the policy sets. */
	@ExtendedDeadline("10d")
	static class OuterExtension {

		/** Extends it once more. */
		@ExtendedDeadline("1d")
		class Inner {
			/** Has no annotation of its own. */
			void test() {
			}
		}
	}

	/**
	 * A test in a nested class takes the deadline and the extensions of the nearest
	 * class around it that sets a deadline, before the policy's.
	 */
	@Test
	void aNestedTestTakesTheNearestClassDeadline() throws Exception {
		var policy = Optional.of(new VisibilityAndScheduleConfiguration("2026-01-01 00:00 UTC", null, null, false,
				List.of(), List.of()));

		assertDeadline("2030-01-11 00:00 UTC", OuterSchedule.Plain.class, policy);
		assertDeadline("2030-01-15 00:00 UTC", OuterSchedule.Extending.class, policy);
		assertDeadline("2040-01-03 00:00 UTC", OuterSchedule.Own.class, policy);
		assertDeadline("2040-01-03 00:00 UTC", OuterSchedule.Own.Deeper.class, policy);
		assertDeadline("2026-01-12 00:00 UTC", OuterExtension.Inner.class, policy);
	}

	/**
	 * The early-run date of a nested test is that of the nearest class with one.
	 */
	@Test
	void aNestedTestTakesTheNearestActivation() throws Exception {
		assertEquals(TestGuardUtils.parseDeadline("2020-01-01 00:00 UTC"), TestGuardUtils
				.extractActivationBefore(context(OuterSchedule.Plain.class, "test", TestType.HIDDEN), Optional.empty())
				.orElseThrow());
		assertEquals(TestGuardUtils.parseDeadline("2021-01-01 00:00 UTC"),
				TestGuardUtils.extractActivationBefore(context(OuterSchedule.Extending.class, "test", TestType.HIDDEN),
						Optional.empty()).orElseThrow());
	}

	/** A deadline on an outer class does not refuse a public nested test. */
	@Test
	void aPublicNestedTestIgnoresTheOuterDeadline() {
		assertDoesNotThrow(
				() -> TestGuardUtils.checkForHidden(context(OuterSchedule.Plain.class, "test", TestType.PUBLIC)));
	}

	/**
	 * Checks the deadline of the method {@code test} of a class.
	 *
	 * @param expected  the deadline it must have
	 * @param testClass the class
	 * @param policy    the policy's schedule
	 */
	private static void assertDeadline(String expected, Class<?> testClass,
			Optional<VisibilityAndScheduleConfiguration> policy) throws Exception {
		assertEquals(TestGuardUtils.parseDeadline(expected),
				TestGuardUtils
						.resolveDeadlineAnnotations(Optional.of(testClass),
								Optional.of(testClass.getDeclaredMethod("test")), policy)
						.effectiveDeadline().orElseThrow());
	}

	@Test
	void resolvesClassMethodOverrideAugmentationAndAbsenceThroughOneHelper() throws Exception {
		var classOnly = resolve(ClassDeadline.class, "classOnly");
		assertEquals(TestGuardUtils.parseDeadline("2030-01-01 00:00 UTC").plus(Duration.ofDays(10)),
				classOnly.effectiveDeadline().orElseThrow());
		assertFalse(classOnly.methodDeadline());
		assertTrue(classOnly.classDeadline());

		var override = resolve(ClassDeadline.class, "methodOverrides");
		assertEquals(TestGuardUtils.parseDeadline("2040-01-01 00:00 UTC").plus(Duration.ofDays(2)),
				override.effectiveDeadline().orElseThrow());
		assertTrue(override.methodDeadline());
		assertTrue(override.classDeadline());

		var augmented = resolve(ClassDeadline.class, "methodExtendsClass");
		assertEquals(TestGuardUtils.parseDeadline("2030-01-01 00:00 UTC").plus(Duration.ofDays(13)),
				augmented.effectiveDeadline().orElseThrow());
		assertTrue(augmented.hasAnyDeadlineAnnotation());

		var absent = resolve(NoDeadline.class, "test");
		assertTrue(absent.effectiveDeadline().isEmpty());
		assertFalse(absent.hasAnyDeadlineAnnotation());
	}

	@Test
	void publicValidationRejectsMethodClassAndBothDeadlinesButAcceptsNone() throws Exception {
		assertThrows(SecurityException.class,
				() -> TestGuardUtils.checkForHidden(context(PublicFixtures.class, "classOnly", TestType.PUBLIC)));
		assertThrows(SecurityException.class, () -> TestGuardUtils
				.checkForHidden(context(MethodFixtures.class, "publicMethodOnly", TestType.PUBLIC)));
		assertThrows(SecurityException.class,
				() -> TestGuardUtils.checkForHidden(context(PublicFixtures.class, "both", TestType.PUBLIC)));
		assertDoesNotThrow(
				() -> TestGuardUtils.checkForHidden(context(MethodFixtures.class, "publicNone", TestType.PUBLIC)));
	}

	@Test
	void hiddenValidationResolvesMethodClassBothAndNoDeadlineIdentically() throws Exception {
		assertEquals(TestGuardUtils.parseDeadline("2999-01-01 00:00 UTC"),
				TestGuardUtils.extractDeadline(context(HiddenClassFixtures.class, "classOnly", TestType.HIDDEN)));
		assertEquals(TestGuardUtils.parseDeadline("2998-01-01 00:00 UTC"),
				TestGuardUtils.extractDeadline(context(MethodFixtures.class, "hiddenMethodOnly", TestType.HIDDEN)));
		assertEquals(TestGuardUtils.parseDeadline("2998-01-01 00:00 UTC"),
				TestGuardUtils.extractDeadline(context(HiddenClassFixtures.class, "both", TestType.HIDDEN)));
		assertThrows(SecurityException.class,
				() -> TestGuardUtils.checkForHidden(context(MethodFixtures.class, "hiddenNone", TestType.HIDDEN)));
	}

	/**
	 * Each of the seven setup errors of a test guard is a prefixed
	 * {@link SecurityException} that blames the Ares setup while it is built, in
	 * English and German, with the concrete value in its text.
	 */
	@Test
	void everySetupErrorIsAPrefixedSecurityExceptionFromCreation() throws Exception {
		TestContext publicAndHidden = mock(TestContext.class);
		when(publicAndHidden.findTestType()).thenReturn(Optional.of(TestType.HIDDEN), Optional.of(TestType.PUBLIC),
				Optional.of(TestType.HIDDEN), Optional.of(TestType.PUBLIC));
		when(publicAndHidden.displayName()).thenReturn(Optional.of("bothTypes")); //$NON-NLS-1$
		TestContext publicWithDeadline = context(PublicFixtures.class, "classOnly", TestType.PUBLIC); //$NON-NLS-1$
		TestContext hiddenWithoutDeadline = context(MethodFixtures.class, "hiddenNone", TestType.HIDDEN); //$NON-NLS-1$

		assertSetupError(() -> TestGuardUtils.checkForHidden(publicAndHidden),
				"test_guard.test_cannot_be_public_and_hidden", "bothTypes"); //$NON-NLS-1$ //$NON-NLS-2$
		assertSetupError(() -> TestGuardUtils.checkForHidden(publicWithDeadline),
				"test_guard.public_test_cannot_have_deadline", "classOnly"); //$NON-NLS-1$ //$NON-NLS-2$
		assertSetupError(() -> TestGuardUtils.checkForHidden(hiddenWithoutDeadline),
				"test_guard.hidden_test_missing_deadline", "hiddenNone"); //$NON-NLS-1$ //$NON-NLS-2$
		assertSetupError(() -> TestGuardUtils.parseDeadline("not a date"), //$NON-NLS-1$
				"test_guard.invalid_deadline_format", "not a date"); //$NON-NLS-1$ //$NON-NLS-2$
		assertSetupError(() -> TestGuardUtils.parseDuration("tomorrow"), //$NON-NLS-1$
				"test_guard.invalid_extended_deadline_format", "tomorrow"); //$NON-NLS-1$ //$NON-NLS-2$
		assertSetupError(() -> TestGuardUtils.parseDuration("0d"), //$NON-NLS-1$
				"test_guard.extended_deadline_zero_or_negative", "0d"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * The seventh setup text, for a hidden test without deadline in an obfuscated
	 * exercise, is raised by no code on this branch, so only its catalogue values
	 * are checked to carry the setup prefix.
	 */
	@Test
	void obfuscatedHiddenTestWithoutDeadlineTextCarriesTheCreationPrefix() {
		String key = "test_guard.obfuscate_hidden_test_missing_deadline"; //$NON-NLS-1$

		assertThat(inLocale(Locale.ENGLISH, () -> Messages.localized(key, "x"))).startsWith(ENGLISH_PREFIX); //$NON-NLS-1$
		assertThat(inLocale(Locale.GERMAN, () -> Messages.localized(key, "x"))).startsWith(GERMAN_PREFIX); //$NON-NLS-1$
	}

	/**
	 * A public test with a deadline but without a display name is named by its
	 * method in the refusal.
	 */
	@Test
	void publicTestWithoutDisplayNameIsNamedByItsMethod() throws Exception {
		Method method = MethodFixtures.class.getDeclaredMethod("publicMethodOnly");
		TestContext context = mock(TestContext.class);
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));
		when(context.displayName()).thenReturn(Optional.empty());
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(MethodFixtures.class));

		assertSetupError(() -> TestGuardUtils.checkForHidden(context), "test_guard.public_test_cannot_have_deadline",
				"publicMethodOnly");
	}

	/** An annotation is found on the test method only when it is there. */
	@Test
	void hasAnnotationLooksAtTheTestMethod() throws Exception {
		TestContext context = context(MethodFixtures.class, "publicNone", TestType.PUBLIC);

		assertTrue(TestGuardUtils.hasAnnotation(context, PublicTest.class));
		assertFalse(TestGuardUtils.hasAnnotation(context, Deadline.class));
	}

	/** Each kind of deadline annotation is reported on its own. */
	@Test
	void everyKindOfDeadlineAnnotationIsReportedOnItsOwn() throws Exception {
		assertKinds(resolve(MethodFixtures.class, "hiddenMethodOnly"), true, false, false, false);
		assertKinds(resolve(HiddenClassFixtures.class, "classOnly"), false, true, false, false);
		assertKinds(resolve(MethodExtensionOnly.class, "extended"), false, false, true, false);
		assertKinds(resolve(ClassExtensionOnly.class, "plain"), false, false, false, true);
		assertKinds(resolve(NoDeadline.class, "test"), false, false, false, false);
	}

	/**
	 * The activation time of the method wins over the one of the class, which is
	 * used when the method has none.
	 */
	@Test
	void activationTimeOfTheMethodWinsOverTheClass() throws Exception {
		assertEquals(Optional.of(TestGuardUtils.parseDeadline("2998-01-01 00:00 UTC")),
				TestGuardUtils.extractActivationBefore(context(ClassActivation.class, "classOnly", TestType.HIDDEN)));
		assertEquals(Optional.of(TestGuardUtils.parseDeadline("2000-01-01 00:00 UTC")),
				TestGuardUtils.extractActivationBefore(context(ClassActivation.class, "methodWins", TestType.HIDDEN)));
		assertTrue(
				TestGuardUtils.extractActivationBefore(context(NoDeadline.class, "test", TestType.HIDDEN)).isEmpty());
	}

	/**
	 * A hidden test runs after its deadline, and before it while its activation
	 * time has not come; an activation time in the past refuses it.
	 */
	@Test
	void hiddenTestRunsAfterItsDeadlineOrBeforeItsActivation() throws Exception {
		assertDoesNotThrow(
				() -> TestGuardUtils.checkForHidden(context(RunnableHidden.class, "afterDeadline", TestType.HIDDEN)));
		assertDoesNotThrow(() -> TestGuardUtils
				.checkForHidden(context(RunnableHidden.class, "beforeActivation", TestType.HIDDEN)));
		assertDoesNotThrow(
				() -> TestGuardUtils.checkForHidden(context(ClassActivation.class, "classOnly", TestType.HIDDEN)));
		assertThrows(SecurityException.class,
				() -> TestGuardUtils.checkForHidden(context(ClassActivation.class, "methodWins", TestType.HIDDEN)));
	}

	/**
	 * A deadline without a time zone uses the zone of the machine, whether date and
	 * time are joined by "T" or by a space.
	 */
	@Test
	void deadlineWithoutZoneUsesTheSystemZone() {
		ZonedDateTime expected = LocalDateTime.of(2030, 1, 1, 10, 0).atZone(ZoneId.systemDefault());

		assertEquals(expected, TestGuardUtils.parseDeadline("2030-01-01T10:00"));
		assertEquals(expected, TestGuardUtils.parseDeadline("2030-01-01 10:00"));
	}

	/**
	 * A deadline with a time zone uses that zone, whether date and time are joined
	 * by "T" or by a space.
	 */
	@Test
	void deadlineWithZoneUsesThatZone() {
		ZonedDateTime expected = LocalDateTime.of(2030, 1, 1, 10, 0).atZone(ZoneId.of("Pacific/Chatham"));

		assertEquals(expected, TestGuardUtils.parseDeadline("2030-01-01T10:00 Pacific/Chatham"));
		assertEquals(expected, TestGuardUtils.parseDeadline("2030-01-01 10:00 Pacific/Chatham"));
	}

	/**
	 * Checks which kinds of deadline annotation were found.
	 *
	 * @param resolved        the resolved annotations
	 * @param methodDeadline  whether the method has a deadline
	 * @param classDeadline   whether the class has a deadline
	 * @param methodExtension whether the method has an extension
	 * @param classExtension  whether the class has an extension
	 */
	private static void assertKinds(TestGuardUtils.ResolvedDeadlineAnnotations resolved, boolean methodDeadline,
			boolean classDeadline, boolean methodExtension, boolean classExtension) {
		assertEquals(methodDeadline, resolved.methodDeadline());
		assertEquals(classDeadline, resolved.classDeadline());
		assertEquals(methodExtension, resolved.methodExtension());
		assertEquals(classExtension, resolved.classExtension());
		assertEquals(methodDeadline || classDeadline || methodExtension || classExtension,
				resolved.hasAnyDeadlineAnnotation());
	}

	/**
	 * Checks that a step fails with a plain {@link SecurityException} whose text is
	 * the given catalogue entry, with the setup prefix, in English and German.
	 *
	 * @param step     the step that must fail
	 * @param key      the catalogue key of the expected text
	 * @param argument the value the text names
	 */
	private static void assertSetupError(Executable step, String key, String argument) {
		String english = inLocale(Locale.ENGLISH, () -> assertThrows(SecurityException.class, step).getMessage());
		String german = inLocale(Locale.GERMAN, () -> assertThrows(SecurityException.class, step).getMessage());

		assertThat(english).startsWith(ENGLISH_PREFIX)
				.isEqualTo(inLocale(Locale.ENGLISH, () -> Messages.localized(key, argument)));
		assertThat(german).startsWith(GERMAN_PREFIX)
				.isEqualTo(inLocale(Locale.GERMAN, () -> Messages.localized(key, argument)));
	}

	/**
	 * Runs a step with the given locale as default and returns its text.
	 *
	 * @param locale the locale to use
	 * @param step   the step to run
	 * @return the text of the step
	 */
	private static String inLocale(Locale locale, Supplier<String> step) {
		return AdviceActionWording.inLocale(locale, step);
	}

	private TestContext context(Class<?> type, String methodName, TestType testType) throws Exception {
		return TestContextFixtures.of(type, methodName, testType);
	}

	private TestGuardUtils.ResolvedDeadlineAnnotations resolve(Class<?> type, String methodName) throws Exception {
		Method method = type.getDeclaredMethod(methodName);
		return TestGuardUtils.resolveDeadlineAnnotations(Optional.of(type), Optional.of(method));
	}
}
