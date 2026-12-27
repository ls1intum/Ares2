package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks the shape of the failures {@link ReportingUtils} and
 * {@link TestGuardUtils} put into the report: the fixed texts for a hidden
 * test, an internal Ares fault and a hidden test before its deadline are
 * prefixed {@link SecurityException}s, while the student's own failures pass
 * through unchanged.
 */
class ReportingUtilsMessageShapeTest {

	/**
	 * Text the student code puts into its failure, which a hidden test must not
	 * show.
	 */
	private static final String STUDENT_SECRET = "STUDENT_SECRET"; //$NON-NLS-1$

	/** The instructor text shown under privileged-only reporting. */
	private static final String INSTRUCTOR_TEXT = "Policy message"; //$NON-NLS-1$

	/** A message as Ares writes it when its own settings class cannot be found. */
	private static final String INTERNAL_FAULT = "Ares Security Error (Reason: Ares-Code; Stage: Execution): Could not find 'JavaAOPTestCaseSettings' class to access field 'x'"; //$NON-NLS-1$

	/** A message as Ares writes it when it blocks the student code. */
	private static final String DENIAL = "Ares Security Error (Reason: Student-Code; Stage: Execution): example.Student tried to illegally read the file secret.txt, but was blocked by Ares."; //$NON-NLS-1$

	/** Holds the methods the test contexts point at. */
	static class Fixtures {
		/** A test without deadline or reporting settings. */
		void plain() {
		}

		/** A hidden test whose deadline lies far in the future. */
		@Deadline("2999-01-01 00:00 UTC")
		void hiddenBeforeDeadline() {
		}

		/** A test whose policy shows only privileged failures. */
		@Policy("src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedLowRuntime.yaml")
		void privilegedOnly() {
		}
	}

	/**
	 * A failed hidden test shows only the fixed hidden failure and nothing of the
	 * original failure: no text, no cause, no suppressed failure and no stack.
	 */
	@Test
	void hiddenFailureKeepsOnlyItsStatusWithoutStudentDetail() throws Exception {
		IllegalStateException studentFailure = new IllegalStateException(STUDENT_SECRET,
				new RuntimeException(STUDENT_SECRET));
		studentFailure.addSuppressed(new IllegalArgumentException(STUDENT_SECRET));
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "plain", TestType.HIDDEN); //$NON-NLS-1$

		assertHiddenFailure(ReportingUtils.processThrowable(studentFailure, hidden));
	}

	/**
	 * A hidden test that meets an internal Ares fault shows the same fixed hidden
	 * failure, reason Student-Code included, so the reason does not reveal why it
	 * failed.
	 */
	@Test
	void hiddenInternalFaultShowsTheSameHiddenFailure() throws Exception {
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "plain", TestType.HIDDEN); //$NON-NLS-1$

		assertHiddenFailure(ReportingUtils.processThrowable(new SecurityException(INTERNAL_FAULT), hidden));
	}

	/**
	 * An abort in a hidden test, which student code can raise with a failed
	 * assumption, shows the fixed hidden failure, so student code cannot turn a
	 * failing hidden test into a skipped one.
	 */
	@Test
	void hiddenAbortBecomesTheHiddenFailure() throws Exception {
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "plain", TestType.HIDDEN); //$NON-NLS-1$

		assertHiddenFailure(ReportingUtils.processThrowable(new TestAbortedException(STUDENT_SECRET), hidden));
		assertHiddenFailure(
				ReportingUtils.processThrowable(new org.junit.AssumptionViolatedException(STUDENT_SECRET), hidden));
	}

	/** An abort in a public test stays an abort and keeps its reason. */
	@Test
	void publicAbortStaysAborted() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC); //$NON-NLS-1$

		Throwable reported = ReportingUtils.processThrowable(new TestAbortedException(STUDENT_SECRET), visible);

		assertThat(reported).isInstanceOf(TestAbortedException.class).hasMessageContaining(STUDENT_SECRET);
	}

	/** A failed JUnit 4 or AssertJ assumption in a public test skips it too. */
	@Test
	void publicJUnit4AssumptionStaysAborted() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC); //$NON-NLS-1$

		Throwable reported = ReportingUtils.processThrowable(new org.junit.AssumptionViolatedException(STUDENT_SECRET),
				visible);

		assertThat(reported).isExactlyInstanceOf(TestAbortedException.class).hasMessage(STUDENT_SECRET);
	}

	/**
	 * An internal Ares fault in a public test shows the fixed text asking to
	 * contact the instructor, as a prefixed {@link SecurityException} that blames
	 * Ares while the test runs.
	 */
	@Test
	void internalFaultIsAPrefixedSecurityExceptionBlamingAres() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC); //$NON-NLS-1$

		Throwable english = inLocale(Locale.ENGLISH,
				() -> ReportingUtils.processThrowable(new SecurityException(INTERNAL_FAULT), visible));
		Throwable german = inLocale(Locale.GERMAN,
				() -> ReportingUtils.processThrowable(new SecurityException(INTERNAL_FAULT), visible));

		assertRedacted(english);
		assertThat(english.getMessage()).isEqualTo(
				"Ares Security Error (Reason: Ares-Code; Stage: Execution): An internal Ares error occurred during test execution. Please contact your instructor."); //$NON-NLS-1$
		assertRedacted(german);
		assertThat(german.getMessage()).startsWith("Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Ausführung): "); //$NON-NLS-1$
	}

	/**
	 * A deadline is shown to the second the guard compares, with any fraction and
	 * the offset it has, so the two readings of a time the clocks repeat differ.
	 */
	@Test
	void aDeadlineIsShownWithSecondsFractionAndOffset() {
		assertThat(
				TestGuardUtils.deadlineInMessages(TestGuardUtils.parseDeadline("2026-12-24 23:59:30.5 Europe/Berlin"))) //$NON-NLS-1$
						.isEqualTo("2026-12-24 23:59:30.5 Europe/Berlin (UTC+01:00)"); //$NON-NLS-1$
		ZonedDateTime repeated = ZonedDateTime.of(LocalDateTime.of(2026, 10, 25, 2, 30), ZoneId.of("Europe/Berlin")); //$NON-NLS-1$
		assertThat(TestGuardUtils.deadlineInMessages(repeated.withEarlierOffsetAtOverlap()))
				.isEqualTo("2026-10-25 02:30:00 Europe/Berlin (UTC+02:00)"); //$NON-NLS-1$
		assertThat(TestGuardUtils.deadlineInMessages(repeated.withLaterOffsetAtOverlap()))
				.isEqualTo("2026-10-25 02:30:00 Europe/Berlin (UTC+01:00)"); //$NON-NLS-1$
	}

	/**
	 * A hidden test run before its deadline is refused with a prefixed
	 * {@link SecurityException} that blames Ares while the test runs.
	 */
	@Test
	void hiddenTestBeforeItsDeadlineIsAPrefixedSecurityExceptionBlamingAres() throws Exception {
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "hiddenBeforeDeadline", TestType.HIDDEN); //$NON-NLS-1$

		SecurityException english = inLocale(Locale.ENGLISH,
				() -> assertThrows(SecurityException.class, () -> TestGuardUtils.checkForHidden(hidden)));
		SecurityException german = inLocale(Locale.GERMAN,
				() -> assertThrows(SecurityException.class, () -> TestGuardUtils.checkForHidden(hidden)));

		assertRedacted(english);
		assertThat(english.getMessage()).isEqualTo(
				"Ares Security Error (Reason: Ares-Code; Stage: Execution): Hidden tests will be executed after 2999-01-01 00:00:00 UTC (UTC+00:00)."); //$NON-NLS-1$
		assertRedacted(german);
		assertThat(german.getMessage()).startsWith("Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Ausführung): ") //$NON-NLS-1$
				.contains("2999-01-01 00:00:00 UTC (UTC+00:00)"); //$NON-NLS-1$
	}

	/**
	 * A student's own exception in a public test passes through with its type and
	 * text, and gains no Ares prefix.
	 */
	@Test
	void studentExceptionPassesThroughUnchangedAndUnprefixed() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC); //$NON-NLS-1$

		Throwable reported = ReportingUtils.processThrowable(new IllegalStateException(STUDENT_SECRET), visible);

		assertThat(reported).isExactlyInstanceOf(IllegalStateException.class).hasMessage(STUDENT_SECRET);
		assertThat(reported.getMessage()).doesNotContain("Ares Security Error"); //$NON-NLS-1$
	}

	/**
	 * A prefixed {@link SecurityException}, processed twice, keeps its one prefix,
	 * and a newly prefixed Ares text that is not about the settings class is not
	 * mistaken for an internal fault.
	 */
	@Test
	void prefixedSecurityExceptionKeepsOnePrefixAndIsNoInternalFault() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC); //$NON-NLS-1$
		String beforeDeadline = Messages.localized("test_guard.hidden_test_before_deadline_message"); //$NON-NLS-1$

		Throwable once = ReportingUtils.processThrowable(new SecurityException(DENIAL), visible);
		Throwable twice = ReportingUtils.processThrowable(once, visible);
		Throwable aresText = ReportingUtils.processThrowable(new SecurityException(beforeDeadline), visible);

		assertThat(twice).isExactlyInstanceOf(SecurityException.class).hasMessage(DENIAL);
		assertThat(twice.getMessage().split("Ares Security Error", -1)).hasSize(2); //$NON-NLS-1$
		assertThat(aresText).hasMessage(beforeDeadline);
	}

	/**
	 * Under privileged-only reporting a prefixed Ares denial is replaced by the
	 * instructor text, as a plain {@link AssertionError} without the Ares prefix,
	 * so an ordinary wrong answer is not labelled a security violation.
	 */
	@Test
	void privilegedOnlyReplacesAPrefixedAresDenialWithTheInstructorText() throws Exception {
		TestContext privileged = TestContextFixtures.of(Fixtures.class, "privilegedOnly", TestType.PUBLIC); //$NON-NLS-1$

		Throwable reported = ReportingUtils.processThrowable(new SecurityException(DENIAL), privileged);

		assertThat(reported).isExactlyInstanceOf(AssertionError.class).hasMessage(INSTRUCTOR_TEXT);
	}

	/**
	 * Under privileged-only reporting a failing constructor or lifecycle method is
	 * replaced by the same instructor text as a failing test, and a hidden one by
	 * the fixed hidden text.
	 */
	@Test
	void lifecycleFailuresGetTheInstructorAndHiddenTexts() throws Exception {
		TestContext privileged = TestContextFixtures.of(Fixtures.class, "privilegedOnly", TestType.PUBLIC); //$NON-NLS-1$
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "privilegedOnly", TestType.HIDDEN); //$NON-NLS-1$

		assertThat(ReportingUtils.processLifecycleFailure(new IllegalStateException(STUDENT_SECRET), privileged))
				.isExactlyInstanceOf(AssertionError.class).hasMessage(INSTRUCTOR_TEXT);
		assertThat(ReportingUtils.processLifecycleFailure(new IllegalStateException(STUDENT_SECRET), hidden))
				.isExactlyInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("test_guard.hidden_test_failed"));
	}

	/**
	 * Under privileged-only reporting a timeout, which arrives wrapped as
	 * privileged, is unwrapped and shown with its prefixed text, as before.
	 */
	@Test
	void privilegedOnlyStillShowsAWrappedTimeout() throws Exception {
		TestContext privileged = TestContextFixtures.of(Fixtures.class, "privilegedOnly", TestType.PUBLIC); //$NON-NLS-1$
		String timeout = Messages.localized("timeout.failure_message", "1 s"); //$NON-NLS-1$ //$NON-NLS-2$

		Throwable reported = ReportingUtils.processThrowable(new PrivilegedException(new SecurityException(timeout)),
				privileged);

		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(timeout);
	}

	/** A failure whose message cannot be read. */
	static class UnreadableMessageFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/**
		 * Refuses to give the message.
		 *
		 * @return never
		 */
		@Override
		public String getMessage() {
			throw new IllegalStateException("no message");
		}
	}

	/** A test body that finishes gives its result back unchanged. */
	@Test
	void finishedTestBodyGivesItsResult() throws Throwable {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC);

		assertThat(ReportingUtils.doProceedAndPostProcess(() -> "result", visible)).isEqualTo("result");
	}

	/** A failing test body is reported as its processed failure. */
	@Test
	void failingTestBodyIsReportedProcessed() throws Exception {
		TestContext hidden = TestContextFixtures.of(Fixtures.class, "plain", TestType.HIDDEN);

		SecurityException reported = assertThrows(SecurityException.class,
				() -> ReportingUtils.doProceedAndPostProcess(() -> {
					throw new IllegalStateException(STUDENT_SECRET);
				}, hidden));

		assertHiddenFailure(reported);
	}

	/**
	 * A {@link SecurityException} without a message is not an internal Ares fault
	 * and is reported as a cleaned copy.
	 */
	@Test
	void securityExceptionWithoutMessageIsNoInternalFault() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC);

		SecurityException original = new SecurityException();

		Throwable reported = ReportingUtils.processThrowable(original, visible);

		assertThat(reported).isNotSameAs(original).isExactlyInstanceOf(SecurityException.class).hasMessage(null);
	}

	/**
	 * A failure whose message cannot be read is reported as the fixed text that it
	 * cannot be shown, naming its type.
	 */
	@Test
	void unreadableFailureIsReportedAsNotDisplayable() throws Exception {
		TestContext visible = TestContextFixtures.of(Fixtures.class, "plain", TestType.PUBLIC);
		String name = UnreadableMessageFailure.class.getName();

		Throwable reported = inLocale(Locale.ENGLISH,
				() -> ReportingUtils.processThrowable(new UnreadableMessageFailure(), visible));
		String expected = inLocale(Locale.ENGLISH,
				() -> Messages.localized("sanitization.sanitization_failure", name,
						Messages.localized("sanitization.sanitization_exception_message",
								UnreadableMessageFailure.class.toString(),
								"java.lang.IllegalStateException: no message")));

		assertRedacted(reported);
		assertThat(reported.getMessage()).isEqualTo(expected);
	}

	/**
	 * Checks that a fixed Ares text is a plain {@link SecurityException} that
	 * carries nothing else: no cause, no suppressed failure and no student text.
	 *
	 * @param reported the failure to check
	 */
	private static void assertRedacted(Throwable reported) {
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasNoCause();
		assertThat(reported.getSuppressed()).isEmpty();
		assertThat(reported.getMessage()).doesNotContain(STUDENT_SECRET);
	}

	/**
	 * Checks that a hidden result is the fixed hidden failure: a
	 * {@link SecurityException} with the hidden-failure text and no cause,
	 * suppressed failure or stack.
	 *
	 * @param reported the failure to check
	 */
	private static void assertHiddenFailure(Throwable reported) {
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasNoCause()
				.hasMessage(Messages.localized("test_guard.hidden_test_failed"));
		assertThat(reported.getSuppressed()).isEmpty();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * Runs a step with the given locale as default and returns its result.
	 *
	 * @param <T>    the type of the result
	 * @param locale the locale to use
	 * @param step   the step to run
	 * @return the result of the step
	 */
	private static <T> T inLocale(Locale locale, Supplier<T> step) {
		Object[] result = new Object[1];
		AdviceActionWording.inLocale(locale, () -> {
			result[0] = step.get();
			return ""; //$NON-NLS-1$
		});
		@SuppressWarnings("unchecked")
		T typed = (T) result[0];
		return typed;
	}
}
