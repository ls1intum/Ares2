package de.tum.cit.ase.ares.api.securitytest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.PhobosTestCase;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.securitytest.java.creator.Creator;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialDataReader;
import de.tum.cit.ase.ares.api.securitytest.java.executer.Executer;
import de.tum.cit.ase.ares.api.securitytest.java.projectScanner.ProjectScanner;
import de.tum.cit.ase.ares.api.securitytest.java.writer.Writer;

/**
 * Creates, writes and runs the security test cases a policy implies, for any
 * programming language. It combines the Abstract Factory and Builder patterns;
 * each language provides its own implementation.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public abstract class TestCaseAbstractFactoryAndBuilder {

	// <editor-fold desc="Attributes">

	// <editor-fold desc="Tools">
	@Nonnull
	protected final Creator creator;

	@Nonnull
	protected final Writer writer;

	@Nonnull
	protected final Executer executer;

	@Nonnull
	protected final EssentialDataReader essentialDataReader;

	@Nonnull
	protected final ProjectScanner projectScanner;
	// </editor-fold>

	// <editor-fold desc="Modes and Project Paths">

	/**
	 * The build mode used in the project (e.g., Maven or Gradle).
	 */
	@Nonnull
	protected final BuildMode buildMode;

	/**
	 * The architecture mode used in the project (e.g., Archunit or Wala).
	 */
	@Nonnull
	protected final ArchitectureMode architectureMode;

	/**
	 * The Aspect-Oriented Programming (AOP) mode used in the project (e.g., AspectJ
	 * or Instrumentation).
	 */
	@Nonnull
	protected final AOPMode aopMode;

	/**
	 * The effective project path where test cases will be generated.
	 */
	@Nullable
	protected final Path projectPath;
	// </editor-fold>

	// <editor-fold desc="Essential Data">
	/**
	 * Path to the essential packages' configuration.
	 */
	@Nonnull
	protected final Path essentialPackagesPath;

	/**
	 * Path to the essential classes' configuration.
	 */
	@Nonnull
	protected final Path essentialClassesPath;

	/**
	 * These packages are essential for the execution of the security test cases and
	 * are therefore not subject to the security policy.
	 */
	@Nonnull
	protected final List<String> essentialPackages;

	/**
	 * These classes are essential for the execution of the security test cases and
	 * are therefore not subject to the security policy.
	 */
	@Nonnull
	protected final List<String> essentialClasses;
	// </editor-fold>

	// <editor-fold desc="Configuration">
	/**
	 * These classes are part of the unrestricted test code and are therefore not
	 * subject to the security policy.
	 */
	@Nonnull
	protected final List<String> testClasses;

	/**
	 * The resource accesses permitted as defined by the security policy.
	 */
	@Nonnull
	protected final ResourceAccesses resourceAccesses;

	/**
	 * The behavioural test-lifecycle configuration declared by the security policy,
	 * or an empty one when no policy - or a policy without this wrapper - was
	 * provided. Never itself read by {@code executeTestCases()}, which resolves
	 * this dynamically at real test-run time instead; only {@code writeTestCases()}
	 * needs it, to carry a project-level default forward for a precompile
	 * deployment.
	 */
	@Nonnull
	protected final TestBehaviorConfiguration testBehaviorConfiguration;

	/**
	 * This package is part of the restricted student code and are therefore subject
	 * to the security policy.
	 */
	@Nonnull
	protected final String packageName;

	/**
	 * This main class is part of the restricted student code and are therefore
	 * subject to the security policy.
	 */
	@Nonnull
	protected final String mainClassInPackageName;

	/**
	 * Whether the supervised scope was derived from the project rather than pinned
	 * by a policy. Only a derived scope is checked against the compiled output
	 * before enforcement; a pinned one is the instructor's statement of what is
	 * supervised and may deliberately cover part of the project.
	 */
	protected final boolean supervisedScopeWasDerived;

	/**
	 * Files that supervised code may not change while the tests run, whatever the
	 * policy allows: every policy file of the test run, and the links and folders
	 * on the way to each. Empty when no policy file is known.
	 */
	@Nonnull
	protected List<Path> pathsProtectedFromChange = List.of();
	// </editor-fold>

	// <editor-fold desc="Test lists">
	/**
	 * List of architecture test cases generated based on the security policy.
	 */
	@Nonnull
	protected final List<ArchitectureTestCase> architectureTestCases = new ArrayList<>();

	/**
	 * List of AOP test cases generated based on the security policy.
	 */
	@Nonnull
	protected final List<AOPTestCase> aopTestCases = new ArrayList<>();

	@Nonnull
	protected final List<PhobosTestCase> phobosTestCases = new ArrayList<>();

	/** The file name of the policy these test cases come from; null if unknown. */
	@Nullable
	private String policyFileName;

	/** The format version of the policy; the oldest one without a policy. */
	private final int policyVersion;
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Constructor">

	/**
	 * Builds the factory for one policy.
	 *
	 * @param creator               test case creator
	 * @param writer                file writer
	 * @param executer              test case runner
	 * @param essentialDataReader   list reader
	 * @param projectScanner        project scanner
	 * @param essentialPackagesPath essential packages
	 * @param essentialClassesPath  essential classes
	 * @param buildMode             build tool
	 * @param architectureMode      static analysis
	 * @param aopMode               runtime checks
	 * @param securityPolicy        policy, or null
	 * @param projectPath           project, or null
	 */
	public TestCaseAbstractFactoryAndBuilder(@Nonnull Creator creator, @Nonnull Writer writer,
			@Nonnull Executer executer, @Nonnull EssentialDataReader essentialDataReader,
			@Nonnull ProjectScanner projectScanner, @Nonnull Path essentialPackagesPath,
			@Nonnull Path essentialClassesPath, @Nullable BuildMode buildMode,
			@Nullable ArchitectureMode architectureMode, @Nullable AOPMode aopMode,
			@Nullable SecurityPolicy securityPolicy, @Nullable Path projectPath) {
		this(creator, writer, executer, essentialDataReader, projectScanner, essentialPackagesPath,
				essentialClassesPath, buildMode, architectureMode, aopMode, securityPolicy, projectPath, List.of());
	}

	/**
	 * Constructs the factory like the constructor above, and also exempts the given
	 * test class names, which a build plugin found in the test output folders,
	 * exactly like a class the policy lists.
	 */
	public TestCaseAbstractFactoryAndBuilder(@Nonnull Creator creator, @Nonnull Writer writer,
			@Nonnull Executer executer, @Nonnull EssentialDataReader essentialDataReader,
			@Nonnull ProjectScanner projectScanner, @Nonnull Path essentialPackagesPath,
			@Nonnull Path essentialClassesPath, @Nullable BuildMode buildMode,
			@Nullable ArchitectureMode architectureMode, @Nullable AOPMode aopMode,
			@Nullable SecurityPolicy securityPolicy, @Nullable Path projectPath,
			@Nonnull List<String> additionalTestClasses) {
		Objects.requireNonNull(additionalTestClasses, "additionalTestClasses must not be null");
		// <editor-fold desc="Tools">
		this.creator = Objects.requireNonNull(creator);
		this.writer = Objects.requireNonNull(writer);
		this.executer = Objects.requireNonNull(executer);
		this.essentialDataReader = Objects.requireNonNull(essentialDataReader);
		this.projectScanner = Objects.requireNonNull(projectScanner);
		// </editor-fold>
		FrameworkConfigurationGuard.requireNone();

		// <editor-fold desc="Modes and Project Paths">
		this.buildMode = Objects.requireNonNullElse(buildMode, projectScanner.scanForBuildMode());
		this.architectureMode = Objects.requireNonNullElse(architectureMode, ArchitectureMode.WALA);
		this.aopMode = Objects.requireNonNullElse(aopMode, AOPMode.INSTRUMENTATION);
		this.projectPath = projectPath;
		// </editor-fold>

		// <editor-fold desc="Essential Data">
		this.essentialPackagesPath = Objects.requireNonNull(essentialPackagesPath,
				"essentialPackagesPath must not be null");
		this.essentialClassesPath = Objects.requireNonNull(essentialClassesPath,
				"essentialClassesPath must not be null");
		this.essentialPackages = Objects.requireNonNull(essentialDataReader, "essentialPackagesReader must not be null")
				.readEssentialPackagesFrom(this.essentialPackagesPath).getEssentialPackages();
		this.essentialClasses = Objects.requireNonNull(essentialDataReader, "essentialClassesReader must not be null")
				.readEssentialClassesFrom(this.essentialClassesPath).getEssentialClasses();
		// </editor-fold>

		// <editor-fold desc="Configuration">
		final SupervisedCode supervisedCode = Optional.ofNullable(securityPolicy)
				.map(SecurityPolicy::regardingTheSupervisedCode).orElse(null);
		if (securityPolicy != null) {
			// Fail-closed (C1): a present policy must authoritatively determine the
			// enforcement scope. A null SupervisedCode or a null/blank package would leave
			// the runtime scope undetermined - which silently disables enforcement for the
			// dynamic domains - so refuse to run rather than auto-detecting it.
			if (supervisedCode == null) {
				throw new SecurityException(Messages.localized("security.policy.supervised.code.required"));
			}
			String pinnedPackage = supervisedCode.theSupervisedCodeUsesTheFollowingPackage();
			if (pinnedPackage == null || pinnedPackage.isBlank()) {
				throw new SecurityException(Messages.localized("security.policy.supervised.package.required"));
			}
			this.packageName = pinnedPackage;
			// The main class is used only for code generation, not as an enforcement
			// boundary, so a scan fallback when the policy omits it does not weaken scope.
			String pinnedMainClass = supervisedCode.theMainClassInsideThisPackageIs();
			this.mainClassInPackageName = (pinnedMainClass == null || pinnedMainClass.isBlank())
					? projectScanner.scanForMainClassInPackage()
					: pinnedMainClass;
			this.resourceAccesses = supervisedCode.theFollowingResourceAccessesArePermitted();
			this.testBehaviorConfiguration = supervisedCode.theFollowingTestBehaviorIsConfiguredOrEmpty();
			// Fail-closed (C2): exempt ONLY policy-declared test classes; never derive the
			// exempt set from the student-controlled project, where a student could add an
			// @Test class to obtain a blanket exemption from every architecture/runtime
			// check.
			this.testClasses = new ArrayList<>(supervisedCode.theFollowingClassesAreTestClasses());
		} else {
			// No-policy path: derive scope and exemptions from the project scan.
			this.packageName = projectScanner.scanForPackageName();
			this.mainClassInPackageName = projectScanner.scanForMainClassInPackage();
			this.resourceAccesses = ResourceAccesses.createRestrictiveWithoutPolicy();
			this.testBehaviorConfiguration = TestBehaviorConfiguration.builder().build();
			this.testClasses = new ArrayList<>(Arrays.asList(projectScanner.scanForTestClasses()));
		}
		addMissing(this.testClasses, additionalTestClasses);
		this.supervisedScopeWasDerived = securityPolicy == null;
		this.policyVersion = securityPolicy == null ? AresConstants.MINIMUM_POLICY_VERSION
				: securityPolicy.thisPolicyFileCompliesToThePolicyVersion();
		// Reserved-package guard (#2): the supervised package - pinned by the policy or
		// scanned from the project - must not fall under a trusted infrastructure
		// prefix, or the supervised code would be trusted by name and bypass every
		// check. Fail closed before any analysis or execution.
		ReservedPackageGuard.validatePackage(this.packageName);
		if (!this.supervisedScopeWasDerived) {
			ReservedPackageGuard.validateNoLibraryBelow(this.packageName);
		}
		// </editor-fold>

		// <editor-fold desc="Test Case Creation">
		this.creator.createTestCases(this.buildMode, this.architectureMode, this.aopMode, this.essentialPackages,
				this.essentialClasses, this.testClasses, this.packageName, this.mainClassInPackageName,
				this.architectureTestCases, this.aopTestCases, this.phobosTestCases, this.resourceAccesses,
				this.projectPath, this.supervisedScopeWasDerived);
		// </editor-fold>
	}
	// </editor-fold>

	/** Appends each name the list does not contain yet, keeping its order. */
	private static void addMissing(List<String> testClasses, List<String> additionalTestClasses) {
		for (String testClass : additionalTestClasses) {
			if (!testClasses.contains(testClass)) {
				testClasses.add(testClass);
			}
		}
	}

	/** Returns the resolved build mode used by this factory. */
	@Nonnull
	public final BuildMode buildMode() {
		return buildMode;
	}

	/** Returns the resolved static-analysis mode used by this factory. */
	@Nonnull
	public final ArchitectureMode architectureMode() {
		return architectureMode;
	}

	/** Returns the resolved runtime-interception mode used by this factory. */
	@Nonnull
	public final AOPMode aopMode() {
		return aopMode;
	}

	/** Returns the immutable policy permissions propagated into generated cases. */
	@Nonnull
	public final ResourceAccesses resourceAccesses() {
		return resourceAccesses;
	}

	/**
	 * Returns the behavioural test-lifecycle configuration propagated into
	 * generated cases.
	 */
	@Nonnull
	public final TestBehaviorConfiguration testBehaviorConfiguration() {
		return testBehaviorConfiguration;
	}

	/** Returns the immutable test-class exemption list. */
	@Nonnull
	public final List<String> testClasses() {
		return List.copyOf(testClasses);
	}
	// <editor-fold desc="Abstract Methods">

	/**
	 * Writes the generated security test cases to files.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param testFolderPath the target directory where Ares 2 saves test case
	 *                       files. It may be null.
	 * @return a non-null list of Path objects representing the generated test case
	 *         files.
	 */
	@Nonnull
	public abstract List<Path> writeTestCases(@Nonnull Path testFolderPath);

	/**
	 * Executes the generated security test cases.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public abstract void executeTestCases();

	/**
	 * Checks, before anything is armed, that the compiled code matches the scope
	 * the test cases were created for, so a mismatch is reported before Ares says
	 * it is ready. This factory has nothing to check.
	 *
	 * @throws SecurityException if the compiled code does not match
	 */
	public void requireCompiledCodeToMatchThePolicy() {
	}

	/**
	 * Checks, before anything is armed, that the runtime enforcement the policy
	 * needs is in place for the classes the test cases were created for, so a
	 * missing one is reported before Ares says it is ready. This factory has
	 * nothing to check.
	 *
	 * @throws SecurityException if the enforcement is missing
	 */
	public void requireEnforcementInPlace() {
	}

	/**
	 * Tells, read afresh, whether the created test cases and the verdict of their
	 * analysis still apply, because nothing they depend on besides the policy has
	 * changed. This factory cannot tell, so it answers {@code false}.
	 *
	 * @return whether the test cases may be armed again without analysis
	 */
	public boolean analysisStillApplies() {
		return false;
	}

	/**
	 * Installs the security settings again for test cases whose analysis already
	 * passed with unchanged inputs. This factory analyses again.
	 */
	public void rearmTestCases() {
		executeTestCases();
	}

	/**
	 * Publishes the settings of test cases that were executed before, for a phase
	 * the same policy guards. Unless a factory can leave out the checks that came
	 * before, this executes the test cases again.
	 */
	public void publishSettingsAgain() {
		executeTestCases();
	}

	/**
	 * Names the files that supervised code may not change while the tests run, even
	 * where the policy allows changing them. Ares re-reads the policy file before
	 * every test, so a test that could rewrite it would choose the rules of the
	 * tests after it.
	 *
	 * @param paths the real paths to protect; must not be null
	 * @return this factory
	 */
	@Nonnull
	public TestCaseAbstractFactoryAndBuilder protectFromChange(@Nonnull List<Path> paths) {
		this.pathsProtectedFromChange = List.copyOf(Objects.requireNonNull(paths, "paths must not be null"));
		return this;
	}
	// </editor-fold>

	/**
	 * Records the file name of the policy these test cases come from, so generated
	 * feedback can name it.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param policyFileName the file name, without its folder.
	 */
	public void namePolicyFile(@Nonnull String policyFileName) {
		this.policyFileName = Objects.requireNonNull(policyFileName, "policyFileName must not be null");
	}

	/**
	 * The file name of the policy these test cases come from.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @return the file name; empty when it was never recorded
	 */
	@Nonnull
	protected Optional<String> policyFileName() {
		return Optional.ofNullable(policyFileName);
	}

	/**
	 * The version of the policy format these test cases come from.
	 *
	 * @return the version; the oldest one without a policy
	 */
	protected int policyVersion() {
		return policyVersion;
	}
}
