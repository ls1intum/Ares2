package de.tum.cit.ase.ares.integration.testuser;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;

/**
 * Uses presets on the annotation where there is no file to add them to, and
 * where the policy is switched off.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(30)
@TestMethodOrder(MethodName.class)
@SuppressWarnings("static-method")
public class PresetAnnotationEdgeUser {

	/** Presets alone name no supervised code, so the test is refused. */
	@PublicTest
	@Policy(presets = SecurityPolicyPreset.SWING)
	void presetsWithoutAFile() {
	}

	/** A switched-off policy with presets but no file runs unsupervised. */
	@PublicTest
	@Policy(activated = false, presets = SecurityPolicyPreset.SWING)
	void switchedOffPresetsWithoutAFile() {
	}

	/**
	 * A switched-off policy is not read, so an unknown preset in it is harmless.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/PolicyUnknownPreset.yaml", activated = false)
	void switchedOffPolicyNamingAnUnknownPreset() {
	}
}
