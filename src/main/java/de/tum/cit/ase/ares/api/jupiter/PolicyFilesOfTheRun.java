package de.tum.cit.ase.ares.api.jupiter;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.platform.commons.JUnitException;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

import de.tum.cit.ase.ares.api.Policy;

/**
 * Collects the policy files that the tests of this run name in {@code @Policy},
 * so Ares can protect all of them from change. JUnit loads it as a listener and
 * hands it each test plan before the plan starts; its files are forgotten when
 * it finishes. Each call also searches the running test class and the test
 * classes its policy lists, which reaches tests in another test JVM.
 */
@API(status = Status.INTERNAL)
public final class PolicyFilesOfTheRun implements TestExecutionListener {

	/**
	 * The policy files each running test plan names, as absolute paths written in
	 * the annotations. A plan is added only once fully searched, so no caller sees
	 * part of it, and removed when it finishes, so a later run in a reused test JVM
	 * does not inherit it.
	 */
	private static final Map<TestPlan, Set<Path>> NAMED_BY_RUNNING_PLANS = new ConcurrentHashMap<>();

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
		for (TestIdentifier root : testPlan.getRoots()) {
			for (TestIdentifier test : testPlan.getDescendants(root)) {
				test.getSource().map(PolicyFilesOfTheRun::classOf)
						.ifPresent(testClass -> searchNest(testClass, searched, named));
			}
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
	}

	/**
	 * Returns the policy files the running test plans name, together with those of
	 * the class of the running test and of the test classes its policy lists, which
	 * covers a run that handed no test plan and tests in other test JVMs. Nothing
	 * found here is kept for a later call.
	 *
	 * @param testClass   the class of the running test, if any
	 * @param testClasses the names of the test classes the policy lists
	 * @return the policy files, as absolute paths written in the annotations
	 */
	@Nonnull
	static List<Path> namedWith(@Nonnull Optional<Class<?>> testClass, @Nonnull Collection<String> testClasses) {
		Set<Path> named = new HashSet<>();
		NAMED_BY_RUNNING_PLANS.values().forEach(named::addAll);
		Set<Class<?>> searched = new HashSet<>();
		testClass.ifPresent(running -> searchNest(running, searched, named));
		@Nullable
		ClassLoader loader = testClass.<ClassLoader>map(Class::getClassLoader)
				.orElseGet(() -> Thread.currentThread().getContextClassLoader());
		for (String testClassName : testClasses) {
			@Nullable
			Class<?> listed = loadWithoutRunning(testClassName, loader);
			if (listed != null) {
				searchNest(listed, searched, named);
			}
		}
		return List.copyOf(named);
	}

	/**
	 * Loads a class without running any of its code, or returns {@code null} if it
	 * cannot be loaded.
	 *
	 * @param className the name of the class
	 * @param loader    the class loader to use, or null for the bootstrap loader
	 * @return the class, or {@code null}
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
	 * The class a test comes from, or {@code null} for a test from elsewhere or a
	 * class that cannot be loaded.
	 *
	 * @param source where the test comes from
	 * @return its class, or {@code null}
	 */
	@Nullable
	private static Class<?> classOf(@Nonnull TestSource source) {
		try {
			if (source instanceof MethodSource methodSource) {
				return methodSource.getJavaClass();
			}
			return source instanceof ClassSource classSource ? classSource.getJavaClass() : null;
		} catch (JUnitException | LinkageError unloadable) {
			return null;
		}
	}

	/**
	 * Searches the outermost class around a test class, with every class nested in
	 * it, unless it was searched already.
	 *
	 * @param testClass the test class
	 * @param searched  the outermost classes searched so far
	 * @param named     where to note the policy files found
	 */
	private static void searchNest(@Nonnull Class<?> testClass, @Nonnull Set<Class<?>> searched,
			@Nonnull Set<Path> named) {
		@Nonnull
		Class<?> outermost = testClass;
		while (outermost.getEnclosingClass() != null) {
			outermost = outermost.getEnclosingClass();
		}
		if (searched.add(outermost)) {
			searchClass(outermost, named);
		}
	}

	/**
	 * Notes the policy files named on a class, every type above it, their methods
	 * and the classes nested in any of these, at any depth, as JUnit runs nested
	 * classes inherited too. Each type is searched once.
	 *
	 * @param testClass the class to search
	 * @param named     where to note the policy files found
	 */
	private static void searchClass(@Nonnull Class<?> testClass, @Nonnull Set<Path> named) {
		Set<Class<?>> searched = new HashSet<>();
		Deque<Class<?>> pending = new ArrayDeque<>();
		pending.add(testClass);
		while (!pending.isEmpty()) {
			searchTypesAbove(pending.removeFirst(), searched, pending, named);
		}
	}

	/**
	 * Notes the policy files named on a class and every type above it not searched
	 * yet, and their methods, and queues the classes nested in them. A class whose
	 * parts cannot be loaded is skipped.
	 *
	 * @param type     the class
	 * @param searched the types searched so far
	 * @param pending  the classes still to search
	 * @param named    where to note the policy files found
	 */
	private static void searchTypesAbove(@Nonnull Class<?> type, @Nonnull Set<Class<?>> searched,
			@Nonnull Deque<Class<?>> pending, @Nonnull Set<Path> named) {
		try {
			for (Class<?> above : typesAbove(type)) {
				if (searched.add(above)) {
					note(above, named);
					for (Method method : above.getDeclaredMethods()) {
						note(method, named);
					}
					pending.addAll(Arrays.asList(above.getDeclaredClasses()));
				}
			}
		} catch (LinkageError | SecurityException unloadable) {
			return;
		}
	}

	/**
	 * A class with its superclasses and every interface they implement or extend,
	 * each once, without {@code Object}.
	 *
	 * @param testClass the class
	 * @return the class and the types above it
	 */
	@Nonnull
	private static Set<Class<?>> typesAbove(@Nonnull Class<?> testClass) {
		Set<Class<?>> types = new LinkedHashSet<>();
		Deque<Class<?>> pending = new ArrayDeque<>();
		pending.add(testClass);
		while (!pending.isEmpty()) {
			Class<?> type = pending.removeFirst();
			if (type != Object.class && types.add(type)) {
				Optional.ofNullable(type.getSuperclass()).ifPresent(pending::addLast);
				pending.addAll(Arrays.asList(type.getInterfaces()));
			}
		}
		return types;
	}

	/**
	 * Notes the policy file a class or method names, if it carries {@code @Policy}
	 * with a valid path.
	 *
	 * @param element the class or method
	 * @param named   where to note the policy file
	 */
	private static void note(@Nonnull AnnotatedElement element, @Nonnull Set<Path> named) {
		AnnotationSupport.findAnnotation(element, Policy.class).map(Policy::value).filter(value -> !value.isBlank())
				.ifPresent(value -> notePath(value, named));
	}

	/**
	 * Notes a policy file as an absolute path, skipping one that is no valid path.
	 *
	 * @param value the policy file as written
	 * @param named where to note it
	 */
	private static void notePath(@Nonnull String value, @Nonnull Set<Path> named) {
		try {
			named.add(Path.of(value).toAbsolutePath());
		} catch (InvalidPathException invalid) {
			return;
		}
	}
}
