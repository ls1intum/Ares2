package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.PolicyInheritanceUser;
import de.tum.cit.ase.ares.testutilities.CustomConditions.Option;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves that a parent file's grants are enforced and that the parent is
 * protected from student code.
 */
@UserBased(PolicyInheritanceUser.class)
class PolicyInheritanceTest {

	/** The events of every test in {@link PolicyInheritanceUser}. */
	@UserTestResults
	private static Events tests;

	/**
	 * A refusal that names the write and the parent file, across the lines of the
	 * message.
	 */
	private static final String PARENT_WRITE_REFUSAL = "(?s).*tried to illegally overwrite the file \\S*PolicyInheritanceParent\\.yaml via .*";

	/**
	 * Checks that {@code aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj}
	 * finishes successfully.
	 */
	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj"));
	}

	/**
	 * Checks that {@code rewritingTheParentIsDeniedArchunitAspectj} fails with an
	 * Ares refusal of the write that names the parent file.
	 */
	@TestTest
	void test_rewritingTheParentIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("rewritingTheParentIsDeniedArchunitAspectj",
				SecurityException.class, PARENT_WRITE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation}
	 * finishes successfully.
	 */
	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code rewritingTheParentIsDeniedArchunitInstrumentation} fails
	 * with an Ares refusal of the write that names the parent file.
	 */
	@TestTest
	void test_rewritingTheParentIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("rewritingTheParentIsDeniedArchunitInstrumentation",
				SecurityException.class, PARENT_WRITE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj"));
	}

	/**
	 * Checks that {@code rewritingTheParentIsDeniedWalaAspectj} fails with an Ares
	 * refusal of the write that names the parent file.
	 */
	@TestTest
	void test_rewritingTheParentIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("rewritingTheParentIsDeniedWalaAspectj",
				SecurityException.class, PARENT_WRITE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation}
	 * finishes successfully.
	 */
	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation"));
	}

	/**
	 * Checks that {@code rewritingTheParentIsDeniedWalaInstrumentation} fails with
	 * an Ares refusal of the write that names the parent file.
	 */
	@TestTest
	void test_rewritingTheParentIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("rewritingTheParentIsDeniedWalaInstrumentation",
				SecurityException.class, PARENT_WRITE_REFUSAL, Option.MESSAGE_REGEX));
	}
}
