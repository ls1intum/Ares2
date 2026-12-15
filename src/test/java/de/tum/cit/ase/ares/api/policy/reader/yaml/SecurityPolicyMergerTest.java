package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.InputOutputManagerKind;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ThreadPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;

/**
 * One test per merge rule: lists combine, limits take the most generous layer,
 * secrecy the most protective, other values the nearest layer.
 */
class SecurityPolicyMergerTest {

	private static final ProgrammingLanguageConfiguration LANGUAGE = ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ;

	private static ResourceAccesses accesses(List<FilePermission> files, List<ThreadPermission> threads,
			List<PackagePermission> packages, List<ResourceLimitsPermission> timeouts) {
		return new ResourceAccesses(files, List.of(), List.of(), threads, packages, timeouts);
	}

	private static ResourceAccesses none() {
		return accesses(List.of(), List.of(), List.of(), List.of());
	}

	private static SecurityPolicy layer(String packageName, List<String> testClasses, ResourceAccesses accesses,
			TestBehaviorConfiguration behavior) {
		return new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, new SupervisedCode(LANGUAGE, packageName,
				packageName == null ? null : "Main", testClasses, accesses, behavior), List.of(), null);
	}

	private static SecurityPolicy behaviorLayer(TestBehaviorConfiguration behavior) {
		return layer(null, List.of(), none(), behavior);
	}

	private static TestBehaviorConfiguration behaviorOf(SecurityPolicy merged) {
		return merged.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfiguredOrEmpty();
	}

	private static SecurityPolicy merge(SecurityPolicy... layers) {
		return SecurityPolicyMerger.merge(List.of(layers), List.of(SecurityPolicyPreset.MOCKITO));
	}

	@Test
	void listsCombineWithoutRepeats() {
		FilePermission read = new FilePermission("data.txt", true, false, false, false, false);
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(read), List.of(), List.of(new PackagePermission("org.mockito")), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of("org.example.MainTest"),
				accesses(List.of(read), List.of(),
						List.of(new PackagePermission("org.mockito"), new PackagePermission("java.util")), List.of()),
				null);

		ResourceAccesses merged = merge(preset, file).regardingTheSupervisedCode()
				.theFollowingResourceAccessesArePermitted();

		assertThat(merged.regardingFileSystemInteractions()).containsExactly(read);
		assertThat(merged.regardingPackageImports()).containsExactly(new PackagePermission("org.mockito"),
				new PackagePermission("java.util"));
	}

	@Test
	void threadEntriesForTheSameClassAcrossLayersBecomeOneEntryWithTheLargerCount() {
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(2, "Lambda-Expression")), List.of(), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of(), accesses(List.of(),
				List.of(new ThreadPermission(4, "Lambda-Expression"), new ThreadPermission(1, "org.example.Worker")),
				List.of(), List.of()), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(4, "Lambda-Expression"),
						new ThreadPermission(1, "org.example.Worker"));
	}

	@Test
	void aSmallerThreadCountInALaterLayerDoesNotLowerAnEarlierOne() {
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(4, "*")), List.of(), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(1, "*")), List.of(), List.of()), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(4, "*"));
	}

	@Test
	void withinOneLayerTheFirstMatchingThreadEntryStillDecides() {
		List<ThreadPermission> sameLayer = List.of(new ThreadPermission(1, "org.example.Worker"),
				new ThreadPermission(9, "org.example.Worker"));
		SecurityPolicy file = layer("org.example", List.of(), accesses(List.of(), sameLayer, List.of(), List.of()),
				null);
		SecurityPolicy preset = layer(null, List.of(), none(), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).isEqualTo(sameLayer);
	}

	@Test
	void eachLayerKeepsItsSmallestTimeoutThenTheLargestLayerWins() {
		SecurityPolicy preset = layer(null, List.of(), accesses(List.of(), List.of(), List.of(),
				List.of(new ResourceLimitsPermission(10_000), new ResourceLimitsPermission(8_000))), null);
		SecurityPolicy file = layer("org.example", List.of(), accesses(List.of(), List.of(), List.of(),
				List.of(new ResourceLimitsPermission(3_000), new ResourceLimitsPermission(5_000))), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingTimeouts()).containsExactly(new ResourceLimitsPermission(8_000));
	}

	@Test
	void theLongestStrictTimeoutAndGraceAndTheLargestOutputLimitWin() {
		SecurityPolicy preset = behaviorLayer(
				new TestBehaviorConfiguration(new StrictTimeoutConfiguration("10 SECONDS", null),
						new OutputConfiguration(null, 50_000L, null, null), null, null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(new StrictTimeoutConfiguration("3 SECONDS", "2 SECONDS"),
						new OutputConfiguration(null, 1_000L, null, null), null, null));

		TestBehaviorConfiguration merged = behaviorOf(merge(preset, file));

		assertThat(merged.regardingTheStrictTimeoutForTheTestCases())
				.isEqualTo(new StrictTimeoutConfiguration("10 SECONDS", "2 SECONDS"));
		assertThat(merged.regardingTheOutputOfTheTestCases().theMaximumNumberOfOutputCharactersIs()).isEqualTo(50_000L);
	}

	@Test
	void aTestHiddenInAnyLayerStaysHiddenDespiteAPublicListingElsewhere() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", null, null, false, List.of("org.example.MainTest#secret"), List.of())));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null, null,
				new VisibilityAndScheduleConfiguration("2030-01-01 00:00 UTC", null, null, false, List.of(),
						List.of("org.example.MainTest#secret", "org.example.MainTest#open"))));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.theFollowingTestsAreHidden()).containsExactly("org.example.MainTest#secret");
		assertThat(merged.theFollowingTestsArePublic()).containsExactly("org.example.MainTest#open");
	}

	@Test
	void theLatestDeadlineTheLongestExtensionAndTheEarliestEarlyRunDateWin() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-06-01 00:00 UTC", "36 HOURS", "2030-01-01 00:00 UTC", false, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", "1 HOURS", "2029-12-01 00:00 UTC", false, List.of(), List.of())));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.theDeadlineIs()).isEqualTo("2030-06-01 00:00 UTC");
		assertThat(merged.theDeadlineIsExtendedBy()).isEqualTo("36 HOURS");
		assertThat(merged.theHiddenTestsAreRunBefore()).isEqualTo("2029-12-01 00:00 UTC");
	}

	@Test
	void hidingUnlistedTestsAndPrivilegedOnlyHoldWhenAnyLayerSetsThem() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(true, null, null), new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", null, null, true, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(false, null, null), new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", null, null, false, List.of(), List.of())));

		TestBehaviorConfiguration merged = behaviorOf(merge(parent, file));

		assertThat(merged.regardingTheVisibilityAndScheduleOfTheTestCases().testsNotListedHereAreHidden()).isTrue();
		assertThat(merged.regardingTheFailureFeedbackForTheTestCases().onlyPrivilegedExceptionsAreReported()).isTrue();
	}

	@Test
	void theMostHiddenFeedbackLevelWins() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, null, SecurityViolationFeedbackLevel.LOW), null));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, null, SecurityViolationFeedbackLevel.DEBUG), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theSecurityViolationFeedbackLevelIs()).isEqualTo(SecurityViolationFeedbackLevel.LOW);
	}

	@Test
	void theFailureMessageAndMirroringComeFromTheNearestLayer() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, new OutputConfiguration(true, null, null, null),
						new FailureFeedbackConfiguration(null, "parent", null), null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, new OutputConfiguration(false, null, null, null),
						new FailureFeedbackConfiguration(null, "file", null), null));

		TestBehaviorConfiguration merged = behaviorOf(merge(parent, file));

		assertThat(merged.regardingTheFailureFeedbackForTheTestCases().theFailureMessageForOtherExceptionsIs())
				.isEqualTo("file");
		assertThat(merged.regardingTheOutputOfTheTestCases().theOutputIsMirrored()).isFalse();
	}

	@Test
	void aLayerWithoutAFailureMessageDoesNotHideTheParentsMessage() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, "parent", null), null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, new FailureFeedbackConfiguration(true, null, null), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("parent");
	}

	@Test
	void theTwoIOManagerFieldsComeTogetherFromOneLayer() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null,
				new OutputConfiguration(null, null, InputOutputManagerKind.CUSTOM, "org.example.Manager"), null, null));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null,
				new OutputConfiguration(null, null, InputOutputManagerKind.IO_TESTER, null), null, null));

		OutputConfiguration merged = behaviorOf(merge(parent, file)).regardingTheOutputOfTheTestCases();

		assertThat(merged.theInputAndOutputAreManagedBy()).isEqualTo(InputOutputManagerKind.IO_TESTER);
		assertThat(merged.theCustomInputAndOutputManagerIs()).isNull();
	}

	@Test
	void withoutAnIOManagerNoOutputLimitFromAnotherLayerIsKept() {
		SecurityPolicy preset = behaviorLayer(
				new TestBehaviorConfiguration(null, new OutputConfiguration(null, 50_000L, null, null), null, null));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null,
				new OutputConfiguration(null, null, InputOutputManagerKind.NONE, null), null, null));

		assertThat(behaviorOf(merge(preset, file)).regardingTheOutputOfTheTestCases())
				.isEqualTo(new OutputConfiguration(null, null, InputOutputManagerKind.NONE, null));
	}

	@Test
	void theSupervisedCodeComesFromTheFileWithTheParentFillingGaps() {
		SecurityPolicy parent = layer("org.parent", List.of("org.parent.ParentTest"), none(), null);
		SecurityPolicy file = layer(null, List.of("org.example.MainTest"), none(), null);

		SupervisedCode merged = merge(parent, file).regardingTheSupervisedCode();

		assertThat(merged.theSupervisedCodeUsesTheFollowingPackage()).isEqualTo("org.parent");
		assertThat(merged.theFollowingClassesAreTestClasses()).containsExactly("org.parent.ParentTest",
				"org.example.MainTest");

		SecurityPolicy ownPackage = layer("org.example", List.of(), none(), null);
		assertThat(merge(parent, ownPackage).regardingTheSupervisedCode().theSupervisedCodeUsesTheFollowingPackage())
				.isEqualTo("org.example");
	}

	@Test
	void noTestBehaviourInAnyLayerLeavesTheSectionUnset() {
		SecurityPolicy merged = merge(layer(null, List.of(), none(), null),
				layer("org.example", List.of(), none(), null));

		assertThat(merged.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfigured()).isNull();
	}
}
