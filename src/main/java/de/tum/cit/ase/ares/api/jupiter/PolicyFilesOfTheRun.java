package de.tum.cit.ase.ares.api.jupiter;

import java.lang.annotation.AnnotationFormatError;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Nested;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Collects the policy files that the tests of this run name in {@code @Policy},
 * so Ares can protect all of them from change. JUnit loads it as a listener and
 * hands it each test plan before the plan starts; its files are forgotten when
 * it finishes. Each call also searches the running test class and the test
 * classes its policy lists, which reaches tests in another test JVM. A class it
 * cannot read, or a {@code @Policy} value that is no path, refuses the run, as
 * the policy file it names could not be protected. The refusal never names it,
 * as every test reports it, while the test it belongs to may be hidden.
 */
@API(status = Status.INTERNAL)
public final class PolicyFilesOfTheRun implements TestExecutionListener {

	/**
	 * The policy files each running test plan names, as written in the annotations
	 * and resolved only when asked for. A plan is added only once fully searched,
	 * so no caller sees part of it, and removed when it finishes, so a later run in
	 * a reused test JVM does not inherit it.
	 */
	private static final Map<TestPlan, Set<Path>> NAMED_BY_RUNNING_PLANS = new ConcurrentHashMap<>();

	/**
	 * The running test plans that could not be searched in full. JUnit only logs
	 * what a listener throws, so the plan is kept here and refused when a test asks
	 * for the policy files.
	 */
	private static final Set<TestPlan> UNREADABLE_PLANS = ConcurrentHashMap.newKeySet();

	/** Creates the listener that JUnit loads as a service. */
	public PolicyFilesOfTheRun() {
		super();
	}

	/**
	 * Searches every class of the test plan for the policy files its tests name.
	 *
	 * @param testPlan the tests of this run
	 */
	@Override
	public void testPlanExecutionStarted(@Nonnull TestPlan testPlan) {
		Set<Path> named = new HashSet<>();
		Set<Class<?>> searched = new HashSet<>();
		Set<Class<?>> testClasses = new HashSet<>();
		try {
			for (TestIdentifier root : testPlan.getRoots()) {
				for (TestIdentifier test : testPlan.getDescendants(root)) {
					test.getSource().<Class<?>>map(PolicyFilesOfTheRun::classOf).filter(testClasses::add)
							.ifPresent(testClass -> searchNest(testClass, searched, named));
				}
			}
		} catch (RuntimeException | LinkageError | AnnotationFormatError unreadable) {
			UNREADABLE_PLANS.add(testPlan);
			return;
		}
		NAMED_BY_RUNNING_PLANS.put(testPlan, Set.copyOf(named));
	}

	/**
	 * Forgets the policy files of a finished test plan.
	 *
	 * @param testPlan the tests that finished
	 */
	@Override
	public void testPlanExecutionFinished(@Nonnull TestPlan testPlan) {
		NAMED_BY_RUNNING_PLANS.remove(testPlan);
		UNREADABLE_PLANS.remove(testPlan);
	}

	/**
	 * Returns the policy files the running test plans name, together with those of
	 * the class of the running test and of the test classes its policy lists, which
	 * covers a run that handed no test plan and tests in other test JVMs. Nothing
	 * found here is kept for a later call.
	 *
	 * @param testClass   the class of the running test, if any
	 * @param testClasses the names of the test classes the policy lists
	 * @return the policy files, resolved against the working directory
	 * @throws SecurityException if a running plan, a listed class or a policy value
	 *                           could not be read; it names only the running class,
	 *                           and carries no cause, as a report would print it
	 */
	@Nonnull
	static List<Path> namedWith(@Nonnull Optional<Class<?>> testClass, @Nonnull Collection<String> testClasses) {
		return namedWith(testClass, testClasses, Path.of("").toAbsolutePath(), Optional.empty());
	}

	/**
	 * Returns the policy files as {@link #namedWith(Optional, Collection)} does,
	 * resolving relative ones against the given folder, as a build plugin resolves
	 * them against its project directory, and adding the plugin's standard policy,
	 * which every test without a {@code @Policy} runs under.
	 *
	 * @param testClass      the class of the running test, if any
	 * @param testClasses    the names of the test classes to search
	 * @param baseFolder     the folder relative paths resolve against, absolute
	 * @param standardPolicy the plugin's standard policy, if it names one
	 * @return the policy files, absolute
	 * @throws SecurityException as {@link #namedWith(Optional, Collection)} does
	 */
	@Nonnull
	static List<Path> namedWith(@Nonnull Optional<Class<?>> testClass, @Nonnull Collection<String> testClasses,
			@Nonnull Path baseFolder, @Nonnull Optional<Path> standardPolicy) {
		Set<Path> named = new HashSet<>();
		Set<Class<?>> searched = new HashSet<>();
		if (testClass.isPresent() && !isSearched(testClass.get(), searched, named)) {
			throw new SecurityException(
					Messages.localized("security.policy.run.unreadable.own", testClass.get().getName()));
		}
		@Nullable
		ClassLoader loader = testClass.<ClassLoader>map(Class::getClassLoader)
				.orElseGet(() -> Thread.currentThread().getContextClassLoader());
		if (!UNREADABLE_PLANS.isEmpty() || !testClasses.stream()
				.allMatch(listed -> isSearched(loadWithoutRunning(listed, loader), searched, named))) {
			throw new SecurityException(Messages.localized("security.policy.run.unreadable"));
		}
		NAMED_BY_RUNNING_PLANS.values().forEach(named::addAll);
		standardPolicy.ifPresent(named::add);
		return named.stream().map(baseFolder::resolve).distinct().toList();
	}

	/**
	 * Searches a class like {@link #searchNest} and tells whether that worked.
	 *
	 * @param testClass the class, or {@code null} if it could not be loaded
	 * @param searched  the types searched so far
	 * @param named     where to note the policy files found
	 * @return whether every part of it could be read
	 */
	private static boolean isSearched(@Nullable Class<?> testClass, @Nonnull Set<Class<?>> searched,
			@Nonnull Set<Path> named) {
		if (testClass == null) {
			return false;
		}
		try {
			searchNest(testClass, searched, named);
			return true;
		} catch (RuntimeException | LinkageError | AnnotationFormatError unreadable) {
			return false;
		}
	}

	/**
	 * Loads a class without running any of its code.
	 *
	 * @param className the name of the class
	 * @param loader    the class loader to use, or null for the bootstrap loader
	 * @return the class, or {@code null} if it cannot be loaded
	 */
	@Nullable
	private static Class<?> loadWithoutRunning(@Nonnull String className, @Nullable ClassLoader loader) {
		try {
			return Class.forName(className, false, loader);
		} catch (ClassNotFoundException | LinkageError | SecurityException unloadable) {
			return null;
		}
	}

	/**
	 * The class a test comes from, or {@code null} for a test from elsewhere.
	 *
	 * @param source where the test comes from
	 * @return its class, or {@code null}
	 */
	@Nullable
	private static Class<?> classOf(@Nonnull TestSource source) {
		if (source instanceof MethodSource methodSource) {
			return methodSource.getJavaClass();
		}
		return source instanceof ClassSource classSource ? classSource.getJavaClass() : null;
	}

	/**
	 * Searches the outermost class around a test class and every class nested in
	 * it, at any depth, as each may be a test class of its own.
	 *
	 * @param testClass the test class
	 * @param searched  the types searched so far
	 * @param named     where to note the policy files found
	 */
	private static void searchNest(@Nonnull Class<?> testClass, @Nonnull Set<Class<?>> searched,
			@Nonnull Set<Path> named) {
		Deque<Class<?>> pending = new ArrayDeque<>();
		pending.add(
				TestContextUtils.getClassNestingInnermostFirst(testClass).reduce(testClass, (inner, outer) -> outer));
		while (!pending.isEmpty()) {
			Class<?> member = pending.removeFirst();
			searchTypes(member, searched, named);
			pending.addAll(Arrays.asList(member.getDeclaredClasses()));
		}
	}

	/**
	 * Notes the policy files a test of this class can run under: those named on the
	 * class, the types above it and the classes JUnit runs nested in any of these,
	 * on their methods, and on the classes around each, as Ares looks a policy up.
	 *
	 * @param testClass the class
	 * @param searched  the types searched so far, each searched once
	 * @param named     where to note the policy files found
	 */
	private static void searchTypes(@Nonnull Class<?> testClass, @Nonnull Set<Class<?>> searched,
			@Nonnull Set<Path> named) {
		Deque<Class<?>> pending = new ArrayDeque<>();
		pending.add(testClass);
		while (!pending.isEmpty()) {
			Class<?> type = pending.removeFirst();
			if (type != Object.class && searched.add(type)) {
				TestContextUtils.getClassNestingInnermostFirst(type).forEach(outer -> note(outer, named));
				for (Method method : type.getDeclaredMethods()) {
					note(method, named);
				}
				Optional.ofNullable(type.getSuperclass()).ifPresent(pending::add);
				pending.addAll(Arrays.asList(type.getInterfaces()));
				pending.addAll(nestedTestClassesOf(type));
			}
		}
	}

	/**
	 * The classes JUnit runs as nested tests of a type. Where one of its nested
	 * classes cannot be loaded, JUnit runs none of them, so there are none.
	 *
	 * @param type the type
	 * @return its nested test classes
	 */
	@Nonnull
	private static List<Class<?>> nestedTestClassesOf(@Nonnull Class<?> type) {
		try {
			return Arrays.stream(type.getDeclaredClasses())
					.filter(nested -> AnnotationSupport.isAnnotated(nested, Nested.class)).toList();
		} catch (NoClassDefFoundError unloadable) {
			return List.of();
		}
	}

	/**
	 * Notes the policy file a class or method names, as written, if it carries
	 * {@code @Policy} with a value. A blank value names no file.
	 *
	 * @param element the class or method
	 * @param named   where to note the policy file
	 */
	private static void note(@Nonnull AnnotatedElement element, @Nonnull Set<Path> named) {
		AnnotationSupport.findAnnotation(element, Policy.class).map(Policy::value).filter(value -> !value.isBlank())
				.ifPresent(value -> named.add(Path.of(value)));
	}
}
