package de.tum.cit.ase.ares.api.policy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.director.SecurityPolicyDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;

/**
 * Security policy file reader and test case director.
 * <p>
 * Description: Handles the reading of a security policy from a security policy
 * file and manages the respective creation, the writing, and the execution of
 * security test cases. Acts as a client of the Abstract Factory Design Pattern,
 * and a director in the Builder Design Pattern.
 * <p>
 * Design Rationale: By separating the responsibilities of file reading and test
 * case management, this class adheres to the Single Responsibility Principle,
 * ensuring that each component handles its specific functionality.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 * @see <a href=
 *      "https://refactoring.guru/design-patterns/abstract-factory">Abstract
 *      Factory Design Pattern</a>
 * @see <a href="https://refactoring.guru/design-patterns/builder">Builder
 *      Design Pattern</a>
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

	/**
	 * The manager for creating and handling security test cases.
	 */
	@Nullable
	private TestCaseAbstractFactoryAndBuilder securityTestCaseFactoryAndBuilder;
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
	 * presets a test's annotation names.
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
		this.securityPolicyFilePath = securityPolicyFilePath;
		this.projectFolderPath = projectFolderPath;
		this.withinPath = Objects.requireNonNull(withinPath, "withinPath must not be null");
		this.annotationPresets = List
				.copyOf(Objects.requireNonNull(annotationPresets, "annotationPresets must not be null"));
		if (!this.annotationPresets.isEmpty()
				&& (securityPolicyFilePath == null || securityPolicyFilePath.toString().isEmpty())) {
			throw new SecurityException(
					Messages.localized("security.policy.annotation.presets.without.file", this.annotationPresets));
		}
	}
	// </editor-fold>

	// <editor-fold desc="Create method">

	/**
	 * Creates the security test cases.
	 * <p>
	 * Reading the policy and directing it use one project root: the project folder,
	 * or the current working directory when none was given. So
	 * {@code ${PROJECT_ROOT}} in the policy names the directory the tests are made
	 * for, not the folder the policy file sits in.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return this instance.
	 */
	public SecurityPolicyReaderAndDirector createTestCases() {
		Path projectRoot = projectFolderPath == null ? Path.of("").toAbsolutePath() : projectFolderPath;
		@Nullable
		SecurityPolicy securityPolicy = null;
		@Nullable
		Path policyFileName = null;
		@Nonnull
		List<Path> pathsProtectedFromChange = List.of();
		if (securityPolicyFilePath != null && !securityPolicyFilePath.toString().isEmpty()) {
			@Nonnull
			Path nonNullPolicyPath = securityPolicyFilePath;
			realPolicyPath(nonNullPolicyPath);
			securityPolicyReader = SecurityPolicyReader.selectSecurityPolicyReader(nonNullPolicyPath, projectRoot);
			ComposedSecurityPolicy composed = securityPolicyReader.readComposedSecurityPolicyFrom(nonNullPolicyPath,
					annotationPresets);
			securityPolicy = composed.securityPolicy();
			pathsProtectedFromChange = composed.policyFiles().stream()
					.map(SecurityPolicyReaderAndDirector::realPolicyPath).toList();
			policyFileName = nonNullPolicyPath.getFileName();
		}
		securityPolicyDirector = SecurityPolicyDirector.selectSecurityPolicyDirector(securityPolicy);
		this.securityTestCaseFactoryAndBuilder = securityPolicyDirector.createTestCases(securityPolicy, projectRoot,
				withinPath);
		if (policyFileName != null) {
			this.securityTestCaseFactoryAndBuilder.namePolicyFile(policyFileName.toString());
		}
		this.securityTestCaseFactoryAndBuilder.protectFromChange(pathsProtectedFromChange);
		return this;
	}

	/**
	 * Resolves the policy file to its real location, links included, so that the
	 * file-system checks recognise it under any name. A file that cannot be
	 * resolved stops the run, as it could then not be protected.
	 *
	 * @param policyPath the policy file named by the test
	 * @return the real path of the policy file
	 */
	@Nonnull
	private static Path realPolicyPath(@Nonnull Path policyPath) {
		try {
			return policyPath.toRealPath();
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
		/** The presets the test's annotation adds; empty for none. */
		@Nonnull
		private List<SecurityPolicyPreset> annotationPresets = List.of();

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
		 * Builds the reader and director from the values set.
		 *
		 * @return the new SecurityPolicyReaderAndDirector.
		 * @throws SecurityException if presets are set without a policy file.
		 */
		@Nonnull
		public SecurityPolicyReaderAndDirector build() {
			return new SecurityPolicyReaderAndDirector(securityPolicyFilePath, projectFolderPath, withinPath,
					annotationPresets);
		}
	}
	// </editor-fold>
}
