package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.annotation.Testable;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.io.IOManager;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.JupiterAresTest;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;
import de.tum.cit.ase.ares.api.jupiter.PolicyPathResolver;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;

/**
 * Answers what a test's behavioural settings are. For the strict timeout and
 * the output settings the nearer of the annotation and the active policy wins:
 * the test method before its class. Failure feedback comes from the policy
 * alone. The policy is read once per file and kept for the test class, before
 * Ares supervises any test code, so a file changed while tests run changes
 * nothing.
 */
@API(status = Status.INTERNAL)
public final class ConfigurationUtils {

	/** The store namespace holding the read test-behaviour configurations. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(ConfigurationUtils.class);

	/**
	 * The key marking a test class whose policy files were read ahead under a build
	 * plugin.
	 */
	private static final String READ_AHEAD_UNDER_PLUGIN = "readAheadUnderPlugin"; //$NON-NLS-1$

	/** Not instantiable. */
	private ConfigurationUtils() {
	}

	/**
	 * Reads every policy file a test class can use (its own {@code @Policy} and
	 * every method-level one) into the run's store, unless already there. Ares
	 * calls this from its earliest callback, before any test code runs.
	 *
	 * @param context the context of the class or of one of its tests.
	 */
	public static void prepareTestBehavior(TestContext context) {
		if (!(context instanceof JupiterContext jupiter)) {
			return;
		}
		ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
		Optional<Class<?>> testClass = classContext.getTestClass();
		if (pluginDecides(jupiter)) {
			prepareTestBehaviorUnderPlugin(jupiter, classContext, testClass);
			return;
		}
		Stream.concat(testClass.stream().flatMap(type -> annotationsOf(type).stream()), testClass.stream()
				.flatMap(type -> ReflectionSupport.findMethods(type, method -> true, HierarchyTraversalMode.TOP_DOWN)
						.stream())
				.flatMap(method -> AnnotationSupport.findAnnotation(method, Policy.class).stream()))
				.forEach(policy -> activePolicyPathOrNone(policy)
						.ifPresent(path -> reading(classContext, path, annotationPresetsOf(policy))));
	}

	/**
	 * Returns the file of an active policy annotation, or nothing when it is
	 * deactivated, names no file or names one that does not exist. Used only for
	 * reading ahead: the test that uses the annotation reports the problem itself.
	 *
	 * @param policy the annotation.
	 * @return the file.
	 */
	private static Optional<Path> activePolicyPathOrNone(Policy policy) {
		try {
			return activePolicyPath(policy);
		} catch (RuntimeException unusable) {
			return Optional.empty();
		}
	}

	/**
	 * Returns the test behaviour of the active policy, empty when no policy is
	 * active. Read once per file and test run.
	 *
	 * @param context the test context.
	 * @return the test behaviour; never null.
	 */
	public static TestBehaviorConfiguration testBehavior(TestContext context) {
		return policyBehavior(context).behavior();
	}

	/**
	 * Returns the custom I/O manager the active policy names, already checked.
	 *
	 * @param context the test context.
	 * @return the manager class; empty unless the policy names a custom one.
	 */
	public static Optional<Class<? extends IOManager<?>>> findPolicyCustomIOManager(TestContext context) {
		return policyBehavior(context).customIOManager();
	}

	/**
	 * Returns what the active policy configures, read once per file and run.
	 *
	 * @param context the test context.
	 * @return the configuration; empty when no policy is active.
	 */
	private static PolicyBehavior policyBehavior(TestContext context) {
		if (context instanceof JupiterContext jupiter && pluginDecides(jupiter)) {
			return pluginPolicyBehavior(jupiter);
		}
		Optional<Policy> policy = findPolicy(context);
		ClassLoader loader = loaderOf(context.testClass());
		if (context instanceof JupiterContext jupiter && policy.isPresent()) {
			ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
			Optional<Reading> earlier = earlierReading(classContext, policy.get());
			if (earlier.isPresent()) {
				return behaviorOf(earlier.get(), loader);
			}
			List<SecurityPolicyPreset> presets = annotationPresetsOf(policy.get());
			return policy.flatMap(ConfigurationUtils::activePolicyPath)
					.map(path -> cached(classContext, path, presets, loader)).orElse(PolicyBehavior.NONE);
		}
		return policy.flatMap(ConfigurationUtils::activePolicyPath)
				.map(path -> behaviorOf(readingOf(path, annotationPresetsOf(policy.get())), loader))
				.orElse(PolicyBehavior.NONE);
	}

	/**
	 * Returns an active policy's earlier reading in this run, failed ones included,
	 * without checking that the file still exists, so a test that moves or deletes
	 * its policy afterwards keeps the reading, or the error, it started with.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policy       the annotation.
	 * @return the earlier reading; empty when there is none.
	 */
	private static Optional<Reading> earlierReading(ExtensionContext classContext, Policy policy) {
		if (!policy.activated() || policy.value().isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.ofNullable(runStore(classContext)
					.get(key(Path.of(policy.value()), annotationPresetsOf(policy)), Reading.class));
		} catch (InvalidPathException invalid) {
			return Optional.empty();
		}
	}

	/**
	 * Returns the active policy's strict timeout.
	 *
	 * @param context the test context.
	 * @return the strict timeout; empty when not configured.
	 */
	public static Optional<StrictTimeoutConfiguration> findPolicyStrictTimeout(TestContext context) {
		return Optional.ofNullable(testBehavior(context).regardingTheStrictTimeoutForTheTestCases());
	}

	/**
	 * Returns the active policy's failure feedback.
	 *
	 * @param context the test context.
	 * @return the failure feedback; empty when not configured.
	 */
	public static Optional<FailureFeedbackConfiguration> findPolicyFailureFeedback(TestContext context) {
		return Optional.ofNullable(testBehavior(context).regardingTheFailureFeedbackForTheTestCases());
	}

	/**
	 * Returns the active policy's output settings.
	 *
	 * @param context the test context.
	 * @return the output settings; empty when not configured.
	 */
	public static Optional<OutputConfiguration> findPolicyOutput(TestContext context) {
		return Optional.ofNullable(testBehavior(context).regardingTheOutputOfTheTestCases());
	}

	/**
	 * Returns the active policy's hidden-test schedule and visibility, having
	 * checked that every entry names a supervised test and agrees with its
	 * annotation.
	 *
	 * @param context the test context.
	 * @return the schedule and visibility; empty when not configured.
	 * @throws SecurityException when an entry matches nothing, no supervised test,
	 *                           or contradicts an annotation.
	 */
	public static Optional<VisibilityAndScheduleConfiguration> findPolicyVisibilityAndSchedule(TestContext context) {
		VisibilityAndScheduleConfiguration visibility = testBehavior(context)
				.regardingTheVisibilityAndScheduleOfTheTestCases();
		if (visibility == null) {
			return Optional.empty();
		}
		requireMatches(visibility, context);
		return Optional.of(visibility);
	}

	/**
	 * Checks a class's visibility entries once, before its tests run. A policy that
	 * cannot be read is left to each test, which reports it the way its own
	 * visibility allows, so a hidden class does not show that error here.
	 *
	 * @param context the context of the class.
	 * @throws SecurityException when an entry matches nothing, no supervised test,
	 *                           or contradicts an annotation.
	 */
	public static void requireVisibilityEntriesMatch(TestContext context) {
		VisibilityAndScheduleConfiguration visibility;
		try {
			visibility = testBehavior(context).regardingTheVisibilityAndScheduleOfTheTestCases();
		} catch (RuntimeException unreadable) {
			return;
		}
		if (visibility != null) {
			requireMatches(visibility, context);
		}
	}

	/**
	 * Requires every entry of both visibility lists to match, see
	 * {@link #requireMatch(String, String, ClassLoader, boolean)}.
	 *
	 * @param visibility the policy's visibility.
	 * @param context    the context, whose class loader loads the named classes.
	 */
	private static void requireMatches(VisibilityAndScheduleConfiguration visibility, TestContext context) {
		ClassLoader loader = context.testClass().map(Class::getClassLoader)
				.orElseGet(() -> Thread.currentThread().getContextClassLoader());
		boolean pluginSupervises = pluginSupervises(context);
		for (String entry : visibility.theFollowingTestsAreHidden()) {
			requireMatch("theFollowingTestsAreHidden", entry, loader, pluginSupervises);
		}
		for (String entry : visibility.theFollowingTestsArePublic()) {
			requireMatch("theFollowingTestsArePublic", entry, loader, pluginSupervises);
		}
	}

	/**
	 * Whether a build plugin supervises every Jupiter test of the run, so a plain
	 * test without an Ares annotation runs under Ares too.
	 *
	 * @param context the test context.
	 * @return true while a build plugin is active and Ares is switched on.
	 */
	private static boolean pluginSupervises(TestContext context) {
		return context instanceof JupiterContext jupiter && pluginDecides(jupiter)
				&& AresAutoInjectionSettings.of(jupiter.getExtensionContext()).supervising();
	}

	/**
	 * Returns whether a test's output is echoed.
	 *
	 * @param context the test context.
	 * @return whether output is echoed.
	 */
	public static boolean shouldMirrorOutput(TestContext context) {
		return resolveOutputMirroring(context).mirrored();
	}

	/**
	 * Returns how much output a test may write per stream.
	 *
	 * @param context the test context.
	 * @return the output limit.
	 */
	public static long getMaxStandardOutput(TestContext context) {
		return resolveOutputMirroring(context).maximumCharacterCount();
	}

	/**
	 * Resolves mirroring and the limit, each on its own: the nearer of the nearest
	 * {@code @MirrorOutput} and the policy field wins. At the same level the
	 * annotation decides mirroring and the lower limit applies. Without either, no
	 * echo and the default limit. A hidden test never echoes.
	 *
	 * @param context the test context.
	 * @return the resolved settings.
	 */
	public static ResolvedOutputMirroring resolveOutputMirroring(TestContext context) {
		ResolvedOutputMirroring nearest = nearestOutputMirroring(context);
		boolean hidden = context.findTestType().orElse(null) == TestType.HIDDEN;
		return hidden ? new ResolvedOutputMirroring(false, nearest.maximumCharacterCount()) : nearest;
	}

	/**
	 * Resolves mirroring and the limit from the nearer of the nearest
	 * {@code @MirrorOutput} and the policy field, see
	 * {@link #resolveOutputMirroring}.
	 *
	 * @param context the test context.
	 * @return the resolved settings, before a hidden test's echo is turned off.
	 */
	private static ResolvedOutputMirroring nearestOutputMirroring(TestContext context) {
		Optional<MirrorOutput> annotation = TestContextUtils.findAnnotationIn(context, MirrorOutput.class);
		Optional<OutputConfiguration> policy = findPolicyOutput(context);
		Optional<Boolean> policyMirrored = policy.map(OutputConfiguration::theOutputIsMirrored);
		Optional<Long> policyLimit = policy.map(OutputConfiguration::theMaximumNumberOfOutputCharactersIs);
		if (annotation.isEmpty()) {
			return new ResolvedOutputMirroring(policyMirrored.orElse(false),
					policyLimit.orElse(MirrorOutput.DEFAULT_MAX_STD_OUT));
		}
		int policyLevel = policyLevelComparedTo(context, MirrorOutput.class);
		boolean mirrored = policyLevel < 0 && policyMirrored.isPresent() ? policyMirrored.get()
				: annotation.get().value().isEnabled();
		return new ResolvedOutputMirroring(mirrored,
				outputLimit(annotation.get().maxCharCount(), policyLimit, policyLevel));
	}

	/**
	 * The output limit when an annotation sets one: the policy's when it is nearer,
	 * the lower of the two at the same level, else the annotation's.
	 *
	 * @param annotationLimit the nearest {@code @MirrorOutput}'s limit.
	 * @param policyLimit     the limit the policy writes, if any.
	 * @param policyLevel     the policy's level compared to the annotation's, as
	 *                        {@link #policyLevelComparedTo} returns it.
	 * @return the limit that applies.
	 */
	private static long outputLimit(long annotationLimit, Optional<Long> policyLimit, int policyLevel) {
		if (policyLimit.isEmpty() || policyLevel > 0) {
			return annotationLimit;
		}
		return policyLevel < 0 ? policyLimit.get() : Math.min(annotationLimit, policyLimit.get());
	}

	/**
	 * Compares how near the active policy and an annotation sit to the test. The
	 * levels, nearest first, are the test method, its class, then each enclosing
	 * class; a missing one counts as farthest.
	 *
	 * @param context    the test context.
	 * @param annotation the annotation that can make the same setting.
	 * @return below zero when the policy is nearer, zero at the same level, above
	 *         zero when the annotation is nearer.
	 */
	static int policyLevelComparedTo(TestContext context, Class<? extends Annotation> annotation) {
		List<AnnotatedElement> levels = TestContextUtils.getAnnotatedElementsInnermostFirst(context).toList();
		return Integer.compare(levelOf(levels, Policy.class), levelOf(levels, annotation));
	}

	/**
	 * The first level carrying the annotation, found as
	 * {@link TestContextUtils#findAnnotationIn} finds it.
	 *
	 * @param levels     the test method and its classes, nearest first.
	 * @param annotation the annotation.
	 * @return its level; the number of levels when none carries it.
	 */
	private static int levelOf(List<AnnotatedElement> levels, Class<? extends Annotation> annotation) {
		return IntStream.range(0, levels.size())
				.filter(level -> AnnotationSupport.findAnnotation(levels.get(level), annotation).isPresent())
				.findFirst().orElse(levels.size());
	}

	/**
	 * Returns the message a non-privileged public failure shows, when the policy
	 * turns privileged-only reporting on. Only the policy decides this.
	 *
	 * @param context the test context.
	 * @return the message; empty when privileged-only reporting is off.
	 */
	public static Optional<String> getNonprivilegedFailureMessage(TestContext context) {
		return findPolicyFailureFeedback(context).filter(FailureFeedbackConfiguration::privilegedOnly)
				.map(FailureFeedbackConfiguration::theFailureMessageForOtherExceptionsIs);
	}

	/**
	 * Returns how much a blocked action reveals, {@code HIGH} without a policy
	 * setting.
	 *
	 * @param context the test context.
	 * @return the feedback level.
	 */
	public static SecurityViolationFeedbackLevel getSecurityViolationFeedbackLevel(TestContext context) {
		return findPolicyFailureFeedback(context).map(FailureFeedbackConfiguration::feedbackLevel)
				.orElse(SecurityViolationFeedbackLevel.HIGH);
	}

	/**
	 * Returns the file name of the active policy, such as
	 * {@code SecurityPolicy.yaml}, for the DEBUG hint to name.
	 *
	 * @param context the test context.
	 * @return the last part of the policy's path; empty when no policy file is
	 *         active.
	 */
	public static Optional<String> findPolicyFileName(TestContext context) {
		if (context instanceof JupiterContext jupiter && pluginDecides(jupiter)) {
			return pluginPolicyFileName(jupiter);
		}
		return TestContextUtils.findAnnotationIn(context, Policy.class)
				.filter(policy -> policy.activated() && !policy.value().isBlank()).flatMap(policy -> {
					try {
						return Optional.ofNullable(Path.of(policy.value()).getFileName()).map(Path::toString);
					} catch (InvalidPathException invalid) {
						return Optional.empty();
					}
				});
	}

	/**
	 * Returns the file name and the format version of the active policy, for the
	 * DEBUG hint to name the file and to write an entry that version can hold.
	 *
	 * @param context the test context.
	 * @return the file name and version; the oldest version without a policy file.
	 */
	static SecurityViolationFeedback.PolicySource findPolicySource(TestContext context) {
		return new SecurityViolationFeedback.PolicySource(findPolicyFileName(context),
				policyBehavior(context).policyVersion());
	}

	/**
	 * Mirroring and the output limit, resolved together.
	 *
	 * @param mirrored              whether output is echoed.
	 * @param maximumCharacterCount the output limit per stream.
	 */
	public record ResolvedOutputMirroring(boolean mirrored, long maximumCharacterCount) {
	}

	/**
	 * Whether a build plugin decides which policy applies: only when JUnit was
	 * given the plugin's activation key, so a run without a plugin takes exactly
	 * the path it took before.
	 *
	 * @param jupiter the test context.
	 * @return true while a build plugin is active.
	 */
	private static boolean pluginDecides(JupiterContext jupiter) {
		ExtensionContext context = jupiter.getExtensionContext();
		return context.getConfigurationParameter(AresAutoInjectionSettings.ACTIVE).isPresent()
				&& AresAutoInjectionSettings.of(context).active();
	}

	/**
	 * Returns what the policy a build plugin decided on configures, read once per
	 * file and run. A policy that cannot be found or read prints the failed
	 * readiness line before the error reaches the test.
	 *
	 * @param jupiter the test context.
	 * @return the configuration; empty when no policy applies.
	 */
	private static PolicyBehavior pluginPolicyBehavior(JupiterContext jupiter) {
		ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
		AresAutoInjectionSettings settings = AresAutoInjectionSettings.of(classContext);
		ClassLoader loader = loaderOf(jupiter.testClass());
		try {
			return behaviourPolicyUnderPlugin(classContext, findPolicy(jupiter), settings)
					.map(file -> cached(classContext, file.policyPath(), file.presets(), loader))
					.orElse(PolicyBehavior.NONE);
		} catch (RuntimeException unusable) {
			printUnreadable(jupiter, unusable);
			throw unusable;
		}
	}

	/**
	 * Reads ahead, under a build plugin, the policy files a test class can use. A
	 * file that cannot be read prints the failed readiness line. Only the first
	 * call per class reads, before any check is armed, since an armed check refuses
	 * the disk access finding a file needs.
	 *
	 * @param jupiter      the test context.
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param testClass    the test class, if known.
	 */
	private static void prepareTestBehaviorUnderPlugin(JupiterContext jupiter, ExtensionContext classContext,
			Optional<Class<?>> testClass) {
		if (classContext.getStore(NAMESPACE).get(READ_AHEAD_UNDER_PLUGIN) != null) {
			return;
		}
		classContext.getStore(NAMESPACE).put(READ_AHEAD_UNDER_PLUGIN, Boolean.TRUE);
		AresAutoInjectionSettings settings = AresAutoInjectionSettings.of(classContext);
		Stream.concat(Stream.of(testClass.flatMap(type -> annotationsOf(type).stream().findFirst())), testClass.stream()
				.flatMap(type -> ReflectionSupport.findMethods(type, method -> true, HierarchyTraversalMode.TOP_DOWN)
						.stream())
				.flatMap(method -> AnnotationSupport.findAnnotation(method, Policy.class).stream()).map(Optional::of))
				.forEach(policy -> readAheadUnderPlugin(jupiter, classContext, policy, settings));
	}

	/**
	 * Reads one policy file ahead under a build plugin, printing the failed
	 * readiness line when it cannot be found or read.
	 *
	 * @param jupiter      the test context.
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policy       the annotation, or none for the standard policy.
	 * @param settings     the plugin's settings.
	 */
	private static void readAheadUnderPlugin(JupiterContext jupiter, ExtensionContext classContext,
			Optional<Policy> policy, AresAutoInjectionSettings settings) {
		try {
			behaviourPolicyUnderPlugin(classContext, policy, settings)
					.map(file -> reading(classContext, file.policyPath(), file.presets())).map(Reading::failure)
					.ifPresent(failure -> printUnreadable(jupiter, failure));
		} catch (RuntimeException unusable) {
			printUnreadable(jupiter, unusable);
		}
	}

	/**
	 * Returns which policy file applies under a build plugin, found once per class
	 * and annotation. Finding it looks at the disk, which an armed check refuses,
	 * so later calls reuse the first answer. A failure is not kept and is thrown
	 * again.
	 *
	 * @param classContext the class context, whose store keeps the answer.
	 * @param policy       the nearest annotation, or none for the standard policy.
	 * @param settings     the plugin's settings.
	 * @return the policy file and presets; empty when none applies.
	 */
	private static Optional<PolicyPathResolver.BehaviourPolicy> behaviourPolicyUnderPlugin(
			ExtensionContext classContext, Optional<Policy> policy, AresAutoInjectionSettings settings) {
		ExtensionContext.Store store = classContext.getStore(NAMESPACE);
		PluginPolicyKey key = new PluginPolicyKey(policy);
		PluginPolicyFile known = store.get(key, PluginPolicyFile.class);
		if (known != null) {
			return known.file();
		}
		Optional<PolicyPathResolver.BehaviourPolicy> file = PolicyPathResolver.forBehaviour(policy, settings);
		store.put(key, new PluginPolicyFile(file));
		return file;
	}

	/**
	 * The store key for the policy file an annotation names under a build plugin.
	 *
	 * @param policy the annotation, or none for the standard policy.
	 */
	private record PluginPolicyKey(Optional<Policy> policy) {
	}

	/**
	 * The policy file found for a {@link PluginPolicyKey}.
	 *
	 * @param file the file and presets; empty when none applies.
	 */
	private record PluginPolicyFile(Optional<PolicyPathResolver.BehaviourPolicy> file) {
	}

	/**
	 * Prints the failed readiness line for a policy whose test behaviour cannot be
	 * read.
	 *
	 * @param jupiter the test context.
	 * @param failure why it cannot be read.
	 */
	private static void printUnreadable(JupiterContext jupiter, RuntimeException failure) {
		ReadinessConsole.print(jupiter.getExtensionContext(),
				ReadinessConsole.failedLine(ReadinessConsole.FailureCode.POLICY_UNREADABLE, failure.getMessage()));
	}

	/**
	 * The last part of the policy path a build plugin decided on, for the DEBUG
	 * hint; empty when none applies or it cannot be found.
	 *
	 * @param jupiter the test context.
	 * @return the file name.
	 */
	private static Optional<String> pluginPolicyFileName(JupiterContext jupiter) {
		try {
			ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
			return behaviourPolicyUnderPlugin(classContext, findPolicy(jupiter),
					AresAutoInjectionSettings.of(classContext))
							.flatMap(file -> Optional.ofNullable(file.policyPath().getFileName())).map(Path::toString);
		} catch (RuntimeException unusable) {
			return Optional.empty();
		}
	}

	/**
	 * Returns the cached configuration of a policy file with the annotation's
	 * presets, reading it on first use.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file.
	 * @param presets      the presets the annotation adds.
	 * @param loader       the loader of the test classes.
	 * @return the configuration.
	 */
	private static PolicyBehavior cached(ExtensionContext classContext, Path policyPath,
			List<SecurityPolicyPreset> presets, ClassLoader loader) {
		return behaviorOf(reading(classContext, policyPath, presets), loader);
	}

	/**
	 * What a reading configures for the given loader, or its stored error thrown
	 * again, so every test using a broken policy fails with the same error. The
	 * custom I/O manager is checked per loader, since each loader can find a
	 * different class under the same name.
	 *
	 * @param reading the reading.
	 * @param loader  the loader of the test classes.
	 * @return the configuration.
	 * @throws RuntimeException the error the reading failed with
	 */
	private static PolicyBehavior behaviorOf(Reading reading, ClassLoader loader) {
		if (reading.failure() != null) {
			throw reading.failure();
		}
		return reading.managers().computeIfAbsent(loader, ignored -> checkedBehavior(reading, loader)).orElseThrow();
	}

	/**
	 * Checks the custom I/O manager a reading names against one loader, keeping a
	 * refusal as the result so the loader's later tests fail with the same error.
	 *
	 * @param reading the reading, read without failure.
	 * @param loader  the loader of the test classes.
	 * @return the configuration, or the refusal.
	 */
	private static Checked checkedBehavior(Reading reading, ClassLoader loader) {
		try {
			Optional<Class<? extends IOManager<?>>> customIOManager = Optional
					.ofNullable(reading.behavior().regardingTheOutputOfTheTestCases())
					.flatMap(OutputConfiguration::customManagerClassName)
					.map(name -> IOManagerReference.resolve(name, reading.supervisedCode(), loader));
			return new Checked(new PolicyBehavior(reading.behavior(), customIOManager, reading.policyVersion()), null);
		} catch (RuntimeException refused) {
			return new Checked(null, refused);
		}
	}

	/**
	 * Returns the cached reading of a policy file with the annotation's presets,
	 * reading it on first use. A failure is kept, so each test using them fails
	 * with the same error.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file.
	 * @param presets      the presets the annotation adds.
	 * @return the reading.
	 */
	private static Reading reading(ExtensionContext classContext, Path policyPath, List<SecurityPolicyPreset> presets) {
		return runStore(classContext).getOrComputeIfAbsent(key(policyPath, presets),
				ignored -> readingOf(policyPath, presets), Reading.class);
	}

	/**
	 * Reads a policy file's test behaviour, with the annotation's presets, through
	 * the reader, never the director, keeping a failure as the result.
	 *
	 * @param policyPath the policy file.
	 * @param presets    the presets the annotation adds.
	 * @return the reading.
	 */
	private static Reading readingOf(Path policyPath, List<SecurityPolicyPreset> presets) {
		try {
			SecurityPolicy securityPolicy = securityPolicyOf(policyPath, presets);
			SupervisedCode supervisedCode = securityPolicy.regardingTheSupervisedCode();
			return new Reading(supervisedCode, supervisedCode.theFollowingTestBehaviorIsConfiguredOrEmpty(),
					securityPolicy.thisPolicyFileCompliesToThePolicyVersion(), null,
					Collections.synchronizedMap(new HashMap<>()));
		} catch (RuntimeException unreadable) {
			return new Reading(null, null, AresConstants.MINIMUM_POLICY_VERSION, unreadable,
					Collections.synchronizedMap(new HashMap<>()));
		}
	}

	/**
	 * The cache key of a policy file with the annotation's presets: its absolute
	 * name with {@code .} and {@code ..} removed, as the policy reader opens it,
	 * and the presets sorted, so two test classes sharing a file but naming
	 * different presets each get their own reading.
	 *
	 * @param policyPath the policy file.
	 * @param presets    the presets the annotation adds.
	 * @return the key.
	 */
	private static String key(Path policyPath, List<SecurityPolicyPreset> presets) {
		return policyPath.toAbsolutePath().normalize() + "|"
				+ presets.stream().map(Enum::name).distinct().sorted().collect(Collectors.joining(","));
	}

	/**
	 * One policy file's reading as kept in the cache: what it configures, or why it
	 * could not be read, and its custom I/O manager as checked per loader.
	 *
	 * @param supervisedCode the supervised-code part; null when unreadable.
	 * @param behavior       what the file configures; null when unreadable.
	 * @param policyVersion  the version of the policy format it declares.
	 * @param failure        why it could not be read; null when it was read.
	 * @param managers       the configuration as checked for each loader.
	 */
	private record Reading(SupervisedCode supervisedCode, TestBehaviorConfiguration behavior, int policyVersion,
			RuntimeException failure, Map<ClassLoader, Checked> managers) {
	}

	/**
	 * A reading's configuration as checked for one loader, or why its custom I/O
	 * manager was refused there.
	 *
	 * @param behavior the configuration; null when refused.
	 * @param refusal  why the manager was refused; null when accepted.
	 */
	private record Checked(PolicyBehavior behavior, RuntimeException refusal) {

		/**
		 * Returns the configuration, or throws the kept refusal.
		 *
		 * @return the configuration.
		 * @throws RuntimeException the refusal
		 */
		private PolicyBehavior orElseThrow() {
			if (refusal != null) {
				throw refusal;
			}
			return behavior;
		}
	}

	/**
	 * Reads a policy file, composed with its parents and presets, through the
	 * reader, never the director.
	 *
	 * @param policyPath the policy file.
	 * @param presets    the presets the annotation adds.
	 * @return the policy.
	 */
	private static SecurityPolicy securityPolicyOf(Path policyPath, List<SecurityPolicyPreset> presets) {
		return SecurityPolicyReader.selectSecurityPolicyReader(policyPath)
				.readComposedSecurityPolicyFrom(policyPath, presets).securityPolicy();
	}

	/**
	 * Returns the loader of the test classes.
	 *
	 * @param testClass the test class, if known.
	 * @return its loader, else the thread's.
	 */
	private static ClassLoader loaderOf(Optional<Class<?>> testClass) {
		return testClass.map(Class::getClassLoader).orElseGet(() -> Thread.currentThread().getContextClassLoader());
	}

	/**
	 * What one policy file configures for tests, as kept in the cache.
	 *
	 * @param behavior        the test behaviour.
	 * @param customIOManager the checked custom I/O manager, if one is named.
	 * @param policyVersion   the version of the policy format it declares.
	 */
	private record PolicyBehavior(TestBehaviorConfiguration behavior,
			Optional<Class<? extends IOManager<?>>> customIOManager, int policyVersion) {

		/** What no active policy configures. */
		private static final PolicyBehavior NONE = new PolicyBehavior(new TestBehaviorConfiguration(), Optional.empty(),
				AresConstants.MINIMUM_POLICY_VERSION);
	}

	/**
	 * Returns the store of the whole test run, where policy readings are kept: a
	 * later test class gets the reading the run started with, even when test code
	 * has since changed the file.
	 *
	 * @param context any context of the run.
	 * @return the run's store.
	 */
	private static ExtensionContext.Store runStore(ExtensionContext context) {
		return context.getRoot().getStore(NAMESPACE);
	}

	/**
	 * Returns the class context a context belongs to, itself when it is one.
	 *
	 * @param context a class or method context.
	 * @return the nearest context with a test class and no test method.
	 */
	private static ExtensionContext classContextOf(ExtensionContext context) {
		ExtensionContext current = context;
		while (current.getTestMethod().isPresent() && current.getParent().isPresent()) {
			current = current.getParent().get();
		}
		return current;
	}

	/**
	 * Returns the {@code @Policy} of a class, if any.
	 *
	 * @param type the class.
	 * @return the annotation, at most one.
	 */
	private static List<Policy> annotationsOf(Class<?> type) {
		return AnnotationSupport.findAnnotation(type, Policy.class).stream().toList();
	}

	/**
	 * Returns the file of an active policy annotation, empty when it is deactivated
	 * or names no file.
	 *
	 * @param policy the annotation.
	 * @return the file.
	 */
	private static Optional<Path> activePolicyPath(Policy policy) {
		if (!policy.activated() || policy.value().isBlank()) {
			return Optional.empty();
		}
		return Optional.of(JupiterSecurityExtension.testAndGetPolicyValue(policy));
	}

	/**
	 * Returns the {@code @Policy} that applies to a test, the nearest one. An
	 * active one naming no file still means the policy-free configuration, unless
	 * the policy that would apply without it names a file: it is then refused,
	 * since it would hide that file. Security and test behaviour both use this.
	 *
	 * @param context the test context.
	 * @return the nearest {@code @Policy}; empty when there is none.
	 * @throws SecurityException if a blank {@code @Policy} hides a policy file.
	 */
	public static Optional<Policy> findPolicy(TestContext context) {
		Optional<Policy> nearest = TestContextUtils.findAnnotationIn(context, Policy.class);
		if (nearest.filter(ConfigurationUtils::isActiveAndBlank).isPresent()) {
			refusePresetsWithoutFile(nearest.get());
			refuseIfHidingAPolicyFile(context);
		}
		return nearest;
	}

	/**
	 * Returns the presets a {@code @Policy} adds to its policy file.
	 *
	 * @param policy the annotation.
	 * @return the presets, in the order written; empty when it names none.
	 */
	public static List<SecurityPolicyPreset> annotationPresetsOf(Policy policy) {
		return List.of(policy.presets());
	}

	/**
	 * Refuses an active {@code @Policy} that names presets but no policy file: a
	 * preset cannot say which code is supervised, so it never stands alone.
	 *
	 * @param policy the active, blank annotation.
	 * @throws SecurityException if it names presets.
	 */
	private static void refusePresetsWithoutFile(Policy policy) {
		if (policy.presets().length > 0) {
			throw new SecurityException(
					localized("security.policy.annotation.presets.without.file", annotationPresetsOf(policy)));
		}
	}

	/**
	 * Refuses the nearest {@code @Policy}, active and blank, when it hides a
	 * farther policy file. Only then are the farther classes looked at, so a test
	 * whose nearest policy decides alone never loads them.
	 *
	 * @param context the test context.
	 * @throws SecurityException if a farther policy file is hidden.
	 */
	private static void refuseIfHidingAPolicyFile(TestContext context) {
		PolicyAt nearest = policiesInnermostFirst(context).findFirst().orElseThrow();
		hiddenPolicy(policiesInnermostFirst(context)).ifPresent(hidden -> refuseHiding(nearest, hidden));
	}

	/**
	 * Returns the policy that would apply without the nearest one: the next one
	 * farther out that is not itself active and blank, when it is active. It stops
	 * at that policy, so nothing farther is looked at.
	 *
	 * @param policies the policies, nearest first.
	 * @return the hidden policy naming a file; empty when nothing is hidden.
	 */
	private static Optional<PolicyAt> hiddenPolicy(Stream<PolicyAt> policies) {
		return policies.skip(1).filter(farther -> !isActiveAndBlank(farther.policy())).findFirst()
				.filter(farther -> farther.policy().activated());
	}

	/**
	 * Refuses a blank {@code @Policy} that hides a farther policy file, naming both
	 * places and the file.
	 *
	 * @param nearest the blank {@code @Policy} and where it sits.
	 * @param hidden  the hidden {@code @Policy} and where it sits.
	 * @throws SecurityException always.
	 */
	private static void refuseHiding(PolicyAt nearest, PolicyAt hidden) {
		throw new SecurityException(localized("security.policy.blank.hides.policy.file", nameOf(nearest.element()), //$NON-NLS-1$
				hidden.policy().value(), nameOf(hidden.element())));
	}

	/**
	 * Returns whether a {@code @Policy} is active and names no file.
	 *
	 * @param policy the annotation.
	 * @return whether it is active and its file is blank.
	 */
	private static boolean isActiveAndBlank(Policy policy) {
		return policy.activated() && policy.value().isBlank();
	}

	/**
	 * Lists every {@code @Policy} in the order the nearest-wins search meets them:
	 * the test method, then each class from the innermost outwards, each with its
	 * interfaces and superclasses in the order JUnit searches them.
	 *
	 * @param context the test context.
	 * @return the policies and where each is declared, nearest first, found only as
	 *         far as the caller reads.
	 */
	private static Stream<PolicyAt> policiesInnermostFirst(TestContext context) {
		return TestContextUtils.getAnnotatedElementsInnermostFirst(context).flatMap(ConfigurationUtils::declaringLevels)
				.flatMap(level -> policiesOn(level).map(policy -> new PolicyAt(level, policy)));
	}

	/**
	 * Returns every {@code @Policy} a method or type carries itself, in the order
	 * JUnit's annotation search meets them: the direct one, then those its own
	 * annotations carry, each searched in turn the same way. It reads only as far
	 * as the caller does.
	 *
	 * @param element the method or type.
	 * @return its policies, nearest first; none for inherited ones.
	 */
	static Stream<Policy> policiesOn(AnnotatedElement element) {
		return StreamSupport.stream(new CarriedPolicies(element), false);
	}

	/**
	 * Walks the policies an element carries, depth first and only as far as it is
	 * asked to. Like JUnit, it searches each annotation use once, compared by
	 * value, and leaves out the {@code java.lang.annotation} types.
	 */
	private static final class CarriedPolicies extends Spliterators.AbstractSpliterator<Policy> {

		/** The element whose direct policy comes first; null once read. */
		private AnnotatedElement root;

		/** The element whose own annotations are still to be queued; null when none. */
		private AnnotatedElement toExpand;

		/** The annotation uses still to search, the next one first. */
		private final Deque<Annotation> pending = new ArrayDeque<>();

		/** The annotation uses already searched. */
		private final Set<Annotation> searched = new HashSet<>();

		/**
		 * Starts the walk at an element.
		 *
		 * @param element the method or type.
		 */
		CarriedPolicies(AnnotatedElement element) {
			super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL);
			this.root = element;
		}

		/**
		 * Hands the next policy to the action, if there is one.
		 *
		 * @param action what receives the policy.
		 * @return whether there was one.
		 */
		@Override
		public boolean tryAdvance(Consumer<? super Policy> action) {
			Optional<Policy> next = nextPolicy();
			next.ifPresent(action);
			return next.isPresent();
		}

		/**
		 * Finds the next policy: first the element's direct one, then those its
		 * annotations carry.
		 *
		 * @return the next policy; empty when the walk is over.
		 */
		private Optional<Policy> nextPolicy() {
			Optional<Policy> next = rootPolicy();
			while (next.isEmpty() && queueAndCheckPending()) {
				next = searchNextUse();
			}
			return next;
		}

		/**
		 * Returns the element's direct policy once, leaving its annotations to be
		 * queued only if the walk goes on.
		 *
		 * @return the direct policy; empty when there is none or it was returned.
		 */
		private Optional<Policy> rootPolicy() {
			if (root == null) {
				return Optional.empty();
			}
			toExpand = root;
			root = null;
			return Optional.ofNullable(toExpand.getDeclaredAnnotation(Policy.class));
		}

		/**
		 * Queues the annotations of the element last searched in front of the rest, in
		 * declared order, and says whether any use is left to search.
		 *
		 * @return whether a use is pending.
		 */
		private boolean queueAndCheckPending() {
			if (toExpand != null) {
				Annotation[] annotations = toExpand.getDeclaredAnnotations();
				toExpand = null;
				for (int index = annotations.length - 1; index >= 0; index--) {
					pending.push(annotations[index]);
				}
			}
			return !pending.isEmpty();
		}

		/**
		 * Searches the next pending annotation use, unless it was searched already or
		 * its type is left out, and returns the policy its type declares directly.
		 *
		 * @return that policy; empty when the use was skipped or has none.
		 */
		private Optional<Policy> searchNextUse() {
			Annotation use = pending.pop();
			Class<? extends Annotation> type = use.annotationType();
			if (type == Policy.class || type.getName().startsWith("java.lang.annotation.") || !searched.add(use)) { //$NON-NLS-1$
				return Optional.empty();
			}
			toExpand = type;
			return Optional.ofNullable(type.getDeclaredAnnotation(Policy.class));
		}
	}

	/**
	 * Returns the places a level can take its {@code @Policy} from: a method
	 * itself, or a class and the types it inherits from.
	 *
	 * @param level the test method or a class.
	 * @return the places, nearest first.
	 */
	private static Stream<AnnotatedElement> declaringLevels(AnnotatedElement level) {
		if (!(level instanceof Class<?> type)) {
			return Stream.of(level);
		}
		return typesInSearchOrder(type).map(AnnotatedElement.class::cast);
	}

	/**
	 * Returns a type and the types it inherits from in the order JUnit's annotation
	 * search first meets them: the type, then each interface with its own, then the
	 * superclass with its own, never {@code Object}. Each type is met once, and
	 * only as far as the caller reads.
	 *
	 * @param type the class or interface.
	 * @return the types, nearest first, each once.
	 */
	static Stream<Class<?>> typesInSearchOrder(Class<?> type) {
		Deque<Class<?>> pending = new ArrayDeque<>();
		pending.push(type);
		Set<Class<?>> met = new HashSet<>();
		return Stream.iterate(nextType(pending, met), Objects::nonNull, ignored -> nextType(pending, met));
	}

	/**
	 * Takes the next type not met yet from the pending ones and puts the types it
	 * inherits from in front of the rest, so the walk goes depth first.
	 *
	 * @param pending the types still to look at, the next one first.
	 * @param met     the types already returned.
	 * @return the next type; null when none is left.
	 */
	private static Class<?> nextType(Deque<Class<?>> pending, Set<Class<?>> met) {
		while (!pending.isEmpty()) {
			Class<?> type = pending.pop();
			if (met.add(type)) {
				pushInheritedTypes(type, pending);
				return type;
			}
		}
		return null;
	}

	/**
	 * Puts the types a type inherits from in front of the pending ones, its
	 * interfaces in declared order before its superclass, leaving out
	 * {@code Annotation} and {@code Object} as JUnit does.
	 *
	 * @param type    the type just met.
	 * @param pending the types still to look at.
	 */
	private static void pushInheritedTypes(Class<?> type, Deque<Class<?>> pending) {
		Class<?> superclass = type.getSuperclass();
		if (superclass != null && superclass != Object.class) {
			pending.push(superclass);
		}
		Class<?>[] interfaces = type.getInterfaces();
		for (int index = interfaces.length - 1; index >= 0; index--) {
			if (interfaces[index] != Annotation.class) {
				pending.push(interfaces[index]);
			}
		}
	}

	/**
	 * Names where a {@code @Policy} sits: a class by its name, a method as class
	 * name, {@code #} and method name.
	 *
	 * @param element the method or class.
	 * @return its name.
	 */
	private static String nameOf(AnnotatedElement element) {
		if (element instanceof Method method) {
			return method.getDeclaringClass().getName() + "#" + method.getName(); //$NON-NLS-1$
		}
		return element instanceof Class<?> type ? type.getName() : element.toString();
	}

	/**
	 * A {@code @Policy} and the method or class it was found on.
	 *
	 * @param element the method or class.
	 * @param policy  the annotation.
	 */
	private record PolicyAt(AnnotatedElement element, Policy policy) {
	}

	/**
	 * Requires a visibility entry to name a test Ares supervises, either because a
	 * build plugin supervises every test or because an Ares annotation gives it the
	 * same visibility. Any other entry would never apply, and the test would keep
	 * its other visibility or run unsupervised.
	 *
	 * @param field            the list the entry is in, for the message.
	 * @param entry            the entry.
	 * @param loader           the loader of the test classes.
	 * @param pluginSupervises whether a build plugin supervises every test.
	 * @throws SecurityException when the entry matches no supervised test.
	 */
	private static void requireMatch(String field, String entry, ClassLoader loader, boolean pluginSupervises) {
		int hash = entry.indexOf('#');
		String className = hash < 0 ? entry : entry.substring(0, hash);
		Optional<Class<?>> testClass = loadByCanonicalName(className, loader);
		boolean matches = testClass.isPresent()
				&& (hash < 0 || declaresMethod(testClass.get(), entry.substring(hash + 1)));
		if (!matches) {
			throw new SecurityException(localized("policy.behavior.hidden.tests.unmatched", field, entry));
		}
		boolean namesATest = hash < 0 ? holdsTest(testClass.get(), new HashSet<>())
				: hasTestMethod(testClass.get(), entry.substring(hash + 1));
		if (!namesATest) {
			throw new SecurityException(localized("policy.behavior.hidden.tests.not.a.test", field, entry));
		}
		boolean supervised = pluginSupervises || (hash < 0 ? holdsOnlySupervisedTests(testClass.get(), new HashSet<>())
				: testMethods(testClass.get(), entry.substring(hash + 1))
						.allMatch(method -> isSupervised(testClass.get(), method)));
		if (!supervised) {
			throw new SecurityException(localized("policy.behavior.hidden.tests.unsupervised", field, entry));
		}
		TestType listed = "theFollowingTestsAreHidden".equals(field) ? TestType.HIDDEN : TestType.PUBLIC;
		Stream<RunTest> named = hash < 0 ? allTestMethods(testClass.get(), new HashSet<>())
				: testMethods(testClass.get(), entry.substring(hash + 1))
						.map(method -> new RunTest(testClass.get(), method));
		named.forEach(test -> requireAgreement(field, entry, listed, test));
	}

	/**
	 * A test as JUnit runs it: the method and the class it runs in, which for an
	 * inherited test is the subclass, not the class declaring the method.
	 *
	 * @param owner  the class the test runs in.
	 * @param method the test method.
	 */
	private record RunTest(Class<?> owner, Method method) {
	}

	/**
	 * Every JUnit test method of a class, declared, inherited or in a
	 * {@code @Nested} class, with the class it runs in.
	 *
	 * @param type    the class.
	 * @param visited the classes already searched, against cycles.
	 * @return the tests
	 */
	private static Stream<RunTest> allTestMethods(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return Stream.empty();
		}
		Stream<RunTest> own = testMethodsJUnitRuns(type).map(method -> new RunTest(type, method));
		Stream<RunTest> nested = Stream.of(type.getDeclaredClasses())
				.filter(inner -> AnnotationSupport.isAnnotated(inner, Nested.class))
				.flatMap(inner -> allTestMethods(inner, visited));
		return Stream.concat(own, nested);
	}

	/**
	 * Requires a listed test's Ares annotation to give it the visibility of the
	 * list, since the annotation decides and the entry would otherwise be ignored.
	 * The annotation is looked up as the test run finds it: on the method, then on
	 * the class the test runs in and the classes around that one.
	 *
	 * @param field  the list the entry is in.
	 * @param entry  the entry.
	 * @param listed the visibility the list gives.
	 * @param test   the listed test and the class it runs in.
	 * @throws SecurityException when the annotation gives the other visibility
	 */
	private static void requireAgreement(String field, String entry, TestType listed, RunTest test) {
		Optional<Annotation> carrier = aresAnnotationOf(test.method())
				.or(() -> Stream.<Class<?>>iterate(test.owner(), Objects::nonNull, Class::getEnclosingClass)
						.map(ConfigurationUtils::aresAnnotationOf).flatMap(Optional::stream).findFirst());
		carrier.filter(annotation -> typeOf(annotation) != listed).ifPresent(annotation -> {
			throw new SecurityException(localized("policy.behavior.visibility.entry.contradicts.annotation", field,
					entry, annotation.annotationType().getSimpleName(),
					test.owner().getName() + "#" + test.method().getName()));
		});
	}

	/**
	 * The annotation on an element that makes it an Ares test, such as
	 * {@code @HiddenTest} or {@code @Public}.
	 *
	 * @param element the method or class.
	 * @return the annotation, if any
	 */
	private static Optional<Annotation> aresAnnotationOf(AnnotatedElement element) {
		return Stream.of(element.getAnnotations())
				.filter(annotation -> AnnotationSupport.isAnnotated(annotation.annotationType(), JupiterAresTest.class))
				.findFirst();
	}

	/**
	 * The visibility an Ares test annotation gives.
	 *
	 * @param annotation an annotation carrying {@link JupiterAresTest}.
	 * @return hidden or public
	 */
	private static TestType typeOf(Annotation annotation) {
		return AnnotationSupport.findAnnotation(annotation.annotationType(), JupiterAresTest.class).orElseThrow()
				.value();
	}

	/**
	 * The JUnit test methods of that name a class declares or inherits.
	 *
	 * @param type       the class.
	 * @param methodName the method's name.
	 * @return the test methods.
	 */
	private static Stream<Method> testMethods(Class<?> type, String methodName) {
		return testMethodsJUnitRuns(type).filter(method -> method.getName().equals(methodName));
	}

	/**
	 * Whether every JUnit test a class entry covers runs under Ares: the tests of
	 * the class, its supertypes and its {@code @Nested} classes.
	 *
	 * @param type    the class.
	 * @param visited the classes already looked at.
	 * @return whether no covered test runs unsupervised.
	 */
	private static boolean holdsOnlySupervisedTests(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return true;
		}
		boolean own = testMethodsJUnitRuns(type).allMatch(method -> isSupervised(type, method));
		return own && Stream.of(type.getDeclaredClasses())
				.filter(nested -> AnnotationSupport.isAnnotated(nested, Nested.class))
				.allMatch(nested -> holdsOnlySupervisedTests(nested, visited));
	}

	/**
	 * Whether a test runs under Ares: the method, or the class running it or a
	 * class it is nested in, carries {@code @PublicTest}, {@code @HiddenTest},
	 * {@code @Public} or {@code @Hidden}. A list can only hide such a test, since
	 * only these annotations register Ares for it.
	 *
	 * @param owner  the class running the test.
	 * @param method the test method.
	 * @return whether Ares supervises it.
	 */
	private static boolean isSupervised(Class<?> owner, Method method) {
		if (AnnotationSupport.isAnnotated(method, JupiterAresTest.class)) {
			return true;
		}
		for (Class<?> current = owner; current != null; current = current.getEnclosingClass()) {
			if (AnnotationSupport.isAnnotated(current, JupiterAresTest.class)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a class declares or inherits a JUnit test method of that name.
	 *
	 * @param type       the class.
	 * @param methodName the method's name.
	 * @return whether such a test exists.
	 */
	private static boolean hasTestMethod(Class<?> type, String methodName) {
		return testMethodsJUnitRuns(type).anyMatch(method -> method.getName().equals(methodName));
	}

	/**
	 * Whether a class, its supertypes or its {@code @Nested} classes have a JUnit
	 * test method.
	 *
	 * @param type    the class.
	 * @param visited the classes already looked at.
	 * @return whether such a test exists.
	 */
	private static boolean holdsTest(Class<?> type, Set<Class<?>> visited) {
		if (!visited.add(type)) {
			return false;
		}
		boolean own = testMethodsJUnitRuns(type).findAny().isPresent();
		return own || Stream.of(type.getDeclaredClasses())
				.filter(nested -> AnnotationSupport.isAnnotated(nested, Nested.class))
				.anyMatch(nested -> holdsTest(nested, visited));
	}

	/**
	 * Whether JUnit treats a method as a test: it carries {@code @Testable}, which
	 * {@code @Test}, {@code @TestFactory}, {@code @TestTemplate} and the
	 * annotations built on them carry.
	 *
	 * @param method the method.
	 * @return whether it is a test method.
	 */
	private static boolean isTestMethod(Method method) {
		return AnnotationSupport.isAnnotated(method, Testable.class);
	}

	/**
	 * Loads a class by its canonical name, trying each nesting reading.
	 *
	 * @param canonicalName the canonical name.
	 * @param loader        the loader.
	 * @return the class; empty when none matches.
	 */
	static Optional<Class<?>> loadByCanonicalName(String canonicalName, ClassLoader loader) {
		String binaryName = canonicalName;
		while (true) {
			try {
				return Optional.of(Class.forName(binaryName, false, loader));
			} catch (ClassNotFoundException | LinkageError notThisReading) {
				int lastDot = binaryName.lastIndexOf('.');
				if (lastDot < 0) {
					return Optional.empty();
				}
				binaryName = binaryName.substring(0, lastDot) + '$' + binaryName.substring(lastDot + 1);
			}
		}
	}

	/**
	 * Returns whether a class or one of its supertypes declares a method.
	 *
	 * @param type       the class.
	 * @param methodName the method's name.
	 * @return whether it is declared.
	 */
	private static boolean declaresMethod(Class<?> type, String methodName) {
		return typeHierarchy(type).flatMap(current -> Stream.of(current.getDeclaredMethods())).map(Method::getName)
				.anyMatch(methodName::equals);
	}

	/**
	 * The test methods JUnit runs in a class, declared or inherited. JUnit's own
	 * search finds them, so a declaration counts exactly when JUnit runs it: one
	 * another declaration overrides is left out, while a package-private method in
	 * another package overrides nothing, as in Java. Writing these rules again here
	 * would let the two drift apart.
	 *
	 * @param type the class.
	 * @return the test methods.
	 */
	public static Stream<Method> testMethodsJUnitRuns(Class<?> type) {
		return ReflectionSupport.findMethods(type, ConfigurationUtils::isTestMethod, HierarchyTraversalMode.TOP_DOWN)
				.stream();
	}

	/**
	 * Returns a class and all its supertypes, each once: the class and its
	 * superclasses first, then the interfaces, each before the interfaces it
	 * extends.
	 *
	 * @param type the class.
	 * @return the types, each once.
	 */
	public static Stream<Class<?>> typeHierarchy(Class<?> type) {
		List<Class<?>> classes = Stream.<Class<?>>iterate(type, Objects::nonNull, Class::getSuperclass).toList();
		List<Class<?>> superinterfacesFirst = new ArrayList<>();
		Set<Class<?>> seen = new HashSet<>();
		classes.forEach(current -> addInterfacesSuperFirst(current, seen, superinterfacesFirst));
		Collections.reverse(superinterfacesFirst);
		return Stream.concat(classes.stream(), superinterfacesFirst.stream());
	}

	/**
	 * Adds the interfaces a type implements, each after every interface it extends,
	 * so the reversed list puts a subinterface before its parents.
	 *
	 * @param type  the type whose interfaces are added.
	 * @param seen  the interfaces already added.
	 * @param order the list being built.
	 */
	private static void addInterfacesSuperFirst(Class<?> type, Set<Class<?>> seen, List<Class<?>> order) {
		for (Class<?> implemented : type.getInterfaces()) {
			if (seen.add(implemented)) {
				addInterfacesSuperFirst(implemented, seen, order);
				order.add(implemented);
			}
		}
	}
}
