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
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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
	 */
	@Nonnull
	static ResourceAccesses mergeResources(@Nonnull List<ResourceAccesses> layers) {
		return new ResourceAccesses(
				union(layers.stream().map(ResourceAccesses::regardingFileSystemInteractions).toList()),
				union(layers.stream().map(ResourceAccesses::regardingNetworkConnections).toList()),
				union(layers.stream().map(ResourceAccesses::regardingCommandExecutions).toList()),
				mergeThreads(layers.stream().map(ResourceAccesses::regardingThreadCreations).toList()),
				union(layers.stream().map(ResourceAccesses::regardingPackageImports).toList()),
				mergeTimeouts(layers.stream().map(ResourceAccesses::regardingTimeouts).toList()));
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
	 * Merges thread entries. Ares uses only the first entry whose class matches,
	 * but the last {@code *}, so within a layer the entries stay as written apart
	 * from earlier {@code *} entries. Across layers, entries for the same class,
	 * {@code *} or token become one entry, where the first stood, with the largest
	 * count; a later layer offers only its first entry for that class. A named
	 * entry then rises to the {@code *} count of each layer that leaves its class
	 * to {@code *}.
	 *
	 * @param layers the thread entries, bottom first.
	 * @return the merged entries.
	 */
	@Nonnull
	static List<ThreadPermission> mergeThreads(@Nonnull List<List<ThreadPermission>> layers) {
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
	 * Raises a named entry to the {@code *} count of every layer that surely leaves
	 * its class to {@code *}, since Ares checks a named entry before {@code *}: a
	 * parent's ten {@code *} threads still hold for a class a leaf names with four.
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
		int wildcard = layers.stream().filter(layer -> leavesToWildcard(layer, entry.ofThisClass()))
				.flatMap(List::stream).filter(candidate -> WILDCARD.equals(candidate.ofThisClass()))
				.mapToInt(ThreadPermission::createTheFollowingNumberOfThreads).max().orElse(0);
		return wildcard > entry.createTheFollowingNumberOfThreads()
				? new ThreadPermission(wildcard, entry.ofThisClass())
				: entry;
	}

	/**
	 * Whether a layer surely leaves a class to its {@code *} entry: none of its
	 * named entries could match the class. Any other class could be a supertype, so
	 * beside a class only the lambda entry is surely no match, and beside the
	 * lambda entry every class is.
	 *
	 * @param layer     one layer's thread entries.
	 * @param className the class or lambda entry.
	 * @return true when only the layer's {@code *} could apply.
	 */
	private static boolean leavesToWildcard(@Nonnull List<ThreadPermission> layer, @Nonnull String className) {
		return layer.stream().map(ThreadPermission::ofThisClass)
				.filter(name -> !WILDCARD.equals(name) && !name.startsWith(IMPLICIT_PREFIX))
				.noneMatch(name -> LAMBDA.equals(name) == LAMBDA.equals(className));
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
	 * from the nearest layer setting either, never mixed.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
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
			return new OutputConfiguration(null, null, kind, null);
		}
		return new OutputConfiguration(nearest(layers, OutputConfiguration::theOutputIsMirrored), characters, kind,
				manager.map(OutputConfiguration::theCustomInputAndOutputManagerIs).orElse(null));
	}

	/**
	 * Merges the failure feedback: privileged-only holds when any layer sets it;
	 * the most hidden feedback level wins; the message comes from the nearest layer
	 * setting it.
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
				.map(FailureFeedbackConfiguration::theSecurityViolationFeedbackLevelIs).filter(Objects::nonNull)
				.max(SecurityPolicyMerger::compareRedaction).orElse(null);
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
	 * and the earliest early-run date win; a public entry is dropped when any layer
	 * could hide it, so a test one layer hides stays hidden.
	 *
	 * @param layers the layers that set the category, bottom first.
	 * @return the merged category; null when no layer sets it.
	 */
	@Nullable
	static VisibilityAndScheduleConfiguration mergeVisibility(
			@Nonnull List<VisibilityAndScheduleConfiguration> layers) {
		if (layers.isEmpty()) {
			return null;
		}
		String runBefore = layers.stream().filter(layer -> layer.alwaysRunBefore().isPresent())
				.min(Comparator.comparing(layer -> layer.alwaysRunBefore().orElseThrow()))
				.map(VisibilityAndScheduleConfiguration::theHiddenTestsAreRunBefore).orElse(null);
		List<String> hidden = union(
				layers.stream().map(VisibilityAndScheduleConfiguration::theFollowingTestsAreHidden).toList());
		List<String> visible = union(
				layers.stream().map(VisibilityAndScheduleConfiguration::theFollowingTestsArePublic).toList()).stream()
						.filter(entry -> layers.stream().noneMatch(layer -> hidesEntry(layer, entry))).toList();
		Boolean unlistedHidden = anyTrue(
				layers.stream().map(VisibilityAndScheduleConfiguration::testsNotListedHereAreHidden));
		return mergeSchedule(layers, runBefore, unlistedHidden, hidden, visible);
	}

	/**
	 * Takes the latest deadline and longest extension; if they cannot be stored,
	 * the extension shrinks to end where the latest layer ends, so the early-run
	 * date stays before the deadline.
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
	 * Whether a layer could hide what an entry names. The entry itself decides
	 * first; then a hidden entry for the same method on any class, which may be a
	 * supertype the test inherits it from; then its class and each enclosing class;
	 * and without any of them, the layer's switch for unlisted tests.
	 *
	 * @param layer the layer.
	 * @param entry a public entry, a class name with an optional {@code #method}.
	 * @return true when the layer could hide it.
	 */
	static boolean hidesEntry(@Nonnull VisibilityAndScheduleConfiguration layer, @Nonnull String entry) {
		if (layer.theFollowingTestsArePublic().contains(entry) && !layer.theFollowingTestsAreHidden().contains(entry)) {
			return false;
		}
		if (hidesTheMethodOnAnyClass(layer, entry)) {
			return true;
		}
		for (String candidate : coveringEntries(entry)) {
			if (layer.theFollowingTestsAreHidden().contains(candidate)) {
				return true;
			}
			if (layer.theFollowingTestsArePublic().contains(candidate)) {
				return false;
			}
		}
		return Boolean.TRUE.equals(layer.testsNotListedHereAreHidden());
	}

	/**
	 * Whether a layer hides a method of the same name as a method entry, on any
	 * class. The merge does not know which classes a test inherits from, so it
	 * assumes the hiding one could be such a supertype.
	 *
	 * @param layer the layer.
	 * @param entry a public entry, a class name with an optional {@code #method}.
	 * @return true when the entry names a method the layer hides on some class.
	 */
	private static boolean hidesTheMethodOnAnyClass(@Nonnull VisibilityAndScheduleConfiguration layer,
			@Nonnull String entry) {
		int hash = entry.indexOf('#');
		return hash >= 0 && layer.theFollowingTestsAreHidden().stream()
				.anyMatch(hidden -> hidden.endsWith(entry.substring(hash)));
	}

	/**
	 * The entries that can decide a test an entry names, nearest first: the entry,
	 * then its class, then each enclosing class by dropping one name at a time.
	 *
	 * @param entry a class name with an optional {@code #method}.
	 * @return the entries, nearest first.
	 */
	@Nonnull
	private static List<String> coveringEntries(@Nonnull String entry) {
		List<String> covering = new ArrayList<>(List.of(entry));
		String current = entry.contains("#") ? entry.substring(0, entry.indexOf('#')) : entry;
		if (!current.equals(entry)) {
			covering.add(current);
		}
		for (int dot = current.lastIndexOf('.'); dot > 0; dot = current.lastIndexOf('.')) {
			current = current.substring(0, dot);
			covering.add(current);
		}
		return covering;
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
