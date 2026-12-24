package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">

import java.io.IOException;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.tngtech.archunit.core.domain.JavaClasses;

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
	 * Executes the architecture test case.
	 */
	/**
	 * Cache of per-({@link JavaArchitectureTestCaseSupported}, {@code JavaClasses})
	 * outcomes. Each entry is either {@code Optional.empty()} for a clean rule or
	 * {@code Optional.of(AssertionError)} captured from the first evaluation.
	 * Subsequent invocations replay the cached outcome instead of re-scanning.
	 * Keyed on category name plus {@code System.identityHashCode} of the
	 * {@code JavaClasses}; {@code JavaClasses} is rebuilt at most once per JVM fork
	 * by {@code ArchitectureMode.getJavaClasses(classPath)}, so the identity is
	 * stable for the fork's lifetime.
	 */
	/**
	 * Cache of per-({@link JavaArchitectureTestCaseSupported}, {@code JavaClasses})
	 * outcomes. Each entry is either {@code Optional.empty()} (no violation) or
	 * {@code Optional.of(SecurityException)} pre-parsed from the first evaluation.
	 * Storing the already-parsed exception lets cached re-throws skip
	 * {@link JavaArchitectureTestCase#parseErrorMessage(AssertionError)} entirely.
	 * Keyed on category name plus {@code System.identityHashCode} of the
	 * {@code JavaClasses}; that instance is rebuilt at most once per JVM fork.
	 */
	// The cached value is a FutureTask rather than the plain outcome so that the
	// expensive
	// ArchUnit check does not run inside computeIfAbsent: computeIfAbsent only
	// allocates the task
	// and returns immediately, releasing the map's bin lock, while the actual
	// evaluation happens
	// in task.run() outside the map. A concurrent caller for the same key sees the
	// same task, so
	// the check still runs at most once and the second caller simply blocks on
	// task.get().
	private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.FutureTask<java.util.Optional<SecurityException>>> RULE_OUTCOME_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
	private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.FutureTask<java.util.Optional<SecurityException>>> PACKAGE_OUTCOME_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

	/**
	 * Per-instance identity tokens for the analysed {@link JavaClasses}. Replaces
	 * {@code System.identityHashCode}, whose 32-bit value could collide between two
	 * distinct instances within one JVM and mis-serve a cached security verdict. An
	 * {@link java.util.IdentityHashMap} keyed on the actual instance gives a
	 * guaranteed-unique token per distinct {@code JavaClasses}.
	 */
	private static final java.util.Map<JavaClasses, String> JAVA_CLASSES_TOKENS = new java.util.IdentityHashMap<>();
	private static final java.util.concurrent.atomic.AtomicLong JAVA_CLASSES_TOKEN_SEQUENCE = new java.util.concurrent.atomic.AtomicLong();

	private static String javaClassesToken(JavaClasses javaClasses) {
		synchronized (JAVA_CLASSES_TOKENS) {
			return JAVA_CLASSES_TOKENS.computeIfAbsent(javaClasses,
					key -> "jc" + JAVA_CLASSES_TOKEN_SEQUENCE.incrementAndGet());
		}
	}

	/**
	 * Runs the rule once per configuration and replays its outcome afterwards. The
	 * key holds the rule, the exempt classes, the checked classes, the message
	 * language and, for package imports, the permitted packages and the test
	 * classes, so runs that differ in any of them never share an outcome.
	 *
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 * @throws SecurityException if the rule finds a violation
	 */
	@Override
	public void executeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		String allowedClassesSignature = unambiguousSignature(
				getAllowedClasses().stream().map(ClassPermission::className));
		java.util.concurrent.FutureTask<java.util.Optional<SecurityException>> task;
		if (supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT) {
			String allowedSignature = unambiguousSignature(
					allowedPackages.stream().map(PackagePermission::importTheFollowingPackage));
			String testClassesSignature = unambiguousSignature(getTestClassNames().stream());
			String pkgKey = allowedSignature + "#" + allowedClassesSignature + "#" + testClassesSignature + "@"
					+ javaClassesToken(javaClasses) + "#" + messageLanguage();
			task = PACKAGE_OUTCOME_CACHE.computeIfAbsent(pkgKey,
					unusedKey -> new java.util.concurrent.FutureTask<>(() -> runRuleAndCapture(supported)));
		} else {
			String key = supported.name() + "#" + allowedClassesSignature + "@" + javaClassesToken(javaClasses) + "#"
					+ messageLanguage();
			task = RULE_OUTCOME_CACHE.computeIfAbsent(key,
					unusedKey -> new java.util.concurrent.FutureTask<>(() -> runRuleAndCapture(supported)));
		}
		task.run();
		java.util.Optional<SecurityException> cached = awaitOutcome(task);
		if (cached.isPresent()) {
			throw cached.get();
		}
	}

	/**
	 * The language Ares writes its messages in right now, the one
	 * {@link de.tum.cit.ase.ares.api.localization.Messages} reads. A cached refusal
	 * carries its message, so the language belongs to the key.
	 *
	 * @return the language tag
	 */
	@Nonnull
	private static String messageLanguage() {
		return java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY).toLanguageTag();
	}

	/**
	 * Waits for a rule evaluation and returns its outcome. An unchecked failure of
	 * the evaluation is rethrown as it is. An interrupt keeps the thread's
	 * interrupt flag set. Both an interrupt and a checked failure end as a
	 * {@link SecurityException}.
	 *
	 * @param task the running or finished rule evaluation
	 * @return the violation the rule found, or empty if it found none
	 */
	private static java.util.Optional<SecurityException> awaitOutcome(
			java.util.concurrent.FutureTask<java.util.Optional<SecurityException>> task) {
		try {
			return task.get();
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new SecurityException(Messages.localized("security.architecture.rule.evaluation.interrupted"),
					interrupted);
		} catch (java.util.concurrent.ExecutionException executionFailure) {
			Throwable cause = executionFailure.getCause();
			if (cause instanceof RuntimeException runtimeCause) {
				throw runtimeCause;
			}
			if (cause instanceof Error errorCause) {
				throw errorCause;
			}
			throw new SecurityException(Messages.localized("security.architecture.rule.evaluation.failed"),
					executionFailure);
		}
	}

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
