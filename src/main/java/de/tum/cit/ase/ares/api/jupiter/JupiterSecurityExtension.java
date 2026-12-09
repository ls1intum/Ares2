package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox.localize;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.*;
import org.junit.platform.commons.function.Try;

import net.bytebuddy.description.annotation.AnnotationDescription;
import net.bytebuddy.description.annotation.AnnotationList;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.pool.TypePool;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.context.TestContextUtils;
import de.tum.cit.ase.ares.api.policy.PolicyWriteGrantGuard;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;

/**
 * Arms the security guard for a test method and for the constructor,
 * {@code @BeforeEach}, {@code @AfterEach}, {@code @BeforeAll} and
 * {@code @AfterAll} code around it. The class phases are guarded only if the
 * class itself carries {@code @Policy}. A per-method test instance is built
 * under the policy of its test method. It refuses JUnit parallel execution.
 * Each policy file is read once per run, and the run's policy files are
 * protected from writes by the tested code.
 */
@API(status = Status.INTERNAL)
public class JupiterSecurityExtension implements UnifiedInvocationInterceptor, TestInstantiationAwareExtension,
		TestInstancePreConstructCallback, BeforeTestExecutionCallback, AfterTestExecutionCallback, AfterEachCallback {
	/** Namespace of the guard state in the extension store. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(JupiterSecurityExtension.class);
	/** Store key for the guard state of a test method. */
	private static final String POLICY_PREPARED_KEY = "policy-prepared";
	/**
	 * Store key for the guard state of callbacks that run without a test method. It
	 * differs from the method key because a store lookup also reads the parent's
	 * entries, and a method must never see a state of the class.
	 */
	private static final String CLASS_POLICY_PREPARED_KEY = "class-policy-prepared";
	/** JUnit setting that lets tests run in several threads at once. */
	private static final String PARALLEL_EXECUTION_ENABLED_KEY = "junit.jupiter.execution.parallel.enabled";

	/**
	 * Every policy read in this run, by real location and within-path, failures
	 * included, so a policy file changed while tests run changes nothing.
	 */
	private static final Map<ReadingKey, PolicyReading> POLICY_READINGS = new ConcurrentHashMap<>();

	/**
	 * Every reading checked for write grants, per name it was used under, since
	 * whether a grant reaches the policy depends on the folder of that name.
	 */
	private static final Map<NamedReadingKey, PolicyReading> CHECKED_READINGS = new ConcurrentHashMap<>();

	/**
	 * The real location of each policy name met in this run, so a test still finds
	 * the kept reading of a file that was moved after it was read.
	 */
	private static final Map<String, Path> REAL_LOCATIONS_BY_NAME = new ConcurrentHashMap<>();

	/** The test folders and JAR files whose policy files were already collected. */
	private static final Set<String> SCANNED_TEST_OUTPUT_FOLDERS = ConcurrentHashMap.newKeySet();

	/**
	 * One reading of a policy file: the policy, or why it could not be read.
	 *
	 * @param policy  the policy; {@code null} when it could not be read
	 * @param failure why it could not be read; {@code null} when it was read
	 */
	private record PolicyReading(@Nullable SecurityPolicy policy, @Nullable RuntimeException failure) {
	}

	/**
	 * What one reading is kept under.
	 *
	 * @param realLocation the policy file's real location
	 * @param withinPath   where the bytecode under test lies
	 */
	private record ReadingKey(@Nonnull Path realLocation, @Nonnull Path withinPath) {
	}

	/**
	 * What one write-grant check is kept under.
	 *
	 * @param name    the policy file's name, made absolute
	 * @param reading the reading checked
	 */
	private record NamedReadingKey(@Nonnull String name, @Nonnull ReadingKey reading) {
	}

	private enum LifecycleState {
		PREPARING,
		PREPARED,
		CLOSED
	}

	// <editor-fold desc="Lifecycle Callbacks">

	/**
	 * Makes JUnit hand the constructor interception the context of the test method,
	 * so the policy on that method is known when a per-method test instance is
	 * created. A shared instance is still built under the class context.
	 */
	@Override
	public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
		return ExtensionContextScope.TEST_METHOD;
	}

	/**
	 * Refuses enabled parallel execution before a test instance is built, whether
	 * by its constructor or by a test instance factory.
	 */
	@Override
	public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext extensionContext) {
		refuseParallelExecution(extensionContext);
	}

	/**
	 * Arms the guard before a setup method runs and leaves it armed for the test. A
	 * failure or abort closes it again, because the callback that normally does so
	 * is then skipped.
	 */
	@Override
	public void interceptBeforeEachMethod(Invocation<Void> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		proceedArmedUntilTestEnds(invocation, extensionContext);
	}

	/**
	 * Arms the guard while the constructor of a test class runs and closes it
	 * afterwards. For a per-method instance the policy is that of the test method.
	 * If the guard cannot be armed, the constructor does not run and the test
	 * fails, even one JUnit would skip, as the constructor may call student code. A
	 * failed installation of the instrumentation is reported first. A shared
	 * instance is built under the class context, so the guard is armed only for a
	 * class with a policy.
	 */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<java.lang.reflect.Constructor<T>> invocationContext,
			ExtensionContext extensionContext) throws Throwable {
		if (extensionContext.getTestMethod().isPresent()) {
			try {
				prepareSecurityOnce(extensionContext);
			} catch (RuntimeException armingFailure) {
				JavaInstrumentationAgent.throwIfActivationFailed();
				throw armingFailure;
			}
		}
		return interceptGenericInvocation(invocation, extensionContext, Optional.of(invocationContext));
	}

	/**
	 * Arms the guard, runs the invocation and leaves the guard armed for the test
	 * that follows. It closes the guard only when the invocation throws, because
	 * the callback that usually closes it is not reached then.
	 */
	private <T> T proceedArmedUntilTestEnds(Invocation<T> invocation, ExtensionContext extensionContext)
			throws Throwable {
		prepareSecurityOnce(extensionContext);
		try {
			return invocation.proceed();
		} catch (Throwable failure) {
			try {
				closeSecurityOnce(extensionContext);
			} catch (Throwable closeFailure) {
				failure.addSuppressed(closeFailure);
			}
			throw failure;
		}
	}

	/**
	 * Sets up the security policy before each test method execution.
	 * <p>
	 * This callback is used as a reliable alternative to
	 * {@link InvocationInterceptor#interceptTestTemplateMethod} and
	 * {@link InvocationInterceptor#interceptTestMethod}, which are not invoked when
	 * tests are executed via {@code EngineTestKit} (e.g., in meta-tests). Lifecycle
	 * callbacks like {@link BeforeTestExecutionCallback} are reliably called in all
	 * execution contexts.
	 */
	@Override
	public void beforeTestExecution(ExtensionContext extensionContext) throws Exception {
		prepareSecurityOnce(extensionContext);
	}

	/**
	 * Reads the policy and arms the guard once for the given context. A second call
	 * for the same context does nothing, and a failure leaves the guard reset.
	 * Enabled parallel execution is refused before anything is reset or armed.
	 */
	private void prepareSecurityOnce(ExtensionContext extensionContext) {
		refuseParallelExecution(extensionContext);
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		String stateKey = stateKey(extensionContext);
		synchronized (store) {
			LifecycleState state = store.get(stateKey, LifecycleState.class);
			if (state == LifecycleState.PREPARED || state == LifecycleState.PREPARING) {
				return;
			}
			store.put(stateKey, LifecycleState.PREPARING);
		}
		try {
			resetSettingsInStandardClassLoader();
			resetSettingsInBootstrapClassLoader();
			prepareSecurity(extensionContext);
			store.put(stateKey, LifecycleState.PREPARED);
		} catch (RuntimeException | Error failure) {
			store.remove(stateKey);
			try {
				resetSettingsInStandardClassLoader();
				resetSettingsInBootstrapClassLoader();
			} catch (RuntimeException | Error resetFailure) {
				failure.addSuppressed(resetFailure);
			}
			throw failure;
		}
	}

	void prepareSecurity(ExtensionContext extensionContext) {
		JupiterContext testContext = JupiterContext.of(extensionContext);
		Optional<Policy> policyOpt = TestContextUtils.findAnnotationIn(testContext, Policy.class);
		boolean hasPolicyAnnotation = policyOpt.isPresent();
		boolean isAresActivated = policyOpt.map(Policy::activated).orElse(true);
		boolean isTestMethodPresent = testContext.testMethod().isPresent();

		if (isAresActivated && (hasPolicyAnnotation || isTestMethodPresent)) {
			testContext.testClass().ifPresent(JupiterSecurityExtension::protectPolicyFilesOfTestOutputFolder);
			Path policyPath = policyOpt.filter(p -> !p.value().isBlank())
					.map(JupiterSecurityExtension::testAndGetPolicyValueOrKeptName).orElse(null);
			Path withinPath = policyOpt.filter(p -> !p.withinPath().isBlank())
					.map(JupiterSecurityExtension::testAndGetPolicyWithinPath).orElse(Path.of(""));
			SecurityPolicy keptPolicy = policyPath == null ? null : keptReading(policyPath, withinPath);
			protectSelectedPolicy(policyPath);
			SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policyPath)
					.projectFolderPath(Path.of("").toAbsolutePath()).withinPath(withinPath)
					.alreadyReadPolicy(keptPolicy).build().createTestCases().executeTestCases();
		}
	}

	// <editor-fold desc="Kept policy readings">

	/**
	 * Returns the policy file an annotation names, without checking it again when
	 * this run already read it, so a file moved after its reading keeps working.
	 *
	 * @param policyAnnotation the annotation
	 * @return the policy file as named
	 */
	@Nonnull
	private static Path testAndGetPolicyValueOrKeptName(@Nonnull Policy policyAnnotation) {
		try {
			Path named = Path.of(policyAnnotation.value());
			return REAL_LOCATIONS_BY_NAME.containsKey(named.toAbsolutePath().toString()) ? named
					: testAndGetPolicyValue(policyAnnotation);
		} catch (InvalidPathException invalid) {
			return testAndGetPolicyValue(policyAnnotation);
		}
	}

	/**
	 * Returns the policy read from a file in this run, reading it on first use and
	 * checking its write grants once per name. A failure fails every later test
	 * that uses the same name with the same exception.
	 *
	 * @param policyPath the policy file, as named
	 * @param withinPath where the bytecode under test lies
	 * @return the policy
	 * @throws RuntimeException the exception the reading or the check failed with
	 */
	@Nonnull
	static SecurityPolicy keptReading(@Nonnull Path policyPath, @Nonnull Path withinPath) {
		ReadingKey key = new ReadingKey(realLocation(policyPath), withinPath);
		PolicyReading parsed = POLICY_READINGS.computeIfAbsent(key, ignored -> read(policyPath));
		PolicyReading checked = CHECKED_READINGS.computeIfAbsent(
				new NamedReadingKey(policyPath.toAbsolutePath().toString(), key),
				ignored -> checkWriteGrants(policyPath, parsed));
		if (checked.failure() != null) {
			throw checked.failure();
		}
		return checked.policy();
	}

	/**
	 * Returns the real location of a policy file, remembered per name for the run.
	 *
	 * @param policyPath the policy file, as named
	 * @return its real location
	 * @throws SecurityException when the file cannot be found
	 */
	@Nonnull
	private static Path realLocation(@Nonnull Path policyPath) {
		return REAL_LOCATIONS_BY_NAME.computeIfAbsent(policyPath.toAbsolutePath().toString(), ignored -> {
			try {
				return policyPath.toRealPath();
			} catch (IOException missing) {
				throw new SecurityException(localize("security.policy.reader.path.not.exists", policyPath), missing);
			}
		});
	}

	/**
	 * Reads a policy file, keeping a failure instead of throwing it.
	 *
	 * @param policyPath the policy file, as named
	 * @return the reading
	 */
	@Nonnull
	private static PolicyReading read(@Nonnull Path policyPath) {
		try {
			return new PolicyReading(
					SecurityPolicyReader.selectSecurityPolicyReader(policyPath, Path.of("").toAbsolutePath())
							.readSecurityPolicyFrom(policyPath),
					null);
		} catch (RuntimeException refused) {
			return new PolicyReading(null, refused);
		}
	}

	/**
	 * Refuses a reading under a name when the policy lets the tested code write
	 * that name's file or folder, keeping a failure instead of throwing it.
	 *
	 * @param policyPath the policy file, as named
	 * @param parsed     the reading of the file
	 * @return the reading, or the refusal
	 */
	@Nonnull
	private static PolicyReading checkWriteGrants(@Nonnull Path policyPath, @Nonnull PolicyReading parsed) {
		if (parsed.failure() != null) {
			return parsed;
		}
		try {
			PolicyWriteGrantGuard.requireNoWriteGrantOnThePolicy(policyPath, parsed.policy());
			return parsed;
		} catch (RuntimeException refused) {
			return new PolicyReading(null, refused);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Policy file protection">

	/**
	 * Collects, once per test folder or JAR file, the policy files its test classes
	 * name, reads each and protects it from writes for the rest of the run. A
	 * location counts as done only once its scan succeeded.
	 *
	 * @param testClass a test class of the run
	 */
	private static void protectPolicyFilesOfTestOutputFolder(@Nonnull Class<?> testClass) {
		testOutputFolderOf(testClass).filter(folder -> !SCANNED_TEST_OUTPUT_FOLDERS.contains(folder.toString()))
				.ifPresent(folder -> {
					JavaAOPTestCase.protectPolicyFiles(readAndListPolicyFiles(folder, loaderOf(testClass)));
					SCANNED_TEST_OUTPUT_FOLDERS.add(folder.toString());
				});
	}

	/**
	 * Protects the policy file a test uses, also when the scan did not find it, and
	 * the file its name leads to now, which differs once a link was pointed
	 * elsewhere after the reading.
	 *
	 * @param policyPath the policy file as named, or {@code null} for none
	 */
	static void protectSelectedPolicy(@Nullable Path policyPath) {
		if (policyPath != null) {
			Set<String> places = new TreeSet<>();
			places.add(realLocation(policyPath).toString());
			currentLocation(policyPath).ifPresent(places::add);
			JavaAOPTestCase.protectPolicyFiles(places);
		}
	}

	/**
	 * Returns where a name leads now, links followed.
	 *
	 * @param policyPath the policy file, as named
	 * @return its real location; empty when it leads nowhere now
	 */
	@Nonnull
	private static Optional<String> currentLocation(@Nonnull Path policyPath) {
		try {
			return Optional.of(policyPath.toRealPath().toString());
		} catch (IOException missing) {
			return Optional.empty();
		}
	}

	/**
	 * Returns the folder or JAR file a test class was loaded from.
	 *
	 * @param testClass the test class
	 * @return the folder or JAR file; empty for a class with no location at all
	 * @throws SecurityException if the class has a location Ares cannot place,
	 *                           since its classes could not be scanned
	 */
	@Nonnull
	static Optional<Path> testOutputFolderOf(@Nonnull Class<?> testClass) {
		CodeSource source = testClass.getProtectionDomain().getCodeSource();
		if (source == null || source.getLocation() == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(Path.of(source.getLocation().toURI()).toRealPath());
		} catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException | IOException
				| SecurityException unknown) {
			throw scanFailed(source.getLocation(), unknown);
		}
	}

	/**
	 * Reads every policy file the compiled classes of a folder or JAR file name, on
	 * classes, methods, supertypes and other annotations, and lists their real
	 * locations. Class files are read, never loaded: instrumentation rewrites a
	 * student class only when it is first loaded after its policy is installed.
	 *
	 * @return the real locations, without repeats
	 * @throws SecurityException if a class file cannot be read, since a partial
	 *                           list would leave policy files unprotected
	 */
	@Nonnull
	static Set<String> readAndListPolicyFiles(@Nonnull Path testOutputFolder, @Nonnull ClassLoader loader) {
		Set<String> realLocations = new TreeSet<>();
		boolean jar = Files.isRegularFile(testOutputFolder);
		try (ClassFileLocator locator = new ClassFileLocator.Compound(
				jar ? ClassFileLocator.ForJarFile.of(testOutputFolder.toFile())
						: new ClassFileLocator.ForFolder(testOutputFolder.toFile()),
				ClassFileLocator.ForClassLoader.of(loader))) {
			TypePool pool = TypePool.Default.of(locator);
			for (String name : jar ? compiledClassNamesInJar(testOutputFolder) : compiledClassNames(testOutputFolder)) {
				for (Policy policy : policiesOf(testOutputFolder, pool, name)) {
					readAndLocate(policy).ifPresent(realLocations::add);
				}
			}
		} catch (IOException unreadable) {
			throw scanFailed(testOutputFolder, unreadable);
		}
		return realLocations;
	}

	/**
	 * Reads the policy file an annotation names and returns its real location, or
	 * where it would be when it does not exist yet, so it cannot be created later.
	 *
	 * @param policy the annotation
	 * @return the location; empty when the name is blank or no valid path
	 */
	@Nonnull
	private static Optional<String> readAndLocate(@Nonnull Policy policy) {
		if (policy.value().isBlank()) {
			return Optional.empty();
		}
		Path policyPath;
		Path realLocation;
		try {
			policyPath = testAndGetPolicyValue(policy);
			realLocation = realLocation(policyPath);
		} catch (SecurityException missing) {
			return futureLocation(policy.value());
		}
		withinPathOrNone(policy).ifPresent(withinPath -> POLICY_READINGS
				.computeIfAbsent(new ReadingKey(realLocation, withinPath), ignored -> read(policyPath)));
		return Optional.of(realLocation.toString());
	}

	/**
	 * Returns where a policy file that does not exist yet would be: its nearest
	 * existing folder, links followed, plus the rest of the name.
	 *
	 * @param name the policy file, as named
	 * @return the location; empty when the name is no valid path
	 * @throws SecurityException if an existing folder of it cannot be resolved
	 */
	@Nonnull
	static Optional<String> futureLocation(@Nonnull String name) {
		Path absolute;
		try {
			absolute = Path.of(name).toAbsolutePath().normalize();
		} catch (InvalidPathException invalid) {
			return Optional.empty();
		}
		Path existing = absolute;
		while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
			existing = existing.getParent();
		}
		if (existing == null) {
			return Optional.of(absolute.toString());
		}
		try {
			return Optional.of(existing.toRealPath().resolve(existing.relativize(absolute)).toString());
		} catch (IOException unresolvable) {
			throw scanFailed(absolute, unresolvable);
		}
	}

	/**
	 * Returns the within-path an annotation names, the empty path when it names
	 * none.
	 *
	 * @param policy the annotation
	 * @return the within-path; empty when it is invalid, which the test that uses
	 *         it reports
	 */
	@Nonnull
	private static Optional<Path> withinPathOrNone(@Nonnull Policy policy) {
		try {
			return Optional.of(policy.withinPath().isBlank() ? Path.of("") : testAndGetPolicyWithinPath(policy));
		} catch (SecurityException invalid) {
			return Optional.empty();
		}
	}

	/**
	 * Lists the binary names of the compiled classes of a folder.
	 *
	 * @param folder the folder
	 * @return the names
	 * @throws SecurityException if the folder cannot be listed completely
	 */
	@Nonnull
	private static List<String> compiledClassNames(@Nonnull Path folder) {
		List<String> names = new ArrayList<>();
		try (Stream<Path> files = Files.walk(folder)) {
			files.filter(file -> String.valueOf(file.getFileName()).endsWith(".class"))
					.map(file -> className(folder, file)).flatMap(Optional::stream).forEach(names::add);
		} catch (IOException | UncheckedIOException unreadable) {
			throw scanFailed(folder, unreadable);
		}
		return names;
	}

	/**
	 * Lists the binary names of the compiled classes of a JAR file, leaving out
	 * versioned copies and module and package descriptions.
	 *
	 * @param jar the JAR file
	 * @return the names
	 * @throws SecurityException if the JAR file cannot be read
	 */
	@Nonnull
	private static List<String> compiledClassNamesInJar(@Nonnull Path jar) {
		List<String> names = new ArrayList<>();
		try (JarFile file = new JarFile(jar.toFile())) {
			file.stream().map(JarEntry::getName)
					.filter(entry -> entry.endsWith(".class") && !entry.startsWith("META-INF/")
							&& !entry.endsWith("module-info.class") && !entry.endsWith("package-info.class"))
					.map(entry -> entry.substring(0, entry.length() - ".class".length()).replace('/', '.'))
					.forEach(names::add);
		} catch (IOException | IllegalStateException unreadable) {
			throw scanFailed(jar, unreadable);
		}
		return names;
	}

	/**
	 * The refusal for a test output folder whose classes cannot be read.
	 *
	 * @param folder the folder
	 * @param cause  why it cannot be read
	 * @return the refusal
	 */
	@Nonnull
	private static SecurityException scanFailed(@Nonnull Object folder, @Nonnull Exception cause) {
		return new SecurityException(localize("security.policy.scan.failed", folder), cause);
	}

	/**
	 * Returns the binary class name of a compiled class file.
	 *
	 * @param folder the root folder
	 * @param file   the class file
	 * @return the name; empty for module and package descriptions
	 */
	@Nonnull
	private static Optional<String> className(@Nonnull Path folder, @Nonnull Path file) {
		String relative = folder.relativize(file).toString().replace(file.getFileSystem().getSeparator(), ".");
		String name = relative.substring(0, relative.length() - ".class".length());
		return name.endsWith("module-info") || name.endsWith("package-info") ? Optional.empty() : Optional.of(name);
	}

	/**
	 * Returns every {@code @Policy} a compiled class, its supertypes or their
	 * methods carry, read from the class files alone.
	 *
	 * @param folder the folder being scanned, for the refusal
	 * @param pool   the class files
	 * @param name   the binary class name
	 * @return the annotations
	 * @throws SecurityException if the class or one of its supertypes cannot be
	 *                           read
	 */
	@Nonnull
	private static Collection<Policy> policiesOf(@Nonnull Path folder, @Nonnull TypePool pool, @Nonnull String name) {
		List<Policy> policies = new ArrayList<>();
		try {
			collectPolicies(pool.describe(name).resolve(), new HashSet<>(), policies);
		} catch (RuntimeException unreadable) {
			throw scanFailed(folder, unreadable);
		}
		return policies;
	}

	/**
	 * Adds the policies of a type, of its methods and of its supertypes, visiting
	 * each type once.
	 *
	 * @param type     the type
	 * @param visited  the names of the types already visited
	 * @param policies where the policies go
	 */
	private static void collectPolicies(@Nonnull TypeDescription type, @Nonnull Set<String> visited,
			@Nonnull List<Policy> policies) {
		if (!visited.add(type.getName()) || type.represents(Object.class)) {
			return;
		}
		addPolicies(type.getDeclaredAnnotations(), new HashSet<>(), policies);
		type.getDeclaredMethods()
				.forEach(method -> addPolicies(method.getDeclaredAnnotations(), new HashSet<>(), policies));
		Optional.ofNullable(type.getSuperClass())
				.ifPresent(superClass -> collectPolicies(superClass.asErasure(), visited, policies));
		type.getInterfaces().asErasures().forEach(contract -> collectPolicies(contract, visited, policies));
	}

	/**
	 * Adds every {@code @Policy} among annotations, directly or through the
	 * annotations on their types.
	 *
	 * @param annotations the annotations
	 * @param visited     the annotation types already visited
	 * @param policies    where the policies go
	 */
	private static void addPolicies(@Nonnull AnnotationList annotations, @Nonnull Set<String> visited,
			@Nonnull List<Policy> policies) {
		for (AnnotationDescription annotation : annotations) {
			TypeDescription annotationType = annotation.getAnnotationType();
			if (annotationType.represents(Policy.class)) {
				policies.add(annotation.prepare(Policy.class).load());
			} else if (visited.add(annotationType.getName()) && !annotationType.getName().startsWith("java.")) {
				addPolicies(annotationType.getDeclaredAnnotations(), visited, policies);
			}
		}
	}

	/**
	 * Returns the loader of a test class.
	 *
	 * @param testClass the test class
	 * @return its loader, else the thread's
	 */
	@Nonnull
	private static ClassLoader loaderOf(@Nonnull Class<?> testClass) {
		ClassLoader loader = testClass.getClassLoader();
		return loader != null ? loader : Thread.currentThread().getContextClassLoader();
	}
	// </editor-fold>

	/**
	 * Resets the security settings after each test method execution.
	 */
	@Override
	public void afterTestExecution(ExtensionContext extensionContext) throws Exception {
		closeSecurityOnce(extensionContext);
	}

	/**
	 * Closes the guard if nothing else did, for example when an interceptor outside
	 * this extension failed a setup method after it had returned. JUnit calls this
	 * for every test, even when {@link #afterTestExecution} was skipped.
	 */
	@Override
	public void afterEach(ExtensionContext extensionContext) throws Exception {
		closeSecurityOnce(extensionContext);
	}

	/**
	 * Resets the guard once for the given context. It also reports a failed class
	 * transformation of the instrumentation agent.
	 */
	private static void closeSecurityOnce(ExtensionContext extensionContext) {
		ExtensionContext.Store store = extensionContext.getStore(NAMESPACE);
		String stateKey = stateKey(extensionContext);
		synchronized (store) {
			LifecycleState state = store.get(stateKey, LifecycleState.class);
			if (state == null || state == LifecycleState.CLOSED) {
				return;
			}
			store.put(stateKey, LifecycleState.CLOSED);
		}
		try {
			JavaInstrumentationAgent.throwIfTransformationFailed();
		} finally {
			resetSettingsInStandardClassLoader();
			resetSettingsInBootstrapClassLoader();
			store.remove(stateKey);
		}
	}

	/**
	 * Fails closed when JUnit parallel execution is enabled, read as JUnit reads
	 * it. The policy is one setting for the whole JVM, so a test that ends could
	 * lift it while another test still runs student code.
	 */
	private static void refuseParallelExecution(ExtensionContext extensionContext) {
		if (extensionContext.getConfigurationParameter(PARALLEL_EXECUTION_ENABLED_KEY, Boolean::parseBoolean)
				.orElse(false)) {
			throw new SecurityException(localize("security.policy.parallel.execution.refused"));
		}
	}

	/**
	 * Picks the store key that matches the level of the given context.
	 */
	private static String stateKey(ExtensionContext extensionContext) {
		return extensionContext.getTestMethod().isPresent() ? POLICY_PREPARED_KEY : CLASS_POLICY_PREPARED_KEY;
	}

	// </editor-fold>

	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		prepareSecurityOnce(extensionContext);
		T result = null;
		Throwable failure = null;
		try {
			result = invocation.proceed();
		} catch (Throwable t) {
			failure = t;
		} finally {
			try {
				closeSecurityOnce(extensionContext);
			} catch (Throwable teardownFailure) {
				if (failure == null) {
					throw teardownFailure;
				}
				failure.addSuppressed(teardownFailure);
			}
		}
		if (failure != null) {
			throw failure;
		}
		return result;
	}

	public static void resetSettings(Class<?> javaTestCaseSettingsClass) {
		try {
			Method resetMethod = javaTestCaseSettingsClass.getDeclaredMethod("reset");
			resetMethod.setAccessible(true);
			resetMethod.invoke(null);
			resetMethod.setAccessible(false);
		} catch (NoSuchMethodException e) {
			throw new SecurityException(localize("security.settings.reset.method.not.found"), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.settings.reset.access.denied"), e);
		} catch (InvocationTargetException e) {
			throw new SecurityException(localize("security.settings.error.within.method"), e);
		}
	}

	/**
	 * Resets the settings in the standard (context) ClassLoader.
	 */
	public static void resetSettingsInStandardClassLoader() {
		String className = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";
		Try.call(() -> Class.forName(className, true, Thread.currentThread().getContextClassLoader()))
				.ifSuccess(JupiterSecurityExtension::resetSettings);
	}

	/**
	 * Attempts to reset the settings in the Bootstrap ClassLoader. This method
	 * silently fails if the class is not yet loaded in the Bootstrap ClassLoader,
	 * which happens before any instrumented code runs.
	 */
	public static void resetSettingsInBootstrapClassLoader() {
		try {
			// Use null as ClassLoader to load from Bootstrap ClassLoader
			// Use false to avoid class initialization
			Class<?> settingsClass = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", false,
					null);
			resetSettingsInClass(settingsClass);
		} catch (ClassNotFoundException e) {
			// Class not yet loaded in the bootstrap class loader: there is nothing to
			// reset, which is the only benign reason this can fail.
		}
	}

	static void resetSettingsInClass(Class<?> settingsClass) {
		try {
			resetSettingsWithMethod(settingsClass.getDeclaredMethod("reset"));
		} catch (NoSuchMethodException e) {
			// The class is present but its reset failed. Fail closed rather than let the
			// next test inherit stale security settings, matching resetSettings for the
			// standard class loader.
			throw new SecurityException(localize("security.settings.reset.method.not.found"), e);
		}
	}

	static void resetSettingsWithMethod(Method resetMethod) {
		try {
			resetMethod.invoke(null);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.settings.reset.access.denied"), e);
		} catch (InvocationTargetException e) {
			throw new SecurityException(localize("security.settings.error.within.method"), e);
		}
	}

	public static Path testAndGetPolicyValue(Policy policyAnnotation) {
		String policyValue = policyAnnotation.value();
		if (policyValue.isBlank()) {
			throw new SecurityException(localize("security.policy.reader.path.blank"));
		}
		try {
			Path policyPath = Path.of(policyValue);
			if (!policyPath.toFile().exists()) {
				throw new SecurityException(localize("security.policy.reader.path.not.exists", policyPath));
			}
			return policyPath;
		} catch (InvalidPathException e) {
			throw new SecurityException(localize("security.policy.reader.path.invalid", policyValue));
		}
	}

	public static Path testAndGetPolicyWithinPath(Policy policyAnnotation) {
		String policyValue = policyAnnotation.withinPath();
		try {
			Path policyWithinPath = Path.of(policyValue);
			if (!policyWithinPath.startsWith("classes") && !policyWithinPath.startsWith("test-classes")) {
				throw new SecurityException(localize("security.policy.within.path.wrong.bytecode.path", policyValue));
			}
			return policyWithinPath;
		} catch (InvalidPathException e) {
			throw new SecurityException(localize("security.policy.within.path.invalid", policyValue));
		}
	}
}
