package de.tum.cit.ase.ares.api.policy;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.policy.director.SecurityPolicyDirector;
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

	/**
	 * Where the bytecode under test lies, relative to the build output.
	 */
	@Nonnull
	private final Path withinPath;

	/**
	 * A policy already read from the policy file, used instead of reading the file
	 * again; {@code null} reads the file.
	 */
	@Nullable
	private SecurityPolicy alreadyReadPolicy;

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

	public SecurityPolicyReaderAndDirector(@Nullable Path securityPolicyFilePath, @Nullable Path projectFolderPath,
			@Nonnull Path withinPath) {
		this.securityPolicyFilePath = securityPolicyFilePath;
		this.projectFolderPath = projectFolderPath;
		this.withinPath = Objects.requireNonNull(withinPath, "withinPath must not be null");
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
		if (alreadyReadPolicy != null) {
			securityPolicy = alreadyReadPolicy;
		} else if (securityPolicyFilePath != null && !securityPolicyFilePath.toString().isEmpty()) {
			@Nonnull
			Path nonNullPolicyPath = securityPolicyFilePath;
			securityPolicyReader = SecurityPolicyReader.selectSecurityPolicyReader(nonNullPolicyPath, projectRoot);
			securityPolicy = securityPolicyReader.readSecurityPolicyFrom(nonNullPolicyPath);
		}
		securityPolicyDirector = SecurityPolicyDirector.selectSecurityPolicyDirector(securityPolicy);
		this.securityTestCaseFactoryAndBuilder = securityPolicyDirector.createTestCases(securityPolicy, projectRoot,
				withinPath);
		return this;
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
		@Nullable
		private SecurityPolicy alreadyReadPolicy;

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
		 * Uses a policy already read from the policy file, so the file is not read
		 * again when the test cases are created.
		 *
		 * @param alreadyReadPolicy the policy, or {@code null} to read the file
		 * @return this builder
		 */
		@Nonnull
		public Builder alreadyReadPolicy(@Nullable SecurityPolicy alreadyReadPolicy) {
			this.alreadyReadPolicy = alreadyReadPolicy;
			return this;
		}

		@Nonnull
		public SecurityPolicyReaderAndDirector build() {
			SecurityPolicyReaderAndDirector built = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath, withinPath);
			built.alreadyReadPolicy = alreadyReadPolicy;
			return built;
		}
	}
	// </editor-fold>
}
