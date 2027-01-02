package de.tum.cit.ase.ares.api.architecture.java.wala;

//<editor-fold desc="Imports">

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;

import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.util.FileTools;
//</editor-fold>

/**
 * Architecture test case for the Java programming language using WALA and
 * concrete product of the abstract factory design pattern.
 *
 * @author Sarp Sahinalp
 * @version 2.0.0
 * @see <a href=
 *      "https://refactoring.guru/design-patterns/abstract-factory">Abstract
 *      Factory Design Pattern</a>
 * @since 2.0.0
 */
public class JavaWalaTestCase extends JavaArchitectureTestCase {

	// <editor-fold desc="Constructors">

	/**
	 * Lazy supplier of the WALA call graph used for rule checks.
	 * <p>
	 * When constructed via the eager-CallGraph constructor (kept for backward
	 * compatibility), this is a thunk over the already-resolved instance. When
	 * constructed via the supplier-based constructor (used by {@code JavaCreator}),
	 * the call graph is built only on the first cache miss in
	 * {@link #runRuleAndCapture}, so JVM forks whose rule outcomes are entirely
	 * served from disk never pay the call-graph construction cost.
	 */
	@Nonnull
	private final Supplier<CallGraph> callGraphSupplier;

	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, supervisedPackage,
				supervisedScopeWasDerived);
		this.callGraphSupplier = () -> callGraph;
	}

	/**
	 * Eager variant that also carries the allow-listed (exempt) classes.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, allowedClasses, Set.of(),
				supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * Eager variant that also knows the test classes, which the package-import rule
	 * keeps the supervised code away from.
	 *
	 * @param javaArchitectureTestCaseSupported the category
	 * @param allowedPackages                   the permitted packages
	 * @param javaClasses                       the classes to check
	 * @param callGraph                         the call graph
	 * @param allowedClasses                    the exempt classes
	 * @param testClassNames                    the test class names
	 * @param supervisedPackage                 the scope, or {@code null}
	 * @param supervisedScopeWasDerived         whether it was derived
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses,
			@Nonnull Set<String> testClassNames, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, null, allowedClasses,
				testClassNames, supervisedPackage, supervisedScopeWasDerived);
		this.callGraphSupplier = () -> callGraph;
	}

	/**
	 * Lazy variant: defer call-graph construction until the rule outcome is
	 * actually needed. Used by {@code JavaCreator.javaCreate} so that disk-cached
	 * rule outcomes can short-circuit before WALA touches the bytecode.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, /* callGraph */ null, supervisedPackage,
				supervisedScopeWasDerived);
		this.callGraphSupplier = callGraphSupplier;
	}

	/**
	 * Lazy variant that also carries the allow-listed (exempt) classes, used by the
	 * runtime execution path.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, allowedClasses,
				Set.of(), supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * Lazy variant that also knows the test classes.
	 *
	 * @param javaArchitectureTestCaseSupported the category
	 * @param allowedPackages                   the permitted packages
	 * @param javaClasses                       the classes to check
	 * @param callGraphSupplier                 the lazy call graph
	 * @param allowedClasses                    the exempt classes
	 * @param testClassNames                    the test class names
	 * @param supervisedPackage                 the scope, or {@code null}
	 * @param supervisedScopeWasDerived         whether it was derived
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses,
			@Nonnull Set<String> testClassNames, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, null, null, allowedClasses,
				testClassNames, supervisedPackage, supervisedScopeWasDerived);
		this.callGraphSupplier = callGraphSupplier;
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
	 * @param callGraph                         the eagerly resolved call graph
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, (String) null, false);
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
	 * @param callGraph                         the eagerly resolved call graph
	 * @param allowedClasses                    the classes exempt from the rules
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, allowedClasses, (String) null,
				false);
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
	 * @param callGraphSupplier                 the lazy call graph
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, (String) null, false);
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
	 * @param callGraphSupplier                 the lazy call graph
	 * @param allowedClasses                    the classes exempt from the rules
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, allowedClasses,
				(String) null, false);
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
	 * Mirrors the ArchUnit emission and for the same reason: the packages observed
	 * when the file was written are empty during precompile, so this used to emit
	 * {@code importPackages()} with no arguments and every rule then checked
	 * nothing.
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
	 * Asks the generated WALA test for the call graph of the supervised package,
	 * which it builds once from the compiled supervised classes and shares between
	 * its checks.
	 */
	private String callGraphAsCode() {
		return "supervisedCallGraph(\"" + getSupervisedPackage() + "\")";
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
							"java", "wala", "rules",
							((JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported).name() + ".txt")))
					.stream().reduce("", (acc, line) -> acc + line + "\n");
			return testWithPlaceholders.replace("${allowedPackages}", allowedPackagesAsCode())
					.replace("${testClassNames}", testClassNamesAsCode()).replace("${javaClasses}", javaClassesAsCode())
					.replace("${callGraph}", callGraphAsCode());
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
	 * @throws SecurityException if the code breaks the rule or cannot be checked
	 */
	@Override
	public void executeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		judgeOnce(ArchitectureMode.WALA, () -> runRuleAndCapture(architectureMode, aopMode));
	}

	/**
	 * Tells whether classes were found but none of them holds any code, as with
	 * interfaces that only declare methods. They can call nothing, and WALA finds
	 * no entry point in them. No class at all is not meant: the scope may then be
	 * wrong.
	 *
	 * @param classes the analysed classes
	 * @return whether there are classes, all without code
	 */
	private static boolean declaresOnly(@Nonnull JavaClasses classes) {
		return !classes.isEmpty() && classes.stream().flatMap(javaClass -> javaClass.getCodeUnits().stream())
				.allMatch(codeUnit -> codeUnit.getModifiers().contains(JavaModifier.ABSTRACT));
	}

	/**
	 * Builds the call graph a rule needs, or returns {@code null} for the rules
	 * that work on the classes alone or hand over to ArchUnit. It runs before any
	 * outcome is captured, so a graph that cannot be built fails this run and is
	 * never cached as a verdict on the submission.
	 *
	 * @param supported the rule
	 * @return the call graph, or {@code null}
	 */
	@Nullable
	private CallGraph callGraphFor(@Nonnull JavaArchitectureTestCaseSupported supported) {
		return needsCallGraph(supported) ? callGraphSupplier.get() : null;
	}

	/**
	 * Tells whether a rule follows calls through WALA's call graph.
	 *
	 * @param supported the rule
	 * @return whether it needs the call graph
	 */
	private static boolean needsCallGraph(@Nonnull JavaArchitectureTestCaseSupported supported) {
		return !(supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT
				|| supported == JavaArchitectureTestCaseSupported.NATIVE_CODE
				|| supported == JavaArchitectureTestCaseSupported.AGENT_ATTACH
				|| supported == JavaArchitectureTestCaseSupported.ENVIRONMENT_ACCESS
				|| supported == JavaArchitectureTestCaseSupported.MODULE_SYSTEM
				|| supported == JavaArchitectureTestCaseSupported.JNDI_INJECTION);
	}

	/**
	 * Checks the WALA rule of this case and turns its report into the refusal. A
	 * rule that follows calls passes classes without any code. The call graph is
	 * built before any verdict is captured, so a graph that cannot be built fails
	 * this check and is never kept as a verdict on the submission.
	 *
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 * @return the refusal, or nothing if the classes keep the rule
	 */
	@Nonnull
	private Optional<SecurityException> runRuleAndCapture(@Nonnull String architectureMode, @Nonnull String aopMode) {
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		if (needsCallGraph(supported) && declaresOnly(javaClasses)) {
			return Optional.empty();
		}
		CallGraph cg = callGraphFor(supported);
		try {
			Set<ClassPermission> exemptClasses = getAllowedClasses();
			switch (supported) {
			case FILESYSTEM_INTERACTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_FILE_SYSTEM,
					cg, exemptClasses);
			case NETWORK_CONNECTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_NETWORK, cg,
					exemptClasses);
			case COMMAND_EXECUTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_EXECUTE_COMMANDS, cg,
					exemptClasses);
			case THREAD_CREATION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS, cg,
					exemptClasses);
			case PACKAGE_IMPORT -> JavaWalaTestCaseCollection
					.noClassMustImportForbiddenPackages(
							de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection
									.withOwnPackages(allowedPackages, javaClasses, exemptClasses),
							exemptClasses, getTestClassNames())
					.check(javaClasses);
			case REFLECTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION, cg,
					exemptClasses);
			case TERMINATE_JVM -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM, cg,
					exemptClasses);
			case SERIALIZATION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_SERIALIZE, cg, exemptClasses);
			case CLASS_LOADING -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_CLASSLOADERS, cg,
					exemptClasses);
			case NATIVE_CODE, AGENT_ATTACH, ENVIRONMENT_ACCESS, MODULE_SYSTEM, JNDI_INJECTION ->
				// WALA's call-graph approach needs JDK methods inside the analysis scope to
				// trace a path from student code to a forbidden API. For these categories the
				// forbidden APIs (Runtime.load, ManagementFactory, java.lang.Module,
				// javax.naming, …) live in JDK packages outside the application analysis
				// scope. ArchUnit's class-level scan does see them — delegate.
				de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCase.archunitBuilder()
						.javaArchitectureTestCaseSupported(
								(JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported)
						.javaClasses(this.javaClasses).allowedPackages(this.allowedPackages)
						.allowedClasses(exemptClasses).testClassNames(getTestClassNames())
						.supervisedPackage(getSupervisedPackage())
						.supervisedScopeWasDerived(isSupervisedScopeWasDerived()).build()
						.executeArchitectureTestCase(architectureMode, aopMode);
			default -> throw new SecurityException(
					Messages.localized("security.common.unsupported.operation", this.architectureTestCaseSupported));
			}
			return Optional.empty();
		} catch (AssertionError ae) {
			try {
				JavaArchitectureTestCase.parseErrorMessage(ae, getTestClassNames());
			} catch (SecurityException parsed) {
				return Optional.of(parsed);
			}
			// A WALA rule raises an AssertionError only for a detected violation. If
			// parseErrorMessage did not re-throw it as a SecurityException, fail closed by
			// surfacing the violation rather than silently treating it as a clean pass.
			return Optional.of(new SecurityException(ae.getMessage(), ae));
		} catch (SecurityException sec) {
			// The NATIVE_CODE/etc. branch delegates to ArchUnit which throws
			// SecurityException
			// directly. Preserve and cache.
			return Optional.of(sec);
		}
	}

	private void checkWalaRule(WalaRule rule, CallGraph callGraph, Set<ClassPermission> exemptClasses) {
		rule.checkDirectAccesses(javaClasses, exemptClasses, callGraph.getClassHierarchy());
		rule.check(callGraph, exemptClasses);
	}
	// </editor-fold>

	// <editor-fold desc="Builder">

	/**
	 * Creates a new builder instance for constructing JavaArchitectureTestCase
	 * objects.
	 *
	 * @since 2.0.0
	 * @author Sarp Sahinalp
	 * @return A new Builder instance
	 */
	@Nonnull
	public static JavaWalaTestCase.Builder walaBuilder() {
		return new JavaWalaTestCase.Builder();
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
		private CallGraph callGraph;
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
		public JavaWalaTestCase.Builder testClassNames(@Nonnull Set<String> testClassNames) {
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
		public JavaWalaTestCase.Builder supervisedPackage(@Nullable String supervisedPackage) {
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
		public JavaWalaTestCase.Builder supervisedScopeWasDerived(boolean supervisedScopeWasDerived) {
			this.supervisedScopeWasDerived = supervisedScopeWasDerived;
			return this;
		}

		/**
		 * Sets the architecture test case type supported by this instance.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param javaArchitectureTestCaseSupported The type of architecture test case
		 *                                          to support
		 * @return This builder instance for method chaining
		 * @throws SecurityException if the parameter is null
		 */
		@Nonnull
		public JavaWalaTestCase.Builder javaArchitectureTestCaseSupported(
				@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported) {
			this.javaArchitectureTestCaseSupported = Objects.requireNonNull(javaArchitectureTestCaseSupported,
					"javaArchitecturalTestCaseSupported must not be null");
			return this;
		}

		/**
		 * Sets the Java classes to be analysed by this architecture test case.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param javaClasses Collection of Java classes for analysis
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder javaClasses(@Nonnull JavaClasses javaClasses) {
			this.javaClasses = Objects.requireNonNull(javaClasses, "javaClasses must not be null");
			return this;
		}

		/**
		 * Sets the call graph to be used for analysis. Required for WALA mode but not
		 * for ARCHUNIT mode.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param callGraph Call graph representing method relationships
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder callGraph(@Nullable CallGraph callGraph) {
			this.callGraph = callGraph;
			return this;
		}

		/**
		 * Sets the allowed package permissions.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param allowedPackages Set of package permissions that should be allowed
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder allowedPackages(@Nonnull Set<PackagePermission> allowedPackages) {
			this.allowedPackages = Objects.requireNonNull(allowedPackages, "allowedPackages must not be null");
			return this;
		}

		/**
		 * Sets the allowed (exempt) class permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param allowedClasses Set of class permissions exempt from the rules
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder allowedClasses(@Nonnull Set<ClassPermission> allowedClasses) {
			this.allowedClasses = Objects.requireNonNull(allowedClasses, "allowedClasses must not be null");
			return this;
		}

		/**
		 * Builds and returns a new JavaArchitectureTestCase instance with the
		 * configured properties.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @return A new JavaArchitectureTestCase instance
		 * @throws SecurityException if required parameters are missing
		 */
		@Nonnull
		public JavaWalaTestCase build() {
			return new JavaWalaTestCase(
					Objects.requireNonNull(javaArchitectureTestCaseSupported,
							"javaArchitecturalTestCaseSupported must not be null"),
					Objects.requireNonNull(allowedPackages, "allowedPackages must not be null"),
					Objects.requireNonNull(javaClasses, "javaClasses must not be null"),
					Objects.requireNonNull(callGraph, "callGraph must not be null"), allowedClasses, testClassNames,
					supervisedPackage, supervisedScopeWasDerived);
		}
	}
	// </editor-fold>
}
