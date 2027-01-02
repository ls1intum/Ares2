package de.tum.cit.ase.ares.api.securitytest.java.creator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJUnobservableAccessCheck;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJWeavingCheck;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;
import de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.PhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ExemptedClassNests;
import de.tum.cit.ase.ares.api.policy.policySubComponents.JavaNameRules;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.securitytest.ReservedPackageGuard;
import de.tum.cit.ase.ares.api.securitytest.java.OutputFolderCheck;

/**
 * Creates security test cases for Java projects based on security policies.
 * <p>
 * Description: This class is responsible for generating architecture and
 * aspect-oriented programming (AOP) test cases based on the provided security
 * policies. It extracts necessary information from the project, prepares
 * allowed packages and classes, and creates both fixed and variable test cases.
 * <p>
 * Design Rationale: The JavaCreator follows the Creator design pattern to
 * encapsulate the complex process of generating security test cases. It
 * separates the creation logic from the execution and writing logic, adhering
 * to the Single Responsibility Principle.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class JavaCreator implements Creator {

	/** The endings of source code of Java and other languages for the JVM. */
	private static final Set<String> SOURCE_CODE_ENDINGS = Set.of(".java", ".aj", ".kt", ".kts", ".groovy", ".gvy",
			".gy", ".gsh", ".scala", ".sc", ".clj", ".cljc", ".xtend");

	/**
	 * The supervised scope of the run in progress, and whether Ares derived it.
	 * <p>
	 * Held here rather than threaded through the three test-case builders, which
	 * would gain two parameters apiece for a value none of them reasons about. A
	 * creator is built per director and {@code createTestCases} is called once on
	 * it, so this is state for one run rather than shared state.
	 */
	private String supervisedPackage;

	/** Whether {@link #supervisedPackage} was derived rather than pinned. */
	private boolean supervisedScopeWasDerived;

	/**
	 * The exempted classes of the run in progress: the essential and test classes
	 * plus the classes their own compiled files list as declared inside them.
	 */
	private List<String> exemptedClassNames = List.of();

	/**
	 * The part of {@link #exemptedClassNames} that comes from the test classes,
	 * whose names a student could otherwise reuse in the supervised package.
	 */
	private List<String> testExemptedClassNames = List.of();

	/**
	 * The test classes of the run in progress, as declared or scanned. The
	 * supervised code may not depend on them or on classes named like ones nested
	 * in them.
	 */
	private Set<String> testClassNames = Set.of();

	/**
	 * The folder the supervised classes were read from, named when it held none.
	 */
	private String supervisedClassPath = "";

	/** Whether the classes the architecture rules analyse include any at all. */
	private boolean supervisedClassesFound;

	/**
	 * The classes read from the supervised class path, kept so that the AspectJ
	 * weaving check looks at the same classes; {@code null} until test cases are
	 * created.
	 */
	@Nullable
	private JavaClasses importedSupervisedClasses;

	/**
	 * The part of the project the supervised class path was resolved from;
	 * {@code null} until test cases are created.
	 */
	@Nullable
	private Path analysisScope;

	/** The classes the architecture rules analyse; {@code null} until created. */
	@Nullable
	private JavaClasses analysedClasses;

	/**
	 * The areas the policy grants nothing in, whose static rule refuses every
	 * listed method; filled while test cases are created.
	 */
	@Nonnull
	private Set<JavaAOPTestCaseSupported> areasRefusedStatically = EnumSet.noneOf(JavaAOPTestCaseSupported.class);
	private final BuildToolConfiguration buildConfiguration;

	public JavaCreator() {
		this.buildConfiguration = null;
	}

	public JavaCreator(@Nonnull BuildToolConfiguration buildConfiguration) {
		this.buildConfiguration = java.util.Objects.requireNonNull(buildConfiguration,
				"buildConfiguration must not be null");
	}

	/**
	 * Returns the creator bound to the build configuration found for this run. A
	 * framework-default creator is rebuilt; a subclass is kept only if it holds an
	 * equal configuration, as an unbound one would look at another project. An
	 * override must return an instance bound to the given configuration.
	 *
	 * @since 2.1.0
	 * @author Markus Paulsen
	 * @param buildConfiguration the discovered configuration; not null.
	 * @return the bound creator.
	 * @throws IllegalStateException if a subclass holds no or another
	 *                               configuration.
	 */
	@Nonnull
	public JavaCreator withBuildConfiguration(@Nonnull BuildToolConfiguration buildConfiguration) {
		java.util.Objects.requireNonNull(buildConfiguration, "buildConfiguration must not be null");
		if (getClass() == JavaCreator.class) {
			return new JavaCreator(buildConfiguration);
		}
		if (!buildConfiguration.equals(this.buildConfiguration)) {
			throw new IllegalStateException(
					Messages.localized("security.policy.collaborator.unbound", getClass().getName()));
		}
		return this;
	}

	// Within-run memoisation of the resolved classpath, imported JavaClasses and
	// call
	// graph, shared across the test cases built by a single createTestCases call.
	// This
	// is intentionally an INSTANCE field, not static: a JavaCreator lives for
	// exactly
	// one factory build, so the cache cannot leak across runs or serve one run's
	// analysis (compiled classes / call graph) to a later run in a long-lived JVM.
	// The
	// only cross-process sharing that must survive forks is handled separately by
	// the
	// disk-backed WALA outcome cache, which is keyed by a per-package fingerprint.
	private final Map<String, Object> cache = new ConcurrentHashMap<>();

	// <editor-fold desc="Helper methods">

	// TODO Markus: Move to a better place

	/**
	 * Caches the result of a supplier to avoid recomputation based on a classPath
	 * key.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param classPath the classPath key to use for caching; must not be null
	 * @param supplier  the supplier to cache the result for; must not be null
	 * @param <T>       the type of the result
	 * @return a supplier that returns the cached result; never null
	 */
	@SuppressWarnings("unchecked")
	public <T> Supplier<T> cacheResult(@Nonnull String classPath, @Nonnull Supplier<T> supplier) {
		return () -> (T) cache.computeIfAbsent(classPath, k -> supplier.get());
	}

	/**
	 * Prepares the packages the supervised code may import beyond its own.
	 * <p>
	 * Ares's essential packages and the policy's grants, each with the packages
	 * below it. The own packages are added when the rule runs; a test class does
	 * not grant its package.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param essentialPackages the essential packages
	 * @param resourceAccesses  the policy's resource accesses
	 * @return the permitted packages
	 */
	@Nonnull
	private static Set<PackagePermission> prepareAllowedPackages(@Nonnull List<String> essentialPackages,
			@Nonnull ResourceAccesses resourceAccesses) {
		return Stream
				.concat(essentialPackages.stream().filter(p -> p != null && !p.isBlank()).map(
						JavaCreator::validatedEssentialPackage), resourceAccesses.regardingPackageImports().stream())
				.collect(Collectors.toSet());
	}

	/**
	 * Checks that an essential package is a valid Java package and wraps it in a
	 * {@link PackagePermission}.
	 * <p>
	 * The permission record only refuses null, so an invalid essential package
	 * aborts test-case creation here.
	 *
	 * @param packageName the essential package
	 * @return its permission
	 * @throws IllegalArgumentException when the name is not a valid Java package
	 */
	@Nonnull
	private static PackagePermission validatedEssentialPackage(@Nonnull String packageName) {
		JavaNameRules.INSTANCE.requirePackage("allowed package", packageName);
		return new PackagePermission(packageName);
	}

	/**
	 * Returns the given class names without null or blank entries, each checked to
	 * be a valid Java class name. {@link ClassPermission} only refuses null or
	 * blank names, so the Java check happens here, before nested classes are added.
	 *
	 * @param classNames the class names; must not be null
	 * @return the usable names
	 * @throws IllegalArgumentException if a name is not a valid Java class name
	 */
	@Nonnull
	private static List<String> usableClassNames(@Nonnull List<String> classNames) {
		return classNames.stream().filter(java.util.Objects::nonNull).filter(className -> !className.isBlank())
				.map(JavaCreator::validatedClassName).toList();
	}

	/**
	 * Returns a class name after checking that it is a valid Java class name.
	 *
	 * @param className the class name
	 * @return the same name
	 * @throws IllegalArgumentException if it is not a valid Java class name
	 */
	@Nonnull
	private static String validatedClassName(@Nonnull String className) {
		JavaNameRules.INSTANCE.requireClassPath("className", className);
		return className;
	}

	/**
	 * Returns the compiled test classes' root, which only the instructor's build
	 * writes to.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @return the test output root
	 */
	@Nonnull
	private Path testOutputRoot(@Nonnull BuildMode buildMode) {
		if (buildConfiguration != null) {
			return buildConfiguration.testOutputRoot();
		}
		return Path.of(buildMode.getTestBuildDirectory()).toAbsolutePath();
	}

	/**
	 * Returns the complete compiled production root, independent of any narrower
	 * analysis path.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @return the production output root
	 */
	@Nonnull
	private Path productionOutputRoot(@Nonnull BuildMode buildMode) {
		if (buildConfiguration != null) {
			return buildConfiguration.productionOutputRoot();
		}
		return Path.of(buildMode.getBuildDirectory()).toAbsolutePath();
	}

	/**
	 * Tells, read afresh, whether the test cases still come from the same folder,
	 * build configuration, supervised classes and exempted test classes. The
	 * analysed classes compare by identity, which means that no class file in the
	 * folder changed, as their import is shared only while none does.
	 *
	 * @param architectureMode the architecture mode of the test cases
	 * @return whether the test cases still describe the project
	 */
	public boolean createdFromUnchangedInput(@Nonnull ArchitectureMode architectureMode) {
		return buildConfiguration != null && analysedClasses != null && importedSupervisedClasses != null
				&& analysisScope != null
				&& supervisedClassPath.equals(buildConfiguration.classpath(analysisScope, supervisedPackage))
				&& buildConfiguration.equals(de.tum.cit.ase.ares.api.util.ProjectSourcesFinder
						.discover(buildConfiguration.projectRoot(), buildConfiguration.buildMode()))
				&& architectureMode.getJavaClasses(supervisedClassPath) == analysedClasses
				&& Set.copyOf(ExemptedClassNests.expandFromTestOutput(usableClassNames(List.copyOf(testClassNames)),
						buildConfiguration.testOutputRoot())).equals(Set.copyOf(testExemptedClassNames));
	}

	/**
	 * Imports the supervised classes again for a later phase that reuses these test
	 * cases, and refuses any of them whose package Ares reserves, as a fresh
	 * preparation does. The weaving check then reads these classes.
	 *
	 * @throws SecurityException if a supervised class lies in a reserved package
	 */
	public void requireNoReservedSupervisedClass() {
		JavaClasses supervisedClasses = new ClassFileImporter().importPath(Path.of(supervisedClassPath));
		ReservedPackageGuard.validateClassNames(supervisedClasses.stream().map(JavaClass::getName).toList());
		this.importedSupervisedClasses = supervisedClasses;
	}

	/**
	 * Returns the classes the architecture rules analyse.
	 *
	 * @return the analysed classes, or {@code null} before test cases are created
	 */
	@Nullable
	public JavaClasses analysedClasses() {
		return analysedClasses;
	}

	/**
	 * Returns the exempted class names worked out by {@link #createTestCases}.
	 *
	 * @return the exempted names, exact matches only
	 */
	@Nonnull
	public List<String> exemptedClassNames() {
		return exemptedClassNames;
	}

	/**
	 * Refuses a compiled production class named like an exempted test class or one
	 * of its nest members within the supervised scope. Essential classes are left
	 * out: they lie in namespaces a student cannot define classes in, which the JVM
	 * and the reserved-package boundary enforce. A missing output passes only if
	 * there was nothing to compile and no other output holds a class. Run before
	 * arming.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @throws SecurityException if such a class exists or the output is unreadable
	 */
	public void requireNoProductionClassNamedLikeAnExemptedOne(@Nonnull BuildMode buildMode) {
		if (Files.notExists(productionOutputRoot(buildMode), LinkOption.NOFOLLOW_LINKS) && nothingToSupervise()) {
			return;
		}
		ExemptedClassNests.requireNoProductionClassNamedLikeAnExemptedOne(productionOutputRoot(buildMode),
				supervisedPackage, testExemptedClassNames);
	}

	/**
	 * Tells whether the student has submitted nothing at all: no analysed class, a
	 * scope inside the production output, no source file, and no class in any other
	 * output. The architecture rules then have nothing to judge. Any other empty
	 * scope may be a wrong one and stays for the rules to refuse. Run after
	 * {@link #requireSupervisedClasses}.
	 *
	 * @return whether the submission is known to be empty
	 */
	public boolean submissionIsKnownToBeEmpty() {
		return !supervisedClassesFound && nothingToSupervise() && Path.of(supervisedClassPath).toAbsolutePath()
				.normalize().startsWith(buildConfiguration.productionOutputRoot().normalize());
	}

	/**
	 * Tells whether Gradle itself reported the folders, no production source folder
	 * holds source code and no output a class. Gradle then creates no output
	 * folder. Without a valid report, and with Maven, Ares cannot know every
	 * output, so there may be something to supervise.
	 *
	 * @return whether there is certainly no code of the student
	 */
	private boolean nothingToSupervise() {
		return buildConfiguration != null && buildConfiguration.reportedByGradle()
				&& buildConfiguration.productionRootsComplete()
				&& buildConfiguration.productionSourceRoots().stream().noneMatch(JavaCreator::mayHoldSource)
				&& SupervisedScopeCheck.everyProductionOutputIsEmpty(buildConfiguration.productionOutputRoot());
	}

	/**
	 * Tells whether a source folder holds source code of Java or another language.
	 * Other files, such as a {@code README.md}, are not compiled. A link, or a
	 * folder Ares cannot read, counts as holding some.
	 *
	 * @param sourceRoot the source folder
	 * @return whether something in it may be compiled
	 */
	private static boolean mayHoldSource(@Nonnull Path sourceRoot) {
		if (Files.notExists(sourceRoot, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		try (Stream<Path> files = Files.walk(sourceRoot)) {
			return files.filter(file -> !Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS))
					.anyMatch(file -> Files.isSymbolicLink(file) || isSourceCode(file));
		} catch (IOException | UncheckedIOException unreadable) {
			return true;
		}
	}

	/**
	 * Tells by its ending whether a file is source code of a language for the JVM.
	 * A {@code package-info.java} only describes a package, and javac writes no
	 * class for it. A class declared in one still counts, as it lies in an output.
	 *
	 * @param file the file
	 * @return whether a compiler may read it
	 */
	private static boolean isSourceCode(@Nonnull Path file) {
		String name = String.valueOf(file.getFileName());
		return !"package-info.java".equals(name)
				&& SOURCE_CODE_ENDINGS.stream().anyMatch(name.toLowerCase(Locale.ROOT)::endsWith);
	}

	/**
	 * Refuses a run whose tests take classes from a folder Ares does not read, see
	 * {@link OutputFolderCheck}. A creator without a discovered build, or for a
	 * project other than the folder the JVM runs in, passes, as the class path then
	 * says nothing about that project. Run before arming, not while writing test
	 * cases.
	 *
	 * @throws SecurityException naming the unknown folder
	 */
	public void requireKnownOutputFolders() {
		if (buildConfiguration != null
				&& buildConfiguration.projectRoot().equals(BuildToolConfiguration.canonicalise(Path.of("")))) {
			OutputFolderCheck.requireKnownFolders(buildConfiguration.productionOutputRoot(),
					buildConfiguration.testOutputRoot());
		}
	}

	/**
	 * Refuses a run whose architecture rules analyse no class while the outputs
	 * checked hold some, as after a withinPath resolved to a missing folder on
	 * Windows. Nothing compiled yet is an exercise still to be filled and passes.
	 * Run before arming, not while writing test cases.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @throws SecurityException if the scope missed the compiled classes
	 */
	public void requireSupervisedClasses(@Nonnull BuildMode buildMode) {
		if (supervisedClassesFound) {
			return;
		}
		for (Path outputRoot : outputRootsToCheck(buildMode)) {
			if (holdsCompiledClass(outputRoot)) {
				throw new SecurityException(Messages.localized("security.policy.supervised.classes.missing",
						supervisedClassPath, outputRoot));
			}
		}
	}

	/**
	 * Refuses a run whose analysed folder holds a class outside the supervised
	 * package or, unless the policy names that folder, leaves a production class
	 * out, see {@link SupervisedScopeCheck}. A creator that has read no classes yet
	 * passes. Run before arming.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @throws SecurityException if the scope and the package do not match
	 */
	public void requireScopeToMatchSupervisedPackage(@Nonnull BuildMode buildMode) {
		if (importedSupervisedClasses == null || supervisedPackage == null) {
			return;
		}
		SupervisedScopeCheck.requireScopeToMatchPackage(
				importedSupervisedClasses.stream().map(JavaClass::getName).toList(), Path.of(supervisedClassPath),
				productionOutputRoot(buildMode), supervisedPackage, exemptedClassNames, scopeWasNamed());
	}

	/**
	 * Whether the policy names the folder to analyse. White space alone names none,
	 * so such a value never lifts the check.
	 *
	 * @return whether a withinPath was given
	 */
	private boolean scopeWasNamed() {
		return analysisScope != null && !analysisScope.toString().isBlank();
	}

	/**
	 * Refuses supervised code that supplies its own address resolver, a
	 * {@code java.net.spi.InetAddressResolverProvider} or resolver. The JDK would
	 * then ask the student which address a host name stands for, and the network
	 * checks compare names and addresses by that answer.
	 *
	 * @throws SecurityException naming the resolving class
	 */
	public void requireNoAddressResolver() {
		if (importedSupervisedClasses == null) {
			return;
		}
		for (JavaClass javaClass : importedSupervisedClasses) {
			if (!exemptedClassNames.contains(javaClass.getName())
					&& (javaClass.isAssignableTo("java.net.spi.InetAddressResolverProvider")
							|| javaClass.isAssignableTo("java.net.spi.InetAddressResolver"))) {
				throw new SecurityException(
						Messages.localized("security.network.address.resolver", javaClass.getName()));
			}
		}
	}

	/**
	 * Refuses an AspectJ run whose supervised classes were not woven with the Ares
	 * aspects, as instrumentation refuses a run without its agent. Other modes need
	 * no weaving and pass, and so does a creator that has read no classes yet. Run
	 * before arming.
	 *
	 * @param aopMode the selected runtime enforcement
	 * @throws SecurityException if a supervised class lacks the Ares aspects
	 */
	public void requireWovenSupervisedClasses(@Nonnull AOPMode aopMode) {
		if (aopMode != AOPMode.ASPECTJ || importedSupervisedClasses == null) {
			return;
		}
		JavaAspectJWeavingCheck.requireWoven(importedSupervisedClasses, exemptedClassNames);
	}

	/**
	 * Refuses an AspectJ run in which supervised code reaches a checked method in a
	 * way AspectJ cannot see: a method reference, a call through {@code super}, or
	 * a constructor reached through {@code super(...)}. What the static rule of an
	 * area refuses itself is left to it.
	 *
	 * @param aopMode the selected runtime enforcement
	 * @throws SecurityException naming the class and the method it reaches
	 */
	public void requireObservableUnderAspectJ(@Nonnull AOPMode aopMode) {
		if (aopMode != AOPMode.ASPECTJ || importedSupervisedClasses == null) {
			return;
		}
		JavaAspectJUnobservableAccessCheck.requireObservable(importedSupervisedClasses, exemptedClassNames,
				areasRefusedStatically.stream().map(JavaCreator::methodListOf)
						.flatMap(list -> ForbiddenMethodMatcher.effectiveMethods(list).stream())
						.collect(Collectors.toUnmodifiableSet()));
	}

	/**
	 * Chooses the supervised classes to load before the first test: all of them
	 * under instrumentation if the agent can prepare them, otherwise none, as an
	 * unused broken class must not fail the other tests. Run before arming, since
	 * it reads class files.
	 *
	 * @param aopMode the selected runtime enforcement
	 * @return the names of the classes to load, possibly none
	 */
	@Nonnull
	public List<String> supervisedClassesToLoad(@Nonnull AOPMode aopMode) {
		if (aopMode != AOPMode.INSTRUMENTATION || importedSupervisedClasses == null) {
			return List.of();
		}
		List<String> classNames = importedSupervisedClasses.stream().map(JavaClass::getName)
				.filter(name -> !exemptedClassNames.contains(name)).toList();
		return PreparableClasses.areAllPreparable(classNames, JavaCreator.class.getClassLoader()) ? classNames
				: List.of();
	}

	/**
	 * Loads supervised classes, so the agent prepares them now and not within the
	 * time limit of the test that uses them first. They are not initialised, so no
	 * supervised code runs. Run after arming, as a class loaded before the agent
	 * watches its package would miss a part of its checks.
	 *
	 * @param classNames the classes {@link #supervisedClassesToLoad} chose
	 */
	public void loadSupervisedClasses(@Nonnull List<String> classNames) {
		classNames.forEach(JavaCreator::loadWithoutInitialising);
	}

	/**
	 * Loads a class with the class loader of Ares, which is that of the tests, and
	 * never with one supervised code could have set. A class that cannot be loaded
	 * is left out, as only a test that uses it needs it, and that test sees the
	 * error.
	 *
	 * @param className the name of the class
	 */
	private static void loadWithoutInitialising(@Nonnull String className) {
		try {
			Class.forName(className, false, JavaCreator.class.getClassLoader());
		} catch (ClassNotFoundException | RuntimeException | LinkageError unusable) {
			return;
		}
	}

	/**
	 * Returns the list of methods the static rule of an area refuses.
	 *
	 * @param area the area
	 * @return the path of its method list
	 */
	@Nonnull
	private static Path methodListOf(@Nonnull JavaAOPTestCaseSupported area) {
		return switch (area) {
		case FILESYSTEM_INTERACTION -> FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS;
		case NETWORK_CONNECTION -> FileHandlerConstants.ARCHUNIT_NETWORK_METHODS;
		case COMMAND_EXECUTION -> FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS;
		case THREAD_CREATION -> FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS;
		};
	}

	/**
	 * The outputs an empty scope is measured against: always the production output,
	 * and the test output too when the scope lies in it. A production scope never
	 * looks at the test output, which holds the instructor's tests even while the
	 * student has written nothing.
	 *
	 * @param buildMode the build mode used when no configuration was discovered
	 * @return the output roots to look in
	 */
	private List<Path> outputRootsToCheck(@Nonnull BuildMode buildMode) {
		Path productionRoot = productionOutputRoot(buildMode);
		Path testRoot = testOutputRoot(buildMode).normalize();
		if (Path.of(supervisedClassPath).toAbsolutePath().normalize().startsWith(testRoot)) {
			return List.of(productionRoot, testRoot);
		}
		return List.of(productionRoot);
	}

	/**
	 * Whether a folder holds a compiled class other than a package or module
	 * descriptor. A folder Ares cannot read counts as holding one, so that not
	 * knowing leads to a refusal rather than to trust.
	 *
	 * @param outputRoot the folder to look in
	 * @return whether a compiled class lies below it
	 */
	private static boolean holdsCompiledClass(@Nonnull Path outputRoot) {
		if (!Files.exists(outputRoot)) {
			return false;
		}
		try (Stream<Path> files = Files.walk(outputRoot)) {
			return files.filter(Files::isRegularFile).map(file -> String.valueOf(file.getFileName()))
					.anyMatch(name -> name.endsWith(".class") && !"module-info.class".equals(name)
							&& !"package-info.class".equals(name));
		} catch (IOException | UncheckedIOException unreadable) {
			return true;
		}
	}

	/**
	 * Creates a JavaArchitectureTestCase with the given parameters.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param supported         the supported architecture test case type; must not
	 *                          be null
	 * @param classes           the Java classes to analyse; must not be null
	 * @param callGraphSupplier the call graph supplier to use; must not be null
	 * @param allowedPackages   the set of allowed package permissions; must not be
	 *                          null
	 * @param allowedClasses    the set of allowed class names; must not be null
	 * @return a new JavaArchitectureTestCase; never null
	 */
	@Nonnull
	private JavaArchitectureTestCase createArchitectureTestCase(@Nonnull JavaArchitectureTestCaseSupported supported,
			@Nonnull JavaClasses classes, @Nonnull Supplier<CallGraph> callGraphSupplier,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull Set<ClassPermission> allowedClasses) {
		return JavaArchitectureTestCase.builder().supervisedPackage(supervisedPackage)
				.supervisedScopeWasDerived(supervisedScopeWasDerived)
				// The architecture test case checks for the following aspect
				.javaArchitectureTestCaseSupported(supported)
				// The architecture test cases are built over the following classes
				.javaClasses(classes)
				// The architecture test cases are built over the following call graph
				.callGraphSupplier(callGraphSupplier)
				// The following packages are allowed
				.allowedPackages(allowedPackages)
				// The following classes are exempt (essential + test infrastructure)
				.allowedClasses(allowedClasses).testClassNames(testClassNames)
				// Build the architecture test case
				.build();
	}

	/**
	 * Maps an AOP test-case category to its architecture counterpart with an
	 * exhaustive switch, so a future enum divergence is caught at compile time
	 * rather than as a runtime {@link IllegalArgumentException}.
	 *
	 * @param supported the supported AOP test-case category; must not be null
	 * @return the corresponding architecture test-case category; never null
	 */
	@Nonnull
	private static JavaArchitectureTestCaseSupported architectureCounterpartOf(
			@Nonnull JavaAOPTestCaseSupported supported) {
		return switch (supported) {
		case FILESYSTEM_INTERACTION -> JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION;
		case NETWORK_CONNECTION -> JavaArchitectureTestCaseSupported.NETWORK_CONNECTION;
		case COMMAND_EXECUTION -> JavaArchitectureTestCaseSupported.COMMAND_EXECUTION;
		case THREAD_CREATION -> JavaArchitectureTestCaseSupported.THREAD_CREATION;
		};
	}

	/**
	 * Creates a JavaAOPTestCase with the given parameters.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param resourceAccesses          the resource accesses permitted by the
	 *                                  security policy; must not be null
	 * @param javaArchitectureTestCases the list of architecture test cases to
	 *                                  populate; must not be null
	 * @param supported                 the supported AOP test case type; must not
	 *                                  be null
	 * @param classes                   the Java classes to analyse; must not be
	 *                                  null
	 * @param callGraphSupplier         the call graph supplier to use; must not be
	 *                                  null
	 * @param allowedPackages           the set of allowed package permissions; must
	 *                                  not be null
	 * @param allowedClasses            the set of allowed class names; must not be
	 *                                  null
	 * @return a new JavaAOPTestCase; never null
	 */
	@Nonnull
	private JavaAOPTestCase createAOPTestCase(@Nonnull ResourceAccesses resourceAccesses,
			@Nonnull List<ArchitectureTestCase> javaArchitectureTestCases, @Nonnull JavaAOPTestCaseSupported supported,
			@Nonnull JavaClasses classes, @Nonnull Supplier<CallGraph> callGraphSupplier,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull Set<ClassPermission> allowedClasses) {
		// Switch on the enum constant rather than indexing by ordinal(): the latter
		// silently pairs the wrong supplier with the aspect if the enum is ever
		// reordered.
		@Nonnull
		Supplier<List<?>> resourceAccessSupplier = switch (supported) {
		case FILESYSTEM_INTERACTION -> resourceAccesses::regardingFileSystemInteractions;
		case NETWORK_CONNECTION -> resourceAccesses::everyNetworkPermission;
		case COMMAND_EXECUTION -> resourceAccesses::regardingCommandExecutions;
		case THREAD_CREATION -> resourceAccesses::regardingThreadCreations;
		};
		if (resourceAccessSupplier.get().isEmpty()) {
			areasRefusedStatically.add(supported);
			javaArchitectureTestCases.add(JavaArchitectureTestCase.builder().supervisedPackage(supervisedPackage)
					.supervisedScopeWasDerived(supervisedScopeWasDerived)
					// The architecture test case checks for the following aspect. Map the AOP
					// category to its architecture counterpart with an exhaustive switch rather
					// than valueOf(name()): a future divergence of the two enums then becomes a
					// compile error instead of a runtime IllegalArgumentException.
					.javaArchitectureTestCaseSupported(architectureCounterpartOf(supported))
					// The architecture test cases are built over the following classes
					.javaClasses(classes)
					// The architecture test cases are built over the following call graph
					.callGraphSupplier(callGraphSupplier)
					// The following packages are allowed
					.allowedPackages(allowedPackages)
					// The following classes are exempt (essential + test infrastructure)
					.allowedClasses(allowedClasses).testClassNames(testClassNames)
					// Build the architecture test case
					.build());
		}
		return JavaAOPTestCase.builder()
				// The AOP test case checks for the following aspect
				.javaAOPTestCaseSupported(supported)
				// The AOP test cases are built over the following resources
				.resourceAccessSupplier(resourceAccessSupplier)
				// The following classes are allowed
				.allowedClasses(allowedClasses)
				// Build the AOP test case
				.build();
	}

	private PhobosTestCase createPhobosTestCase(ResourceAccesses resourceAccesses,
			JavaPhobosTestCaseSupported supported) {
		// Switch on the enum constant rather than indexing by ordinal() so a reordering
		// of the enum cannot silently pair the wrong supplier with the aspect.
		@Nonnull
		Supplier<List<?>> resourceAccessSupplier = switch (supported) {
		case FILESYSTEM_INTERACTION -> resourceAccesses::regardingFileSystemInteractions;
		case NETWORK_CONNECTION -> resourceAccesses::everyNetworkPermission;
		case TIMEOUT -> resourceAccesses::regardingTimeouts;
		};

		return JavaPhobosTestCase.builder().javaPhobosTestCaseSupported(supported)
				.resourceAccessSupplier(resourceAccessSupplier).build();
	}

	/**
	 * Adds priority architecture test cases that must be checked before variable
	 * (dynamic) domains. These represent domain-specific checks (e.g., native code,
	 * agent attach) whose APIs overlap with broader domains like FILESYSTEM or
	 * REFLECTION. By running them first, the more specific domain fires before the
	 * broader one.
	 *
	 * @since 2.0.1
	 * @param javaArchitectureTestCases the list to populate with architecture test
	 *                                  cases; must not be null
	 * @param classes                   the Java classes to analyse; must not be
	 *                                  null
	 * @param callGraph                 the call graph to analyse; must not be null
	 * @param allowedPackages           the set of allowed package permissions; must
	 *                                  not be null
	 * @param allowedClasses            the set of allowed class names; must not be
	 *                                  null
	 */
	private void addPriorityTestCases(@Nonnull List<ArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull JavaClasses classes, @Nonnull Supplier<CallGraph> callGraphSupplier,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull Set<ClassPermission> allowedClasses) {
		javaArchitectureTestCases.addAll(JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority().stream()
				.map(priorityCase -> createArchitectureTestCase((JavaArchitectureTestCaseSupported) priorityCase,
						classes, callGraphSupplier, allowedPackages, allowedClasses))
				.toList());
	}

	/**
	 * Adds fixed architecture test cases that are always required.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param javaArchitectureTestCases the list to populate with architecture test
	 *                                  cases; must not be null
	 * @param classes                   the Java classes to analyse; must not be
	 *                                  null
	 * @param callGraph                 the call graph to analyse; must not be null
	 * @param allowedPackages           the set of allowed package permissions; must
	 *                                  not be null
	 * @param allowedClasses            the set of allowed class names; must not be
	 *                                  null
	 */
	private void addFixedTestCases(@Nonnull List<ArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull JavaClasses classes, @Nonnull Supplier<CallGraph> callGraphSupplier,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull Set<ClassPermission> allowedClasses) {
		javaArchitectureTestCases.addAll(JavaArchitectureTestCaseSupported
				// The choice of using TERMINATE_JVM was taken randomly for getting an instance
				// of JavaArchitectureTestCaseSupported (otherwise we cannot operate over an
				// interface)
				.TERMINATE_JVM.getStatic().stream()
						.map(fixedCase -> createArchitectureTestCase((JavaArchitectureTestCaseSupported) fixedCase,
								classes, callGraphSupplier, allowedPackages, allowedClasses))
						.toList());
	}

	/**
	 * Adds variable architecture test cases that are generated based on the
	 * security policy.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param resourceAccesses          the resource accesses permitted by the
	 *                                  security policy; must not be null
	 * @param javaArchitectureTestCases the list to populate with architecture test
	 *                                  cases; must not be null
	 * @param javaAOPTestCases          the list to populate with AOP test cases;
	 *                                  must not be null
	 * @param classes                   the Java classes to analyse; must not be
	 *                                  null
	 * @param callGraph                 the call graph to analyse; must not be null
	 * @param allowedPackages           the set of allowed package permissions; must
	 *                                  not be null
	 * @param allowedClasses            the set of allowed class names; must not be
	 *                                  null
	 */
	private void addVariableTestCases(@Nonnull List<ArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<AOPTestCase> javaAOPTestCases, @Nonnull List<PhobosTestCase> javaPhobosTestCases,
			@Nonnull JavaClasses classes, @Nonnull Supplier<CallGraph> callGraphSupplier,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull Set<ClassPermission> allowedClasses,
			@Nonnull ResourceAccesses resourceAccesses) {
		areasRefusedStatically = EnumSet.noneOf(JavaAOPTestCaseSupported.class);
		javaAOPTestCases.addAll(JavaAOPTestCaseSupported
				// The choice of using FILESYSTEM_INTERACTION was taken randomly for getting an
				// instance of JavaAOPTestCaseSupported (otherwise we cannot operate over an
				// interface)
				.FILESYSTEM_INTERACTION
						.getDynamic().stream()
						.map(variableCase -> createAOPTestCase(resourceAccesses, javaArchitectureTestCases,
								(JavaAOPTestCaseSupported) variableCase, classes, callGraphSupplier, allowedPackages,
								allowedClasses))
						.toList());

		javaPhobosTestCases.addAll(JavaPhobosTestCaseSupported
				// The choice of using FILESYSTEM_INTERACTION was taken randomly for getting an
				// instance of JavaPhobosTestCaseSupported (otherwise we cannot operate over an
				// interface)
				.FILESYSTEM_INTERACTION.getPhobosTestCases().stream()
						.map(variableCase -> createPhobosTestCase(resourceAccesses,
								(JavaPhobosTestCaseSupported) variableCase))
						.toList());
	}

	// </editor-fold>

	// <editor-fold desc="Create security test cases methods">

	/**
	 * Creates the security test cases based on the security policy.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param buildMode              the Java build mode to use; must not be null
	 * @param architectureMode       the Java architecture mode to use; must not be
	 *                               null
	 * @param aopMode                the Java AOP mode to use; must not be null
	 * @param essentialPackages      the list of essential packages; must not be
	 *                               null
	 * @param essentialClasses       the list of essential classes; must not be null
	 * @param testClasses            the list of test classes; must not be null
	 * @param packageName            the name of the package containing the main
	 *                               class; must not be null
	 * @param mainClassInPackageName the name of the main class; must not be null
	 * @param architectureTestCases  the list to populate with architecture test
	 *                               cases; must not be null
	 * @param aopTestCases           the list to populate with AOP test cases; must
	 *                               not be null
	 * @param resourceAccesses       the resource accesses permitted by the security
	 *                               policy; must not be null
	 * @param projectPath            the path to the project; must not be null
	 */
	public void createTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<ArchitectureTestCase> architectureTestCases, @Nonnull List<AOPTestCase> aopTestCases,
			@Nonnull List<PhobosTestCase> phobosTestCases, @Nonnull ResourceAccesses resourceAccesses,
			@Nonnull Path projectPath) {
		// The released overload is the abstract one, so an implementation that
		// predates the scope parameter is still complete. This one supplies it,
		// reporting the scope as derived: of the two readings that is the strict one,
		// since a derived scope is checked against the whole compiled output before
		// enforcement, so a caller that could not say can only ever get more
		// verification than it asked for.
		createTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses, testClasses,
				packageName, mainClassInPackageName, architectureTestCases, aopTestCases, phobosTestCases,
				resourceAccesses, projectPath, true);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Also works out the exempted class names, the essential and test classes plus
	 * the classes their own compiled files list as declared inside them, for
	 * {@link #exemptedClassNames()}.
	 */
	@Override
	public void createTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<ArchitectureTestCase> architectureTestCases, @Nonnull List<AOPTestCase> aopTestCases,
			@Nonnull List<PhobosTestCase> phobosTestCases, @Nonnull ResourceAccesses resourceAccesses,
			@Nonnull Path projectPath, boolean supervisedScopeWasDerived) {
		// <editor-fold desc="Extraction">
		@Nonnull
		String classPath = cacheResult(projectPath + "_" + packageName + "_classPath",
				() -> buildConfiguration == null ? buildMode.getClasspath(projectPath, packageName)
						: buildConfiguration.classpath(projectPath, packageName)).get();
		// Reserved-package guard (#2, point iii): import the supervised classpath
		// WITHOUT the framework exclusion that getJavaClasses applies, and reject any
		// compiled class whose declared package is a trusted infrastructure prefix.
		// Reading the true package from bytecode catches precompiled or generated
		// classes that never appear in the scanned source and would otherwise be
		// trusted by name.
		JavaClasses supervisedClasses = new ClassFileImporter().importPath(Path.of(classPath));
		this.importedSupervisedClasses = supervisedClasses;
		ReservedPackageGuard.validateClassNames(supervisedClasses.stream().map(JavaClass::getName).toList());
		@Nonnull
		JavaClasses javaClasses = cacheResult(projectPath + "_" + packageName + "_javaClasses",
				() -> architectureMode.getJavaClasses(classPath)).get();
		this.analysedClasses = javaClasses;
		this.analysisScope = projectPath;
		this.supervisedClassPath = classPath;
		this.supervisedClassesFound = javaClasses.stream().findAny().isPresent();
		// Keep the call graph as a Supplier (no eager .get()) so downstream test cases
		// can defer construction. The disk-backed WALA outcome cache in
		// JavaWalaTestCase
		// short-circuits rule checks before this supplier is ever invoked when the same
		// (classpath, rule, per-package fingerprint) was already evaluated by an
		// earlier
		// JVM fork.
		@Nonnull
		Supplier<CallGraph> callGraphSupplier = cacheResult(projectPath + "_" + packageName + "_callGraph",
				() -> architectureMode.getCallGraph(classPath));
		// </editor-fold>

		// <editor-fold desc="Preparation">
		this.supervisedPackage = packageName;
		this.supervisedScopeWasDerived = supervisedScopeWasDerived;
		@Nonnull
		Set<PackagePermission> allowedPackages = prepareAllowedPackages(essentialPackages, resourceAccesses);
		this.testClassNames = Set.copyOf(usableClassNames(testClasses));
		this.testExemptedClassNames = ExemptedClassNests.expandFromTestOutput(usableClassNames(testClasses),
				testOutputRoot(buildMode));
		this.exemptedClassNames = Stream.concat(
				ExemptedClassNests.expandThroughLoader(usableClassNames(essentialClasses),
						JavaCreator.class.getClassLoader(), List.of(productionOutputRoot(buildMode))).stream(),
				testExemptedClassNames.stream()).distinct().toList();
		@Nonnull
		Set<ClassPermission> allowedClasses = exemptedClassNames.stream().map(ClassPermission::new)
				.collect(Collectors.toSet());
		// </editor-fold>

		// <editor-fold desc="Create priority rules code (checked before variable
		// domains)">
		addPriorityTestCases(architectureTestCases, javaClasses, callGraphSupplier, allowedPackages, allowedClasses);
		// </editor-fold>

		// <editor-fold desc="Create variable rules code">
		addVariableTestCases(architectureTestCases, aopTestCases, phobosTestCases, javaClasses, callGraphSupplier,
				allowedPackages, allowedClasses, resourceAccesses);
		// </editor-fold>

		// <editor-fold desc="Create fixed rules code">
		addFixedTestCases(architectureTestCases, javaClasses, callGraphSupplier, allowedPackages, allowedClasses);
		// </editor-fold>
	}
	// </editor-fold>
}
