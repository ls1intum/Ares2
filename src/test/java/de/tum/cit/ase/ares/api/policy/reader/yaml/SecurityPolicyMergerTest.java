package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.ResourceBundle;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.localization.Messages;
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
 * Checks the merge rules on chosen layers: lists combine, limits take the most
 * generous layer, secrecy the most protective, other values the nearest layer.
 */
class SecurityPolicyMergerTest {

	/** The language every layer in these tests names. */
	private static final ProgrammingLanguageConfiguration LANGUAGE = ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ;

	/** The message bundle, read directly to check its German texts. */
	private static final String MESSAGES = "de.tum.cit.ase.ares.api.localization.messages";

	/**
	 * Permissions with the given entries and nothing else.
	 *
	 * @param files    the file entries.
	 * @param threads  the thread entries.
	 * @param packages the package entries.
	 * @param timeouts the timeout entries.
	 * @return the permissions.
	 */
	private static ResourceAccesses accesses(List<FilePermission> files, List<ThreadPermission> threads,
			List<PackagePermission> packages, List<ResourceLimitsPermission> timeouts) {
		return new ResourceAccesses(files, List.of(), List.of(), threads, packages, timeouts);
	}

	/**
	 * Permissions that grant nothing.
	 *
	 * @return the permissions.
	 */
	private static ResourceAccesses none() {
		return accesses(List.of(), List.of(), List.of(), List.of());
	}

	/**
	 * One layer with the given supervised code, permissions and test behaviour.
	 *
	 * @param packageName the supervised package, or null for a preset-like layer.
	 * @param testClasses the test classes.
	 * @param accesses    the permissions.
	 * @param behavior    the test behaviour, or null.
	 * @return the layer.
	 */
	private static SecurityPolicy layer(String packageName, List<String> testClasses, ResourceAccesses accesses,
			TestBehaviorConfiguration behavior) {
		return new SecurityPolicy(AresConstants.MAXIMUM_POLICY_VERSION, new SupervisedCode(LANGUAGE, packageName,
				packageName == null ? null : "Main", testClasses, accesses, behavior), List.of(), null);
	}

	/**
	 * A layer that sets only test behaviour.
	 *
	 * @param behavior the test behaviour.
	 * @return the layer.
	 */
	private static SecurityPolicy behaviorLayer(TestBehaviorConfiguration behavior) {
		return layer(null, List.of(), none(), behavior);
	}

	/**
	 * A layer with only visibility set, the deadline fixed in 2030.
	 *
	 * @param unlistedHidden whether tests not listed are hidden.
	 * @param hidden         the hidden entries.
	 * @param visible        the public entries.
	 * @return the layer.
	 */
	private static SecurityPolicy visibilityLayer(boolean unlistedHidden, List<String> hidden, List<String> visible) {
		return behaviorLayer(new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
				"2030-01-01 00:00 UTC", null, null, unlistedHidden, hidden, visible)));
	}

	/**
	 * The merged visibility of two layers.
	 *
	 * @param parent the parent layer.
	 * @param file   the file's layer.
	 * @return the merged visibility.
	 */
	private static VisibilityAndScheduleConfiguration mergedVisibility(SecurityPolicy parent, SecurityPolicy file) {
		return behaviorOf(merge(parent, file)).regardingTheVisibilityAndScheduleOfTheTestCases();
	}

	/**
	 * The test behaviour of a merged policy.
	 *
	 * @param merged the merged policy.
	 * @return its test behaviour, empty when unset.
	 */
	private static TestBehaviorConfiguration behaviorOf(SecurityPolicy merged) {
		return merged.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfiguredOrEmpty();
	}

	/**
	 * Merges the layers, bottom first, as if they came from the MOCKITO preset.
	 *
	 * @param layers the layers.
	 * @return the merged policy.
	 */
	private static SecurityPolicy merge(SecurityPolicy... layers) {
		return SecurityPolicyMerger.merge(List.of(layers), List.of(SecurityPolicyPreset.MOCKITO));
	}

	/**
	 * The thread entries of a merged policy.
	 *
	 * @param merged the merged policy.
	 * @return its thread entries.
	 */
	private static List<ThreadPermission> threadsOf(SecurityPolicy merged) {
		return merged.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations();
	}

	/**
	 * Asserts that a merge is refused with the given message, and that the German
	 * bundle has a text of its own for it naming the same values.
	 *
	 * @param merge  the merge.
	 * @param key    the message key.
	 * @param values the values the message names.
	 */
	private static void assertRefused(ThrowingCallable merge, String key, Object... values) {
		assertThatThrownBy(merge).isInstanceOf(SecurityException.class).hasMessage(Messages.localized(key, values));
		String german = String.format(ResourceBundle.getBundle(MESSAGES, Locale.GERMAN).getString(key), values);
		assertThat(german).startsWith("Ares Sicherheitsfehler")
				.contains(Arrays.stream(values).map(String::valueOf).toList());
	}

	/** Lists combine without repeats. */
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

	/**
	 * Thread entries for the same class across layers become one entry with the
	 * larger count.
	 */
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

	/** A smaller thread count in a later layer does not lower an earlier one. */
	@Test
	void aSmallerThreadCountInALaterLayerDoesNotLowerAnEarlierOne() {
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(4, "*")), List.of(), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(1, "*")), List.of(), List.of()), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(4, "*"));
	}

	/** Within one layer the first matching thread entry still decides. */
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

	/** A later layer offers only its first entry for a thread class. */
	@Test
	void aLaterLayerOffersOnlyItsFirstEntryForAThreadClass() {
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(2, "org.example.Worker")), List.of(), List.of()),
				null);
		SecurityPolicy file = layer("org.example", List.of(), accesses(List.of(),
				List.of(new ThreadPermission(3, "org.example.Worker"), new ThreadPermission(9, "org.example.Worker")),
				List.of(), List.of()), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(3, "org.example.Worker"));
	}

	/**
	 * Within a layer Ares uses the last {@code *} entry, so a later layer's last
	 * wildcard competes, and a lower one before it does not.
	 */
	@Test
	void aLayersLastWildcardIsTheOneThatCompetes() {
		SecurityPolicy preset = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(2, "*")), List.of(), List.of()), null);
		SecurityPolicy file = layer(
				"org.example", List.of(), accesses(List.of(),
						List.of(new ThreadPermission(3, "*"), new ThreadPermission(9, "*")), List.of(), List.of()),
				null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(9, "*"));
	}

	/**
	 * A parent's wildcard still holds for the lambda entry a leaf names with a
	 * smaller count, since Ares checks the named entry first.
	 */
	@Test
	void aParentsWildcardRaisesALambdaEntryTheLeafNamesWithFewerThreads() {
		SecurityPolicy parent = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(10, "*")), List.of(), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(4, "Lambda-Expression")), List.of(), List.of()), null);

		assertThat(merge(parent, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(10, "*"),
						new ThreadPermission(10, "Lambda-Expression"));
	}

	/**
	 * A leaf's wildcard raises a class only the parent names, the other way round.
	 */
	@Test
	void aLeafsWildcardRaisesAClassOnlyTheParentNames() {
		SecurityPolicy parent = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(2, "org.example.Worker")), List.of(), List.of()),
				null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(9, "*")), List.of(), List.of()), null);

		assertThat(merge(parent, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(9, "org.example.Worker"),
						new ThreadPermission(9, "*"));
	}

	/**
	 * A wildcard does not raise an entry its own layer names, which Ares matches
	 * before that wildcard, nor a hidden thread start, which no wildcard covers.
	 */
	@Test
	void aWildcardDoesNotRaiseAnEntryItsLayerNamesNorAHiddenThreadStart() {
		SecurityPolicy parent = layer(null, List.of(),
				accesses(List.of(),
						List.of(new ThreadPermission(1, "Lambda-Expression"), new ThreadPermission(10, "*")), List.of(),
						List.of()),
				null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(),
						List.of(new ThreadPermission(3, "Lambda-Expression"),
								new ThreadPermission(2, "<implicit-thread-op:parallelStream>")),
						List.of(), List.of()),
				null);

		assertThat(threadsOf(merge(parent, file))).containsExactly(new ThreadPermission(3, "Lambda-Expression"),
				new ThreadPermission(10, "*"), new ThreadPermission(2, "<implicit-thread-op:parallelStream>"));
	}

	/**
	 * Two layers naming different thread classes are refused, since one could
	 * extend the other and Ares would use the wrong count.
	 */
	@Test
	void twoLayersNamingDifferentThreadClassesAreRefused() {
		SecurityPolicy parent = layer(null, List.of(),
				accesses(List.of(), List.of(new ThreadPermission(2, "java.lang.Thread")), List.of(), List.of()), null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(6, "org.example.Worker")), List.of(), List.of()),
				null);

		assertRefused(() -> merge(parent, file), "security.policy.merge.thread.clash", "java.lang.Thread",
				"org.example.Worker");
	}

	/**
	 * Layers naming the same thread class, or one naming classes beside others that
	 * use only the wildcard and the lambda entry, still merge.
	 */
	@Test
	void layersNamingTheSameThreadClassOrOnlyTokensStillMerge() {
		SecurityPolicy preset = layer(null, List.of(), accesses(List.of(),
				List.of(new ThreadPermission(4, "Lambda-Expression"),
						new ThreadPermission(4, "java.util.concurrent.ForkJoinWorkerThread")),
				List.of(), List.of()), null);
		SecurityPolicy parent = layer(null, List.of(), accesses(List.of(),
				List.of(new ThreadPermission(2, "java.util.concurrent.ForkJoinWorkerThread")), List.of(), List.of()),
				null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(6, "*")), List.of(), List.of()), null);

		assertThat(threadsOf(merge(preset, parent, file))).containsExactly(new ThreadPermission(6, "Lambda-Expression"),
				new ThreadPermission(6, "java.util.concurrent.ForkJoinWorkerThread"), new ThreadPermission(6, "*"));
	}

	/** A layer's earlier wildcard does not beat a smaller last one. */
	@Test
	void anEarlierWildcardInALayerDoesNotBeatItsLastOne() {
		SecurityPolicy preset = layer(
				null, List.of(), accesses(List.of(),
						List.of(new ThreadPermission(9, "*"), new ThreadPermission(2, "*")), List.of(), List.of()),
				null);
		SecurityPolicy file = layer("org.example", List.of(),
				accesses(List.of(), List.of(new ThreadPermission(3, "*")), List.of(), List.of()), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingThreadCreations()).containsExactly(new ThreadPermission(3, "*"));
	}

	/** Each layer keeps its smallest timeout then the largest layer wins. */
	@Test
	void eachLayerKeepsItsSmallestTimeoutThenTheLargestLayerWins() {
		SecurityPolicy preset = layer(null, List.of(), accesses(List.of(), List.of(), List.of(),
				List.of(new ResourceLimitsPermission(10_000), new ResourceLimitsPermission(8_000))), null);
		SecurityPolicy file = layer("org.example", List.of(), accesses(List.of(), List.of(), List.of(),
				List.of(new ResourceLimitsPermission(3_000), new ResourceLimitsPermission(5_000))), null);

		assertThat(merge(preset, file).regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingTimeouts()).containsExactly(new ResourceLimitsPermission(8_000));
	}

	/** The longest strict timeout and grace and the largest output limit win. */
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

	/**
	 * A test one layer makes public while another hides tests is refused, whether
	 * the other hides the same test, its class, an enclosing class, a class that
	 * may inherit it, or every test it does not list.
	 */
	@Test
	void aPublicTestBesideAnotherLayerThatHidesTestsIsRefused() {
		String base = BaseTests.class.getCanonicalName() + "#inheritedTest";
		String derived = DerivedTests.class.getCanonicalName();
		String enclosing = SecurityPolicyMergerTest.class.getCanonicalName();
		List<SecurityPolicy> hidingParents = List.of(visibilityLayer(false, List.of(base), List.of()),
				visibilityLayer(false, List.of(BaseTests.class.getCanonicalName()), List.of()),
				visibilityLayer(false, List.of(enclosing), List.of()),
				visibilityLayer(false, List.of(derived), List.of()), visibilityLayer(true, List.of(), List.of()));

		for (SecurityPolicy parent : hidingParents) {
			assertRefused(() -> merge(parent, visibilityLayer(false, List.of(), List.of(base))),
					"security.policy.merge.visibility.clash", base);
		}
	}

	/**
	 * The refusal goes both ways: a parent making a test public is refused beside a
	 * file that hides tests.
	 */
	@Test
	void aPublicTestInTheParentBesideAFileThatHidesTestsIsRefused() {
		String test = SecurityPolicyMergerTest.class.getCanonicalName() + "#listsCombineWithoutRepeats";

		assertRefused(
				() -> merge(visibilityLayer(false, List.of(), List.of(test)),
						visibilityLayer(false, List.of(DerivedTests.class.getCanonicalName()), List.of())),
				"security.policy.merge.visibility.clash", test);
	}

	/**
	 * Hidden entries from several layers combine, and a layer hiding tests may
	 * stand beside one making a test public when it lists that test as public too.
	 */
	@Test
	void hiddenEntriesCombineAndATestBothLayersMakePublicStaysPublic() {
		String open = SecurityPolicyMergerTest.class.getCanonicalName() + "#listsCombineWithoutRepeats";
		String secret = SecurityPolicyMergerTest.class.getCanonicalName() + "#merge";

		VisibilityAndScheduleConfiguration merged = mergedVisibility(
				visibilityLayer(false, List.of(secret), List.of(open)),
				visibilityLayer(false, List.of(DerivedTests.class.getCanonicalName()), List.of(open)));
		VisibilityAndScheduleConfiguration hiddenOnly = mergedVisibility(
				visibilityLayer(false, List.of(secret), List.of()), visibilityLayer(true, List.of(), List.of()));

		assertThat(merged.theFollowingTestsAreHidden()).containsExactly(secret, DerivedTests.class.getCanonicalName());
		assertThat(merged.theFollowingTestsArePublic()).containsExactly(open);
		assertThat(hiddenOnly.theFollowingTestsAreHidden()).containsExactly(secret);
		assertThat(hiddenOnly.testsNotListedHereAreHidden()).isTrue();
	}

	/** Within one layer a test made public still beats its hidden class. */
	@Test
	void withinOneLayerATestMadePublicStillBeatsItsHiddenClass() {
		String testClass = SecurityPolicyMergerTest.class.getCanonicalName();
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", null, null, false, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null, null,
				new VisibilityAndScheduleConfiguration("2030-01-01 00:00 UTC", null, null, false, List.of(testClass),
						List.of(testClass + "#listsCombineWithoutRepeats"))));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.visibilityOf(SecurityPolicyMergerTest.class, Optional.of("listsCombineWithoutRepeats")))
				.contains(TestType.PUBLIC);
		assertThat(merged.visibilityOf(SecurityPolicyMergerTest.class, Optional.of("merge"))).contains(TestType.HIDDEN);
	}

	/**
	 * A layer listing a test as public itself still makes it public, even when it
	 * hides every test it does not list.
	 */
	@Test
	void aTestALayerHidingUnlistedTestsListsAsPublicStaysPublic() {
		String test = SecurityPolicyMergerTest.class.getCanonicalName() + "#listsCombineWithoutRepeats";

		VisibilityAndScheduleConfiguration merged = mergedVisibility(behaviorLayer(null),
				visibilityLayer(true, List.of(), List.of(test)));

		assertThat(merged.theFollowingTestsArePublic()).containsExactly(test);
	}

	/**
	 * A deadline and extension that cannot be stored together fall back to the
	 * latest layer.
	 */
	@Test
	void aDeadlineAndExtensionThatCannotBeStoredTogetherFallBackToTheLatestLayer() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"+292278994-08-17 07:12 UTC", null, null, false, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"+292278994-08-15 07:12 UTC", "24 HOURS", null, false, List.of(), List.of())));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.theDeadlineIs()).isEqualTo("+292278994-08-17 07:12 UTC");
		assertThat(merged.theDeadlineIsExtendedBy()).isNull();
	}

	/**
	 * When the pair cannot be stored, the latest deadline stays and the extension
	 * shrinks to the latest end, so the earliest early-run date, which comes before
	 * every layer's deadline, still holds.
	 */
	@Test
	void theFallbackKeepsTheDeadlineSoTheEarlyRunDateStillComesBeforeIt() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null, null,
				new VisibilityAndScheduleConfiguration("+292278994-08-10 00:00 UTC", "6 DAYS",
						"+292278994-08-09 00:00 UTC", false, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null, null,
				new VisibilityAndScheduleConfiguration("+292278994-08-12 00:00 UTC", null, "+292278994-08-11 00:00 UTC",
						false, List.of(), List.of())));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.theDeadlineIs()).isEqualTo("+292278994-08-12 00:00 UTC");
		assertThat(merged.theDeadlineIsExtendedBy()).isEqualTo("345600 SECONDS");
		assertThat(merged.theHiddenTestsAreRunBefore()).isEqualTo("+292278994-08-09 00:00 UTC");
	}

	/** An extension is written in seconds when whole, else in nanoseconds. */
	@Test
	void anExtensionIsWrittenInSecondsWhenWholeElseInNanoseconds() {
		assertThat(SecurityPolicyMerger.extensionText(Duration.ZERO)).isNull();
		assertThat(SecurityPolicyMerger.extensionText(Duration.ofSeconds(-5))).isNull();
		assertThat(SecurityPolicyMerger.extensionText(Duration.ofHours(1))).isEqualTo("3600 SECONDS");
		assertThat(SecurityPolicyMerger.extensionText(Duration.ofMillis(1500))).isEqualTo("1500000000 NANOSECONDS");
	}

	/**
	 * An extension just below the longest one nanoseconds can hold keeps its part
	 * below a second; only one past that limit falls back to whole seconds.
	 */
	@Test
	void anExtensionKeepsItsFractionWhileItFitsInNanoseconds() {
		assertThat(SecurityPolicyMerger.extensionText(Duration.ofNanos(9_223_372_036_754_775_807L)))
				.isEqualTo("9223372036754775807 NANOSECONDS");
		assertThat(SecurityPolicyMerger.extensionText(Duration.ofSeconds(9_223_372_036L, 900_000_000L)))
				.isEqualTo("9223372036 SECONDS");
	}

	/**
	 * The latest deadline the longest extension and the earliest early run date
	 * win.
	 */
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

	/**
	 * A layer that sets the schedule without an early-run date runs no hidden test
	 * early, so a parent's early-run date does not reach it.
	 */
	@Test
	void aLayerWithoutAnEarlyRunDateKeepsTheMergedScheduleWithoutOne() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-06-01 00:00 UTC", null, "2030-05-01 00:00 UTC", true, List.of(), List.of())));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, null, new VisibilityAndScheduleConfiguration(
						"2030-01-01 00:00 UTC", null, null, true, List.of(), List.of())));

		VisibilityAndScheduleConfiguration merged = behaviorOf(merge(parent, file))
				.regardingTheVisibilityAndScheduleOfTheTestCases();

		assertThat(merged.theHiddenTestsAreRunBefore()).isNull();
	}

	/** Hiding unlisted tests and privileged only hold when any layer sets them. */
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

	/** The most hidden feedback level wins. */
	@Test
	void theMostHiddenFeedbackLevelWins() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, null, SecurityViolationFeedbackLevel.LOW), null));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, null, SecurityViolationFeedbackLevel.DEBUG), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theSecurityViolationFeedbackLevelIs()).isEqualTo(SecurityViolationFeedbackLevel.LOW);
	}

	/**
	 * A layer that sets the failure feedback without a level uses HIGH, so a
	 * parent's more revealing level does not reach it.
	 */
	@Test
	void aLayerWithoutAFeedbackLevelCountsAsHigh() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, null, SecurityViolationFeedbackLevel.DEBUG), null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, new FailureFeedbackConfiguration(true, null, null), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theSecurityViolationFeedbackLevelIs()).isEqualTo(SecurityViolationFeedbackLevel.HIGH);
	}

	/** Without a level in any layer, the merged feedback sets none either. */
	@Test
	void withoutAFeedbackLevelInAnyLayerTheMergeSetsNone() {
		SecurityPolicy parent = behaviorLayer(
				new TestBehaviorConfiguration(null, null, new FailureFeedbackConfiguration(true, null, null), null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, new FailureFeedbackConfiguration(false, null, null), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theSecurityViolationFeedbackLevelIs()).isNull();
	}

	/** The failure message and mirroring come from the nearest layer. */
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

	/** A layer without a failure message does not hide the parents message. */
	@Test
	void aLayerWithoutAFailureMessageDoesNotHideTheParentsMessage() {
		SecurityPolicy parent = behaviorLayer(new TestBehaviorConfiguration(null, null,
				new FailureFeedbackConfiguration(null, "parent", null), null));
		SecurityPolicy file = behaviorLayer(
				new TestBehaviorConfiguration(null, null, new FailureFeedbackConfiguration(true, null, null), null));

		assertThat(behaviorOf(merge(parent, file)).regardingTheFailureFeedbackForTheTestCases()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("parent");
	}

	/** The two I/O manager fields come together from one layer. */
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

	/** Without an I/O manager no output limit from another layer is kept. */
	@Test
	void withoutAnIOManagerNoOutputLimitFromAnotherLayerIsKept() {
		SecurityPolicy preset = behaviorLayer(
				new TestBehaviorConfiguration(null, new OutputConfiguration(null, 50_000L, null, null), null, null));
		SecurityPolicy file = behaviorLayer(new TestBehaviorConfiguration(null,
				new OutputConfiguration(null, null, InputOutputManagerKind.NONE, null), null, null));

		assertThat(behaviorOf(merge(preset, file)).regardingTheOutputOfTheTestCases())
				.isEqualTo(new OutputConfiguration(null, null, InputOutputManagerKind.NONE, null));
	}

	/**
	 * An output limit or mirroring in a file is refused when its parent chooses no
	 * I/O manager, as it would do nothing, with the message of a single file.
	 */
	@Test
	void anOutputSettingBelowAParentWithoutAnIOManagerIsRefused() {
		SecurityPolicy parent = outputLayer(null, null, InputOutputManagerKind.NONE);

		assertThatThrownBy(() -> merge(parent, outputLayer(null, 50_000L, null))).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("policy.behavior.io.manager.none.output",
						"theMaximumNumberOfOutputCharactersIs"));
		assertThatThrownBy(() -> merge(parent, outputLayer(true, null, null))).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("policy.behavior.io.manager.none.output", "theOutputIsMirrored"));
	}

	/**
	 * A file that names an I/O manager itself keeps its output limit, whatever its
	 * parent chooses.
	 */
	@Test
	void anOutputLimitBesideAnOwnIOManagerIsKept() {
		SecurityPolicy parent = outputLayer(null, null, InputOutputManagerKind.NONE);
		SecurityPolicy file = outputLayer(null, 50_000L, InputOutputManagerKind.IO_TESTER);

		assertThat(behaviorOf(merge(parent, file)).regardingTheOutputOfTheTestCases())
				.isEqualTo(new OutputConfiguration(null, 50_000L, InputOutputManagerKind.IO_TESTER, null));
	}

	/**
	 * A layer that sets only the output category.
	 *
	 * @param mirrored whether output is echoed, or null
	 * @param limit    the output limit, or null
	 * @param manager  the I/O manager, or null
	 * @return the layer
	 */
	private static SecurityPolicy outputLayer(Boolean mirrored, Long limit, InputOutputManagerKind manager) {
		return behaviorLayer(new TestBehaviorConfiguration(null,
				new OutputConfiguration(mirrored, limit, manager, null), null, null));
	}

	/** The supervised code comes from the file with the parent filling gaps. */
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

	/** No test behaviour in any layer leaves the section unset. */
	@Test
	void noTestBehaviourInAnyLayerLeavesTheSectionUnset() {
		SecurityPolicy merged = merge(layer(null, List.of(), none(), null),
				layer("org.example", List.of(), none(), null));

		assertThat(merged.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfigured()).isNull();
	}

	/** A class declaring a test method that another class inherits. */
	static class BaseTests {

		/** A test method the subclass inherits; only its name is used. */
		void inheritedTest() {
		}
	}

	/** A class inheriting its test method from {@link BaseTests}. */
	static final class DerivedTests extends BaseTests {
	}
}
