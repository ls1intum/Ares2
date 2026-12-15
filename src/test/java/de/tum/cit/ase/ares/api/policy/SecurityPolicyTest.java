package de.tum.cit.ase.ares.api.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;

class SecurityPolicyTest {

	private static SupervisedCode restrictiveSupervisedCode() {
		return SupervisedCode.createRestrictive(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ);
	}

	@Test
	void rejectsAWrongPolicyVersion() {
		SupervisedCode supervisedCode = restrictiveSupervisedCode();
		assertThrows(IllegalArgumentException.class,
				() -> new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION + 1, supervisedCode, List.of(), null));
	}

	@Test
	void twoArgumentConstructorNamesNoPresetAndNoParent() {
		SupervisedCode supervisedCode = restrictiveSupervisedCode();
		SecurityPolicy policy = new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, supervisedCode);
		assertThat(policy.basedOnTheFollowingPresets()).isEmpty();
		assertThat(policy.extendsThePolicyFile()).isNull();
		assertThat(policy.regardingTheSupervisedCode()).isSameAs(supervisedCode);
	}

	@Test
	void aNullPresetListBecomesEmpty() {
		SecurityPolicy policy = new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, restrictiveSupervisedCode(),
				null, null);
		assertThat(policy.basedOnTheFollowingPresets()).isNotNull().isEmpty();
	}

	@Test
	void thePresetListIsCopiedAndCannotBeChangedLater() {
		List<SecurityPolicyPreset> presets = new ArrayList<>(List.of(SecurityPolicyPreset.MOCKITO));
		SecurityPolicy policy = new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, restrictiveSupervisedCode(),
				presets, null);
		presets.add(SecurityPolicyPreset.JUNIT);
		assertThat(policy.basedOnTheFollowingPresets()).containsExactly(SecurityPolicyPreset.MOCKITO);
		assertThrows(UnsupportedOperationException.class,
				() -> policy.basedOnTheFollowingPresets().add(SecurityPolicyPreset.SWING));
	}

	@Test
	void aNullEntryInThePresetListIsRejected() {
		List<SecurityPolicyPreset> presets = Arrays.asList(SecurityPolicyPreset.MOCKITO, null);
		SupervisedCode supervisedCode = restrictiveSupervisedCode();
		assertThrows(NullPointerException.class,
				() -> new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, supervisedCode, presets, null));
	}

	@Test
	void builderSetsThePresetsAndTheParent() {
		SecurityPolicy policy = SecurityPolicy.builder().regardingTheSupervisedCode(restrictiveSupervisedCode())
				.basedOnTheFollowingPresets(List.of(SecurityPolicyPreset.MOCKITO, SecurityPolicyPreset.JUNIT))
				.extendsThePolicyFile("course-base-policy.yaml").build();
		assertThat(policy.basedOnTheFollowingPresets()).containsExactly(SecurityPolicyPreset.MOCKITO,
				SecurityPolicyPreset.JUNIT);
		assertThat(policy.extendsThePolicyFile()).isEqualTo("course-base-policy.yaml");
	}

	@Test
	void builderDefaultsToNoPresetAndNoParent() {
		SecurityPolicy policy = SecurityPolicy.builder().regardingTheSupervisedCode(restrictiveSupervisedCode())
				.build();
		assertThat(policy.basedOnTheFollowingPresets()).isEmpty();
		assertThat(policy.extendsThePolicyFile()).isNull();
	}

	@Test
	void builderRejectsANullPresetList() {
		SecurityPolicy.Builder builder = SecurityPolicy.builder();
		assertThrows(NullPointerException.class, () -> builder.basedOnTheFollowingPresets(null));
	}
}
