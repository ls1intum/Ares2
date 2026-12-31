package de.tum.cit.ase.ares.api.policy.reader.yaml;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.InputOutputManagerKind;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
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
 * Merges the layers of a policy, from the presets at the bottom to the policy
 * file at the top, with one rule per kind of field.
 * <p>
 * Lists combine; limits take the most generous layer; what keeps tests secret
 * takes the most protective layer; any other single value comes from the
 * nearest layer that sets it.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
final class SecurityPolicyMerger {

	/** The thread entry that covers every class not named in another entry. */
	private static final String WILDCARD = "*";

	/** The thread entry that stands for every lambda expression. */
	private static final String LAMBDA = "Lambda-Expression";

	/**
	 * How a thread entry for a hidden thread start, which no {@code *} covers,
	 * begins.
	 */
	private static final String IMPLICIT_PREFIX = "<implicit-thread-op:";

	/** Prevents instances of this utility. */
	private SecurityPolicyMerger() {
		throw new UnsupportedOperationException("SecurityPolicyMerger is a utility class");
	}

	/**
	 * Merges the layers into one policy. The policy file decides the version, the
	 * language and the parent it names; a missing package or main class is taken
	 * from the nearest parent that names one.
	 *
	 * @param layers  the layers, bottom first, the policy file last; never empty.
	 * @param presets every preset the layers came from, for the result to list.
	 * @return the merged policy.
	 */
	@Nonnull
	static SecurityPolicy merge(@Nonnull List<SecurityPolicy> layers, @Nonnull List<SecurityPolicyPreset> presets) {
		SecurityPolicy file = layers.get(layers.size() - 1);
		List<SupervisedCode> codes = layers.stream().map(SecurityPolicy::regardingTheSupervisedCode).toList();
		SupervisedCode merged = new SupervisedCode(
				file.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed(),
				nearest(codes, SupervisedCode::theSupervisedCodeUsesTheFollowingPackage),
				nearest(codes, SupervisedCode::theMainClassInsideThisPackageIs),
				union(codes.stream().map(SupervisedCode::theFollowingClassesAreTestClasses).toList()),
				mergeResources(codes.stream().map(SupervisedCode::theFollowingResourceAccessesArePermitted).toList()),
				mergeBehavior(
						codes.stream().map(SupervisedCode::theFollowingTestBehaviorIsConfiguredOrEmpty).toList()));
		return new SecurityPolicy(file.thisPolicyFileCompliesToThePolicyVersion(), merged, presets,
				file.extendsThePolicyFile());
	}

	/**
	 * Merges the permissions. Each list combines without repeats, the threads
	 * combine per class, and the timeouts take the most generous layer.
	 *
	 * @param layers the permissions, bottom first.
	 * @return the merged permissions.
	 * @throws SecurityException if the listeners of the layers contradict each
	 *                           other.
	 */
	@Nonnull
	static ResourceAccesses mergeResources(@Nonnull List<ResourceAccesses> layers) {
		try {
			return combine(layers);
		} catch (IllegalArgumentException contradiction) {
			throw new SecurityException(contradiction.getMessage(), contradiction);
		}
	}

	/**
	 * Combines each list of the layers by its own rule.
	 *
	 * @param layers the permissions, bottom first.
	 * @return the merged permissions.
	 */
	@Nonnull
	private static ResourceAccesses combine(@Nonnull List<ResourceAccesses> layers) {
		return new ResourceAccesses(
				union(layers.stream().map(ResourceAccesses::regardingFileSystemInteractions).toList()),
				union(layers.stream().map(ResourceAccesses::regardingNetworkConnections).toList()),
				union(layers.stream().map(ResourceAccesses::regardingCommandExecutions).toList()),
				mergeThreads(layers.stream().map(ResourceAccesses::regardingThreadCreations).toList()),
				union(layers.stream().map(ResourceAccesses::regardingPackageImports).toList()),
				mergeTimeouts(layers.stream().map(ResourceAccesses::regardingTimeouts).toList()),
				union(layers.stream().map(ResourceAccesses::regardingNetworkConnectionTargets).toList()),
				union(layers.stream().map(ResourceAccesses::regardingNetworkListeners).toList()));
	}

	/**
	 * Combines lists in layer order, dropping an entry equal to one already
	 * present.
	 *
	 * @param <T>    the entry type.
	 * @param layers the lists, bottom first.
	 * @return the combined, unmodifiable list.
	 */
	@Nonnull
	static <T> List<T> union(@Nonnull List<List<T>> layers) {
		Set<T> combined = new LinkedHashSet<>();
		layers.forEach(combined::addAll);
		return List.copyOf(combined);
	}

	/**
	 * Merges thread entries. Ares uses the first matching entry but the last
	 * {@code *}, so a layer keeps its order without earlier {@code *} entries.
	 * Across layers, entries for the same class, {@code *} or token become one
	 * entry, where the first stood, with the largest count. A named entry then
	 * rises to the {@code *} count of each layer not naming it.
	 *
	 * @param layers the thread entries, bottom first.
	 * @return the merged entries.
	 * @throws SecurityException if two layers name different classes.
	 */
	@Nonnull
	static List<ThreadPermission> mergeThreads(@Nonnull List<List<ThreadPermission>> layers) {
		refuseDifferentNamedClasses(layers);
		List<List<ThreadPermission>> effective = layers.stream().map(SecurityPolicyMerger::lastWildcardOnly).toList();
		List<ThreadPermission> merged = new ArrayList<>();
		Map<String, Integer> firstIndexByClass = new HashMap<>();
		for (List<ThreadPermission> layer : effective) {
			Map<String, Integer> knownBeforeThisLayer = Map.copyOf(firstIndexByClass);
			Set<String> seenInThisLayer = new HashSet<>();
			for (ThreadPermission entry : layer) {
				boolean firstInThisLayer = seenInThisLayer.add(entry.ofThisClass());
				Integer earlier = knownBeforeThisLayer.get(entry.ofThisClass());
				if (earlier == null) {
					firstIndexByClass.putIfAbsent(entry.ofThisClass(), merged.size());
					merged.add(entry);
				} else if (firstInThisLayer && entry.createTheFollowingNumberOfThreads() > merged.get(earlier)
						.createTheFollowingNumberOfThreads()) {
					merged.set(earlier, entry);
				}
			}
		}
		return merged.stream().map(entry -> withWildcardsOf(effective, entry)).toList();
	}

	/**
	 * Refuses layers that name different thread classes, since one could extend the
	 * other and Ares would then use the wrong layer's count. The lambda entry,
	 * {@code *} and hidden thread starts are no classes, so they never clash.
	 *
	 * @param layers the thread entries, bottom first.
	 * @throws SecurityException naming two such classes.
	 */
	private static void refuseDifferentNamedClasses(@Nonnull List<List<ThreadPermission>> layers) {
		List<List<String>> named = layers.stream().map(layer -> layer.stream().map(ThreadPermission::ofThisClass)
				.filter(SecurityPolicyMerger::isNamedClass).distinct().toList()).toList();
		for (int lower = 0; lower < named.size(); lower++) {
			for (int upper = lower + 1; upper < named.size(); upper++) {
				for (String first : named.get(lower)) {
					Optional<String> other = named.get(upper).stream().filter(name -> !name.equals(first)).findFirst();
					if (other.isPresent()) {
						throw new SecurityException(
								Messages.localized("security.policy.merge.thread.clash", first, other.get()));
					}
				}
			}
		}
	}

	/**
	 * Whether a thread entry names a class, rather than {@code *}, the lambda entry
	 * or a hidden thread start.
	 *
	 * @param name the entry's class or token.
	 * @return true for a class name.
	 */
	private static boolean isNamedClass(@Nonnull String name) {
		return !WILDCARD.equals(name) && !LAMBDA.equals(name) && !name.startsWith(IMPLICIT_PREFIX);
	}

	/**
	 * Raises a named entry to the {@code *} count of every layer that does not name
	 * it, since Ares checks a named entry before {@code *}: a parent's ten
	 * {@code *} threads still hold for a class a leaf names with four.
	 *
	 * @param layers the thread entries Ares uses per layer, bottom first.
	 * @param entry  a merged entry.
	 * @return the entry, with the larger count where a layer's {@code *} grants
	 *         more.
	 */
	@Nonnull
	private static ThreadPermission withWildcardsOf(@Nonnull List<List<ThreadPermission>> layers,
			@Nonnull ThreadPermission entry) {
		if (WILDCARD.equals(entry.ofThisClass()) || entry.ofThisClass().startsWith(IMPLICIT_PREFIX)) {
			return entry;
		}
		int wildcard = layers.stream()
				.filter(layer -> layer.stream().noneMatch(named -> named.ofThisClass().equals(entry.ofThisClass())))
				.flatMap(List::stream).filter(candidate -> WILDCARD.equals(candidate.ofThisClass()))
				.mapToInt(ThreadPermission::createTheFollowingNumberOfThreads).max().orElse(0);
		return wildcard > entry.createTheFollowingNumberOfThreads()
				? new ThreadPermission(wildcard, entry.ofThisClass())
				: entry;
	}

	/**
	 * Drops every {@code *} entry of one layer but the last, the one Ares uses.
	 *
	 * @param layer one layer's thread entries.
	 * @return the entries Ares would use for this layer.
	 */
	@Nonnull
	private static List<ThreadPermission> lastWildcardOnly(@Nonnull List<ThreadPermission> layer) {
		int lastWildcard = -1;
		for (int i = 0; i < layer.size(); i++) {
			if (WILDCARD.equals(layer.get(i).ofThisClass())) {
				lastWildcard = i;
			}
		}
		List<ThreadPermission> kept = new ArrayList<>();
		for (int i = 0; i < layer.size(); i++) {
			if (!WILDCARD.equals(layer.get(i).ofThisClass()) || i == lastWildcard) {
				kept.add(layer.get(i));
			}
		}
		return kept;
	}

	/**
	 * Merges timeouts. A layer's own entries reduce to their smallest, as for a
	 * single file; then the largest layer value wins.
	 *
	 * @param layers the timeout entries, bottom first.
	 * @return one entry, or none when no layer states a timeout.
	 */
	@Nonnull
	static List<ResourceLimitsPermission> mergeTimeouts(@Nonnull List<List<ResourceLimitsPermission>> layers) {
		return layers.stream()
				.map(layer -> layer.stream().map(ResourceLimitsPermission::timeout).min(Comparator.naturalOrder()))
				.flatMap(Optional::stream).max(Comparator.naturalOrder())
				.map(timeout -> List.of(new ResourceLimitsPermission(timeout))).orElse(List.of());
	}

	/**
	 * Merges the test behaviour category by category; a category set by no layer
	 * stays unset.
	 *
	 * @param layers the test behaviour, bottom first; empty ones included.
	 * @return the merged test behaviour; null when no layer sets any category, as
	 *         for a file without the section.
	 */
	@Nullable
	static TestBehaviorConfiguration mergeBehavior(@Nonnull List<TestBehaviorConfiguration> layers) {
		if (layers.stream().allMatch(layer -> layer.firstConfiguredCategory().isEmpty())) {
			return null;
		}
		return new TestBehaviorConfiguration(
				mergeStrictTimeout(
						present(layers, TestBehaviorConfiguration::regardingTheStrictTimeoutForTheTestCases)),
				mergeOutput(present(layers, TestBehaviorConfiguration::regardingTheOutputOfTheTestCases)),
				mergeFailureFeedback(
						present(layers, TestBehaviorConfiguration::regardingTheFailureFeedbackForTheTestCases)),
				mergeVisibility(
						present(layers, TestBehaviorConfiguration::regardingTheVisibilityAndScheduleOfTheTestCases)));
	}

	/**
	 * Merges the strict timeout: the longest timeout and the longest grace win.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
	 */
	@Nullable
	static StrictTimeoutConfiguration mergeStrictTimeout(@Nonnull List<StrictTimeoutConfiguration> layers) {
		if (layers.isEmpty()) {
			return null;
		}
		StrictTimeoutConfiguration longest = layers.stream()
				.max(Comparator.comparing(StrictTimeoutConfiguration::timeout)).orElseThrow();
		String grace = layers.stream().filter(layer -> layer.terminationGrace().isPresent())
				.max(Comparator.comparing(layer -> layer.terminationGrace().orElseThrow()))
				.map(StrictTimeoutConfiguration::theGracePeriodIs).orElse(null);
		return new StrictTimeoutConfiguration(longest.theStrictTimeoutIs(), grace);
	}

	/**
	 * Merges the output category: the largest character limit wins; mirroring comes
	 * from the nearest layer setting it; the two I/O-manager fields come together
	 * from the nearest layer setting either. If it chooses {@code NONE}, the output
	 * settings of the layers below it are dropped.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
	 * @throws SecurityException if a layer above one choosing {@code NONE} sets a
	 *                           limit or mirroring.
	 */
	@Nullable
	static OutputConfiguration mergeOutput(@Nonnull List<OutputConfiguration> layers) {
		if (layers.isEmpty()) {
			return null;
		}
		Long characters = layers.stream().map(OutputConfiguration::theMaximumNumberOfOutputCharactersIs)
				.filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
		Optional<OutputConfiguration> manager = nearestLayer(layers,
				layer -> layer.theInputAndOutputAreManagedBy() != null
						|| layer.theCustomInputAndOutputManagerIs() != null);
		InputOutputManagerKind kind = manager.map(OutputConfiguration::theInputAndOutputAreManagedBy).orElse(null);
		if (kind == InputOutputManagerKind.NONE) {
			return withoutManager(layers.subList(layers.lastIndexOf(manager.orElseThrow()) + 1, layers.size()));
		}
		return new OutputConfiguration(nearest(layers, OutputConfiguration::theOutputIsMirrored), characters, kind,
				manager.map(OutputConfiguration::theCustomInputAndOutputManagerIs).orElse(null));
	}

	/**
	 * The output category without an I/O manager. As in a single file, an output
	 * setting beside it is refused, since it would do nothing.
	 *
	 * @param above the layers above the one choosing {@code NONE}, bottom first.
	 * @return the merged category.
	 * @throws SecurityException naming the output settings of those layers.
	 */
	@Nonnull
	private static OutputConfiguration withoutManager(@Nonnull List<OutputConfiguration> above) {
		try {
			return new OutputConfiguration(nearest(above, OutputConfiguration::theOutputIsMirrored),
					nearest(above, OutputConfiguration::theMaximumNumberOfOutputCharactersIs),
					InputOutputManagerKind.NONE, null);
		} catch (IllegalArgumentException withoutEffect) {
			throw new SecurityException(withoutEffect.getMessage(), withoutEffect);
		}
	}

	/**
	 * Merges the failure feedback: privileged-only holds when any layer sets it;
	 * the most hidden feedback level wins, a layer without one counting as
	 * {@code HIGH}; the message comes from the nearest layer setting it.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
	 */
	@Nullable
	static FailureFeedbackConfiguration mergeFailureFeedback(@Nonnull List<FailureFeedbackConfiguration> layers) {
		if (layers.isEmpty()) {
			return null;
		}
		Boolean privilegedOnly = anyTrue(
				layers.stream().map(FailureFeedbackConfiguration::onlyPrivilegedExceptionsAreReported));
		SecurityViolationFeedbackLevel level = layers.stream()
				.allMatch(layer -> layer.theSecurityViolationFeedbackLevelIs() == null) ? null
						: layers.stream().map(FailureFeedbackConfiguration::feedbackLevel)
								.max(SecurityPolicyMerger::compareRedaction).orElseThrow();
		String message = nearest(layers,
				layer -> FailureFeedbackConfiguration.DEFAULT_FAILURE_MESSAGE
						.equals(layer.theFailureMessageForOtherExceptionsIs()) ? null
								: layer.theFailureMessageForOtherExceptionsIs());
		return new FailureFeedbackConfiguration(privilegedOnly, message, level);
	}

	/**
	 * Orders feedback levels from the most telling, {@code DEBUG}, to the most
	 * hidden, {@code LOW}.
	 *
	 * @param first  one level.
	 * @param second the other level.
	 * @return a positive number when the first hides more.
	 */
	static int compareRedaction(@Nonnull SecurityViolationFeedbackLevel first,
			@Nonnull SecurityViolationFeedbackLevel second) {
		return Integer.compare(first.ordinal(), second.ordinal());
	}

	/**
	 * Merges visibility and schedule: the latest deadline, the longest extension
	 * and the earliest early-run date win, and a layer without an early-run date
	 * leaves the result without one; hidden and public entries combine.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
	 * @throws SecurityException if one layer makes public what another could hide.
	 */
	@Nullable
	static VisibilityAndScheduleConfiguration mergeVisibility(
			@Nonnull List<VisibilityAndScheduleConfiguration> layers) {
		if (layers.isEmpty()) {
			return null;
		}
		String runBefore = layers.stream().anyMatch(layer -> layer.alwaysRunBefore().isEmpty()) ? null
				: layers.stream().min(Comparator.comparing(layer -> layer.alwaysRunBefore().orElseThrow()))
						.map(VisibilityAndScheduleConfiguration::theHiddenTestsAreRunBefore).orElse(null);
		List<String> hidden = union(
				layers.stream().map(VisibilityAndScheduleConfiguration::theFollowingTestsAreHidden).toList());
		refuseHidingAcrossLayers(layers);
		List<String> visible = union(
				layers.stream().map(VisibilityAndScheduleConfiguration::theFollowingTestsArePublic).toList());
		Boolean unlistedHidden = anyTrue(
				layers.stream().map(VisibilityAndScheduleConfiguration::testsNotListedHereAreHidden));
		return mergeSchedule(layers, runBefore, unlistedHidden, hidden, visible);
	}

	/**
	 * Takes the latest deadline and longest extension; if they cannot be stored,
	 * the extension shrinks to end where the latest layer ends, so the early-run
	 * date, which comes before every layer's deadline, stays before it.
	 *
	 * @param layers         the layers, bottom first.
	 * @param runBefore      the early-run date, or null.
	 * @param unlistedHidden the unlisted-tests switch.
	 * @param hidden         the hidden entries.
	 * @param visible        the public entries.
	 * @return the merged category.
	 */
	@Nonnull
	private static VisibilityAndScheduleConfiguration mergeSchedule(
			@Nonnull List<VisibilityAndScheduleConfiguration> layers, @Nullable String runBefore,
			@Nullable Boolean unlistedHidden, @Nonnull List<String> hidden, @Nonnull List<String> visible) {
		String deadline = layers.stream().map(VisibilityAndScheduleConfiguration::theDeadlineIs)
				.max(Comparator.comparing(SecurityPolicyMerger::deadlineOf)).orElseThrow();
		String extension = layers.stream().filter(layer -> layer.extension().isPresent())
				.max(Comparator.comparing(layer -> layer.extension().orElseThrow()))
				.map(VisibilityAndScheduleConfiguration::theDeadlineIsExtendedBy).orElse(null);
		try {
			return new VisibilityAndScheduleConfiguration(deadline, extension, runBefore, unlistedHidden, hidden,
					visible);
		} catch (IllegalArgumentException unreachable) {
			ZonedDateTime latestEnd = layers.stream().map(VisibilityAndScheduleConfiguration::effectiveDeadline)
					.max(Comparator.naturalOrder()).orElseThrow();
			return new VisibilityAndScheduleConfiguration(deadline,
					extensionText(Duration.between(deadlineOf(deadline), latestEnd)), runBefore, unlistedHidden, hidden,
					visible);
		}
	}

	/**
	 * Writes an extension the way a policy does: in seconds when whole, else in
	 * nanoseconds when they fit, else in seconds with the part below a second
	 * dropped.
	 *
	 * @param extension the extension, zero or longer.
	 * @return its policy text, or null for no extension.
	 */
	@Nullable
	static String extensionText(@Nonnull Duration extension) {
		if (extension.getSeconds() <= 0 && (extension.isNegative() || extension.toNanosPart() == 0)) {
			return null;
		}
		return extension.toNanosPart() == 0 ? extension.getSeconds() + " SECONDS" : fractionalExtensionText(extension);
	}

	/**
	 * Writes an extension with a part below a second in nanoseconds, or in whole
	 * seconds when that many nanoseconds do not fit in a long.
	 *
	 * @param extension the extension, with a part below a second.
	 * @return its policy text.
	 */
	@Nonnull
	private static String fractionalExtensionText(@Nonnull Duration extension) {
		try {
			return extension.toNanos() + " NANOSECONDS";
		} catch (ArithmeticException tooLongForNanoseconds) {
			return extension.getSeconds() + " SECONDS";
		}
	}

	/**
	 * Refuses a public entry of one layer when another layer hides tests and does
	 * not list that entry as public itself. The merge cannot see which classes a
	 * test inherits from, so any hidden entry, or hiding unlisted tests, could
	 * cover it.
	 *
	 * @param layers the layers, bottom first.
	 * @throws SecurityException naming the first such entry.
	 */
	private static void refuseHidingAcrossLayers(@Nonnull List<VisibilityAndScheduleConfiguration> layers) {
		for (int publishing = 0; publishing < layers.size(); publishing++) {
			for (String entry : layers.get(publishing).theFollowingTestsArePublic()) {
				int self = publishing;
				if (IntStream.range(0, layers.size())
						.anyMatch(other -> other != self && mayHide(layers.get(other), entry))) {
					throw new SecurityException(Messages.localized("security.policy.merge.visibility.clash", entry));
				}
			}
		}
	}

	/**
	 * Whether a layer may hide a test another layer makes public: it hides tests,
	 * listed or unlisted, and does not make that test public itself.
	 *
	 * @param layer the other layer.
	 * @param entry a public entry, a class name with an optional {@code #method}.
	 * @return true when the layer may hide it.
	 */
	private static boolean mayHide(@Nonnull VisibilityAndScheduleConfiguration layer, @Nonnull String entry) {
		boolean listsItPublic = layer.theFollowingTestsArePublic().contains(entry)
				&& !layer.theFollowingTestsAreHidden().contains(entry);
		boolean hidesTests = !layer.theFollowingTestsAreHidden().isEmpty()
				|| Boolean.TRUE.equals(layer.testsNotListedHereAreHidden());
		return hidesTests && !listsItPublic;
	}

	/**
	 * Reads a deadline as a point in time, through the same parser the policy uses.
	 *
	 * @param deadline the deadline as written.
	 * @return the point in time.
	 */
	@Nonnull
	private static ZonedDateTime deadlineOf(@Nonnull String deadline) {
		return VisibilityAndScheduleConfiguration.builder().theDeadlineIs(deadline).testsNotListedHereAreHidden(false)
				.build().effectiveDeadline();
	}

	/**
	 * Returns true when any value is true, false when some are false and none true,
	 * and null when none is set.
	 *
	 * @param values the values, nulls included.
	 * @return the combined value.
	 */
	@Nullable
	private static Boolean anyTrue(@Nonnull Stream<Boolean> values) {
		return values.filter(Objects::nonNull).reduce(Boolean::logicalOr).orElse(null);
	}

	/**
	 * Returns the categories the layers set, bottom first.
	 *
	 * @param <T>      the category type.
	 * @param layers   the test behaviour of each layer.
	 * @param category how to get the category.
	 * @return the set categories.
	 */
	@Nonnull
	private static <T> List<T> present(@Nonnull List<TestBehaviorConfiguration> layers,
			@Nonnull Function<TestBehaviorConfiguration, T> category) {
		return layers.stream().map(category).filter(Objects::nonNull).toList();
	}

	/**
	 * Returns the value of the nearest layer that sets it, the top layer first.
	 *
	 * @param <L>    the layer type.
	 * @param <T>    the value type.
	 * @param layers the layers, bottom first.
	 * @param value  how to get the value.
	 * @return the value; null when no layer sets it.
	 */
	@Nullable
	private static <L, T> T nearest(@Nonnull List<L> layers, @Nonnull Function<L, T> value) {
		return nearestLayer(layers, layer -> value.apply(layer) != null).map(value).orElse(null);
	}

	/**
	 * Returns the nearest layer that matches, the top layer first.
	 *
	 * @param <L>     the layer type.
	 * @param layers  the layers, bottom first.
	 * @param matches which layers count.
	 * @return the nearest matching layer; empty when none matches.
	 */
	@Nonnull
	private static <L> Optional<L> nearestLayer(@Nonnull List<L> layers, @Nonnull Predicate<L> matches) {
		for (int index = layers.size() - 1; index >= 0; index--) {
			if (matches.test(layers.get(index))) {
				return Optional.of(layers.get(index));
			}
		}
		return Optional.empty();
	}
}
