package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import java.util.Locale;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.PolicyBehaviorCacheUser;
import de.tum.cit.ase.ares.testutilities.CustomConditions.Option;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Checks that a test cannot overwrite the policy file its class runs under:
 * Ares refuses the change and keeps what it read before the first test, for a
 * public class, for public methods and for one shared instance, and a method's
 * own policy still gives that method its own schedule.
 */
@UserBased(PolicyBehaviorCacheUser.class)
class PolicyBehaviorCacheTest {

	/** The results of running {@link PolicyBehaviorCacheUser}. */
	@UserTestResults
	private static Events tests;

	/** The three ways the class is supervised. */
	private static final int VARIANTS = 3;

	/**
	 * The language {@code @UseLocale} sets for the fixture class, in which its
	 * failures are worded whatever the default language of the machine.
	 */
	private static final Locale FIXTURE_LOCALE = Locale
			.forLanguageTag(PolicyBehaviorCacheUser.class.getAnnotation(UseLocale.class).value());

	/** What a hidden test reports before the deadline read before the overwrite. */
	private static final String BEFORE_DEADLINE = AdviceActionWording.inLocale(FIXTURE_LOCALE,
			() -> Messages.localized("test_guard.hidden_test_before_deadline_message",
					TestGuardUtils.deadlineInMessages(TestGuardUtils.parseDeadline("2200-01-01 00:00 UTC"))));

	/** Why Ares refuses a change of the policy file. */
	private static final String PROTECTED = AdviceActionWording.inLocale(FIXTURE_LOCALE,
			() -> Messages.localized("security.advice.denial.reason.policy.file.protected"));

	/** The overwrite is refused in every variant. */
	@TestTest
	void overwritingThePolicyIsRefused() {
		tests.assertThatEvents().haveExactly(VARIANTS,
				testFailedWith("a_overwritesThePolicy", SecurityException.class, PROTECTED, Option.MESSAGE_CONTAINS));
	}

	/** A hidden test is still held back by the deadline read before. */
	@TestTest
	void hiddenTestKeepsTheDeadline() {
		tests.assertThatEvents().haveExactly(VARIANTS, testFailedWith("b_hiddenTestKeepsTheDeadline",
				SecurityException.class, BEFORE_DEADLINE, Option.MESSAGE_CONTAINS));
	}

	/** A public test still runs, and its own overwrite is refused too. */
	@TestTest
	void publicTestIsRefusedToo() {
		tests.assertThatEvents().haveExactly(VARIANTS, testFailedWith("c_publicTestIsRefusedToo",
				SecurityException.class, PROTECTED, Option.MESSAGE_CONTAINS));
	}

	/**
	 * A method with its own policy follows that policy's passed deadline, and the
	 * class's policy file stays protected from it.
	 */
	@TestTest
	void methodPolicyHasItsOwnDeadline() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("d_methodPolicyHasItsOwnDeadline"));
	}
}
