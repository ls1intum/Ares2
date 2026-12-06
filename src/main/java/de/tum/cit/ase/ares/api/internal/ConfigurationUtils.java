package de.tum.cit.ase.ares.api.internal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.PrivilegedExceptionsOnly;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.io.IOManager;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;

/**
 * Answers what a test's behavioural settings are. Annotations come first where
 * a feature has one; the active policy file is the default. The policy is read
 * once per file and kept for the test class, before Ares supervises any test
 * code, so a file changed while tests run changes nothing.
 */
@API(status = Status.INTERNAL)
public final class ConfigurationUtils {

	/** The store namespace holding the read test-behaviour configurations. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(ConfigurationUtils.class);

	/**
	 * How many paths, the policy's and every link target met on the way, the policy
	 * guard walks before it refuses the policy, as a link loop would.
	 */
	private static final int MAXIMUM_LINKS_FOLLOWED = 40;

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
		Stream.concat(testClass.stream().flatMap(type -> annotationsOf(type).stream()), testClass.stream()
				.flatMap(type -> ReflectionSupport.findMethods(type, method -> true, HierarchyTraversalMode.TOP_DOWN)
						.stream())
				.flatMap(method -> AnnotationSupport.findAnnotation(method, Policy.class).stream()))
				.map(ConfigurationUtils::activePolicyPathOrNone).flatMap(Optional::stream)
				.forEach(path -> reading(classContext, path, loaderOf(testClass)));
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
		Optional<Policy> policy = TestContextUtils.findAnnotationIn(context, Policy.class);
		ClassLoader loader = loaderOf(context.testClass());
		if (context instanceof JupiterContext jupiter && policy.isPresent()) {
			ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
			Optional<Reading> earlier = earlierReading(classContext, policy.get());
			if (earlier.isPresent()) {
				return behaviorOf(earlier.get());
			}
			return policy.flatMap(ConfigurationUtils::activePolicyPath).map(path -> cached(classContext, path, loader))
					.orElse(PolicyBehavior.NONE);
		}
		return policy.flatMap(ConfigurationUtils::activePolicyPath).map(path -> read(path, loader))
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
			return Optional.ofNullable(runStore(classContext).get(routeKey(Path.of(policy.value())), Reading.class));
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
	 * Returns the active policy's output settings.
	 *
	 * @param context the test context.
	 * @return the output settings; empty when not configured.
	 */
	public static Optional<OutputConfiguration> findPolicyOutput(TestContext context) {
		return Optional.ofNullable(testBehavior(context).regardingTheOutputOfTheTestCases());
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
	 * Resolves mirroring and the limit together: the nearest {@code @MirrorOutput}
	 * decides mirroring and brings its limit, but a lower limit the policy writes
	 * still applies, so an annotation never lets a test print more than the policy
	 * allows. Without an annotation the policy decides, else no echo and the
	 * default limit.
	 *
	 * @param context the test context.
	 * @return the resolved settings.
	 */
	public static ResolvedOutputMirroring resolveOutputMirroring(TestContext context) {
		Optional<MirrorOutput> annotation = TestContextUtils.findAnnotationIn(context, MirrorOutput.class);
		Optional<OutputConfiguration> policy = findPolicyOutput(context);
		if (annotation.isPresent()) {
			long annotationLimit = annotation.get().maxCharCount();
			return new ResolvedOutputMirroring(annotation.get().value().isEnabled(),
					policy.map(OutputConfiguration::theMaximumNumberOfOutputCharactersIs)
							.map(policyLimit -> Math.min(annotationLimit, policyLimit)).orElse(annotationLimit));
		}
		return new ResolvedOutputMirroring(policy.map(OutputConfiguration::mirrored).orElse(false),
				policy.map(OutputConfiguration::maximumCharacterCount).orElse(MirrorOutput.DEFAULT_MAX_STD_OUT));
	}

	/**
	 * Resolves the optional failure message for non-privileged exceptions.
	 *
	 * @param context the current test context
	 * @return the configured message, if present
	 */
	public static Optional<String> getNonprivilegedFailureMessage(TestContext context) {
		return TestContextUtils.findAnnotationIn(context, PrivilegedExceptionsOnly.class)
				.map(PrivilegedExceptionsOnly::value);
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
	 * Returns the cached configuration of a policy file, reading it on first use.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file.
	 * @param loader       the loader of the test classes.
	 * @return the configuration.
	 */
	private static PolicyBehavior cached(ExtensionContext classContext, Path policyPath, ClassLoader loader) {
		return behaviorOf(reading(classContext, policyPath, loader));
	}

	/**
	 * What a cached reading configures, or its stored error thrown again, so every
	 * test using a broken policy fails with the same error.
	 *
	 * @param reading the cached reading.
	 * @return the configuration.
	 * @throws RuntimeException the error the reading failed with
	 */
	private static PolicyBehavior behaviorOf(Reading reading) {
		if (reading.failure() != null) {
			throw reading.failure();
		}
		return reading.behavior();
	}

	/**
	 * Returns the cached reading of a policy file under one name, checking that
	 * name on first use. The file's content is read once per run whatever the name,
	 * while the write-grant check runs once per name, since two names of one file
	 * can lead through different links. A failure is kept, so each test using that
	 * name fails with the same error.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file, as named.
	 * @param loader       the loader of the test classes.
	 * @return the reading.
	 */
	private static Reading reading(ExtensionContext classContext, Path policyPath, ClassLoader loader) {
		ExtensionContext.Store store = runStore(classContext);
		Reading earlier = store.get(routeKey(policyPath), Reading.class);
		if (earlier != null) {
			return earlier;
		}
		Content content = store.getOrComputeIfAbsent(contentKey(policyPath), ignored -> content(policyPath),
				Content.class);
		return store.getOrComputeIfAbsent(routeKey(policyPath), ignored -> {
			if (content.failure() != null) {
				return new Reading(null, content.failure());
			}
			try {
				return new Reading(checkedBehavior(policyPath, content.supervisedCode(), loader), null);
			} catch (RuntimeException refused) {
				return new Reading(null, refused);
			}
		}, Reading.class);
	}

	/**
	 * The cache key of one name of a policy file, kept as written apart from being
	 * made absolute, so {@code ..} after a link is not removed.
	 *
	 * @param policyPath the policy file, as named.
	 * @return the key.
	 */
	private static String routeKey(Path policyPath) {
		return "route:" + policyPath.toAbsolutePath();
	}

	/**
	 * The cache key of a policy file's content, the name with {@code .} and
	 * {@code ..} removed, as the policy reader opens it.
	 *
	 * @param policyPath the policy file, as named.
	 * @return the key.
	 */
	private static String contentKey(Path policyPath) {
		return "content:" + policyPath.toAbsolutePath().normalize();
	}

	/**
	 * Reads a policy file's supervised-code part, keeping a failure instead of
	 * throwing it.
	 *
	 * @param policyPath the policy file.
	 * @return the content, or why it could not be read.
	 */
	private static Content content(Path policyPath) {
		try {
			return new Content(supervisedCodeOf(policyPath), null);
		} catch (RuntimeException unreadable) {
			return new Content(null, unreadable);
		}
	}

	/**
	 * One policy file's content as kept in the cache.
	 *
	 * @param supervisedCode the supervised-code part; null when unreadable.
	 * @param failure        why it could not be read; null when it was read.
	 */
	private record Content(SupervisedCode supervisedCode, RuntimeException failure) {
	}

	/**
	 * One policy file's reading as kept in the cache: what it configures, or why it
	 * could not be read.
	 *
	 * @param behavior what the file configures; null when it could not be read.
	 * @param failure  why it could not be read; null when it was read.
	 */
	private record Reading(PolicyBehavior behavior, RuntimeException failure) {
	}

	/**
	 * Reads a policy file's test behaviour through the reader, never the director,
	 * and checks a custom I/O manager it names.
	 *
	 * @param policyPath the policy file.
	 * @param loader     the loader of the test classes.
	 * @return the configuration; empty when the file configures none.
	 */
	private static PolicyBehavior read(Path policyPath, ClassLoader loader) {
		return checkedBehavior(policyPath, supervisedCodeOf(policyPath), loader);
	}

	/**
	 * Reads a policy file's supervised-code part through the reader, never the
	 * director.
	 *
	 * @param policyPath the policy file.
	 * @return the supervised-code part.
	 */
	private static SupervisedCode supervisedCodeOf(Path policyPath) {
		SecurityPolicy securityPolicy = SecurityPolicyReader.selectSecurityPolicyReader(policyPath)
				.readSecurityPolicyFrom(policyPath);
		return securityPolicy.regardingTheSupervisedCode();
	}

	/**
	 * Checks a policy's write grants against one name of its file, then returns its
	 * test behaviour and checks a custom I/O manager it names.
	 *
	 * @param policyPath     the policy file, as named.
	 * @param supervisedCode the policy's supervised-code part.
	 * @param loader         the loader of the test classes.
	 * @return the configuration; empty when the file configures none.
	 */
	private static PolicyBehavior checkedBehavior(Path policyPath, SupervisedCode supervisedCode, ClassLoader loader) {
		requireNoWriteGrantOnThePolicy(policyPath, supervisedCode);
		TestBehaviorConfiguration behavior = supervisedCode.theFollowingTestBehaviorIsConfiguredOrEmpty();
		Optional<Class<? extends IOManager<?>>> customIOManager = Optional
				.ofNullable(behavior.regardingTheOutputOfTheTestCases())
				.flatMap(OutputConfiguration::customManagerClassName)
				.map(name -> IOManagerReference.resolve(name, supervisedCode, loader));
		return new PolicyBehavior(behavior, customIOManager);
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
	 * Refuses a policy that lets the tested code overwrite or create files on its
	 * own file, its folder, a folder above or a link on the way to it. It does not
	 * look at other policy files a grant may reach.
	 *
	 * @param policyPath     the policy file.
	 * @param supervisedCode the policy's supervised-code part.
	 * @throws SecurityException naming the entry, when such a grant exists.
	 */
	private static void requireNoWriteGrantOnThePolicy(Path policyPath, SupervisedCode supervisedCode) {
		List<Path> ways = waysToThePolicy(policyPath);
		supervisedCode.theFollowingResourceAccessesArePermitted().regardingFileSystemInteractions().stream()
				.filter(entry -> entry.overwriteAllFiles() || entry.createAllFiles())
				.map(FilePermission::onThisPathAndAllPathsBelow)
				.filter(granted -> ways.stream().anyMatch(way -> covers(granted, way, policyPath))).findFirst()
				.ifPresent(granted -> {
					throw new SecurityException(
							Messages.localized("policy.behavior.write.grant.policy", policyPath, granted));
				});
	}

	/**
	 * Every way the policy file may be opened: as named, and with {@code .} and
	 * {@code ..} removed from the name first, as the policy reader opens it. The
	 * two lead to different files when a link stands before a {@code ..}, so both
	 * are protected.
	 *
	 * @param policyPath the policy file as named.
	 * @return the absolute ways, without repeats.
	 */
	private static List<Path> waysToThePolicy(Path policyPath) {
		Path named = policyPath.toAbsolutePath();
		return Stream.of(named, named.normalize()).distinct().toList();
	}

	/**
	 * Whether a granted path reaches the policy file or any folder or link on the
	 * way to it, compared by where they really lead, as the runtime checks compare
	 * them, so a link to the policy cannot be swapped; {@code *} covers every file.
	 *
	 * @param granted    the granted path, as written in the policy.
	 * @param policy     the policy file, absolute.
	 * @param policyPath the policy file as named, for the refusal.
	 * @return true when the grant reaches the policy file.
	 * @throws SecurityException when a location cannot be resolved.
	 */
	private static boolean covers(String granted, Path policy, Path policyPath) {
		if ("*".equals(granted.strip())) {
			return true;
		}
		Path grantedLocation = realLocation(grantedPath(granted, policyPath), policyPath, granted);
		return realLocation(policy, policyPath, granted).startsWith(grantedLocation)
				|| entriesOnTheWay(policy, policyPath, granted).stream()
						.anyMatch(entry -> entry.startsWith(grantedLocation));
	}

	/**
	 * The granted path as a path, taken exactly as written, spaces included, as the
	 * runtime checks take it. A grant Ares cannot read refuses the policy instead
	 * of being skipped.
	 *
	 * @param granted    the granted path, as written in the policy.
	 * @param policyPath the policy file as named, for the refusal.
	 * @return the granted path.
	 * @throws SecurityException when the text is not a valid path.
	 */
	private static Path grantedPath(String granted, Path policyPath) {
		try {
			return Path.of(granted);
		} catch (InvalidPathException invalid) {
			throw unresolvable(policyPath, granted, invalid);
		}
	}

	/**
	 * Where each name on the way to the policy is stored, without following that
	 * name itself, and the same for every name on the way to where a link on that
	 * way points, link after link. Whoever may write where one of them is stored
	 * can swap it, so the policy's own location changes.
	 *
	 * @param policy     the policy file, absolute.
	 * @param policyPath the policy file as named, for the refusal.
	 * @param granted    the granted path as written, for the refusal.
	 * @return the stored location of every name met on the way.
	 * @throws SecurityException when a location cannot be resolved or the links go
	 *                           on for more than {@link #MAXIMUM_LINKS_FOLLOWED}.
	 */
	private static List<Path> entriesOnTheWay(Path policy, Path policyPath, String granted) {
		List<Path> entries = new ArrayList<>();
		Deque<Path> waysToWalk = new ArrayDeque<>(List.of(policy));
		Set<Path> walked = new HashSet<>();
		while (!waysToWalk.isEmpty()) {
			Path way = waysToWalk.pop();
			if (walked.add(way)) {
				if (walked.size() > MAXIMUM_LINKS_FOLLOWED) {
					throw unresolvable(policyPath, granted, null);
				}
				for (Path entry : storedNamesOn(way, policyPath, granted)) {
					entries.add(entry);
					linkTarget(entry, policyPath, granted).ifPresent(waysToWalk::push);
				}
			}
		}
		return entries;
	}

	/**
	 * Where each name on one path is stored: its real folder plus the name. The
	 * names {@code .} and {@code ..} are not stored anywhere and are skipped.
	 *
	 * @param way        the path, absolute.
	 * @param policyPath the policy file as named, for the refusal.
	 * @param granted    the granted path as written, for the refusal.
	 * @return the stored location of every name on the path.
	 * @throws SecurityException when a location cannot be resolved.
	 */
	private static List<Path> storedNamesOn(Path way, Path policyPath, String granted) {
		List<Path> names = new ArrayList<>();
		Path current = way;
		for (Path parent = current.getParent(); parent != null; parent = parent.getParent()) {
			String name = String.valueOf(current.getFileName());
			if (!".".equals(name) && !"..".equals(name)) {
				names.add(realLocation(parent, policyPath, granted).resolve(name));
			}
			current = parent;
		}
		return names;
	}

	/**
	 * Where a link points, as an absolute path read beside the link, when the
	 * stored name is a link.
	 *
	 * @param entry      the stored location of a name.
	 * @param policyPath the policy file as named, for the refusal.
	 * @param granted    the granted path as written, for the refusal.
	 * @return the link's target; empty when the name is not a link.
	 * @throws SecurityException when the link cannot be read.
	 */
	private static Optional<Path> linkTarget(Path entry, Path policyPath, String granted) {
		if (!Files.isSymbolicLink(entry)) {
			return Optional.empty();
		}
		try {
			return Optional.of(entry.resolveSibling(Files.readSymbolicLink(entry)).toAbsolutePath());
		} catch (IOException | InvalidPathException unreadable) {
			throw unresolvable(policyPath, granted, unreadable);
		}
	}

	/**
	 * Where a path really leads: its nearest existing ancestor with every link
	 * resolved, followed by the part that does not exist yet, as the runtime checks
	 * treat a path that is still to be created. Links are resolved before
	 * {@code ..} is applied, so {@code link/..} means the link target's parent.
	 *
	 * @param path       the path.
	 * @param policyPath the policy file as named, for the refusal.
	 * @param granted    the granted path as written, for the refusal.
	 * @return the real location, absolute.
	 * @throws SecurityException when the location cannot be resolved, so the policy
	 *                           is refused rather than trusted.
	 */
	private static Path realLocation(Path path, Path policyPath, String granted) {
		Path absolute = path.toAbsolutePath();
		Path existing = absolute;
		while (existing != null && isMissing(existing, policyPath, granted)) {
			existing = existing.getParent();
		}
		if (existing == null) {
			return absolute.normalize();
		}
		try {
			return existing.toRealPath().resolve(existing.relativize(absolute)).normalize();
		} catch (IOException unreadable) {
			throw unresolvable(policyPath, granted, unreadable);
		}
	}

	/**
	 * Whether nothing, not even a link, is stored at a path.
	 *
	 * @param path       the path.
	 * @param policyPath the policy file as named, for the refusal.
	 * @param granted    the granted path as written, for the refusal.
	 * @return true when the path is certainly missing.
	 * @throws SecurityException when Ares cannot tell, for example because a folder
	 *                           on the way cannot be read.
	 */
	private static boolean isMissing(Path path, Path policyPath, String granted) {
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
			return true;
		}
		throw unresolvable(policyPath, granted, null);
	}

	/**
	 * The refusal for a grant whose real location Ares cannot work out.
	 *
	 * @param policyPath the policy file as named.
	 * @param granted    the granted path as written.
	 * @param cause      why, or null when there is no exception to keep.
	 * @return the exception to throw.
	 */
	private static SecurityException unresolvable(Path policyPath, String granted, Exception cause) {
		return new SecurityException(
				Messages.localized("policy.behavior.write.grant.unresolvable", policyPath, granted), cause);
	}

	/**
	 * What one policy file configures for tests, as kept in the cache.
	 *
	 * @param behavior        the test behaviour.
	 * @param customIOManager the checked custom I/O manager, if one is named.
	 */
	private record PolicyBehavior(TestBehaviorConfiguration behavior,
			Optional<Class<? extends IOManager<?>>> customIOManager) {

		/** What no active policy configures. */
		private static final PolicyBehavior NONE = new PolicyBehavior(new TestBehaviorConfiguration(),
				Optional.empty());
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
}
