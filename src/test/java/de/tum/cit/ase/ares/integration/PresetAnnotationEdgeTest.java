package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import java.util.List;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.integration.testuser.PresetAnnotationEdgeUser;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves presets on the annotation are refused without a file, and that a
 * switched-off policy stays switched off whatever presets it names.
 */
@UserBased(PresetAnnotationEdgeUser.class)
class PresetAnnotationEdgeTest {

	@UserTestResults
	private static Events tests;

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
