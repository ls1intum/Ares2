package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import java.util.Locale;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.testuser.HiddenTestsPolicyUser;
import de.tum.cit.ase.ares.testutilities.CustomConditions.Option;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Checks that the policy's hidden-test schedule holds back and releases hidden
 * tests, naming the deadline, that annotations still win over the policy's
 * setting for unlisted tests, and that an unmatched or contradicting entry or a
 * missing visibility switch fails.
 */
@UserBased(HiddenTestsPolicyUser.class)
class HiddenTestsPolicyTest {

	/** The message of a hidden test held back before the policy's deadline. */
	private static final String BEFORE_DEADLINE = beforeDeadline("2200-01-01 00:00 UTC", 0);

	/**
	 * The message of a hidden test held back before the policy's passed deadline
	 * plus the annotation's extension of 365000 days.
	 */
	private static final String BEFORE_EXTENDED_DEADLINE = beforeDeadline("2000-01-01 00:00 UTC", 365_000);

	/** The results of running {@link HiddenTestsPolicyUser}. */
	@UserTestResults
	private static Events tests;

	/** A passed policy deadline releases a hidden test. */
	@TestTest
	void policyPastDeadlineRuns() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("policyPastDeadlineRuns"));
	}

	/** A future policy deadline holds a hidden test back. */
	@TestTest
	void policyFutureDeadlineBlocks() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("policyFutureDeadlineBlocks", SecurityException.class, BEFORE_DEADLINE));
	}

	/** An annotation's extension adds to the policy's deadline. */
	@TestTest
	void annotationExtensionAddsToThePolicy() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("annotationExtensionAddsToThePolicy",
				SecurityException.class, BEFORE_EXTENDED_DEADLINE));
	}

	/** A method deadline wins over the policy's. */
	@TestTest
	void methodDeadlineWinsOverThePolicy() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("methodDeadlineWinsOverThePolicy"));
	}

	/** The policy's always-run-before date releases a hidden test. */
	@TestTest
	void policyAlwaysRunBeforeRuns() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("policyAlwaysRunBeforeRuns"));
	}

	/** A public test ignores the policy's deadline. */
	@TestTest
	void publicTestIgnoresThePolicyDeadline() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("publicTestIgnoresThePolicyDeadline"));
	}

	/**
	 * A list entry that contradicts a test's annotation is refused, naming both.
	 */
	@TestTest
	void contradictingListEntryIsRefused() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("contradictingListEntryIsRefused",
				SecurityException.class,
				"theFollowingTestsAreHidden entry \"de.tum.cit.ase.ares.integration.testuser.HiddenTestsPolicyUser\" contradicts the annotation @PublicTest",
				Option.MESSAGE_CONTAINS));
	}

	/** An unmatched list entry fails a public test, naming the entry. */
	@TestTest
	void unmatchedEntryFailsAPublicTest() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unmatchedEntryFailsAPublicTest",
				SecurityException.class, "HiddenTestsPolicyUser#noSuchTest", Option.MESSAGE_CONTAINS));
	}

	/** A public annotation wins over a policy that hides unlisted tests. */
	@TestTest
	void annotationWinsWhenUnlistedTestsAreHidden() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("annotationWinsWhenUnlistedTestsAreHidden"));
	}

	/** An unmatched public entry fails a public test, naming the list and entry. */
	@TestTest
	void unmatchedPublicEntryFailsAPublicTest() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unmatchedPublicEntryFailsAPublicTest",
				SecurityException.class,
				"theFollowingTestsArePublic entry \"de.tum.cit.ase.ares.integration.testuser.HiddenTestsPolicyUser#noSuchPublicTest\"",
				Option.MESSAGE_CONTAINS));
	}

	/** A policy without the visibility switch fails, naming the policy file. */
	@TestTest
	void aPolicyWithoutTheUnlistedSwitchFailsATest() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("aPolicyWithoutTheUnlistedSwitchFailsATest",
				SecurityException.class, "PolicyHiddenTestsWithoutSwitchUser.yaml", Option.MESSAGE_CONTAINS));
	}

	/**
	 * The message of a hidden test held back before a deadline, in English, the
	 * language the fixture runs in, whatever the machine's language.
	 *
	 * @param deadline  the deadline as the policy states it.
	 * @param extension days the annotation adds.
	 * @return the message
	 */
	private static String beforeDeadline(String deadline, long extension) {
		Locale displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
			return Messages.localized("test_guard.hidden_test_before_deadline_message",
					TestGuardUtils.deadlineInMessages(TestGuardUtils.parseDeadline(deadline).plusDays(extension)));
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, displayLocale);
		}
	}
}
