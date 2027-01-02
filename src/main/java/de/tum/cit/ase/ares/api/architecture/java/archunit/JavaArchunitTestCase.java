package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">

import java.io.IOException;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.util.FileTools;
//</editor-fold>

/**
 * Architecture test case for the Java programming language using Archunit and
 * concrete product of the abstract factory design pattern.
 *
 * @author Sarp Sahinalp
 * @version 2.0.0
 * @see <a href=
 *      "https://refactoring.guru/design-patterns/abstract-factory">Abstract
 *      Factory Design Pattern</a>
 * @since 2.0.0
 */
public class JavaArchunitTestCase extends JavaArchitectureTestCase {

	// <editor-fold desc="Constructors">

	public JavaArchunitTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, null, supervisedPackage,
				supervisedScopeWasDerived);
	}

	public JavaArchunitTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Set<ClassPermission> allowedClasses, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, null, null, allowedClasses,
				supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * Constructs a test case that also knows the test classes, which the supervised
	 * code may not depend on.
	 *
	 * @param javaArchitectureTestCaseSupported the category
	 * @param allowedPackages                   the permitted packages
	 * @param javaClasses                       the classes to check
	 * @param allowedClasses                    the exempt classes
	 * @param testClassNames                    the test class names
	 * @param supervisedPackage                 the scope, or {@code null}
	 * @param supervisedScopeWasDerived         whether it was derived
	 */
	public JavaArchunitTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Set<ClassPermission> allowedClasses, @Nonnull Set<String> testClassNames,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, null, null, allowedClasses,
				testClassNames, supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaArchunitTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, (String) null, false);
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @param allowedClasses                    the classes exempt from the rules
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaArchunitTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Set<ClassPermission> allowedClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, allowedClasses, (String) null, false);
	}

	// </editor-fold>

	// <editor-fold desc="Write security test case methods">

	/**
	 * Formats the permitted packages for the generated test, as
	 * {@link #allowedPackagesAsCopiedCode()} describes.
	 */
	private String allowedPackagesAsCode() {
		return allowedPackagesAsCopiedCode();
	}

	/**
	 * Formats the JavaClasses structure as a Java-literal
	 * ClassFileImporter.importPackages(...) String.
	 * <p>
	 * The generated test asks at runtime rather than carrying an answer. It used to
	 * emit the packages observed when it was written, which during precompile is
	 * nothing at all, so it emitted {@code importPackages()} with no arguments:
	 * every rule then checked an empty set of classes and passed, leaving the suite
	 * green and enforcing nothing.
	 */
	private String javaClassesAsCode() {
		String scope = getSupervisedPackage();
		if (scope == null || scope.isBlank()) {
			throw new SecurityException(Messages.localized("security.architecture.scope.missing"));
		}
		String entryPoint = isSupervisedScopeWasDerived() ? "validated" : "pinned";
		return "JavaArchunitSupervisedClasses." + entryPoint + "(\"" + scope + "\")";
	}

	/**
	 * Returns the content of the architecture test case file in the Java
	 * programming language.
	 * <p>
	 * A derived supervised package is refused before any template is read: a
	 * generated file is only written in Precompile, which verifies nothing before
	 * the generated runtime checks use the package.
	 *
	 * @throws SecurityException if the supervised package was derived
	 */
	@Override
	@Nonnull
	public String writeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		if (isSupervisedScopeWasDerived()) {
			throw new SecurityException(
					Messages.localized("security.precompile.scope.derived", getSupervisedPackage()));
		}
		try {
			String testWithPlaceholders = FileTools
					.readRuleFile(FileTools.readFile(FileTools.resolveFileOnSourceDirectory("templates", "architecture",
							"java", "archunit", "rules",
							((JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported).name() + ".txt")))
					.stream().reduce("", (acc, line) -> acc + line + "\n");
			return testWithPlaceholders.replace("${allowedPackages}", allowedPackagesAsCode())
					.replace("${testClassNames}", testClassNamesAsCode())
					.replace("${javaClasses}", javaClassesAsCode());
		} catch (AssertionError | IOException e) {
			throw new SecurityException(Messages.localized("architecture.illegal.statement", e.getMessage()));
		}
	}
	// </editor-fold>

	// <editor-fold desc="Execute security test case methods">

	/**
	 * Checks the rule, once per test JVM for the same classes and permissions.
	 *
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 * @throws SecurityException if the rule finds a violation
	 */
	@Override
	public void executeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		judgeOnce(ArchitectureMode.ARCHUNIT,
				() -> runRuleAndCapture((JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported));
	}

	/**
	 * Checks the rule against the classes.
	 *
	 * @param supported the rule
	 * @return the refusal, or nothing if the classes keep the rule
	 */
	private java.util.Optional<SecurityException> runRuleAndCapture(JavaArchitectureTestCaseSupported supported) {
		try {
			// Route through the allow-aware rule so allow-listed (essential/test) classes
			// are exempt; an empty allow-list reproduces the original behaviour.
			JavaArchunitTestCaseCollection
					.allowAwareRuleFor(supported, getAllowedClasses(), JavaArchunitTestCaseCollection
							.withOwnPackages(allowedPackages, javaClasses, getAllowedClasses()), getTestClassNames())
					.check(javaClasses);
			return java.util.Optional.empty();
		} catch (AssertionError ae) {
			try {
				JavaArchitectureTestCase.parseErrorMessage(ae, getTestClassNames());
				return java.util.Optional.empty();
			} catch (SecurityException parsed) {
				return java.util.Optional.of(parsed);
			}
		}
	}
	// </editor-fold>

	// <editor-fold desc="Builder">

	/**
	 * Creates a new builder instance for constructing JavaArchitectureTestCase
	 * objects.
	 *
	 * @return A new Builder instance
	 * @author Sarp Sahinalp
	 * @since 2.0.0
	 */
	@Nonnull
	public static JavaArchunitTestCase.Builder archunitBuilder() {
		return new JavaArchunitTestCase.Builder();
	}

	/**
	 * Builder for the Java architecture test case.
	 */
	public static class Builder {
		@Nullable
		private JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported;
		@Nullable
		private JavaClasses javaClasses;
		@Nullable
		private Set<PackagePermission> allowedPackages;
		@Nonnull
		private Set<ClassPermission> allowedClasses = Set.of();
		/** The binary names of the test classes; empty unless set. */
		@Nonnull
		private Set<String> testClassNames = Set.of();
		@Nullable
		private String supervisedPackage;
		private boolean supervisedScopeWasDerived;

		/**
		 * Records the test classes the supervised code may not depend on.
		 *
		 * @param testClassNames the binary names of the test classes
		 * @return this builder
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder testClassNames(@Nonnull Set<String> testClassNames) {
			this.testClassNames = Objects.requireNonNull(testClassNames, "testClassNames must not be null");
			return this;
		}

		/**
		 * Records the scope the generated test asks for at runtime.
		 *
		 * @param supervisedPackage the supervised scope
		 * @return this builder
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder supervisedPackage(@Nullable String supervisedPackage) {
			this.supervisedPackage = supervisedPackage;
			return this;
		}

		/**
		 * Records whether that scope was derived rather than pinned, which decides
		 * whether the generated test checks it against the whole compiled output.
		 *
		 * @param supervisedScopeWasDerived whether the scope was derived
		 * @return this builder
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder supervisedScopeWasDerived(boolean supervisedScopeWasDerived) {
			this.supervisedScopeWasDerived = supervisedScopeWasDerived;
			return this;
		}

		/**
		 * Sets the architecture test case type supported by this instance.
		 *
		 * @param javaArchitectureTestCaseSupported The type of architecture test case
		 *                                          to support
		 * @return This builder instance for method chaining
		 * @throws SecurityException if the parameter is null
		 * @author Sarp Sahinalp
		 * @since 2.0.0
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder javaArchitectureTestCaseSupported(
				@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported) {
			this.javaArchitectureTestCaseSupported = Objects.requireNonNull(javaArchitectureTestCaseSupported,
					"javaArchitecturalTestCaseSupported must not be null");
			return this;
		}

		/**
		 * Sets the Java classes to be analysed by this architecture test case.
		 *
		 * @param javaClasses Collection of Java classes for analysis
		 * @return This builder instance for method chaining
		 * @author Sarp Sahinalp
		 * @since 2.0.0
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder javaClasses(@Nonnull JavaClasses javaClasses) {
			this.javaClasses = Objects.requireNonNull(javaClasses, "javaClasses must not be null");
			return this;
		}

		/**
		 * Sets the allowed package permissions.
		 *
		 * @param allowedPackages Set of package permissions that should be allowed
		 * @return This builder instance for method chaining
		 * @author Sarp Sahinalp
		 * @since 2.0.0
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder allowedPackages(@Nonnull Set<PackagePermission> allowedPackages) {
			this.allowedPackages = Objects.requireNonNull(allowedPackages, "allowedPackages must not be null");
			return this;
		}

		/**
		 * Sets the allowed (exempt) class permissions.
		 *
		 * @param allowedClasses Set of class permissions exempt from the rules
		 * @return This builder instance for method chaining
		 * @author Markus Paulsen
		 * @since 2.0.0
		 */
		@Nonnull
		public JavaArchunitTestCase.Builder allowedClasses(@Nonnull Set<ClassPermission> allowedClasses) {
			this.allowedClasses = Objects.requireNonNull(allowedClasses, "allowedClasses must not be null");
			return this;
		}

		/**
		 * Builds and returns a new JavaArchitectureTestCase instance with the
		 * configured properties.
		 *
		 * @return A new JavaArchitectureTestCase instance
		 * @throws SecurityException if required parameters are missing
		 * @author Sarp Sahinalp
		 * @since 2.0.0
		 */
		@Nonnull
		public JavaArchunitTestCase build() {
			return new JavaArchunitTestCase(
					Objects.requireNonNull(javaArchitectureTestCaseSupported,
							"javaArchitecturalTestCaseSupported must not be null"),
					Objects.requireNonNull(allowedPackages, "allowedPackages must not be null"),
					Objects.requireNonNull(javaClasses, "javaClasses must not be null"), allowedClasses, testClassNames,
					supervisedPackage, supervisedScopeWasDerived);
		}
	}
	// </editor-fold>
}
