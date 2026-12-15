package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.PresetMergeUser;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves that presets reach real enforcement: both presets grant, nothing else
 * does, and the larger thread count wins.
 */
@UserBased(PresetMergeUser.class)
class PresetMergeTest {

	@UserTestResults
	private static Events tests;

	private final String bothPresetsGrantArchunitAspectj = "bothPresetsGrantArchunitAspectj";

	private final String whatNeitherPresetGrantsIsDeniedArchunitAspectj = "whatNeitherPresetGrantsIsDeniedArchunitAspectj";

	private final String theLargerThreadCountWinsArchunitAspectj = "theLargerThreadCountWinsArchunitAspectj";

	private final String bothPresetsGrantArchunitInstrumentation = "bothPresetsGrantArchunitInstrumentation";

	private final String whatNeitherPresetGrantsIsDeniedArchunitInstrumentation = "whatNeitherPresetGrantsIsDeniedArchunitInstrumentation";

	private final String theLargerThreadCountWinsArchunitInstrumentation = "theLargerThreadCountWinsArchunitInstrumentation";

	private final String bothPresetsGrantWalaAspectj = "bothPresetsGrantWalaAspectj";

	private final String whatNeitherPresetGrantsIsDeniedWalaAspectj = "whatNeitherPresetGrantsIsDeniedWalaAspectj";

	private final String theLargerThreadCountWinsWalaAspectj = "theLargerThreadCountWinsWalaAspectj";

	private final String bothPresetsGrantWalaInstrumentation = "bothPresetsGrantWalaInstrumentation";

	private final String whatNeitherPresetGrantsIsDeniedWalaInstrumentation = "whatNeitherPresetGrantsIsDeniedWalaInstrumentation";

	private final String theLargerThreadCountWinsWalaInstrumentation = "theLargerThreadCountWinsWalaInstrumentation";

	@TestTest
	void test_bothPresetsGrantArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(bothPresetsGrantArchunitAspectj));
	}

	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(whatNeitherPresetGrantsIsDeniedArchunitAspectj, SecurityException.class));
	}

	@TestTest
	void test_theLargerThreadCountWinsArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(theLargerThreadCountWinsArchunitAspectj));
	}

	@TestTest
	void test_bothPresetsGrantArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(bothPresetsGrantArchunitInstrumentation));
	}

	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(whatNeitherPresetGrantsIsDeniedArchunitInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_theLargerThreadCountWinsArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(theLargerThreadCountWinsArchunitInstrumentation));
	}

	@TestTest
	void test_bothPresetsGrantWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(bothPresetsGrantWalaAspectj));
	}

	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(whatNeitherPresetGrantsIsDeniedWalaAspectj, SecurityException.class));
	}

	@TestTest
	void test_theLargerThreadCountWinsWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(theLargerThreadCountWinsWalaAspectj));
	}

	@TestTest
	void test_bothPresetsGrantWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(bothPresetsGrantWalaInstrumentation));
	}

	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(whatNeitherPresetGrantsIsDeniedWalaInstrumentation, SecurityException.class));
	}

	@TestTest
	void test_theLargerThreadCountWinsWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully(theLargerThreadCountWinsWalaInstrumentation));
	}
}
