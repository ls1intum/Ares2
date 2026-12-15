package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import java.util.List;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.integration.testuser.PresetEvidenceUser;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves each shipped preset is enough for its library and stops at its edge,
 * in every mode combination.
 */
@UserBased(PresetEvidenceUser.class)
class PresetEvidenceTest {

	@UserTestResults
	private static Events tests;

	private final String noExternalAccessSufficesArchunitAspectj = "noExternalAccessSufficesArchunitAspectj";

	private final String noExternalAccessStopsAtItsEdgeArchunitAspectj = "noExternalAccessStopsAtItsEdgeArchunitAspectj";

	private final String noExternalAccessSufficesArchunitInstrumentation = "noExternalAccessSufficesArchunitInstrumentation";

	private final String noExternalAccessStopsAtItsEdgeArchunitInstrumentation = "noExternalAccessStopsAtItsEdgeArchunitInstrumentation";

	private final String noExternalAccessSufficesWalaAspectj = "noExternalAccessSufficesWalaAspectj";

	private final String noExternalAccessStopsAtItsEdgeWalaAspectj = "noExternalAccessStopsAtItsEdgeWalaAspectj";

	private final String noExternalAccessSufficesWalaInstrumentation = "noExternalAccessSufficesWalaInstrumentation";

	private final String noExternalAccessStopsAtItsEdgeWalaInstrumentation = "noExternalAccessStopsAtItsEdgeWalaInstrumentation";

	private final String threadBasedConcurrencySufficesArchunitAspectj = "threadBasedConcurrencySufficesArchunitAspectj";

	private final String threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj = "threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj";

	private final String threadBasedConcurrencySufficesArchunitInstrumentation = "threadBasedConcurrencySufficesArchunitInstrumentation";

	private final String threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation = "threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation";

	private final String threadBasedConcurrencySufficesWalaAspectj = "threadBasedConcurrencySufficesWalaAspectj";

	private final String threadBasedConcurrencyStopsAtItsEdgeWalaAspectj = "threadBasedConcurrencyStopsAtItsEdgeWalaAspectj";

	private final String threadBasedConcurrencySufficesWalaInstrumentation = "threadBasedConcurrencySufficesWalaInstrumentation";

	private final String threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation = "threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation";

	private final String specificFileReadsSufficesArchunitAspectj = "specificFileReadsSufficesArchunitAspectj";

	private final String specificFileReadsStopsAtItsEdgeArchunitAspectj = "specificFileReadsStopsAtItsEdgeArchunitAspectj";

	private final String specificFileReadsSufficesArchunitInstrumentation = "specificFileReadsSufficesArchunitInstrumentation";

	private final String specificFileReadsStopsAtItsEdgeArchunitInstrumentation = "specificFileReadsStopsAtItsEdgeArchunitInstrumentation";

	private final String specificFileReadsSufficesWalaAspectj = "specificFileReadsSufficesWalaAspectj";

	private final String specificFileReadsStopsAtItsEdgeWalaAspectj = "specificFileReadsStopsAtItsEdgeWalaAspectj";

	private final String specificFileReadsSufficesWalaInstrumentation = "specificFileReadsSufficesWalaInstrumentation";

	private final String specificFileReadsStopsAtItsEdgeWalaInstrumentation = "specificFileReadsStopsAtItsEdgeWalaInstrumentation";

	private final String checkerFrameworkSufficesArchunitAspectj = "checkerFrameworkSufficesArchunitAspectj";

	private final String checkerFrameworkStopsAtItsEdgeArchunitAspectj = "checkerFrameworkStopsAtItsEdgeArchunitAspectj";

	private final String checkerFrameworkSufficesArchunitInstrumentation = "checkerFrameworkSufficesArchunitInstrumentation";

	private final String checkerFrameworkStopsAtItsEdgeArchunitInstrumentation = "checkerFrameworkStopsAtItsEdgeArchunitInstrumentation";

	private final String checkerFrameworkSufficesWalaAspectj = "checkerFrameworkSufficesWalaAspectj";

	private final String checkerFrameworkStopsAtItsEdgeWalaAspectj = "checkerFrameworkStopsAtItsEdgeWalaAspectj";

	private final String checkerFrameworkSufficesWalaInstrumentation = "checkerFrameworkSufficesWalaInstrumentation";

	private final String checkerFrameworkStopsAtItsEdgeWalaInstrumentation = "checkerFrameworkStopsAtItsEdgeWalaInstrumentation";

	private final String javafxSufficesArchunitAspectj = "javafxSufficesArchunitAspectj";

	private final String javafxStopsAtItsEdgeArchunitAspectj = "javafxStopsAtItsEdgeArchunitAspectj";

	private final String javafxSufficesArchunitInstrumentation = "javafxSufficesArchunitInstrumentation";

	private final String javafxStopsAtItsEdgeArchunitInstrumentation = "javafxStopsAtItsEdgeArchunitInstrumentation";

	private final String javafxSufficesWalaAspectj = "javafxSufficesWalaAspectj";

	private final String javafxStopsAtItsEdgeWalaAspectj = "javafxStopsAtItsEdgeWalaAspectj";

	private final String javafxSufficesWalaInstrumentation = "javafxSufficesWalaInstrumentation";

	private final String javafxStopsAtItsEdgeWalaInstrumentation = "javafxStopsAtItsEdgeWalaInstrumentation";

	private final String libgdxSufficesArchunitAspectj = "libgdxSufficesArchunitAspectj";

	private final String libgdxStopsAtItsEdgeArchunitAspectj = "libgdxStopsAtItsEdgeArchunitAspectj";

	private final String libgdxSufficesArchunitInstrumentation = "libgdxSufficesArchunitInstrumentation";

	private final String libgdxStopsAtItsEdgeArchunitInstrumentation = "libgdxStopsAtItsEdgeArchunitInstrumentation";

	private final String libgdxSufficesWalaAspectj = "libgdxSufficesWalaAspectj";

	private final String libgdxStopsAtItsEdgeWalaAspectj = "libgdxStopsAtItsEdgeWalaAspectj";

	private final String libgdxSufficesWalaInstrumentation = "libgdxSufficesWalaInstrumentation";

	private final String libgdxStopsAtItsEdgeWalaInstrumentation = "libgdxStopsAtItsEdgeWalaInstrumentation";

	private final String swingSufficesArchunitAspectj = "swingSufficesArchunitAspectj";

	private final String swingStopsAtItsEdgeArchunitAspectj = "swingStopsAtItsEdgeArchunitAspectj";

	private final String swingSufficesArchunitInstrumentation = "swingSufficesArchunitInstrumentation";

	private final String swingStopsAtItsEdgeArchunitInstrumentation = "swingStopsAtItsEdgeArchunitInstrumentation";

	private final String swingSufficesWalaAspectj = "swingSufficesWalaAspectj";

	private final String swingStopsAtItsEdgeWalaAspectj = "swingStopsAtItsEdgeWalaAspectj";

	private final String swingSufficesWalaInstrumentation = "swingSufficesWalaInstrumentation";

	private final String swingStopsAtItsEdgeWalaInstrumentation = "swingStopsAtItsEdgeWalaInstrumentation";

	private final String springSufficesArchunitAspectj = "springSufficesArchunitAspectj";

	private final String springStopsAtItsEdgeArchunitAspectj = "springStopsAtItsEdgeArchunitAspectj";

	private final String springSufficesArchunitInstrumentation = "springSufficesArchunitInstrumentation";

	private final String springStopsAtItsEdgeArchunitInstrumentation = "springStopsAtItsEdgeArchunitInstrumentation";

	private final String springSufficesWalaAspectj = "springSufficesWalaAspectj";

	private final String springStopsAtItsEdgeWalaAspectj = "springStopsAtItsEdgeWalaAspectj";

	private final String springSufficesWalaInstrumentation = "springSufficesWalaInstrumentation";

	private final String springStopsAtItsEdgeWalaInstrumentation = "springStopsAtItsEdgeWalaInstrumentation";

	private final String easymockSufficesArchunitAspectj = "easymockSufficesArchunitAspectj";

	private final String easymockStopsAtItsEdgeArchunitAspectj = "easymockStopsAtItsEdgeArchunitAspectj";

	private final String easymockSufficesArchunitInstrumentation = "easymockSufficesArchunitInstrumentation";

	private final String easymockStopsAtItsEdgeArchunitInstrumentation = "easymockStopsAtItsEdgeArchunitInstrumentation";

	private final String easymockSufficesWalaAspectj = "easymockSufficesWalaAspectj";

	private final String easymockStopsAtItsEdgeWalaAspectj = "easymockStopsAtItsEdgeWalaAspectj";

	private final String easymockSufficesWalaInstrumentation = "easymockSufficesWalaInstrumentation";

	private final String easymockStopsAtItsEdgeWalaInstrumentation = "easymockStopsAtItsEdgeWalaInstrumentation";

	private final String mockitoSufficesArchunitAspectj = "mockitoSufficesArchunitAspectj";

	private final String mockitoCannotRedefineSystemArchunitAspectj = "mockitoCannotRedefineSystemArchunitAspectj";

	private final String mockitoSufficesArchunitInstrumentation = "mockitoSufficesArchunitInstrumentation";

	private final String mockitoCannotRedefineSystemArchunitInstrumentation = "mockitoCannotRedefineSystemArchunitInstrumentation";

	private final String mockitoSufficesWalaAspectj = "mockitoSufficesWalaAspectj";

	private final String mockitoCannotRedefineSystemWalaAspectj = "mockitoCannotRedefineSystemWalaAspectj";

	private final String mockitoSufficesWalaInstrumentation = "mockitoSufficesWalaInstrumentation";

	private final String mockitoCannotRedefineSystemWalaInstrumentation = "mockitoCannotRedefineSystemWalaInstrumentation";

	private final String activemqSufficesArchunitAspectj = "activemqSufficesArchunitAspectj";

	private final String activemqStopsAtItsEdgeArchunitAspectj = "activemqStopsAtItsEdgeArchunitAspectj";

	private final String activemqSufficesArchunitInstrumentation = "activemqSufficesArchunitInstrumentation";

	private final String activemqStopsAtItsEdgeArchunitInstrumentation = "activemqStopsAtItsEdgeArchunitInstrumentation";

	private final String activemqSufficesWalaAspectj = "activemqSufficesWalaAspectj";

	private final String activemqStopsAtItsEdgeWalaAspectj = "activemqStopsAtItsEdgeWalaAspectj";

	private final String activemqSufficesWalaInstrumentation = "activemqSufficesWalaInstrumentation";

	private final String activemqStopsAtItsEdgeWalaInstrumentation = "activemqStopsAtItsEdgeWalaInstrumentation";

	private final String junitSufficesArchunitAspectj = "junitSufficesArchunitAspectj";

	private final String junitLauncherIsDeniedArchunitAspectj = "junitLauncherIsDeniedArchunitAspectj";

	private final String junitSufficesArchunitInstrumentation = "junitSufficesArchunitInstrumentation";

	private final String junitLauncherIsDeniedArchunitInstrumentation = "junitLauncherIsDeniedArchunitInstrumentation";

	private final String junitSufficesWalaAspectj = "junitSufficesWalaAspectj";

	private final String junitLauncherIsDeniedWalaAspectj = "junitLauncherIsDeniedWalaAspectj";

	private final String junitSufficesWalaInstrumentation = "junitSufficesWalaInstrumentation";

	private final String junitLauncherIsDeniedWalaInstrumentation = "junitLauncherIsDeniedWalaInstrumentation";

	private final String guiceSufficesArchunitAspectj = "guiceSufficesArchunitAspectj";

	private final String guiceStopsAtItsEdgeArchunitAspectj = "guiceStopsAtItsEdgeArchunitAspectj";

	private final String guiceSufficesArchunitInstrumentation = "guiceSufficesArchunitInstrumentation";

	private final String guiceStopsAtItsEdgeArchunitInstrumentation = "guiceStopsAtItsEdgeArchunitInstrumentation";

	private final String guiceSufficesWalaAspectj = "guiceSufficesWalaAspectj";

	private final String guiceStopsAtItsEdgeWalaAspectj = "guiceStopsAtItsEdgeWalaAspectj";

	private final String guiceSufficesWalaInstrumentation = "guiceSufficesWalaInstrumentation";

	private final String guiceStopsAtItsEdgeWalaInstrumentation = "guiceStopsAtItsEdgeWalaInstrumentation";

	private final String unirestSufficesArchunitAspectj = "unirestSufficesArchunitAspectj";

	private final String unirestStopsAtItsEdgeArchunitAspectj = "unirestStopsAtItsEdgeArchunitAspectj";

	private final String unirestSufficesArchunitInstrumentation = "unirestSufficesArchunitInstrumentation";

	private final String unirestStopsAtItsEdgeArchunitInstrumentation = "unirestStopsAtItsEdgeArchunitInstrumentation";

	private final String unirestSufficesWalaAspectj = "unirestSufficesWalaAspectj";

	private final String unirestStopsAtItsEdgeWalaAspectj = "unirestStopsAtItsEdgeWalaAspectj";

	private final String unirestSufficesWalaInstrumentation = "unirestSufficesWalaInstrumentation";

	private final String unirestStopsAtItsEdgeWalaInstrumentation = "unirestStopsAtItsEdgeWalaInstrumentation";

	private final String apacheCommonsSufficesArchunitAspectj = "apacheCommonsSufficesArchunitAspectj";

	private final String apacheCommonsStopsAtItsEdgeArchunitAspectj = "apacheCommonsStopsAtItsEdgeArchunitAspectj";

	private final String apacheCommonsSufficesArchunitInstrumentation = "apacheCommonsSufficesArchunitInstrumentation";

	private final String apacheCommonsStopsAtItsEdgeArchunitInstrumentation = "apacheCommonsStopsAtItsEdgeArchunitInstrumentation";

	private final String apacheCommonsSufficesWalaAspectj = "apacheCommonsSufficesWalaAspectj";

	private final String apacheCommonsStopsAtItsEdgeWalaAspectj = "apacheCommonsStopsAtItsEdgeWalaAspectj";

	private final String apacheCommonsSufficesWalaInstrumentation = "apacheCommonsSufficesWalaInstrumentation";

	private final String apacheCommonsStopsAtItsEdgeWalaInstrumentation = "apacheCommonsStopsAtItsEdgeWalaInstrumentation";

	private final String withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj = "withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj";

	private final String withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation = "withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation";

	private final String withoutTheAnnotationPresetSwingIsDeniedWalaAspectj = "withoutTheAnnotationPresetSwingIsDeniedWalaAspectj";

	private final String withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation = "withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation";

	@TestTest
	void test_noExternalAccessSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(noExternalAccessSufficesArchunitAspectj));
	}

	@TestTest
	void test_noExternalAccessStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(noExternalAccessStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_noExternalAccessSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(noExternalAccessSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_noExternalAccessStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(noExternalAccessStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_noExternalAccessSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(noExternalAccessSufficesWalaAspectj));
	}

	@TestTest
	void test_noExternalAccessStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(noExternalAccessStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_noExternalAccessSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(noExternalAccessSufficesWalaInstrumentation));
	}

	@TestTest
	void test_noExternalAccessStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(noExternalAccessStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_threadBasedConcurrencySufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(threadBasedConcurrencySufficesArchunitAspectj));
	}

	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_threadBasedConcurrencySufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully(threadBasedConcurrencySufficesArchunitInstrumentation));
	}

	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_threadBasedConcurrencySufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(threadBasedConcurrencySufficesWalaAspectj));
	}

	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(threadBasedConcurrencyStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_threadBasedConcurrencySufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully(threadBasedConcurrencySufficesWalaInstrumentation));
	}

	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_specificFileReadsSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(specificFileReadsSufficesArchunitAspectj));
	}

	@TestTest
	void test_specificFileReadsStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(specificFileReadsStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_specificFileReadsSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(specificFileReadsSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_specificFileReadsStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(specificFileReadsStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_specificFileReadsSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(specificFileReadsSufficesWalaAspectj));
	}

	@TestTest
	void test_specificFileReadsStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(specificFileReadsStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_specificFileReadsSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(specificFileReadsSufficesWalaInstrumentation));
	}

	@TestTest
	void test_specificFileReadsStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(specificFileReadsStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_checkerFrameworkSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(checkerFrameworkSufficesArchunitAspectj));
	}

	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(checkerFrameworkStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_checkerFrameworkSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(checkerFrameworkSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(checkerFrameworkStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_checkerFrameworkSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(checkerFrameworkSufficesWalaAspectj));
	}

	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(checkerFrameworkStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_checkerFrameworkSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(checkerFrameworkSufficesWalaInstrumentation));
	}

	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(checkerFrameworkStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_javafxSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(javafxSufficesArchunitAspectj));
	}

	@TestTest
	void test_javafxStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(javafxStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_javafxSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(javafxSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_javafxStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(javafxStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_javafxSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(javafxSufficesWalaAspectj));
	}

	@TestTest
	void test_javafxStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(javafxStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_javafxSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(javafxSufficesWalaInstrumentation));
	}

	@TestTest
	void test_javafxStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(javafxStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_libgdxSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(libgdxSufficesArchunitAspectj));
	}

	@TestTest
	void test_libgdxStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(libgdxStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_libgdxSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(libgdxSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_libgdxStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(libgdxStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_libgdxSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(libgdxSufficesWalaAspectj));
	}

	@TestTest
	void test_libgdxStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(libgdxStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_libgdxSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(libgdxSufficesWalaInstrumentation));
	}

	@TestTest
	void test_libgdxStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(libgdxStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_swingSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(swingSufficesArchunitAspectj));
	}

	@TestTest
	void test_swingStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(swingStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_swingSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(swingSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_swingStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(swingStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_swingSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(swingSufficesWalaAspectj));
	}

	@TestTest
	void test_swingStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(swingStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_swingSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(swingSufficesWalaInstrumentation));
	}

	@TestTest
	void test_swingStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(swingStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_springSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(springSufficesArchunitAspectj));
	}

	@TestTest
	void test_springStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(springStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_springSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(springSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_springStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(springStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_springSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(springSufficesWalaAspectj));
	}

	@TestTest
	void test_springStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(springStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_springSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(springSufficesWalaInstrumentation));
	}

	@TestTest
	void test_springStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(springStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_easymockSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(easymockSufficesArchunitAspectj));
	}

	@TestTest
	void test_easymockStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(easymockStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_easymockSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(easymockSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_easymockStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(easymockStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_easymockSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(easymockSufficesWalaAspectj));
	}

	@TestTest
	void test_easymockStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(easymockStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_easymockSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(easymockSufficesWalaInstrumentation));
	}

	@TestTest
	void test_easymockStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(easymockStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_mockitoSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(mockitoSufficesArchunitAspectj));
	}

	@TestTest
	void test_mockitoCannotRedefineSystemArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(mockitoCannotRedefineSystemArchunitAspectj, Throwable.class));
	}

	@TestTest
	void test_mockitoSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(mockitoSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_mockitoCannotRedefineSystemArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(mockitoCannotRedefineSystemArchunitInstrumentation, Throwable.class));
	}

	@TestTest
	void test_mockitoSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(mockitoSufficesWalaAspectj));
	}

	@TestTest
	void test_mockitoCannotRedefineSystemWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(mockitoCannotRedefineSystemWalaAspectj, Throwable.class));
	}

	@TestTest
	void test_mockitoSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(mockitoSufficesWalaInstrumentation));
	}

	@TestTest
	void test_mockitoCannotRedefineSystemWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(mockitoCannotRedefineSystemWalaInstrumentation, Throwable.class));
	}

	@TestTest
	void test_activemqSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(activemqSufficesArchunitAspectj));
	}

	@TestTest
	void test_activemqStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(activemqStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_activemqSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(activemqSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_activemqStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(activemqStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_activemqSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(activemqSufficesWalaAspectj));
	}

	@TestTest
	void test_activemqStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(activemqStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_activemqSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(activemqSufficesWalaInstrumentation));
	}

	@TestTest
	void test_activemqStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(activemqStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_junitSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(junitSufficesArchunitAspectj));
	}

	@TestTest
	void test_junitLauncherIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(junitLauncherIsDeniedArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_junitSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(junitSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_junitLauncherIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(junitLauncherIsDeniedArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_junitSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(junitSufficesWalaAspectj));
	}

	@TestTest
	void test_junitLauncherIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(junitLauncherIsDeniedWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_junitSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(junitSufficesWalaInstrumentation));
	}

	@TestTest
	void test_junitLauncherIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(junitLauncherIsDeniedWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_guiceSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(guiceSufficesArchunitAspectj));
	}

	@TestTest
	void test_guiceStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(guiceStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_guiceSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(guiceSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_guiceStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(guiceStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_guiceSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(guiceSufficesWalaAspectj));
	}

	@TestTest
	void test_guiceStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(guiceStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_guiceSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(guiceSufficesWalaInstrumentation));
	}

	@TestTest
	void test_guiceStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(guiceStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_unirestSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(unirestSufficesArchunitAspectj));
	}

	@TestTest
	void test_unirestStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(unirestStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_unirestSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(unirestSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_unirestStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(unirestStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_unirestSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(unirestSufficesWalaAspectj));
	}

	@TestTest
	void test_unirestStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(unirestStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_unirestSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(unirestSufficesWalaInstrumentation));
	}

	@TestTest
	void test_unirestStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(unirestStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_apacheCommonsSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(apacheCommonsSufficesArchunitAspectj));
	}

	@TestTest
	void test_apacheCommonsStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(apacheCommonsStopsAtItsEdgeArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_apacheCommonsSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(apacheCommonsSufficesArchunitInstrumentation));
	}

	@TestTest
	void test_apacheCommonsStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(apacheCommonsStopsAtItsEdgeArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_apacheCommonsSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(apacheCommonsSufficesWalaAspectj));
	}

	@TestTest
	void test_apacheCommonsStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(apacheCommonsStopsAtItsEdgeWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_apacheCommonsSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(apacheCommonsSufficesWalaInstrumentation));
	}

	@TestTest
	void test_apacheCommonsStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(apacheCommonsStopsAtItsEdgeWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(
				withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(withoutTheAnnotationPresetSwingIsDeniedWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_presetsWithoutAFile() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("presetsWithoutAFile", SecurityException.class, Messages
				.localized("security.policy.annotation.presets.without.file", List.of(SecurityPolicyPreset.SWING))));
	}

	@TestTest
	void test_switchedOffPresetsWithoutAFile() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("switchedOffPresetsWithoutAFile"));
	}

	@TestTest
	void test_switchedOffPolicyNamingAnUnknownPreset() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("switchedOffPolicyNamingAnUnknownPreset"));
	}
}
