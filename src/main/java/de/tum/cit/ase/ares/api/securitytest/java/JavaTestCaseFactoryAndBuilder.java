package de.tum.cit.ase.ares.api.securitytest.java;

//<editor-fold desc="Imports">

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.internal.RefusalSink;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;
import de.tum.cit.ase.ares.api.securitytest.java.creator.JavaCreator;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialDataReader;
import de.tum.cit.ase.ares.api.securitytest.java.executer.JavaExecuter;
import de.tum.cit.ase.ares.api.securitytest.java.projectScanner.JavaProjectScanner;
import de.tum.cit.ase.ares.api.securitytest.java.writer.JavaWriter;

//</editor-fold>

/**
 * Creates, writes and runs the Java security test cases for a build tool, an
 * architecture mode, an AOP mode and a policy. Following the Abstract Factory
 * and Builder patterns, it hands the creation of test cases to helper classes.
 *
 * @author Markus Paulsen
 * @version 3.0.0
 * @since 2.0.0
 */
public class JavaTestCaseFactoryAndBuilder extends TestCaseAbstractFactoryAndBuilder {

	// <editor-fold desc="Attributes">
	/**
	 * The scanner at its own type, so the coverage check can be reached. The
	 * inherited field is the interface, which that check is deliberately not part
	 * of: it belongs to deriving a scope from a Java project, not to scanning one.
	 */
	@Nonnull
	private final JavaProjectScanner javaProjectScanner;

	/**
	 * The creator at its own type, so the exempted class names it worked out, and
	 * its check for production classes named like them, can be reached.
	 */
	@Nonnull
	private final JavaCreator javaCreator;

	/** Whether the test cases were executed to their end. */
	private boolean executed;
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
	public JavaTestCaseFactoryAndBuilder(@Nonnull JavaCreator creator, @Nonnull JavaWriter writer,
			@Nonnull JavaExecuter executer, @Nonnull EssentialDataReader essentialDataReader,
			@Nonnull JavaProjectScanner projectScanner, @Nonnull Path essentialPackagesPath,
			@Nonnull Path essentialClassesPath, @Nullable BuildMode buildMode,
			@Nullable ArchitectureMode architectureMode, @Nullable AOPMode aopMode,
			@Nullable SecurityPolicy securityPolicy, @Nullable Path projectPath) {
		super(creator, writer, executer, essentialDataReader, projectScanner, essentialPackagesPath,
				essentialClassesPath, buildMode, architectureMode, aopMode, securityPolicy, projectPath, List.of());
		this.javaProjectScanner = projectScanner;
		this.javaCreator = creator;
	}

	/**
	 * Constructs the factory like the constructor above, and also exempts the given
	 * test class names, which a build plugin found in the test output folders.
	 */
	public JavaTestCaseFactoryAndBuilder(@Nonnull JavaCreator creator, @Nonnull JavaWriter writer,
			@Nonnull JavaExecuter executer, @Nonnull EssentialDataReader essentialDataReader,
			@Nonnull JavaProjectScanner projectScanner, @Nonnull Path essentialPackagesPath,
			@Nonnull Path essentialClassesPath, @Nullable BuildMode buildMode,
			@Nullable ArchitectureMode architectureMode, @Nullable AOPMode aopMode,
			@Nullable SecurityPolicy securityPolicy, @Nullable Path projectPath,
			@Nonnull List<String> additionalTestClasses) {
		super(creator, writer, executer, essentialDataReader, projectScanner, essentialPackagesPath,
				essentialClassesPath, buildMode, architectureMode, aopMode, securityPolicy, projectPath,
				additionalTestClasses);
		this.javaProjectScanner = projectScanner;
		this.javaCreator = creator;
	}

	// </editor-fold>

	// <editor-fold desc="Write security test cases methods">

	/**
	 * Writes the generated security test cases and answers their paths.
	 * <p>
	 * A derived supervised package is refused before anything is written, since
	 * nothing verifies it before the generated runtime checks use it. A plain
	 * {@link JavaWriter} also gets the policy's file name, when one was recorded,
	 * and its version.
	 *
	 * @param testFolderPath the directory to write into
	 * @return the generated files
	 * @throws SecurityException if the supervised package was derived
	 */
	@Override
	@Nonnull
	public List<Path> writeTestCases(@Nonnull Path testFolderPath) {
		Objects.requireNonNull(testFolderPath, "testFolderPath must not be null");
		if (supervisedScopeWasDerived) {
			throw new SecurityException(Messages.localized("security.precompile.scope.derived", packageName));
		}
		List<JavaArchitectureTestCase> architecture = this.architectureTestCases.stream()
				.map(architectureTestCase -> (JavaArchitectureTestCase) architectureTestCase).toList();
		List<JavaAOPTestCase> aop = this.aopTestCases.stream().map(aopTestCase -> (JavaAOPTestCase) aopTestCase)
				.toList();
		List<JavaPhobosTestCase> phobos = this.phobosTestCases.stream()
				.map(phobosTestCase -> (JavaPhobosTestCase) phobosTestCase).toList();
		if (writer.getClass() == JavaWriter.class
				&& (policyFileName().isPresent() || policyVersion() > AresConstants.MINIMUM_POLICY_VERSION)) {
			return ((JavaWriter) writer).writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
					essentialClasses, javaCreator.exemptedClassNames(), packageName, mainClassInPackageName,
					architecture, aop, phobos, testBehaviorConfiguration(), policyFileName(), policyVersion(),
					testFolderPath);
		}
		return writer.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
				javaCreator.exemptedClassNames(), packageName, mainClassInPackageName, architecture, aop, phobos,
				testBehaviorConfiguration(), testFolderPath);
	}
	// </editor-fold>

	// <editor-fold desc="Execute security test cases methods">

	/**
	 * Executes the generated security test cases.
	 * <p>
	 * This method sets up the necessary test configurations and then sequentially
	 * executes the architecture and AOP test cases.
	 * </p>
	 * <p>
	 * A derived scope is verified here rather than where it was derived, because
	 * derivation also runs while test cases are being written, before anything is
	 * compiled. This is the last point at which nothing is armed yet and the
	 * compiled output already says what will run. The supervised classes to load
	 * early are therefore chosen here, as armed settings can refuse Ares' own look
	 * at class files. They are loaded once armed, before any test's time limit.
	 */
	@Override
	public void executeTestCases() {
		List<String> classesToLoad = javaCreator.supervisedClassesToLoad(aopMode);
		executeTestCases(this.architectureTestCases.stream()
				.map(architectureTestCase -> (JavaArchitectureTestCase) architectureTestCase).toList());
		javaCreator.loadSupervisedClasses(classesToLoad);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Answers only for test cases a policy scoped and that were executed to their
	 * end: the essential lists and the creator's inputs must be the ones the test
	 * cases were created from, and every WALA verdict must still have the inputs it
	 * was looked up with.
	 */
	@Override
	public boolean analysisStillApplies() {
		if (!executed || supervisedScopeWasDerived
				|| !essentialDataReader.readEssentialPackagesFrom(essentialPackagesPath).getEssentialPackages()
						.equals(essentialPackages)
				|| !essentialDataReader.readEssentialClassesFrom(essentialClassesPath).getEssentialClasses()
						.equals(essentialClasses)
				|| !javaCreator.createdFromUnchangedInput(architectureMode)) {
			return false;
		}
		if (architectureMode != ArchitectureMode.WALA) {
			return true;
		}
		String dependencyFingerprint = JavaWalaTestCase
				.dependencyFingerprintOf(Objects.requireNonNull(javaCreator.analysedClasses()));
		return this.architectureTestCases.stream().map(JavaArchitectureTestCase.class::cast)
				.allMatch(testCase -> testCase.verdictInputsUnchanged(dependencyFingerprint));
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The reserved-package check and every check that precedes arming still run on
	 * the classes as they are now; only the architecture test cases are left out.
	 */
	@Override
	public void rearmTestCases() {
		javaCreator.requireNoReservedSupervisedClass();
		executeTestCases(List.of());
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Refuses a scope that misses the compiled classes or the project, a scope
	 * other than the supervised package, and a production class named like an
	 * exempted test class. Executing the test cases checks this again.
	 */
	@Override
	public void requireCompiledCodeToMatchThePolicy() {
		javaCreator.requireSupervisedClasses(buildMode);
		if (supervisedScopeWasDerived) {
			javaProjectScanner.requireDerivedScopeToCoverTheProject(packageName);
		}
		javaCreator.requireScopeToMatchSupervisedPackage(buildMode);
		javaCreator.requireNoProductionClassNamedLikeAnExemptedOne(buildMode);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Refuses a run with an own address resolver, and an AspectJ run whose
	 * supervised classes were not woven or cannot be observed. Executing the test
	 * cases checks this again.
	 */
	@Override
	public void requireEnforcementInPlace() {
		javaCreator.requireNoAddressResolver();
		javaCreator.requireWovenSupervisedClasses(aopMode);
		javaCreator.requireObservableUnderAspectJ(aopMode);
	}

	/**
	 * Runs every check that precedes arming, then analyses the given architecture
	 * cases, unless the submission is known to be empty, and arms the settings.
	 *
	 * @param architectureChecks the architecture cases to analyse, possibly none
	 */
	private void executeTestCases(@Nonnull List<JavaArchitectureTestCase> architectureChecks) {
		requireCompiledCodeToMatchThePolicy();
		requireEnforcementInPlace();
		publishSettings(javaCreator.submissionIsKnownToBeEmpty() ? List.of() : architectureChecks);
		executed = true;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * It leaves out the checks of the compiled classes. Each kind of thread may be
	 * created as often as at first again.
	 *
	 * @throws IllegalStateException if the test cases were not executed to their
	 *                               end, so nothing was checked yet
	 */
	@Override
	public void publishSettingsAgain() {
		if (!executed) {
			throw new IllegalStateException("executeTestCases() must succeed before publishSettingsAgain()");
		}
		publishSettings(List.of());
	}

	/**
	 * Runs the given architecture checks and publishes the settings.
	 *
	 * @param architectureChecks the architecture test cases to execute
	 */
	private void publishSettings(@Nonnull List<JavaArchitectureTestCase> architectureChecks) {
		JavaAOPTestCase.setJavaAdviceSettingValue("pathsProtectedFromChange",
				pathsProtectedFromChange.stream().map(Path::toString).toArray(String[]::new),
				architectureMode.toString(), aopMode.toString());
		JavaAOPTestCase.setJavaAdviceSettingValue("aresOutputStreamClasses", IOTester.outputStreamClasses(),
				architectureMode.toString(), aopMode.toString());
		JavaAOPTestCase.setJavaAdviceSettingValue("consoleStreamsFoundFirst", IOTester.consoleStreamsFoundFirst(),
				architectureMode.toString(), aopMode.toString());
		JavaAOPTestCase.setJavaAdviceSettingValue("refusalSinks", RefusalSink.ofTheThread(),
				architectureMode.toString(), aopMode.toString());
		executer.executeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
				javaCreator.exemptedClassNames(), packageName, mainClassInPackageName, architectureChecks,
				this.aopTestCases.stream().map(aopTestCase -> (JavaAOPTestCase) aopTestCase).toList());
	}
	// </editor-fold>

	// <editor-fold desc="Builder">
	@Nonnull
	public static Builder builder() {
		return new Builder();
	}

	public static class Builder {
		@Nullable
		private JavaCreator creator;
		@Nullable
		private JavaWriter writer;
		@Nullable
		private JavaExecuter executer;
		@Nullable
		private EssentialDataReader essentialDataReader;
		@Nullable
		private JavaProjectScanner projectScanner;
		@Nullable
		private Path essentialPackagesPath;
		@Nullable
		private Path essentialClassesPath;
		@Nullable
		private BuildMode buildMode;
		@Nullable
		private ArchitectureMode architectureMode;
		@Nullable
		private AOPMode aopMode;
		@Nullable
		private SecurityPolicy securityPolicy;
		@Nullable
		private Path projectPath;
		/** Test class names found in the test output folders. */
		@Nonnull
		private List<String> additionalTestClasses = List.of();

		public Builder creator(@Nonnull JavaCreator creator) {
			this.creator = Objects.requireNonNull(creator, "creator must not be null");
			return this;
		}

		public Builder writer(@Nonnull JavaWriter writer) {
			this.writer = Objects.requireNonNull(writer, "writer must not be null");
			return this;
		}

		public Builder executer(@Nonnull JavaExecuter executer) {
			this.executer = Objects.requireNonNull(executer, "executer must not be null");
			return this;
		}

		public Builder essentialDataReader(@Nonnull EssentialDataReader essentialDataReader) {
			this.essentialDataReader = Objects.requireNonNull(essentialDataReader,
					"essentialDataReader must not be null");
			return this;
		}

		public Builder projectScanner(@Nonnull JavaProjectScanner projectScanner) {
			this.projectScanner = Objects.requireNonNull(projectScanner, "projectScanner must not be null");
			return this;
		}

		public Builder essentialPackagesPath(@Nonnull Path essentialPackagesPath) {
			this.essentialPackagesPath = Objects.requireNonNull(essentialPackagesPath,
					"essentialPackagesPath must not be null");
			return this;
		}

		public Builder essentialClassesPath(@Nonnull Path essentialClassesPath) {
			this.essentialClassesPath = Objects.requireNonNull(essentialClassesPath,
					"essentialClassesPath must not be null");
			return this;
		}

		public Builder buildMode(@Nullable BuildMode buildMode) {
			this.buildMode = buildMode;
			return this;
		}

		public Builder architectureMode(@Nullable ArchitectureMode architectureMode) {
			this.architectureMode = architectureMode;
			return this;
		}

		public Builder aopMode(@Nullable AOPMode aopMode) {
			this.aopMode = aopMode;
			return this;
		}

		public Builder securityPolicy(@Nullable SecurityPolicy securityPolicy) {
			this.securityPolicy = securityPolicy;
			return this;
		}

		public Builder projectPath(@Nullable Path projectPath) {
			this.projectPath = projectPath;
			return this;
		}

		/** Sets the test class names found in the test output folders. */
		public Builder additionalTestClasses(@Nonnull List<String> additionalTestClasses) {
			this.additionalTestClasses = List.copyOf(additionalTestClasses);
			return this;
		}

		/**
		 * Builds the factory from the values set so far.
		 *
		 * @return the factory
		 * @throws NullPointerException if a required value was not set
		 */
		@Nonnull
		public JavaTestCaseFactoryAndBuilder build() {
			return new JavaTestCaseFactoryAndBuilder(
					java.util.Objects.requireNonNull(creator, "creator must not be null"),
					java.util.Objects.requireNonNull(writer, "writer must not be null"),
					java.util.Objects.requireNonNull(executer, "executer must not be null"),
					java.util.Objects.requireNonNull(essentialDataReader, "essentialDataReader must not be null"),
					java.util.Objects.requireNonNull(projectScanner, "projectScanner must not be null"),
					java.util.Objects.requireNonNull(essentialPackagesPath, "essentialPackagesPath must not be null"),
					java.util.Objects.requireNonNull(essentialClassesPath, "essentialClassesPath must not be null"),
					buildMode, architectureMode, aopMode, securityPolicy, projectPath, additionalTestClasses);
		}
	}
	// </editor-fold>
}
