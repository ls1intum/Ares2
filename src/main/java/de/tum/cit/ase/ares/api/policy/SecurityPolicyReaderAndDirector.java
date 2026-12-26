package de.tum.cit.ase.ares.api.policy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.director.SecurityPolicyDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;

/**
 * Reads a security policy file and directs the creation, writing and running of
 * the security test cases it implies. It is a client of the Abstract Factory
 * pattern and the director of the Builder pattern.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 * @see <a href=
 *      "https://refactoring.guru/design-patterns/abstract-factory">Abstract
 *      Factory</a>
 * @see <a href="https://refactoring.guru/design-patterns/builder">Builder</a>
 */
@SuppressWarnings("unused")
public class SecurityPolicyReaderAndDirector {

	// <editor-fold desc="Attributes">
	/**
	 * The reader for the security policy file (first dependency injection).
	 */
	@Nullable
	private SecurityPolicyReader securityPolicyReader;

	/**
	 * The director for creating security test cases based on the security policy
	 * (second dependency injection).
	 */
	@Nullable
	private SecurityPolicyDirector securityPolicyDirector;

	/**
	 * The path to the security policy file.
	 */
	@Nullable
	private final Path securityPolicyFilePath;

	/**
	 * The path to the project folder.
	 */
	@Nullable
	private final Path projectFolderPath;

	@Nonnull
	private final Path withinPath;

	/** The presets the test's annotation adds to the policy file. */
	@Nonnull
	private final List<SecurityPolicyPreset> annotationPresets;

	/** Test class names a build plugin found in the test output folders. */
	@Nonnull
	private final List<String> additionalTestClasses;

	/**
	 * Finds the policy files the other tests of this run name, as written, given
	 * the test classes the policy lists. They and the way to them are protected
	 * from change too, so no test can choose the rules of a later one.
	 */
	@Nonnull
	private final Function<List<String>, Collection<Path>> otherPolicyFilePaths;

	/**
	 * The manager for creating and handling security test cases.
	 */
	@Nullable
	private TestCaseAbstractFactoryAndBuilder securityTestCaseFactoryAndBuilder;

	/**
	 * The policy the test cases were created from; {@code null} until they are, and
	 * without a policy file.
	 */
	@Nullable
	private ComposedSecurityPolicy readPolicy;

	/** The paths protected from change the test cases were created with. */
	@Nonnull
	private Set<Path> pathsProtectedFromChange = Set.of();
	// </editor-fold>

	// <editor-fold desc="Constructors">

	/**
	 * Constructs a SecurityPolicyReaderAndDirector with only a policy file.
	 * <p>
	 * The project folder defaults to null, which resolves to the current working
	 * directory, and the within-path defaults to the empty path.
	 *
	 * @since 2.1.0
	 * @author Markus Paulsen
	 * @param securityPolicyFilePath the path to the security policy file.
	 */
	public SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath) {
		this(securityPolicyFilePath, null, Path.of(""));
	}

	/**
	 * Constructs a SecurityPolicyReaderAndDirector instance.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param securityPolicyFilePath the path to the security policy file.
	 * @param projectFolderPath      the path to the project folder.
	 */
	public SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath, @Nullable Path projectFolderPath) {
		this(securityPolicyFilePath, projectFolderPath, Path.of(""));
	}

	/**
	 * Constructs a SecurityPolicyReaderAndDirector without annotation presets.
	 *
	 * @param securityPolicyFilePath the path to the security policy file.
	 * @param projectFolderPath      the path to the project folder.
	 * @param withinPath             the folder of the supervised code.
	 */
	public SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath, @Nullable Path projectFolderPath,
			@Nonnull Path withinPath) {
		this(securityPolicyFilePath, projectFolderPath, withinPath, List.of());
	}

	/**
	 * Constructs a SecurityPolicyReaderAndDirector whose policy file gets the
	 * presets a test's annotation names. It protects no policy file of another
	 * test.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param securityPolicyFilePath the path to the security policy file.
	 * @param projectFolderPath      the path to the project folder.
	 * @param withinPath             the folder of the supervised code.
	 * @param annotationPresets      the annotation's presets; must not be null.
	 * @throws SecurityException if presets are given without a policy file.
	 */
	public SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath, @Nullable Path projectFolderPath,
			@Nonnull Path withinPath, @Nonnull List<SecurityPolicyPreset> annotationPresets) {
		this(securityPolicyFilePath, projectFolderPath, withinPath, annotationPresets, testClasses -> List.of(),
				List.of());
	}

	/**
	 * Constructs an instance that also protects the policy files of the other tests
	 * of this run and exempts the test class names a build plugin found in the test
	 * output folders.
	 *
	 * @param securityPolicyFilePath the policy file of this test, or null
	 * @param projectFolderPath      the project folder, or null for the working
	 *                               directory
	 * @param withinPath             the folder of the compiled code
	 * @param annotationPresets      the annotation's presets
	 * @param otherPolicyFilePaths   finds the other policy files, given the test
	 *                               classes the policy lists
	 * @param additionalTestClasses  the test class names the build plugin found
	 * @throws SecurityException if presets are given without a policy file
	 */
	private SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath, @Nullable Path projectFolderPath,
			@Nonnull Path withinPath, @Nonnull List<SecurityPolicyPreset> annotationPresets,
			@Nonnull Function<List<String>, Collection<Path>> otherPolicyFilePaths,
			@Nonnull List<String> additionalTestClasses) {
		this.securityPolicyFilePath = securityPolicyFilePath;
		this.projectFolderPath = projectFolderPath;
		this.withinPath = Objects.requireNonNull(withinPath, "withinPath must not be null");
		this.annotationPresets = List
				.copyOf(Objects.requireNonNull(annotationPresets, "annotationPresets must not be null"));
		this.additionalTestClasses = List
				.copyOf(Objects.requireNonNull(additionalTestClasses, "additionalTestClasses must not be null"));
		if (!this.annotationPresets.isEmpty()
				&& (securityPolicyFilePath == null || securityPolicyFilePath.toString().isEmpty())) {
			throw new SecurityException(
					Messages.localized("security.policy.annotation.presets.without.file", this.annotationPresets));
		}
		this.otherPolicyFilePaths = Objects.requireNonNull(otherPolicyFilePaths,
				"otherPolicyFilePaths must not be null");
	}
	// </editor-fold>

	// <editor-fold desc="Create method">

	/**
	 * Creates the security test cases.
	 * <p>
	 * Reading the policy and directing it use one project root: the project folder,
	 * or the current working directory when none was given. So
	 * {@code ${PROJECT_ROOT}} in the policy names the directory the tests are made
	 * for, not the folder the policy file sits in. Earlier test cases and their
	 * policy content are dropped first, so a failed call leaves nothing to reuse.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return this instance.
	 */
	public SecurityPolicyReaderAndDirector createTestCases() {
		readPolicy = null;
		securityTestCaseFactoryAndBuilder = null;
		Path projectRoot = projectRoot();
		@Nullable
		ComposedSecurityPolicy composed = null;
		@Nullable
		SecurityPolicy securityPolicy = null;
		@Nullable
		Path policyFileName = null;
		@Nonnull
		Set<Path> protectedPaths = new LinkedHashSet<>();
		if (securityPolicyFilePath != null && !securityPolicyFilePath.toString().isEmpty()) {
			@Nonnull
			Path nonNullPolicyPath = securityPolicyFilePath;
			composed = readPolicy(nonNullPolicyPath, projectRoot, protectedPaths);
			securityPolicy = composed.securityPolicy();
			policyFileName = nonNullPolicyPath.getFileName();
		}
		securityPolicyDirector = SecurityPolicyDirector.selectSecurityPolicyDirector(securityPolicy);
		TestCaseAbstractFactoryAndBuilder created = additionalTestClasses.isEmpty()
				? securityPolicyDirector.createTestCases(securityPolicy, projectRoot, withinPath)
				: securityPolicyDirector.createTestCases(securityPolicy, projectRoot, withinPath,
						additionalTestClasses);
		protectPoliciesOfOtherTests(securityPolicy, projectRoot, protectedPaths);
		if (policyFileName != null) {
			created.namePolicyFile(policyFileName.toString());
		}
		created.protectFromChange(List.copyOf(protectedPaths));
		this.securityTestCaseFactoryAndBuilder = created;
		this.pathsProtectedFromChange = Set.copyOf(protectedPaths);
		this.readPolicy = composed;
		return this;
	}

	/**
	 * The folder the policy and the test cases are for: the project folder, or the
	 * working directory when none was given.
	 *
	 * @return the project root
	 */
	@Nonnull
	private Path projectRoot() {
		return projectFolderPath == null ? Path.of("").toAbsolutePath() : projectFolderPath;
	}

	/**
	 * Reads the policy with its parents and presets, and adds the way to each file
	 * it is read from.
	 *
	 * @param policyPath     the policy file
	 * @param projectRoot    the project root for {@code ${PROJECT_ROOT}}
	 * @param protectedPaths where to add the paths to protect from change
	 * @return the composed policy
	 */
	@Nonnull
	private ComposedSecurityPolicy readPolicy(@Nonnull Path policyPath, @Nonnull Path projectRoot,
			@Nonnull Set<Path> protectedPaths) {
		protectedPaths.addAll(pathsOnTheWayTo(policyPath));
		securityPolicyReader = SecurityPolicyReader.selectSecurityPolicyReader(policyPath, projectRoot);
		ComposedSecurityPolicy composed = securityPolicyReader.readComposedSecurityPolicyFrom(policyPath,
				annotationPresets);
		composed.policyFiles().forEach(file -> protectedPaths.addAll(pathsOnTheWayTo(file)));
		securityPolicyReader.parentFilesNamedBy(policyPath)
				.forEach(parent -> protectedPaths.addAll(pathsOnTheWayTo(parent)));
		return composed;
	}

	/**
	 * Adds the way to the policy file of every other test of this run.
	 *
	 * @param securityPolicy the policy of this test, or null
	 * @param projectRoot    the project folder
	 * @param protectedPaths where to add the paths to protect from change
	 * @throws SecurityException if a way cannot be followed
	 */
	private void protectPoliciesOfOtherTests(@Nullable SecurityPolicy securityPolicy, @Nonnull Path projectRoot,
			@Nonnull Set<Path> protectedPaths) {
		Set<String> knownFolders = new HashSet<>();
		for (Path other : otherPolicyFilePaths.apply(listedTestClasses(securityPolicy))) {
			if (!protectPolicyOfAnotherTest(other, projectRoot, protectedPaths, knownFolders)) {
				throw new SecurityException(Messages.localized("security.policy.run.unreadable"));
			}
		}
	}

	/**
	 * The test classes a policy lists, or none without a policy.
	 *
	 * @param securityPolicy the policy read, or null
	 * @return the names of its test classes
	 */
	@Nonnull
	private static List<String> listedTestClasses(@Nullable SecurityPolicy securityPolicy) {
		if (securityPolicy == null || securityPolicy.regardingTheSupervisedCode() == null) {
			return List.of();
		}
		return securityPolicy.regardingTheSupervisedCode().theFollowingClassesAreTestClasses();
	}

	/**
	 * Adds the way to the policy file of another test and to each parent it builds
	 * on. It returns whether that worked instead of throwing, since the exception
	 * would name the file in this test's report, and the other test may be hidden.
	 *
	 * @param other                    the policy file, as the other test names it
	 * @param projectRoot              the project folder
	 * @param pathsProtectedFromChange where to add the paths
	 * @param knownFolders             the folders and files already met that are no
	 *                                 links
	 * @return whether every way could be followed
	 */
	private static boolean protectPolicyOfAnotherTest(@Nonnull Path other, @Nonnull Path projectRoot,
			@Nonnull Set<Path> pathsProtectedFromChange, @Nonnull Set<String> knownFolders) {
		try {
			pathsProtectedFromChange.addAll(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(other, knownFolders));
			parentsOfAnotherPolicy(other, projectRoot).forEach(parent -> pathsProtectedFromChange
					.addAll(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(parent, knownFolders)));
			return true;
		} catch (SecurityException unresolvable) {
			return false;
		}
	}

	/**
	 * The parent files the policy file of another test builds on, or none where
	 * Ares knows no such format, as that test is then refused itself.
	 *
	 * @param other       the policy file, as the other test names it
	 * @param projectRoot the project folder
	 * @return the parents, links in their names kept
	 */
	@Nonnull
	private static List<Path> parentsOfAnotherPolicy(@Nonnull Path other, @Nonnull Path projectRoot) {
		try {
			return SecurityPolicyReader.selectSecurityPolicyReader(other, projectRoot).parentFilesNamedBy(other);
		} catch (IllegalArgumentException unknownFormat) {
			return List.of();
		}
	}

	/**
	 * Resolves the policy file to its real location, links included, so that the
	 * file-system checks recognise it under any name, and finds the links and
	 * folders on the way to it. A file that cannot be resolved stops the run, as it
	 * could then not be protected.
	 *
	 * @param policyPath the policy file named by the test
	 * @return the real path of the policy file first, then the way to it
	 */
	@Nonnull
	private static List<Path> pathsOnTheWayTo(@Nonnull Path policyPath) {
		try {
			return PolicyFileWay.pathsOnTheWayTo(policyPath);
		} catch (IOException | SecurityException e) {
			throw new SecurityException(Messages.localized("security.policy.reader.path.unresolvable", policyPath), e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Write method">

	/**
	 * Writes the security test cases to the project folder.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return a list of Paths where the security test cases were written.
	 */
	@Nonnull
	public List<Path> writeTestCases(Path testFolderPath) {
		Objects.requireNonNull(testFolderPath, "testFolderPath must not be null");
		// Fail closed, symmetrically with executeTestCases and
		// writeTestCasesAndContinue:
		// an out-of-order call (writeTestCases before createTestCases) must NOT
		// silently
		// write zero security tests - in a security boundary, silent no-op generation
		// is
		// the dangerous direction.
		return Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before writeTestCases()").writeTestCases(testFolderPath);
	}

	/**
	 * Writes the security test cases to the project folder and continues.
	 * <p>
	 * Fails closed: called before {@link #createTestCases()}, it throws rather than
	 * silently writing zero security tests.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return a list of Paths where the security test cases were written.
	 */
	@Nonnull
	public SecurityPolicyReaderAndDirector writeTestCasesAndContinue(Path testFolderPath) {
		Objects.requireNonNull(testFolderPath, "testFolderPath must not be null");
		Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before writeTestCasesAndContinue()").writeTestCases(testFolderPath);
		return this;
	}
	// </editor-fold>

	// <editor-fold desc="Execute method">

	/**
	 * Executes the security test cases.
	 * <p>
	 * Fails closed: called before {@link #createTestCases()}, it throws rather than
	 * silently running zero security tests.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public SecurityPolicyReaderAndDirector executeTestCases() {
		Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before executeTestCases()").executeTestCases();
		return this;
	}

	/**
	 * Tells, read afresh, whether the created test cases and the verdict of their
	 * analysis still apply, so that a later phase of the same test may arm them
	 * again without analysing. The policy with its parents and presets, and the
	 * files protected from change, must be the ones the test cases were created
	 * from. Without a policy file nothing is reused.
	 *
	 * @return whether the test cases may be armed again without analysis
	 * @throws SecurityException if a policy file cannot be read, as creating the
	 *                           test cases again would throw
	 */
	public boolean analysisStillApplies() {
		if (securityTestCaseFactoryAndBuilder == null || readPolicy == null || securityPolicyFilePath == null) {
			return false;
		}
		Set<Path> protectedPaths = new LinkedHashSet<>();
		ComposedSecurityPolicy policyNow = readPolicy(securityPolicyFilePath, projectRoot(), protectedPaths);
		if (!policyNow.equals(readPolicy)) {
			return false;
		}
		protectPoliciesOfOtherTests(policyNow.securityPolicy(), projectRoot(), protectedPaths);
		return protectedPaths.equals(pathsProtectedFromChange)
				&& securityTestCaseFactoryAndBuilder.analysisStillApplies();
	}

	/**
	 * Installs the security settings again for test cases whose analysis already
	 * passed and {@link #analysisStillApplies()} still holds.
	 *
	 * @return this instance.
	 */
	public SecurityPolicyReaderAndDirector rearmTestCases() {
		Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before rearmTestCases()").rearmTestCases();
		return this;
	}

	/**
	 * Publishes the settings of the test cases again, as
	 * {@link TestCaseAbstractFactoryAndBuilder#publishSettingsAgain()} does.
	 */
	public void publishSettingsAgain() {
		Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before publishSettingsAgain()").publishSettingsAgain();
	}
	// </editor-fold>

	// <editor-fold desc="Accessor">

	/**
	 * Returns the factory that createTestCases built, for a caller that inspects
	 * the pipeline rather than running it.
	 * <p>
	 * Description: Published in 2.1.0 and kept for one release cycle, since
	 * removing it would stop an exercise repository that calls it from compiling.
	 * Nothing inside Ares needs it.
	 *
	 * @since 2.1.0
	 * @author Markus Paulsen
	 * @deprecated inspect the pipeline through its own methods instead; this
	 *             accessor is removed after 2.2.x.
	 * @return the factory, never {@code null}
	 */
	@Deprecated(since = "2.2.2", forRemoval = true)
	@Nonnull
	public TestCaseAbstractFactoryAndBuilder factoryAndBuilder() {
		return Objects.requireNonNull(this.securityTestCaseFactoryAndBuilder,
				"createTestCases() must be called before factoryAndBuilder()");
	}
	// </editor-fold>

	// <editor-fold desc="Builder">
	public static Builder builder() {
		return new Builder();
	}

	public static class Builder {
		@Nullable
		private Path securityPolicyFilePath;
		@Nullable
		private Path projectFolderPath;
		@Nonnull
		private Path withinPath = Path.of("");
		/**
		 * Finds the policy files the other tests of this run name, given the test
		 * classes the policy lists.
		 */
		@Nonnull
		private Function<List<String>, Collection<Path>> otherPolicyFilePaths = testClasses -> List.of();

		/** The presets the test's annotation adds; empty for none. */
		@Nonnull
		private List<SecurityPolicyPreset> annotationPresets = List.of();
		/** Test class names a build plugin found in the test output folders. */
		@Nonnull
		private List<String> additionalTestClasses = List.of();

		@Nonnull
		public Builder securityPolicyFilePath(@Nullable Path securityPolicyFilePath) {
			this.securityPolicyFilePath = securityPolicyFilePath;
			return this;
		}

		@Nonnull
		public Builder projectFolderPath(@Nullable Path projectFolderPath) {
			this.projectFolderPath = projectFolderPath;
			return this;
		}

		@Nonnull
		public Builder withinPath(@Nonnull Path withinPath) {
			this.withinPath = Objects.requireNonNull(withinPath, "withinPath must not be null");
			return this;
		}

		/**
		 * Sets how to find the policy files the other tests of this run use, so that
		 * they are protected from change as well. It is given the test classes the
		 * policy lists, after the policy was read.
		 *
		 * @param otherPolicyFilePaths finds the policy files, as their tests name them
		 * @return this builder
		 */
		@Nonnull
		public Builder otherPolicyFilePaths(@Nonnull Function<List<String>, Collection<Path>> otherPolicyFilePaths) {
			this.otherPolicyFilePaths = Objects.requireNonNull(otherPolicyFilePaths,
					"otherPolicyFilePaths must not be null");
			return this;
		}

		/**
		 * Sets the presets the test's annotation adds to the policy file.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param annotationPresets the presets; must not be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder annotationPresets(@Nonnull List<SecurityPolicyPreset> annotationPresets) {
			this.annotationPresets = List
					.copyOf(Objects.requireNonNull(annotationPresets, "annotationPresets must not be null"));
			return this;
		}

		/**
		 * Sets the test class names a build plugin found in the test output folders.
		 *
		 * @param additionalTestClasses the test class names; must not be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder additionalTestClasses(@Nonnull List<String> additionalTestClasses) {
			this.additionalTestClasses = List
					.copyOf(Objects.requireNonNull(additionalTestClasses, "additionalTestClasses must not be null"));
			return this;
		}

		/**
		 * Builds the reader and director from the values set.
		 *
		 * @return the new SecurityPolicyReaderAndDirector.
		 * @throws SecurityException if presets are set without a policy file.
		 */
		@Nonnull
		public SecurityPolicyReaderAndDirector build() {
			return new SecurityPolicyReaderAndDirector(securityPolicyFilePath, projectFolderPath, withinPath,
					annotationPresets, otherPolicyFilePaths, additionalTestClasses);
		}
	}
	// </editor-fold>
}
