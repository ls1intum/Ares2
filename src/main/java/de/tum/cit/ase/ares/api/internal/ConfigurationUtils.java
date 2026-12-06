package de.tum.cit.ase.ares.api.internal;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.annotation.Testable;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.PrivilegedExceptionsOnly;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.jupiter.JupiterAresTest;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;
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
				.forEach(path -> reading(classContext, path));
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
	 * Returns what the active policy configures, read once per file and run.
	 *
	 * @param context the test context.
	 * @return the configuration; empty when no policy is active.
	 */
	private static PolicyBehavior policyBehavior(TestContext context) {
		Optional<Policy> policy = TestContextUtils.findAnnotationIn(context, Policy.class);
		if (context instanceof JupiterContext jupiter && policy.isPresent()) {
			ExtensionContext classContext = classContextOf(jupiter.getExtensionContext());
			Optional<PolicyBehavior> earlier = earlierReading(classContext, policy.get());
			if (earlier.isPresent()) {
				return earlier.get();
			}
			return policy.flatMap(ConfigurationUtils::activePolicyPath).map(path -> cached(classContext, path))
					.orElse(PolicyBehavior.NONE);
		}
		return policy.flatMap(ConfigurationUtils::activePolicyPath).map(ConfigurationUtils::read)
				.orElse(PolicyBehavior.NONE);
	}

	/**
	 * Returns what an active policy's file configured when the run already read it,
	 * without checking that the file still exists, so a test that moves its policy
	 * afterwards keeps the reading it started with, a failed one included.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policy       the annotation.
	 * @return the earlier reading; empty when there is none.
	 * @throws RuntimeException the earlier reading's failure, when it failed.
	 */
	private static Optional<PolicyBehavior> earlierReading(ExtensionContext classContext, Policy policy) {
		if (!policy.activated() || policy.value().isBlank()) {
			return Optional.empty();
		}
		Reading reading;
		try {
			reading = runStore(classContext).get(key(Path.of(policy.value())), Reading.class);
		} catch (InvalidPathException invalid) {
			return Optional.empty();
		}
		if (reading == null) {
			return Optional.empty();
		}
		if (reading.failure() != null) {
			throw reading.failure();
		}
		return Optional.of(reading.behavior());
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
	 * {@link #requireMatch(String, String, ClassLoader)}.
	 *
	 * @param visibility the policy's visibility.
	 * @param context    the context, whose class loader loads the named classes.
	 */
	private static void requireMatches(VisibilityAndScheduleConfiguration visibility, TestContext context) {
		ClassLoader loader = context.testClass().map(Class::getClassLoader)
				.orElseGet(() -> Thread.currentThread().getContextClassLoader());
		for (String entry : visibility.theFollowingTestsAreHidden()) {
			requireMatch("theFollowingTestsAreHidden", entry, loader);
		}
		for (String entry : visibility.theFollowingTestsArePublic()) {
			requireMatch("theFollowingTestsArePublic", entry, loader);
		}
	}

	/**
	 * Returns the cached configuration of a policy file, reading it on first use.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file.
	 * @return the configuration.
	 */
	private static PolicyBehavior cached(ExtensionContext classContext, Path policyPath) {
		Reading reading = reading(classContext, policyPath);
		if (reading.failure() != null) {
			throw reading.failure();
		}
		return reading.behavior();
	}

	/**
	 * Returns the cached reading of a policy file, reading it on first use. A
	 * failure is kept, so each test using that file fails with the same error.
	 *
	 * @param classContext the class context, whose run's store holds the cache.
	 * @param policyPath   the policy file.
	 * @return the reading.
	 */
	private static Reading reading(ExtensionContext classContext, Path policyPath) {
		return runStore(classContext).getOrComputeIfAbsent(key(policyPath), ignored -> {
			try {
				return new Reading(read(policyPath), null);
			} catch (RuntimeException unreadable) {
				return new Reading(null, unreadable);
			}
		}, Reading.class);
	}

	/**
	 * The cache key of a policy file, its absolute name with {@code .} and
	 * {@code ..} removed, as the policy reader opens it.
	 *
	 * @param policyPath the policy file.
	 * @return the key.
	 */
	private static String key(Path policyPath) {
		return policyPath.toAbsolutePath().normalize().toString();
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
	 * Reads a policy file's test behaviour through the reader, never the director.
	 *
	 * @param policyPath the policy file.
	 * @return the configuration; empty when the file configures none.
	 */
	private static PolicyBehavior read(Path policyPath) {
		SecurityPolicy securityPolicy = SecurityPolicyReader.selectSecurityPolicyReader(policyPath)
				.readSecurityPolicyFrom(policyPath);
		return new PolicyBehavior(
				securityPolicy.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfiguredOrEmpty());
	}

	/**
	 * What one policy file configures for tests, as kept in the cache.
	 *
	 * @param behavior the test behaviour.
	 */
	private record PolicyBehavior(TestBehaviorConfiguration behavior) {

		/** What no active policy configures. */
		private static final PolicyBehavior NONE = new PolicyBehavior(new TestBehaviorConfiguration());
	}

	/**
	 * Resolves whether standard output should be mirrored for a test. A hidden test
	 * never echoes.
	 *
	 * @param context the current test context
	 * @return whether mirroring is enabled
	 */
	public static boolean shouldMirrorOutput(TestContext context) {
		boolean hidden = context.findTestType().orElse(null) == TestType.HIDDEN;
		return !hidden && TestContextUtils.findAnnotationIn(context, MirrorOutput.class).map(MirrorOutput::value)
				.map(MirrorOutputPolicy::isEnabled).orElse(false);
	}

	/**
	 * Resolves the maximum number of standard-output characters for a test.
	 *
	 * @param context the current test context
	 * @return the configured limit
	 */
	public static long getMaxStandardOutput(TestContext context) {
		return TestContextUtils.findAnnotationIn(context, MirrorOutput.class).map(MirrorOutput::maxCharCount)
				.orElse(MirrorOutput.DEFAULT_MAX_STD_OUT);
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
	 * Requires a visibility entry to name a test Ares supervises: a method entry a
	 * JUnit test method the class declares or inherits, a class entry a class that
	 * has one, itself, in a supertype or in a {@code @Nested} class, and every such
	 * test under an Ares annotation that gives it the same visibility. Any other
	 * entry would never apply, so the test would silently keep its other
	 * visibility, or run unsupervised.
	 *
	 * @param field  the list the entry is in, for the message.
	 * @param entry  the entry.
	 * @param loader the loader of the test classes.
	 * @throws SecurityException when the entry matches nothing, no test, an
	 *                           unsupervised test, or contradicts an annotation.
	 */
	private static void requireMatch(String field, String entry, ClassLoader loader) {
		int hash = entry.indexOf('#');
		String className = hash < 0 ? entry : entry.substring(0, hash);
		Optional<Class<?>> testClass = loadByCanonicalName(className, loader);
		boolean matches = testClass.isPresent()
				&& (hash < 0 || declaresMethod(testClass.get(), entry.substring(hash + 1)));
		if (!matches) {
			throw new SecurityException(Messages.localized("policy.behavior.hidden.tests.unmatched", field, entry));
		}
		boolean namesATest = hash < 0 ? holdsTest(testClass.get(), new HashSet<>())
				: hasTestMethod(testClass.get(), entry.substring(hash + 1));
		if (!namesATest) {
			throw new SecurityException(Messages.localized("policy.behavior.hidden.tests.not.a.test", field, entry));
		}
		boolean supervised = hash < 0 ? holdsOnlySupervisedTests(testClass.get(), new HashSet<>())
				: testMethods(testClass.get(), entry.substring(hash + 1))
						.allMatch(method -> isSupervised(testClass.get(), method));
		if (!supervised) {
			throw new SecurityException(Messages.localized("policy.behavior.hidden.tests.unsupervised", field, entry));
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
		Stream<RunTest> own = effectiveMethods(type).filter(ConfigurationUtils::isTestMethod)
				.map(method -> new RunTest(type, method));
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
			throw new SecurityException(Messages.localized("policy.behavior.visibility.entry.contradicts.annotation",
					field, entry, annotation.annotationType().getSimpleName(),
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
		return effectiveMethods(type).filter(method -> method.getName().equals(methodName))
				.filter(ConfigurationUtils::isTestMethod);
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
		boolean own = effectiveMethods(type).filter(ConfigurationUtils::isTestMethod)
				.allMatch(method -> isSupervised(type, method));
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
		return effectiveMethods(type).filter(method -> method.getName().equals(methodName))
				.anyMatch(ConfigurationUtils::isTestMethod);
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
		boolean own = effectiveMethods(type).anyMatch(ConfigurationUtils::isTestMethod);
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
	 * The methods a class declares or inherits, without a declaration a type
	 * searched earlier overrides with the same name and parameters, so a test is
	 * judged by the declaration JUnit runs. Private and static ones are all kept.
	 *
	 * @param type the class.
	 * @return the methods.
	 */
	public static Stream<Method> effectiveMethods(Class<?> type) {
		Set<List<Object>> overriding = new HashSet<>();
		return typeHierarchy(type).flatMap(current -> Stream.of(current.getDeclaredMethods()))
				.filter(method -> isNotOverridable(method) || overriding.add(signatureOf(method)));
	}

	/**
	 * Whether a method cannot be overridden, being private or static.
	 *
	 * @param method the method.
	 * @return whether no other declaration replaces it.
	 */
	private static boolean isNotOverridable(Method method) {
		return Modifier.isPrivate(method.getModifiers()) || Modifier.isStatic(method.getModifiers());
	}

	/**
	 * A method's name and parameter types, which an overriding method shares.
	 *
	 * @param method the method.
	 * @return the signature.
	 */
	private static List<Object> signatureOf(Method method) {
		return List.of(method.getName(), List.of(method.getParameterTypes()));
	}

	/**
	 * Returns a class and all its supertypes, each once, in the order Java picks an
	 * inherited method: the class and its superclasses first, then the interfaces,
	 * each before the interfaces it extends. A superclass method thereby beats an
	 * interface default with the same signature.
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
