package de.tum.cit.ase.ares.api.architecture.java.archunit;

//<editor-fold desc="Imports">
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
//</editor-fold>

/**
 * The classes a generated architecture test analyses, read when that test runs
 * rather than when it was written.
 * <p>
 * A generated test used to carry the answer instead of the question: the
 * package list came from whatever was compiled at generation time. In the
 * precompile flow that is nothing, so the emitted import had no arguments,
 * every rule checked an empty set and passed, and the suite was green while
 * enforcing nothing. Runtime is also the only point at which the answer is
 * true, since the compiled output is what will execute and cannot change
 * afterwards the way a snapshot can.
 * <p>
 * <b>Why this class is self-contained.</b> Ares copies its {@code api} subtree
 * into the supervised project as sources, and a generated test compiles against
 * those copies, not the Ares jar. Only what the copy manifests list is
 * available, hence the output root resolved here rather than through
 * {@code ProjectSourcesFinder}, and diagnostics spelled out rather than taken
 * from the message bundle.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 */
public final class JavaArchunitSupervisedClasses {

	// <editor-fold desc="Attributes">
	/**
	 * The inventory, kept per scope and mode so that a suite of rules imports the
	 * output once rather than once per rule.
	 */
	private static final Map<String, JavaClasses> CACHE = new ConcurrentHashMap<>();

	/**
	 * The namespaces supervised code may not declare and may not be granted.
	 * <p>
	 * Ares' own prefix is written in two pieces on purpose. Copying this class into
	 * the supervised project rewrites the framework's package token wherever it
	 * appears, string literals included, so spelling it out would silently turn
	 * this entry into the copied API's prefix and stop naming Ares itself.
	 */
	private static final List<String> RESERVED_PREFIXES = List.of("java.", "javax.", "sun.", "jdk.", "com.sun.",
			"de.tum." + "cit.ase.ares.api.", "de.tum." + "cit.ase.ares.generated.", "net.bytebuddy.", "org.aspectj.",
			"com.ibm.wala.", "com.tngtech.archunit.", "junit.", "org.junit.", "org.opentest4j.", "org.assertj.",
			"org.mockito.", "ch.qos.logback.", "org.slf4j.", "com.github.javaparser.", "com.fasterxml.jackson.",
			"org.yaml.", "org.json.", "com.opencsv.", "org.jgrapht.", "org.apiguardian.", "org.apache.", "org.eclipse.",
			"org.gradle.", "org.jacoco.", "com.intellij.", "worker.org.gradle.", "de.tum.in.test.api.");

	/**
	 * The prefix of the API copied beside this class, taken from where this class
	 * itself ended up rather than from a literal, which the copy would rewrite.
	 */
	private static final String COPIED_API_PREFIX = copiedApiPrefix();

	/**
	 * The Java reserved words a package segment may not be, spelled out rather than
	 * imported. The shared name rules are not on the classpath once this class is
	 * copied into the supervised project, so the package rule is duplicated here.
	 */
	private static final String JAVA_RESERVED_WORD = "abstract|assert|boolean|break|byte|case|catch|char|class|const|continue|default|do|double|else|enum|extends|false|final|finally|float|for|goto|if|implements|import|instanceof|int|interface|long|native|new|null|package|private|protected|public|return|short|static|strictfp|super|switch|synchronized|this|throw|throws|transient|true|try|void|volatile|while|_";

	/**
	 * One identifier character, excluding the identifier-ignorable ones. Controls
	 * and zero-width characters pass {@link Character#isJavaIdentifierPart} but
	 * would corrupt a generated source or hide one allowlist entry behind another.
	 */
	private static final String JAVA_IDENTIFIER_PART = "[\\p{javaJavaIdentifierPart}&&[^\\p{javaIdentifierIgnorable}]]";

	/** One package segment: an identifier that is not a reserved word. */
	private static final String JAVA_IDENTIFIER = "(?!(?:" + JAVA_RESERVED_WORD + ")(?=\\.|$))"
			+ "\\p{javaJavaIdentifierStart}" + JAVA_IDENTIFIER_PART + "*";

	/**
	 * A dot-separated Java package name, the same shape the shared rules require.
	 */
	private static final Pattern PACKAGE_PATTERN = Pattern
			.compile("^" + JAVA_IDENTIFIER + "(?:\\." + JAVA_IDENTIFIER + ")*$");

	/** The ending of a compiled class file. */
	private static final String CLASS_SUFFIX = ".class";

	/** Where Gradle puts the compiled output of Java, below its build folder. */
	private static final Path GRADLE_JAVA_OUTPUT = Path.of("classes", "java", "main");

	/** Where Gradle puts the resources, below its build folder. */
	private static final Path RESOURCES_OUTPUT = Path.of("resources", "main");
	// </editor-fold>

	// <editor-fold desc="Constructor">
	/** Prevents instances of this utility. */
	private JavaArchunitSupervisedClasses() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "JavaArchunitSupervisedClasses"));
	}
	// </editor-fold>

	// <editor-fold desc="Entry points">
	/**
	 * The supervised classes for a scope Ares derived from the project, checked
	 * against the whole compiled output before they are returned.
	 * <p>
	 * A derived scope is a reading of files the submitter can add to, so it is only
	 * a boundary once something confirms it: every executable class in the output
	 * must lie within it, or it would run unsupervised while the suite reported
	 * success. An output holding nothing executable is accepted with a warning,
	 * since there is then no class that could escape.
	 *
	 * @param supervisedPackage the derived scope
	 * @return the classes to analyse, empty only when nothing is compiled
	 * @throws SecurityException if the output cannot be identified or a class lies
	 *                           outside the scope
	 */
	public static JavaClasses validated(String supervisedPackage) {
		return CACHE.computeIfAbsent("validated|" + supervisedPackage,
				key -> importProduction(supervisedPackage, true));
	}

	/**
	 * The supervised classes for a scope an instructor pinned in a policy.
	 * <p>
	 * A pinned policy may supervise part of the output on purpose. A scope matching
	 * no compiled class while classes exist is refused, and so is a class in the
	 * scope that lies in a trusted namespace, such as the copied API.
	 *
	 * @param supervisedPackage the pinned scope
	 * @return the classes to analyse
	 * @throws SecurityException if the output cannot be identified, the scope
	 *                           matches none of the compiled classes, or one of
	 *                           them lies in a trusted namespace
	 */
	public static JavaClasses pinned(String supervisedPackage) {
		return CACHE.computeIfAbsent("pinned|" + supervisedPackage, key -> importProduction(supervisedPackage, false));
	}

	/**
	 * Refuses a compiled production class outside the supervised package, which
	 * neither the generated checks nor the runtime checks would look at. It reads
	 * the names of the class files only, by the rules Postcompile uses, in every
	 * output folder the build puts on the class path.
	 *
	 * @param supervisedPackage the supervised scope
	 * @param exempted          the test classes and Ares classes, by exact name
	 * @throws SecurityException naming the first such class, or the folder that
	 *                           cannot be read
	 */
	public static void requireEveryClassSupervised(String supervisedPackage, Collection<String> exempted) {
		if (supervisedPackage == null || supervisedPackage.isBlank()) {
			return;
		}
		requireEveryClassSupervised(productionOutputRoot(), supervisedPackage, exempted);
	}

	/**
	 * {@link #requireEveryClassSupervised(String, Collection)} with the compiled
	 * output of Java passed in, so it can be checked outside an exercise.
	 *
	 * @param javaOutput        the compiled output of Java
	 * @param supervisedPackage the supervised scope
	 * @param exempted          the exempted classes, by exact name
	 * @throws SecurityException naming the first class outside the scope
	 */
	static void requireEveryClassSupervised(Path javaOutput, String supervisedPackage, Collection<String> exempted) {
		Set<String> exemptedNames = Set.copyOf(exempted);
		classNamesIn(javaOutput).stream()
				.filter(name -> isChecked(name, exemptedNames) && !isClassWithinScope(name, supervisedPackage))
				.findFirst().ifPresent(name -> refuseUnsupervised(name, supervisedPackage));
		if (javaOutput.endsWith(GRADLE_JAVA_OUTPUT)) {
			furtherGradleOutputs(javaOutput)
					.forEach(output -> requireNoClassOfItsOwn(output, javaOutput, supervisedPackage, exemptedNames));
		}
	}

	/**
	 * The folder holding the compiled classes of the supervised package, which a
	 * generated WALA check builds its call graph from. As in Postcompile, only
	 * these classes are analysed, not the whole test class path.
	 *
	 * @param supervisedPackage the supervised scope
	 * @return the folder, as an absolute path
	 * @throws SecurityException if the compiled output cannot be identified
	 */
	public static String supervisedClassPath(String supervisedPackage) {
		return productionOutputRoot().resolve(supervisedPackage.replace('.', '/')).toString();
	}

	/**
	 * The packages the supervised code may import from itself, read from the
	 * compiled output, not the wider scope. A reserved package is skipped. One
	 * above a trusted namespace is kept: {@link #isReservedBelow(String, String)}
	 * stops its permission there.
	 *
	 * @param supervisedPackage the supervised scope
	 * @param declaredByPolicy  the permissions the policy granted
	 * @return the permissions the generated rule should apply
	 */
	public static Set<PackagePermission> allowedPackages(String supervisedPackage,
			Set<PackagePermission> declaredByPolicy) {
		Set<PackagePermission> permissions = new LinkedHashSet<>(declaredByPolicy);
		for (JavaClass javaClass : validated(supervisedPackage)) {
			String declared = javaClass.getPackageName();
			if (declared.isBlank() || reservedPrefixOf(declared) != null) {
				continue;
			}
			requireDeclarablePackage(javaClass, declared);
			permissions.add(new PackagePermission(declared));
		}
		return permissions;
	}

	/**
	 * Refuses a compiled package name that is not a valid Java package before it is
	 * turned into a permission.
	 * <p>
	 * The permission record does not check the shape, and this value comes from
	 * student-controlled bytecode, where a control or zero-width character could
	 * make one permission look like another.
	 *
	 * @param javaClass the compiled class the package was read from
	 * @param declared  the package name to check
	 * @throws SecurityException when the name is not a valid Java package
	 */
	static void requireDeclarablePackage(JavaClass javaClass, String declared) {
		if (!PACKAGE_PATTERN.matcher(declared).matches()) {
			throw new SecurityException("Ares Security Error (Reason: Student-Code; Stage: Execution): "
					+ "The compiled class " + javaClass.getName() + " declares the package " + declared
					+ ", which is not a valid Java package name, so Ares does not accept it as a package "
					+ "of the supervised code.");
		}
	}
	// </editor-fold>

	// <editor-fold desc="Import and validation">
	/**
	 * Imports the compiled production output whole, with nothing filtered out:
	 * filtering first would decide what is worth checking by package name, which is
	 * exactly what whoever adds files controls, and an excluded class would never
	 * reach the check below.
	 * <p>
	 * No compiled class at all is nothing to supervise rather than a wrong scope,
	 * which is the state of an exercise whose supervised package is still empty, so
	 * it warns instead of refusing. A validated scope then returns the whole
	 * inventory, since the check has just established that all of it lies within
	 * the scope; a pinned one is narrowed here rather than at import, because
	 * importing whole is what keeps that check from being decided by the very
	 * package names it inspects.
	 */
	private static JavaClasses importProduction(String supervisedPackage, boolean validateCoverage) {
		if (supervisedPackage == null || supervisedPackage.isBlank()) {
			throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Execution): "
					+ "The supervised scope is empty, so there is nothing for the architecture rules to be "
					+ "checked against. Declare theSupervisedCodeUsesTheFollowingPackage in a security policy.");
		}
		Path outputRoot = productionOutputRoot();
		if (!Files.isDirectory(outputRoot)) {
			warnNothingToSupervise(outputRoot, supervisedPackage);
			return new ClassFileImporter().importPackages();
		}
		JavaClasses imported = new ClassFileImporter().importPath(outputRoot);
		List<JavaClass> supervisable = supervisableClassesIn(imported);
		if (supervisable.isEmpty()) {
			warnNothingToSupervise(outputRoot, supervisedPackage);
			return imported;
		}
		if (validateCoverage) {
			requireScopeToCover(supervisable, supervisedPackage, outputRoot);
			return imported;
		}
		JavaClasses narrowed = imported
				.that(new DescribedPredicate<JavaClass>("declared within the supervised scope " + supervisedPackage) {
					@Override
					public boolean test(JavaClass javaClass) {
						return isWithinScope(javaClass.getPackageName(), supervisedPackage);
					}
				});
		if (!narrowed.iterator().hasNext()) {
			throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Execution): "
					+ "The pinned supervised scope \"" + supervisedPackage + "\" matches no compiled production "
					+ "class under " + outputRoot + ", although " + supervisable.size() + " were found there, so "
					+ "the architecture rules would be checked against nothing. Correct "
					+ "theSupervisedCodeUsesTheFollowingPackage in the security policy.");
		}
		for (JavaClass javaClass : narrowed) {
			requireNotReserved(javaClass, outputRoot);
		}
		return narrowed;
	}

	/**
	 * Reports that there is no compiled production class to analyse, which leaves
	 * the architecture rules vacuous rather than mis-scoped.
	 * <p>
	 * Written to {@link System.Logger} rather than to Ares' message bundle, for the
	 * same reason the diagnostics above are spelled out here: only what the copy
	 * manifest lists is available in a supervised project.
	 */
	private static void warnNothingToSupervise(Path outputRoot, String supervisedPackage) {
		System.getLogger(JavaArchunitSupervisedClasses.class.getName()).log(System.Logger.Level.WARNING,
				"No compiled production class was found under {0}, so the architecture rules for the supervised "
						+ "scope \"{1}\" have nothing to analyse and cannot fail. This is expected while the "
						+ "supervised package is still empty; if it is not empty, the production output was "
						+ "written somewhere this check does not read.",
				outputRoot, supervisedPackage);
	}

	/**
	 * Refuses a derived scope the compiled output contradicts, naming the class
	 * that escapes it so the reader is told what to fix rather than that something
	 * is wrong.
	 */
	private static void requireScopeToCover(List<JavaClass> supervisable, String supervisedPackage, Path outputRoot) {
		for (JavaClass javaClass : supervisable) {
			String declared = javaClass.getPackageName();
			if (declared.isBlank()) {
				throw new SecurityException("Ares Security Error (Reason: Student-Code; Stage: Execution): "
						+ "The compiled class " + javaClass.getName() + " under " + outputRoot
						+ " declares no package; a class in the default package lies outside every supervised "
						+ "scope. Declare a package for it, or pin theSupervisedCodeUsesTheFollowingPackage in "
						+ "a security policy.");
			}
			requireNotReserved(javaClass, outputRoot);
			if (!isWithinScope(declared, supervisedPackage)) {
				throw new SecurityException("Ares Security Error (Reason: Student-Code; Stage: Execution): "
						+ "The supervised scope derived from the project is " + supervisedPackage
						+ ", but the compiled class " + javaClass.getName() + " under " + outputRoot
						+ " declares the package " + declared + ", which lies outside it. The derivation counts "
						+ "declarations and can therefore be steered by whoever adds files, so Ares refuses to "
						+ "enforce over part of the output. Declare theSupervisedCodeUsesTheFollowingPackage in "
						+ "a security policy to state the scope authoritatively.");
			}
		}
	}

	/**
	 * Refuses a compiled class in a trusted namespace, the copied API included.
	 * Ares trusts such a class by its name at runtime, so a student class there
	 * would be trusted too.
	 *
	 * @param javaClass  the compiled class
	 * @param outputRoot the folder it was read from, named in the refusal
	 * @throws SecurityException if its package lies in a trusted namespace
	 */
	private static void requireNotReserved(JavaClass javaClass, Path outputRoot) {
		requireNotReserved(javaClass.getName(), javaClass.getPackageName(), outputRoot);
	}

	/**
	 * Refuses a class in a trusted namespace, given by its names.
	 *
	 * @param className  the compiled class
	 * @param declared   its package
	 * @param outputRoot the folder it was read from, named in the refusal
	 * @throws SecurityException if the package lies in a trusted namespace
	 */
	private static void requireNotReserved(String className, String declared, Path outputRoot) {
		String reserved = reservedPrefixOf(declared);
		if (reserved != null) {
			throw new SecurityException("Ares Security Error (Reason: Student-Code; Stage: Execution): "
					+ "The compiled class " + className + " under " + outputRoot + " declares the reserved package "
					+ declared + ", which lies inside the trusted " + "namespace " + reserved
					+ ". Supervised code may not be placed in a trusted "
					+ "namespace, because the analysers and the runtime both treat those frames as the "
					+ "framework's own.");
		}
	}

	/**
	 * The classes any scope could cover: executable code, excluding the descriptors
	 * that cannot run. Nothing else is removed, because what is left is what the
	 * scope is checked against.
	 */
	private static List<JavaClass> supervisableClassesIn(JavaClasses imported) {
		List<JavaClass> supervisable = new ArrayList<>();
		for (JavaClass javaClass : imported) {
			if (javaClass.isTopLevelClass() && !isCompilationMetadata(javaClass)) {
				supervisable.add(javaClass);
			}
		}
		return supervisable;
	}
	// </editor-fold>

	// <editor-fold desc="Helpers">
	/**
	 * The production output root, decided by which build descriptor the project has
	 * rather than by which output directory happens to exist.
	 * <p>
	 * Trying {@code target/classes} and then {@code build/classes/java/main} in
	 * turn looks equivalent and is not: a Gradle project that once built with Maven
	 * still has a {@code target/classes}, and the rules would then be checked
	 * against a stale tree that need not resemble what will run. The descriptor
	 * says which build tool owns the project, so it decides. A project carrying
	 * both descriptors is refused rather than guessed at.
	 *
	 * @return the production output root
	 */
	private static Path productionOutputRoot() {
		boolean maven = Files.isRegularFile(Path.of("pom.xml"));
		boolean gradle = Files.isRegularFile(Path.of("build.gradle"))
				|| Files.isRegularFile(Path.of("build.gradle.kts"));
		if (maven && gradle) {
			throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Execution): "
					+ "The project has both a Maven and a Gradle descriptor, so which compiled output the "
					+ "architecture rules should be checked against is ambiguous. Ares refuses to guess.");
		}
		if (!maven && !gradle) {
			throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Execution): "
					+ "The project has neither a Maven nor a Gradle descriptor, so the compiled output the "
					+ "architecture rules should be checked against cannot be identified.");
		}
		return Path.of(maven ? "target/classes" : "build/classes/java/main").toAbsolutePath();
	}

	/**
	 * The folders Gradle puts on the class path beside the output of Java: that of
	 * each other language, such as {@code build/classes/kotlin/main}, and
	 * {@code build/resources/main}.
	 *
	 * @param javaOutput the compiled output of Java
	 * @return the folders, which may be missing
	 * @throws SecurityException if the folder of the languages cannot be read
	 */
	private static List<Path> furtherGradleOutputs(Path javaOutput) {
		Path languages = javaOutput.resolve("../..").normalize();
		Path resources = languages.resolveSibling(RESOURCES_OUTPUT);
		if (!Files.isDirectory(languages)) {
			return List.of(resources);
		}
		try (Stream<Path> folders = Files.list(languages)) {
			return Stream.concat(folders.map(language -> language.resolve("main")).sorted(), Stream.of(resources))
					.filter(output -> !output.equals(javaOutput)).toList();
		} catch (IOException | UncheckedIOException unreadable) {
			throw unreadableOutput(languages, unreadable);
		}
	}

	/**
	 * Refuses a class in one of Gradle's further output folders: outside the
	 * supervised package or in a trusted namespace in each one, and among the
	 * resources, which hold no source code, one of the package as well. An equal
	 * copy of a class in the output of Java passes.
	 *
	 * @param output            the further output folder
	 * @param javaOutput        the compiled output of Java
	 * @param supervisedPackage the supervised scope
	 * @param exempted          the exempted classes
	 * @throws SecurityException if the folder holds such a class or is unreadable
	 */
	private static void requireNoClassOfItsOwn(Path output, Path javaOutput, String supervisedPackage,
			Set<String> exempted) {
		for (String name : classNamesIn(output)) {
			if (!isChecked(name, exempted) || isCopyInJavaOutput(name, output, javaOutput)) {
				continue;
			}
			if (!isClassWithinScope(name, supervisedPackage)) {
				refuseUnsupervised(name, supervisedPackage);
			}
			requireNotReserved(name, packageOf(name), output);
			if (output.endsWith(RESOURCES_OUTPUT)) {
				throw new SecurityException(Messages.localized("security.policy.scope.class.further.output", name,
						supervisedPackage, output));
			}
		}
	}

	/**
	 * Whether a class file equals the one the output of Java holds, byte by byte.
	 *
	 * @param className  the class
	 * @param output     the folder it was found in
	 * @param javaOutput the compiled output of Java
	 * @return whether both exist and are equal
	 * @throws SecurityException if one cannot be read
	 */
	private static boolean isCopyInJavaOutput(String className, Path output, Path javaOutput) {
		String file = className.replace('.', '/') + CLASS_SUFFIX;
		Path original = javaOutput.resolve(file);
		try {
			return Files.isRegularFile(original) && Files.mismatch(original, output.resolve(file)) == -1;
		} catch (IOException unreadable) {
			throw unreadableOutput(output, unreadable);
		}
	}

	/**
	 * The classes whose files lie in an output folder, in name order. A link inside
	 * it may lead to classes elsewhere, so the folder then counts as unreadable.
	 *
	 * @param output the output folder, which may be missing
	 * @return their binary names
	 * @throws SecurityException if the folder cannot be read
	 */
	private static List<String> classNamesIn(Path output) {
		if (Files.notExists(output, LinkOption.NOFOLLOW_LINKS)) {
			return List.of();
		}
		try {
			Path root = output.toRealPath();
			try (Stream<Path> walked = Files.walk(root)) {
				List<Path> files = walked.toList();
				if (files.stream().anyMatch(Files::isSymbolicLink)) {
					throw unreadableOutput(output, null);
				}
				return files.stream().filter(JavaArchunitSupervisedClasses::isClassFile)
						.map(file -> binaryNameOf(root, file)).sorted().toList();
			}
		} catch (IOException | UncheckedIOException unreadable) {
			throw unreadableOutput(output, unreadable);
		}
	}

	/**
	 * Whether a file is a class file by its ending, in either letter case, since
	 * some file systems do not tell them apart.
	 *
	 * @param file the file
	 * @return whether the JVM may load it as a class
	 */
	private static boolean isClassFile(Path file) {
		return file.toString().toLowerCase(Locale.ROOT).endsWith(CLASS_SUFFIX);
	}

	/**
	 * Turns a class file's path below an output folder into its binary class name.
	 *
	 * @param root the output folder
	 * @param file a class file below it
	 * @return the binary class name
	 */
	private static String binaryNameOf(Path root, Path file) {
		String relative = root.relativize(file).toString().replace('\\', '/');
		return relative.substring(0, relative.length() - CLASS_SUFFIX.length()).replace('/', '.');
	}

	/**
	 * Whether a class takes part in the comparison with the scope: not exempted and
	 * not a package or module descriptor, which cannot run.
	 *
	 * @param className the binary class name
	 * @param exempted  the exempted classes
	 * @return whether the class is compared
	 */
	private static boolean isChecked(String className, Set<String> exempted) {
		return !exempted.contains(className) && !isCompilationMetadata(className);
	}

	/**
	 * Whether a class lies in the supervised scope. A class in the default package
	 * never does.
	 *
	 * @param className         the binary class name
	 * @param supervisedPackage the supervised scope
	 * @return whether the scope covers it
	 */
	private static boolean isClassWithinScope(String className, String supervisedPackage) {
		return className.startsWith(supervisedPackage + ".");
	}

	/**
	 * The package of a binary class name.
	 *
	 * @param className the binary class name
	 * @return its package, empty for the default package
	 */
	private static String packageOf(String className) {
		int lastDot = className.lastIndexOf('.');
		return lastDot < 0 ? "" : className.substring(0, lastDot);
	}

	/**
	 * Refuses a class outside the supervised package.
	 *
	 * @param className         the class
	 * @param supervisedPackage the supervised scope
	 * @throws SecurityException always
	 */
	private static void refuseUnsupervised(String className, String supervisedPackage) {
		throw new SecurityException(
				Messages.localized("security.policy.scope.class.unsupervised", className, supervisedPackage));
	}

	/**
	 * Builds the refusal for an output folder Ares cannot read completely.
	 *
	 * @param output the folder
	 * @param cause  what went wrong underneath, or null
	 * @return the refusal to throw
	 */
	private static SecurityException unreadableOutput(Path output, Exception cause) {
		return new SecurityException(Messages.localized("security.scope.output.unreadable", output), cause);
	}

	/**
	 * Whether the declared package is the scope or lies below it, compared on a
	 * segment boundary so that a scope of {@code de.tum.cit.aet} does not swallow
	 * the unrelated {@code de.tum.cit.aetevil}.
	 */
	private static boolean isWithinScope(String declared, String scope) {
		return declared.equals(scope) || declared.startsWith(scope + ".");
	}

	/**
	 * The trusted namespace the package lies inside, or null if it lies inside
	 * none. The copied API counts as one: in a supervised project it is the
	 * framework, whatever it is called there.
	 */
	private static String reservedPrefixOf(String packageName) {
		if (packageName == null || packageName.isBlank()) {
			return null;
		}
		String normalized = packageName.endsWith(".") ? packageName : packageName + ".";
		if (!COPIED_API_PREFIX.isEmpty() && normalized.startsWith(COPIED_API_PREFIX)) {
			return COPIED_API_PREFIX;
		}
		for (String reserved : RESERVED_PREFIXES) {
			if (normalized.startsWith(reserved)) {
				return reserved;
			}
		}
		return null;
	}

	/**
	 * Whether the package lies in a trusted namespace strictly below the permitted
	 * package, which that permission must not reach into. Only a permission naming
	 * the namespace reaches it. Every prefix is checked, so a nested namespace
	 * stays closed to a permission naming the outer one.
	 *
	 * @param permittedPackage the permitted package, without a trailing dot
	 * @param packageName      the imported package
	 * @return true if the permission must not cover the package
	 */
	static boolean isReservedBelow(String permittedPackage, String packageName) {
		return isReservedBelow(permittedPackage, packageName, COPIED_API_PREFIX);
	}

	/**
	 * {@link #isReservedBelow(String, String)} with the prefix of the copied API
	 * passed in, so the copied case can be checked outside a supervised project.
	 *
	 * @param permittedPackage the permitted package, without a trailing dot
	 * @param packageName      the imported package
	 * @param copiedApiPrefix  the prefix of the copied API, or empty if none
	 * @return true if the permission must not cover the package
	 */
	static boolean isReservedBelow(String permittedPackage, String packageName, String copiedApiPrefix) {
		String permitted = permittedPackage + ".";
		String imported = packageName + ".";
		return Stream.concat(RESERVED_PREFIXES.stream(), Stream.of(copiedApiPrefix))
				.filter(reserved -> !reserved.isEmpty()).anyMatch(reserved -> imported.startsWith(reserved)
						&& reserved.startsWith(permitted) && !reserved.equals(permitted));
	}

	private static String copiedApiPrefix() {
		String self = JavaArchunitSupervisedClasses.class.getPackageName();
		int marker = self.indexOf(".ares.api.");
		return marker < 0 ? "" : self.substring(0, marker) + ".ares.api.";
	}

	private static boolean isCompilationMetadata(JavaClass javaClass) {
		return isCompilationMetadata(javaClass.getName());
	}

	/**
	 * Whether a class is only a package or module descriptor.
	 *
	 * @param name the binary class name
	 * @return whether it holds no code that can run
	 */
	private static boolean isCompilationMetadata(String name) {
		String simpleName = name.substring(name.lastIndexOf('.') + 1);
		return "package-info".equals(simpleName) || "module-info".equals(simpleName);
	}
	// </editor-fold>
}
