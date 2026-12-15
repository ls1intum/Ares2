package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.PolicyInheritanceUser;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves that a parent file's grants are enforced and that the parent is
 * protected from student code.
 */
@UserBased(PolicyInheritanceUser.class)
class PolicyInheritanceTest {

	@UserTestResults
	private static Events tests;

	private final String aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj = "aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj";

	private final String rewritingTheParentIsDeniedArchunitAspectj = "rewritingTheParentIsDeniedArchunitAspectj";

	private final String aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation = "aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation";

	private final String rewritingTheParentIsDeniedArchunitInstrumentation = "rewritingTheParentIsDeniedArchunitInstrumentation";

	private final String aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj = "aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj";

	private final String rewritingTheParentIsDeniedWalaAspectj = "rewritingTheParentIsDeniedWalaAspectj";

	private final String aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation = "aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation";

	private final String rewritingTheParentIsDeniedWalaInstrumentation = "rewritingTheParentIsDeniedWalaInstrumentation";

	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully(aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj));
	}

	@TestTest
	void test_rewritingTheParentIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(rewritingTheParentIsDeniedArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully(aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation));
	}

	@TestTest
	void test_rewritingTheParentIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(rewritingTheParentIsDeniedArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj));
	}

	@TestTest
	void test_rewritingTheParentIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(rewritingTheParentIsDeniedWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully(aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation));
	}

	@TestTest
	void test_rewritingTheParentIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(rewritingTheParentIsDeniedWalaInstrumentation, SecurityException.class));
	}
}
