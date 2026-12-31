package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.conditions.ArchConditions;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;
import de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
//</editor-fold>

/**
 * Collection of security test cases that analyse Java applications using
 * Archunit framework. This class provides static methods to verify that
 * analysed code does not: - Use reflection - Access file system - Access
 * network - Terminate JVM - Execute system commands - Create threads
 */
public final class JavaArchunitTestCaseCollection {

	// <editor-fold desc="Constructor">
	private JavaArchunitTestCaseCollection() {
		throw new SecurityException(Messages.localized("security.general.utility.initialization",
				JavaArchunitTestCaseCollection.class.getSimpleName()));
	}
	// </editor-fold>

	// <editor-fold desc="Tool methods">

	/**
	 * Converts Java-style arrays in a method signature to the JNI style ArchUnit
	 * uses, so {@code java.lang.String[]} becomes {@code [Ljava.lang.String;} and
	 * {@code byte[]} becomes {@code [B}. Primitive arrays come first, as the last
	 * pattern would match them too. Every rule asks this for every access, so a
	 * signature without {@code []} is returned at once.
	 *
	 * @param signature the method signature with Java-style array notation
	 * @return the signature with JNI-style array notation
	 */
	private static String convertArrayNotation(String signature) {
		if (!signature.contains("[]")) {
			return signature;
		}
		String result = signature;
		result = result.replace("byte[]", "[B");
		result = result.replace("short[]", "[S");
		result = result.replace("int[]", "[I");
		result = result.replace("long[]", "[J");
		result = result.replace("float[]", "[F");
		result = result.replace("double[]", "[D");
		result = result.replace("boolean[]", "[Z");
		result = result.replace("char[]", "[C");
		result = result.replaceAll("([a-zA-Z_$][a-zA-Z0-9_.$]*)\\[\\]", "[L$1;");
		return result;
	}

	private static ArchRule createNoClassShouldHaveMethodRule(String ruleName, Path methodsFilePath) {
		return createNoClassShouldHaveMethodRule(ruleName, methodsFilePath, Set.of());
	}

	/**
	 * Builds a "no class should call the forbidden methods" rule, exempting the
	 * allow-listed classes via {@code .that(...)}. With an empty allow-list the
	 * predicate matches every class, so the rule behaves exactly as the unfiltered
	 * variant (used by the static constants / generated-template path).
	 */
	private static ArchRule createNoClassShouldHaveMethodRule(String ruleName, Path methodsFilePath,
			Set<ClassPermission> allowedClasses) {
		return ArchRuleDefinition.noClasses().that(isNotAllowedClass(allowedClasses))
				.should(new TransitivelyAccessesMethodsCondition(new DescribedPredicate<>(ruleName) {
					private Set<String> exactForbiddenMethods;

					private Set<String> forbiddenMethodPrefixes;

					/**
					 * The exact entries by {@link #callOf}, so only those are tried on a subclass.
					 */
					private Map<String, List<String>> forbiddenMethodsByCall;

					@Override
					public boolean test(JavaAccess<?> javaAccess) {
						if (exactForbiddenMethods == null) {
							Set<String> forbiddenMethods = ForbiddenMethodMatcher.effectiveMethods(methodsFilePath);
							exactForbiddenMethods = forbiddenMethods.stream().filter(method -> method.indexOf('(') >= 0)
									.collect(Collectors.toUnmodifiableSet());
							forbiddenMethodsByCall = exactForbiddenMethods.stream()
									.collect(Collectors.groupingBy(JavaArchunitTestCaseCollection::callOf));
							forbiddenMethodPrefixes = forbiddenMethods.stream()
									.filter(method -> method.indexOf('(') < 0).collect(Collectors.toUnmodifiableSet());
						}
						String accessedMethod = ForbiddenMethodMatcher
								.canonicalise(convertArrayNotation(javaAccess.getTarget().getFullName()));
						List<String> withSameCall = forbiddenMethodsByCall.getOrDefault(callOf(accessedMethod),
								List.of());
						return exactForbiddenMethods.contains(accessedMethod)
								|| forbiddenMethodPrefixes.stream()
										.anyMatch(method -> ForbiddenMethodMatcher.matches(accessedMethod, method))
								|| withSameCall.stream().anyMatch(
										method -> ForbiddenMethodMatcher.matchesInheritedTarget(javaAccess, method))
								|| ForbiddenMethodMatcher.matchesInheritedImplementation(javaAccess, withSameCall)
								|| ForbiddenMethodMatcher.matchesInheritedImplementation(javaAccess,
										forbiddenMethodPrefixes);
					}
				})).as(ruleName);
	}

	/**
	 * Returns a method's name and parameters without its class.
	 *
	 * @param method the full name with parameters
	 * @return the part after the class, or the whole text of a field access
	 */
	private static String callOf(String method) {
		int parameters = method.indexOf('(');
		return parameters < 0 ? method : method.substring(method.lastIndexOf('.', parameters) + 1);
	}

	/**
	 * Predicate selecting classes that are NOT on the allow-list, so a rule built
	 * with {@code .that(...)} only applies to non-exempt classes. Exact-name
	 * matching is delegated to {@link ClassPermission#isAllowedClass}.
	 */
	private static DescribedPredicate<JavaClass> isNotAllowedClass(Set<ClassPermission> allowedClasses) {
		return new DescribedPredicate<>("not an allow-listed class") {
			/** Checks whether the policy leaves this class subject to the rule. */
			@Override
			public boolean test(JavaClass javaClass) {
				return !ClassPermission.isAllowedClass(javaClass.getFullName(), allowedClasses);
			}
		};
	}

	/**
	 * Returns the architecture rule for the given category, exempting the
	 * allow-listed classes. Used by the runtime execution path; the static rule
	 * constants above remain unfiltered for the generated-template path.
	 */
	public static ArchRule allowAwareRuleFor(JavaArchitectureTestCaseSupported supported,
			Set<ClassPermission> allowedClasses, Set<PackagePermission> allowedPackages) {
		return allowAwareRuleFor(supported, allowedClasses, allowedPackages, Set.of());
	}

	/**
	 * Returns the architecture rule for the given category, exempting the
	 * allow-listed classes and, for package imports, refusing every dependency on
	 * the named test classes.
	 *
	 * @param supported       the category
	 * @param allowedClasses  the classes the rule does not check
	 * @param allowedPackages the packages that may be imported
	 * @param testClassNames  the binary names of the test classes
	 * @return the rule
	 */
	public static ArchRule allowAwareRuleFor(JavaArchitectureTestCaseSupported supported,
			Set<ClassPermission> allowedClasses, Set<PackagePermission> allowedPackages, Set<String> testClassNames) {
		return switch (supported) {
		case FILESYSTEM_INTERACTION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.file.system.access"),
				FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS, allowedClasses);
		case NETWORK_CONNECTION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.network.access"),
				FileHandlerConstants.ARCHUNIT_NETWORK_METHODS, allowedClasses);
		case THREAD_CREATION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.manipulate.threads"),
				FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS, allowedClasses);
		case COMMAND_EXECUTION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.execute.command"),
				FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS, allowedClasses);
		case PACKAGE_IMPORT -> noClassMustImportForbiddenPackages(allowedPackages, allowedClasses, testClassNames);
		case REFLECTION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.reflection.uses"),
				FileHandlerConstants.ARCHUNIT_REFLECTION_METHODS, allowedClasses);
		case TERMINATE_JVM -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.terminate.jvm"),
				FileHandlerConstants.ARCHUNIT_JVM_TERMINATION_METHODS, allowedClasses);
		case SERIALIZATION -> createNoClassShouldHaveMethodRule(Messages.localized("security.architecture.serialize"),
				FileHandlerConstants.ARCHUNIT_SERIALIZATION_METHODS, allowedClasses);
		case CLASS_LOADING -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.class.loading"),
				FileHandlerConstants.ARCHUNIT_CLASSLOADER_METHODS, allowedClasses);
		case NATIVE_CODE -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.native.code.access"),
				FileHandlerConstants.ARCHUNIT_NATIVE_CODE_METHODS, allowedClasses);
		case AGENT_ATTACH -> createNoClassShouldHaveMethodRule(Messages.localized("security.architecture.agent.attach"),
				FileHandlerConstants.ARCHUNIT_AGENT_ATTACH_METHODS, allowedClasses);
		case ENVIRONMENT_ACCESS -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.environment.access"),
				FileHandlerConstants.ARCHUNIT_ENVIRONMENT_ACCESS_METHODS, allowedClasses);
		case MODULE_SYSTEM -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.module.system.access"),
				FileHandlerConstants.ARCHUNIT_MODULE_SYSTEM_METHODS, allowedClasses);
		case JNDI_INJECTION -> createNoClassShouldHaveMethodRule(
				Messages.localized("security.architecture.jndi.injection"),
				FileHandlerConstants.ARCHUNIT_JNDI_INJECTION_METHODS, allowedClasses);
		};
	}
	// </editor-fold>

	// <editor-fold desc="Dynamic rules">
	// <editor-fold desc="File System related rule">
	/**
	 * This method checks if any class in the given package accesses the file
	 * system.
	 */
	public static final ArchRule NO_CLASS_MUST_ACCESS_FILE_SYSTEM = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.file.system.access"),
			FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS);
	// </editor-fold>

	// <editor-fold desc="Network Connections related rule">
	/**
	 * This method checks if any class in the given package accesses the network.
	 */
	public static final ArchRule NO_CLASS_MUST_ACCESS_NETWORK = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.network.access"), FileHandlerConstants.ARCHUNIT_NETWORK_METHODS);
	// </editor-fold>

	// <editor-fold desc="Thread Creation related rule">
	/**
	 * This method checks if any class in the given package creates threads.
	 */
	public static final ArchRule NO_CLASS_MUST_CREATE_THREADS = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.manipulate.threads"),
			FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS);

	// </editor-fold>

	// <editor-fold desc="Command Execution related rule">
	/**
	 * This method checks if any class in the given package executes commands.
	 */
	public static final ArchRule NO_CLASS_MUST_EXECUTE_COMMANDS = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.execute.command"),
			FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS);
	// </editor-fold>
	// </editor-fold>

	// <editor-fold desc="Semi-dynamic rules">
	// <editor-fold desc="Package Import related rule">
	/**
	 * This method checks if any class in the given package imports forbidden
	 * packages.
	 */
	public static ArchRule noClassMustImportForbiddenPackages(Set<PackagePermission> allowedPackages) {
		return noClassMustImportForbiddenPackages(allowedPackages, Set.of());
	}

	/**
	 * Package-import rule that also exempts the given classes; an empty set changes
	 * nothing. A type named only through a type annotation, such as
	 * {@code @NonNull String}, counts as an import too.
	 *
	 * @param allowedPackages the packages that may be imported
	 * @param allowedClasses  the classes the rule does not check
	 * @return the rule
	 */
	public static ArchRule noClassMustImportForbiddenPackages(Set<PackagePermission> allowedPackages,
			Set<ClassPermission> allowedClasses) {
		return noClassMustImportForbiddenPackages(allowedPackages, allowedClasses, Set.of());
	}

	/**
	 * Package-import rule that also keeps the supervised code away from test code.
	 * <p>
	 * A dependency on a test class, a class nested in one or an array of either
	 * always fails. Any other passes once a permission matches its package or names
	 * the class.
	 *
	 * @param allowedPackages the packages and classes that may be imported
	 * @param allowedClasses  the classes the rule does not check
	 * @param testClassNames  the binary names of the test classes
	 * @return the rule
	 */
	public static ArchRule noClassMustImportForbiddenPackages(Set<PackagePermission> allowedPackages,
			Set<ClassPermission> allowedClasses, Set<String> testClassNames) {
		return ArchRuleDefinition.noClasses().that(isNotAllowedClass(allowedClasses)).should(ArchConditions
				.dependOnClassesThat(new DescribedPredicate<JavaClass>("imports a forbidden package package") {
					/**
					 * Whether the imported class is test code, or no permission covers it. An array
					 * is judged by the class it holds.
					 */
					@Override
					public boolean test(JavaClass javaClass) {
						return isForbidden(javaClass.getBaseComponentType().getName(), javaClass.getPackageName(),
								allowedPackages, testClassNames);
					}
				})
				.or(TypeAnnotationDependencies.useTypeAnnotationsFrom(typeName -> isForbidden(typeName,
						TypeAnnotationDependencies.packageOf(typeName), allowedPackages, testClassNames))))
				.as(Messages.localized("security.architecture.package.import"));
	}

	/**
	 * Tells whether the supervised code must not depend on a class: it is test
	 * code, or no permission covers its package or names it.
	 *
	 * @param className       the binary name of the class, never of an array
	 * @param packageName     the package of the class
	 * @param allowedPackages the packages and classes the policy allows
	 * @param testClassNames  the binary names of the test classes
	 * @return {@code true} if the class is forbidden
	 */
	private static boolean isForbidden(String className, String packageName, Set<PackagePermission> allowedPackages,
			Set<String> testClassNames) {
		return isTestCode(className, testClassNames) || allowedPackages.stream()
				.noneMatch(allowed -> permits(allowed, packageName) || permitsClass(allowed, className));
	}

	/**
	 * Whether a permission names a class, or a class it is nested in by its binary
	 * name. So {@code java.util.Map} covers {@code java.util.Map$Entry}, but
	 * {@code java.util.Date} covers neither its package nor
	 * {@code java.util.DateX}. A class named outright is covered inside a reserved
	 * namespace too.
	 *
	 * @param allowed   the permission
	 * @param className the binary name of the class
	 * @return true if the permission covers the class
	 */
	private static boolean permitsClass(PackagePermission allowed, String className) {
		String permitted = allowed.importTheFollowingPackage();
		return className.equals(permitted) || className.startsWith(permitted + "$");
	}

	/**
	 * Whether a class is a test class or named like a class nested in one. The
	 * prefix is deliberate: a nested test class may be compiled only after the rule
	 * was generated, so it cannot be listed.
	 *
	 * @param className      the binary name of the class
	 * @param testClassNames the binary names of the test classes
	 * @return true if the supervised code must not depend on the class
	 */
	public static boolean isTestCode(String className, Set<String> testClassNames) {
		return testClassNames.stream().anyMatch(
				testClassName -> className.equals(testClassName) || className.startsWith(testClassName + "$"));
	}

	/**
	 * Whether a permission covers a package. The match respects package boundaries,
	 * so {@code com.foo} covers {@code com.foo.bar} but never {@code com.foobar}.
	 * No permission but {@code *} reaches a trusted namespace below it that it does
	 * not name.
	 *
	 * @param allowedPackage the permission
	 * @param packageName    the package of the dependency
	 * @return true if the permission covers the package
	 */
	private static boolean permits(PackagePermission allowedPackage, String packageName) {
		String allowed = allowedPackage.importTheFollowingPackage();
		if ("*".equals(allowed)) {
			return true;
		}
		String normalizedAllowed = allowed.endsWith(".") ? allowed.substring(0, allowed.length() - 1) : allowed;
		return (packageName.equals(normalizedAllowed) || packageName.startsWith(normalizedAllowed + "."))
				&& !JavaArchunitSupervisedClasses.isReservedBelow(normalizedAllowed, packageName);
	}

	/**
	 * Adds the packages the checked classes declare, each with the packages below
	 * it, so the supervised code may use its own classes. Exempt classes and the
	 * JDK namespace add nothing; an invalid package is refused.
	 *
	 * @param allowedPackages the packages permitted otherwise
	 * @param javaClasses     the classes the rule checks
	 * @param allowedClasses  the classes the rule does not check
	 * @return the combined permissions
	 * @throws SecurityException when a checked class declares an invalid package
	 */
	public static Set<PackagePermission> withOwnPackages(Set<PackagePermission> allowedPackages,
			JavaClasses javaClasses, Set<ClassPermission> allowedClasses) {
		Set<PackagePermission> permissions = new LinkedHashSet<>(allowedPackages);
		javaClasses.stream()
				.filter(javaClass -> !ClassPermission.isAllowedClass(javaClass.getFullName(), allowedClasses))
				.filter(javaClass -> !javaClass.getPackageName().isBlank()
						&& !PackagePermission.isInJdkNamespace(javaClass.getPackageName()))
				.forEach(javaClass -> {
					JavaArchunitSupervisedClasses.requireDeclarablePackage(javaClass, javaClass.getPackageName());
					permissions.add(new PackagePermission(javaClass.getPackageName()));
				});
		return permissions;
	}
	// </editor-fold>
	// </editor-fold>

	// <editor-fold desc="Static rules">
	// <editor-fold desc="Reflection related rule">
	/**
	 * This method checks if any class in the given package uses reflection.
	 */
	public static final ArchRule NO_CLASS_MUST_USE_REFLECTION = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.reflection.uses"),
			FileHandlerConstants.ARCHUNIT_REFLECTION_METHODS);
	// </editor-fold>

	// <editor-fold desc="Termination related rule">
	/**
	 * This method checks if any class in the given package uses the command line.
	 */
	public static final ArchRule NO_CLASS_MUST_TERMINATE_JVM = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.terminate.jvm"),
			FileHandlerConstants.ARCHUNIT_JVM_TERMINATION_METHODS);
	// </editor-fold>

	// <editor-fold desc="Serialization related rule">
	/**
	 * This method checks if any class in the given package uses serialization.
	 */
	public static final ArchRule NO_CLASS_MUST_SERIALIZE = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.serialize"), FileHandlerConstants.ARCHUNIT_SERIALIZATION_METHODS);
	// </editor-fold>

	// <editor-fold desc="Class Loading related rule">
	/**
	 * This method checks if any class in the given package uses class loaders.
	 */
	public static final ArchRule NO_CLASS_MUST_USE_CLASSLOADERS = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.class.loading"),
			FileHandlerConstants.ARCHUNIT_CLASSLOADER_METHODS);
	// </editor-fold>

	// <editor-fold desc="Native code related rule">
	/**
	 * This method checks if any class in the given package accesses native code.
	 */
	public static final ArchRule NO_CLASS_MUST_ACCESS_NATIVE_CODE = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.native.code.access"),
			FileHandlerConstants.ARCHUNIT_NATIVE_CODE_METHODS);
	// </editor-fold>

	// <editor-fold desc="Agent attach related rule">
	/**
	 * This method checks if any class in the given package attaches agents.
	 */
	public static final ArchRule NO_CLASS_MUST_ATTACH_AGENTS = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.agent.attach"),
			FileHandlerConstants.ARCHUNIT_AGENT_ATTACH_METHODS);
	// </editor-fold>

	// <editor-fold desc="Environment access related rule">
	/**
	 * This method checks if any class in the given package accesses the
	 * environment.
	 */
	public static final ArchRule NO_CLASS_MUST_ACCESS_ENVIRONMENT = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.environment.access"),
			FileHandlerConstants.ARCHUNIT_ENVIRONMENT_ACCESS_METHODS);
	// </editor-fold>

	// <editor-fold desc="Module system related rule">
	/**
	 * This method checks if any class in the given package accesses the module
	 * system.
	 */
	public static final ArchRule NO_CLASS_MUST_ACCESS_MODULE_SYSTEM = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.module.system.access"),
			FileHandlerConstants.ARCHUNIT_MODULE_SYSTEM_METHODS);
	// </editor-fold>

	// <editor-fold desc="JNDI injection related rule">
	/**
	 * This method checks if any class in the given package performs JNDI lookups.
	 */
	public static final ArchRule NO_CLASS_MUST_PERFORM_JNDI_LOOKUPS = createNoClassShouldHaveMethodRule(
			Messages.localized("security.architecture.jndi.injection"),
			FileHandlerConstants.ARCHUNIT_JNDI_INJECTION_METHODS);
	// </editor-fold>
	// </editor-fold>
}
