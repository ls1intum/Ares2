package de.tum.cit.ase.ares.api.securitytest.java.creator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.securitytest.ReservedPackageGuard;

/**
 * Checks that the classes Ares analyses statically, those below the withinPath
 * of the policy, and the classes it checks while they run, those of the
 * supervised package, are the same student classes, and that no compiled
 * production class is left out by both. Where that fails, at least one of the
 * two layers would check nothing, so Ares refuses before arming.
 */
final class SupervisedScopeCheck {

	/** The ending of a compiled class file. */
	private static final String CLASS_SUFFIX = ".class";

	/** Prevents creating instances of this utility class. */
	private SupervisedScopeCheck() {
		throw new SecurityException(Messages.localized("security.general.utility.initialization",
				SupervisedScopeCheck.class.getSimpleName()));
	}

	/**
	 * Refuses a scope that holds a class outside the supervised package, as after a
	 * misspelt package, and a production class outside the scope: one of the
	 * package, as after a withinPath naming a sub-folder or the test output, and
	 * one of another package, which neither layer would check. Exempted classes,
	 * descriptors and Ares' own packages are left out.
	 *
	 * @param scopeClassNames      the classes imported from the scope
	 * @param scope                the folder the scope resolved to
	 * @param productionOutputRoot the whole compiled production output
	 * @param supervisedPackage    the package the runtime checks supervise
	 * @param exemptedClassNames   the exempted classes, by exact name
	 * @throws SecurityException if the scope and the package do not match
	 */
	static void requireScopeToMatchPackage(@Nonnull Collection<String> scopeClassNames, @Nonnull Path scope,
			@Nonnull Path productionOutputRoot, @Nonnull String supervisedPackage,
			@Nonnull Collection<String> exemptedClassNames) {
		if (supervisedPackage.isBlank()) {
			return;
		}
		Set<String> exempted = Set.copyOf(exemptedClassNames);
		scopeClassNames.stream().filter(name -> isChecked(name, exempted) && !isInPackage(name, supervisedPackage))
				.sorted().findFirst().ifPresent(className -> {
					throw new SecurityException(Messages.localized("security.policy.scope.class.outside.package",
							className, supervisedPackage));
				});
		furtherGradleOutputs(productionOutputRoot).forEach(
				output -> requireNoClassOfItsOwn(output, scope, productionOutputRoot, supervisedPackage, exempted));
		firstClassOutsideScope(scope, productionOutputRoot, exempted).ifPresent(className -> {
			throw new SecurityException(isInPackage(className, supervisedPackage)
					? Messages.localized("security.policy.scope.package.class.outside", className, supervisedPackage,
							scope)
					: Messages.localized("security.policy.scope.class.unsupervised", className, supervisedPackage));
		});
	}

	/**
	 * Refuses a class in one of Gradle's further output folders, which are on the
	 * class path too: in each one outside the supervised package, and among the
	 * resources, which hold no source code, one of the package as well. An equal
	 * copy of a class in the output of Java passes.
	 *
	 * @param output               the further output folder
	 * @param scope                the folder the scope resolved to
	 * @param productionOutputRoot the compiled production output of Java
	 * @param supervisedPackage    the package the runtime checks supervise
	 * @param exempted             the exempted classes
	 * @throws SecurityException if the folder holds such a class or is unreadable
	 */
	private static void requireNoClassOfItsOwn(@Nonnull Path output, @Nonnull Path scope,
			@Nonnull Path productionOutputRoot, @Nonnull String supervisedPackage, @Nonnull Set<String> exempted) {
		Path normalisedScope = BuildToolConfiguration.canonicalise(scope);
		Path normalisedOutput = BuildToolConfiguration.canonicalise(output);
		boolean holdsResources = output.endsWith(Path.of("resources", "main"));
		classesIn(output,
				file -> !file.startsWith(normalisedScope)
						&& !isCopyOf(productionOutputRoot.resolve(normalisedOutput.relativize(file)), file))
								.filter(name -> isChecked(name, exempted)
										&& (holdsResources || !isInPackage(name, supervisedPackage)))
								.sorted().findFirst().ifPresent(className -> {
									throw new SecurityException(isInPackage(className, supervisedPackage)
											? Messages.localized("security.policy.scope.class.further.output",
													className, supervisedPackage, output)
											: Messages.localized("security.policy.scope.class.unsupervised", className,
													supervisedPackage));
								});
	}

	/**
	 * Whether a class file equals the one the output of Java holds, byte by byte.
	 *
	 * @param original the place of the class in the output of Java
	 * @param file     the class file
	 * @return {@code true} if both exist and are equal
	 * @throws UncheckedIOException if one cannot be read
	 */
	private static boolean isCopyOf(@Nonnull Path original, @Nonnull Path file) {
		try {
			return Files.isRegularFile(original) && Files.mismatch(original, file) == -1;
		} catch (IOException unreadable) {
			throw new UncheckedIOException(unreadable);
		}
	}

	/**
	 * Finds a production class whose file lies outside the scope. Both folders are
	 * compared at their real location.
	 *
	 * @param scope                the folder the scope resolved to
	 * @param productionOutputRoot the whole compiled production output
	 * @param exempted             the exempted classes
	 * @return the first such class, if any
	 * @throws SecurityException if the production output cannot be read
	 */
	@Nonnull
	private static Optional<String> firstClassOutsideScope(@Nonnull Path scope, @Nonnull Path productionOutputRoot,
			@Nonnull Set<String> exempted) {
		Path normalisedScope = BuildToolConfiguration.canonicalise(scope);
		return classesIn(productionOutputRoot, file -> !file.startsWith(normalisedScope))
				.filter(name -> isChecked(name, exempted)).sorted().findFirst();
	}

	/**
	 * The output folders Gradle puts on the class path beside the one of Java: that
	 * of each other language, such as {@code build/classes/kotlin/main}, and
	 * {@code build/resources/main}. The build folder may have another name.
	 *
	 * @param productionOutputRoot the compiled production output of Java
	 * @return the folders, none if the output does not lie where Gradle puts it
	 * @throws SecurityException if the folder of the languages cannot be read
	 */
	@Nonnull
	private static List<Path> furtherGradleOutputs(@Nonnull Path productionOutputRoot) {
		Path javaOutput = BuildToolConfiguration.canonicalise(productionOutputRoot);
		if (!liesWhereGradlePutsIt(javaOutput)) {
			return List.of();
		}
		Path languages = javaOutput.resolve(Path.of("..", "..")).normalize();
		Path resources = languages.resolve(Path.of("..", "resources", "main")).normalize();
		if (!Files.isDirectory(languages)) {
			return List.of(resources);
		}
		try (Stream<Path> folders = Files.list(languages)) {
			return Stream
					.concat(folders.filter(folder -> !Files.isRegularFile(folder, LinkOption.NOFOLLOW_LINKS))
							.map(language -> language.resolve("main")), Stream.of(resources))
					.filter(output -> !output.equals(javaOutput)).toList();
		} catch (IOException | UncheckedIOException unreadable) {
			throw new SecurityException(Messages.localized("security.scope.output.unreadable", languages.toString()),
					unreadable);
		}
	}

	/**
	 * Whether no Gradle output of the main sources holds a class file: the one of
	 * Java, those of the other languages and the resources. An output of Java in an
	 * unusual place is not empty, since the others are then unknown.
	 *
	 * @param javaOutput the compiled production output of Java
	 * @return whether every such output is known and holds no class
	 * @throws SecurityException if the folder of the languages cannot be read
	 */
	static boolean everyProductionOutputIsEmpty(@Nonnull Path javaOutput) {
		return liesWhereGradlePutsIt(javaOutput)
				&& Stream.concat(Stream.of(javaOutput), furtherGradleOutputs(javaOutput).stream())
						.noneMatch(SupervisedScopeCheck::mayHoldClass);
	}

	/**
	 * Whether a folder may hold a class file. A link, or a folder Ares cannot read,
	 * may lead to one.
	 *
	 * @param output the output folder, which may be missing
	 * @return whether a class file may lie in it
	 */
	private static boolean mayHoldClass(@Nonnull Path output) {
		if (Files.notExists(output, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		try (Stream<Path> files = Files.walk(output)) {
			return files.anyMatch(file -> Files.isSymbolicLink(file) || isClassFile(file));
		} catch (IOException | UncheckedIOException unreadable) {
			return true;
		}
	}

	/**
	 * Whether a file is a class file by its ending, in either letter case, since
	 * some file systems do not tell them apart.
	 *
	 * @param file the file
	 * @return whether the JVM may load it as a class
	 */
	private static boolean isClassFile(@Nonnull Path file) {
		return file.toString().toLowerCase(Locale.ROOT).endsWith(CLASS_SUFFIX);
	}

	/**
	 * Whether the output of Java lies in {@code classes/java/main}.
	 *
	 * @param javaOutput the compiled production output of Java
	 * @return whether Gradle's further outputs lie beside it
	 */
	private static boolean liesWhereGradlePutsIt(@Nonnull Path javaOutput) {
		return javaOutput.endsWith(Path.of("classes", "java", "main"));
	}

	/**
	 * The classes whose files lie in an output folder.
	 *
	 * @param outputRoot the output folder, which may be missing
	 * @param counts     which class files count, given at their real location
	 * @return their binary names
	 * @throws SecurityException if the folder cannot be read
	 */
	@Nonnull
	private static Stream<String> classesIn(@Nonnull Path outputRoot, @Nonnull Predicate<Path> counts) {
		if (!Files.isDirectory(outputRoot)) {
			return Stream.empty();
		}
		Path normalisedRoot = BuildToolConfiguration.canonicalise(outputRoot);
		try (Stream<Path> files = Files.walk(normalisedRoot)) {
			return files.filter(SupervisedScopeCheck::isClassFile).filter(counts)
					.map(file -> binaryNameOf(normalisedRoot, file)).toList().stream();
		} catch (IOException | UncheckedIOException unreadable) {
			throw new SecurityException(
					Messages.localized("security.scope.output.unreadable", normalisedRoot.toString()), unreadable);
		}
	}

	/**
	 * Whether a class takes part in the comparison: not exempted, not a package or
	 * module descriptor and not in one of Ares' own packages. A library's package
	 * counts, since no library is compiled into the output of an exercise.
	 *
	 * @param className the binary class name
	 * @param exempted  the exempted classes
	 * @return {@code true} if the class is compared
	 */
	private static boolean isChecked(@Nonnull String className, @Nonnull Set<String> exempted) {
		String simpleName = className.substring(className.lastIndexOf('.') + 1);
		return !exempted.contains(className) && !"package-info".equals(simpleName) && !"module-info".equals(simpleName)
				&& !ReservedPackageGuard.isOwnPackage(packageOf(className));
	}

	/**
	 * Whether a class lies in the given package or below it, at a dot.
	 *
	 * @param className   the binary class name
	 * @param packageName the package
	 * @return {@code true} if it does
	 */
	private static boolean isInPackage(@Nonnull String className, @Nonnull String packageName) {
		return className.startsWith(packageName + ".");
	}

	/**
	 * The package of a binary class name.
	 *
	 * @param className the binary class name
	 * @return its package, or {@code null} for the default package
	 */
	@Nullable
	private static String packageOf(@Nonnull String className) {
		int lastDot = className.lastIndexOf('.');
		return lastDot < 0 ? null : className.substring(0, lastDot);
	}

	/**
	 * Turns a class file's path below an output root into its binary class name.
	 *
	 * @param root the output root
	 * @param file a class file below it
	 * @return the binary class name
	 */
	@Nonnull
	private static String binaryNameOf(@Nonnull Path root, @Nonnull Path file) {
		String relative = root.relativize(file).toString().replace('\\', '/');
		return relative.substring(0, relative.length() - CLASS_SUFFIX.length()).replace('/', '.');
	}
}
