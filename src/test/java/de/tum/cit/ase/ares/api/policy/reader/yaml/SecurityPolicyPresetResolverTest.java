package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset.OpenedCategory;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;

/**
 * Checks every shipped preset, and that a preset which breaks a rule is refused
 * when Ares loads it.
 */
class SecurityPolicyPresetResolverTest {

	/** The path the messages name a preset fixture by. */
	private static final String FIXTURE = "/de/tum/cit/ase/ares/api/policy/presets/fixture.yaml";

	/** A preset body with no permissions, to which a test adds one part. */
	private static final String HEAD = """
			thisPolicyFileCompliesToThePolicyVersion: 2
			regardingTheSupervisedCode:
			  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
			  theFollowingClassesAreTestClasses: []
			  theFollowingResourceAccessesArePermitted:
			    regardingFileSystemInteractions: []
			    regardingNetworkConnections: []
			    regardingCommandExecutions: []
			    regardingThreadCreations: []
			    regardingPackageImports: []
			    regardingTimeouts: []
			""";

	/** Reads the preset files and fixtures. */
	private final YAMLMapper yamlMapper = new YAMLMapper();

	/** Every shipped preset loads from Ares itself. */
	@ParameterizedTest
	@EnumSource(SecurityPolicyPreset.class)
	void everyShippedPresetLoadsFromAresItself(SecurityPolicyPreset preset) {
		SecurityPolicy policy = SecurityPolicyPresetResolver.readPreset(preset, yamlMapper);

		SupervisedCode code = policy.regardingTheSupervisedCode();
		assertThat(code.theSupervisedCodeUsesTheFollowingPackage()).isNull();
		assertThat(code.theMainClassInsideThisPackageIs()).isNull();
		assertThat(code.theFollowingClassesAreTestClasses()).isEmpty();
		assertThat(policy.basedOnTheFollowingPresets()).isEmpty();
		assertThat(policy.extendsThePolicyFile()).isNull();
		assertThat(code.theFollowingTestBehaviorIsConfiguredOrEmpty().firstConfiguredCategory()).isEmpty();
	}

	/** Every shipped preset lists exactly the categories it opens. */
	@ParameterizedTest
	@EnumSource(SecurityPolicyPreset.class)
	void everyShippedPresetListsExactlyTheCategoriesItOpens(SecurityPolicyPreset preset) {
		ResourceAccesses granted = SecurityPolicyPresetResolver.readPreset(preset, yamlMapper)
				.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();
		Set<OpenedCategory> opened = EnumSet.noneOf(OpenedCategory.class);
		if (!granted.regardingFileSystemInteractions().isEmpty()) {
			opened.add(OpenedCategory.FILE_SYSTEM_INTERACTIONS);
		}
		if (!granted.regardingNetworkConnections().isEmpty()) {
			opened.add(OpenedCategory.NETWORK_CONNECTIONS);
		}
		if (!granted.regardingCommandExecutions().isEmpty()) {
			opened.add(OpenedCategory.COMMAND_EXECUTIONS);
		}
		if (!granted.regardingThreadCreations().isEmpty()) {
			opened.add(OpenedCategory.THREAD_CREATIONS);
		}

		assertThat(preset.openedCategories()).isEqualTo(opened);
	}

	/**
	 * No shipped preset names an exercise-specific path, host or port. The one path
	 * a preset names is EasyMock's own settings file, for reading only.
	 */
	@ParameterizedTest
	@EnumSource(SecurityPolicyPreset.class)
	void noShippedPresetNamesAnExerciseSpecificPathHostOrPort(SecurityPolicyPreset preset) {
		ResourceAccesses granted = SecurityPolicyPresetResolver.readPreset(preset, yamlMapper)
				.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();

		assertThat(granted.regardingFileSystemInteractions()).isEqualTo(preset == SecurityPolicyPreset.EASYMOCK
				? List.of(new FilePermission("easymock.properties", true, false, false, false, false))
				: List.of());
		assertThat(granted.regardingNetworkConnections()).isEmpty();
		assertThat(granted.regardingCommandExecutions()).isEmpty();
	}

	/**
	 * The behaviour filter, given a parsed tree, accepts the limits a preset may
	 * set.
	 */
	@Test
	void limitsAreTheOnlyTestBehaviourAPresetMaySet() throws IOException {
		JsonNode limits = yamlMapper.readTree(HEAD + """
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheStrictTimeoutForTheTestCases:
				      theStrictTimeoutIs: "10s"
				      theGracePeriodIs: "1s"
				    regardingTheOutputOfTheTestCases:
				      theMaximumNumberOfOutputCharactersIs: 20000
				""");

		assertDoesNotThrow(() -> SecurityPolicyPresetResolver.rejectTestBehaviorOtherThanLimits(limits, FIXTURE));
	}

	/**
	 * The behaviour filter, given a parsed tree, refuses any other test behaviour.
	 */
	@ParameterizedTest
	@ValueSource(strings = { """
			    regardingTheVisibilityAndScheduleOfTheTestCases:
			      theDeadlineIs: "2030-01-01T00:00:00+01:00"
			      testsNotListedHereAreHidden: true
			""", """
			    regardingTheFailureFeedbackForTheTestCases:
			      theSecurityViolationFeedbackLevelIs: DEBUG
			""", """
			    regardingTheOutputOfTheTestCases:
			      theOutputIsMirrored: true
			""", """
			    regardingTheOutputOfTheTestCases:
			      theInputAndOutputAreManagedBy: NONE
			""" })
	void anyOtherTestBehaviourInAPresetIsRefused(String category) throws IOException {
		JsonNode preset = yamlMapper.readTree(HEAD + "  theFollowingTestBehaviorIsConfigured:\n" + category);

		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SecurityPolicyPresetResolver.rejectTestBehaviorOtherThanLimits(preset, FIXTURE));
		assertThat(refusal.getMessage())
				.isEqualTo(Messages.localized("security.policy.preset.resource.invalid", FIXTURE));
	}

	/** A preset copy shadowed on the test classpath is ignored. */
	@Test
	void aPresetCopyShadowedOnTheTestClasspathIsIgnored() {
		assertThat(SecurityPolicyPresetResolverTest.class
				.getResource("/de/tum/cit/ase/ares/api/policy/presets/shadowed.yaml"))
						.as("the shadowing fixture is on the test classpath").isNotNull();
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SecurityPolicyPresetResolver.readPresetResource("shadowed.yaml", yamlMapper));
		assertThat(refusal.getMessage()).isEqualTo(Messages.localized("security.policy.preset.resource.missing",
				"/de/tum/cit/ase/ares/api/policy/presets/shadowed.yaml"));
	}

	/** A shipped preset is read from Ares even when the exercise ships a copy. */
	@Test
	void aShippedPresetIsReadFromAresEvenWhenTheExerciseShipsACopy() throws IOException {
		assertThat(Collections.list(SecurityPolicyPresetResolverTest.class.getClassLoader()
				.getResources("de/tum/cit/ase/ares/api/policy/presets/mockito.yaml")))
						.as("both the shipped preset and the exercise's copy are on the classpath")
						.hasSizeGreaterThan(1);
		SecurityPolicy policy = SecurityPolicyPresetResolver.readPreset(SecurityPolicyPreset.MOCKITO, yamlMapper);

		assertThat(policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingFileSystemInteractions()).isEmpty();
		assertThat(policy.regardingTheSupervisedCode().theFollowingClassesAreTestClasses())
				.doesNotContain("shadow.ShadowTest");
	}

	/** A missing preset resource fails closed. */
	@Test
	void aMissingPresetResourceFailsClosed() {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SecurityPolicyPresetResolver.readPresetResource("does-not-exist.yaml", yamlMapper));
		assertThat(refusal.getMessage()).isEqualTo(Messages.localized("security.policy.preset.resource.missing",
				"/de/tum/cit/ase/ares/api/policy/presets/does-not-exist.yaml"));
	}
}
