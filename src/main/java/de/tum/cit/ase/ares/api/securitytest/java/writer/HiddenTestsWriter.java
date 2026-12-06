package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.ast.body.TypeDeclaration;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;

/**
 * Writes the hidden-test hook of a precompile run and its sentinel test, only
 * while the policy sets
 * {@code regardingTheVisibilityAndScheduleOfTheTestCases}, and removes them
 * again once it does not. Every entry of both lists must match a class, and a
 * method of it, declared in the test sources, and the exercise must compile its
 * tests for Java 16 or newer, since the hook uses records and patterns.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
final class HiddenTestsWriter {

	/**
	 * The oldest Java version the generated hook compiles on: it declares a record
	 * and uses pattern matching for {@code instanceof}.
	 */
	@Nonnull
	static final LanguageLevel MINIMUM_LANGUAGE_LEVEL = LanguageLevel.JAVA_16;

	/** The shared generated-file handling of this exercise. */
	@Nonnull
	private final GeneratedHookFiles hookFiles;

	/**
	 * Reads the Java version the exercise compiles its test sources for. It is read
	 * only when the setting is present, so an exercise without it never has its
	 * build files decoded here.
	 */
	@Nonnull
	private final Supplier<LanguageLevel> languageLevel;

	/**
	 * Creates the writer for one exercise with a known Java version.
	 *
	 * @param hookFiles     the shared generated-file handling.
	 * @param languageLevel the Java version the exercise compiles for.
	 */
	HiddenTestsWriter(@Nonnull GeneratedHookFiles hookFiles, @Nonnull LanguageLevel languageLevel) {
		this(hookFiles, () -> languageLevel);
		Objects.requireNonNull(languageLevel, "languageLevel must not be null");
	}

	/**
	 * Creates the writer for one exercise, reading its Java version only when the
	 * test sources are checked.
	 *
	 * @param hookFiles     the shared generated-file handling.
	 * @param languageLevel reads the Java version the exercise compiles for.
	 */
	HiddenTestsWriter(@Nonnull GeneratedHookFiles hookFiles, @Nonnull Supplier<LanguageLevel> languageLevel) {
		this.hookFiles = Objects.requireNonNull(hookFiles, "hookFiles must not be null");
		this.languageLevel = Objects.requireNonNull(languageLevel, "languageLevel must not be null");
	}

	/**
	 * Writes or removes the hidden-test hook for the policy's setting.
	 *
	 * @param configuration  the policy's behaviour configuration.
	 * @param packageName    the exercise package the copied Ares classes live in.
	 * @param testFolderPath the test source root.
	 * @return what was written and which hook to register; nothing when the setting
	 *         is absent
	 * @throws SecurityException naming the first entry no test source matches
	 */
	@Nonnull
	GeneratedHookFiles.Contribution write(@Nonnull TestBehaviorConfiguration configuration, @Nonnull String packageName,
			@Nonnull Path testFolderPath) {
		if (!contributes(configuration)) {
			hookFiles.deleteGenerated(testFolderPath, HiddenTestsSources.JUPITER_HOOK);
			hookFiles.deleteGenerated(testFolderPath, HiddenTestsSources.JUPITER_SENTINEL);
			return GeneratedHookFiles.Contribution.NONE;
		}
		requireMatches(configuration, testFolderPath);
		VisibilityAndScheduleConfiguration hiddenTests = configuration
				.regardingTheVisibilityAndScheduleOfTheTestCases();
		String messagesClass = packageName + ".ares.api.localization.Messages";
		List<Path> written = List.of(
				hookFiles.writeSource(testFolderPath, HiddenTestsSources.JUPITER_HOOK,
						HiddenTestsSources.jupiterHook(messagesClass, packageName,
								TestBehaviorConfiguration.listLiteral(hiddenTests.theFollowingTestsAreHidden()),
								TestBehaviorConfiguration.listLiteral(hiddenTests.theFollowingTestsArePublic()))),
				hookFiles.writeSource(testFolderPath, HiddenTestsSources.JUPITER_SENTINEL,
						HiddenTestsSources.jupiterSentinel(messagesClass)));
		return new GeneratedHookFiles.Contribution(written, List.of(HiddenTestsSources.JUPITER_HOOK));
	}

	/**
	 * Fails unless the exercise compiles its tests for Java 16 or newer and every
	 * hidden and public entry of the policy names a test in the test sources; does
	 * nothing when the setting is absent.
	 *
	 * @param configuration  the policy's behaviour configuration.
	 * @param testFolderPath the test source root.
	 * @throws SecurityException naming a Java version below 16, or the first entry
	 *                           no test source matches
	 */
	void requireMatches(@Nonnull TestBehaviorConfiguration configuration, @Nonnull Path testFolderPath) {
		VisibilityAndScheduleConfiguration hiddenTests = configuration
				.regardingTheVisibilityAndScheduleOfTheTestCases();
		if (hiddenTests == null) {
			return;
		}
		LanguageLevel level = requireSupported(languageLevel.get());
		TestSourceDeclarations declarations = new TestSourceDeclarations(testFolderPath, level);
		for (String entry : hiddenTests.theFollowingTestsAreHidden()) {
			requireMatch("theFollowingTestsAreHidden", entry, declarations);
		}
		for (String entry : hiddenTests.theFollowingTestsArePublic()) {
			requireMatch("theFollowingTestsArePublic", entry, declarations);
		}
	}

	/**
	 * Fails when the exercise compiles its tests for a Java version the generated
	 * hook does not compile on.
	 *
	 * @param level the Java version the exercise compiles its tests for.
	 * @return the same level, when it is {@link #MINIMUM_LANGUAGE_LEVEL} or newer
	 * @throws SecurityException naming the version, when it is older
	 */
	@Nonnull
	static LanguageLevel requireSupported(@Nonnull LanguageLevel level) {
		if (level.compareTo(MINIMUM_LANGUAGE_LEVEL) < 0) {
			throw new SecurityException(Messages.localized("security.writer.hidden.tests.java.level",
					level.name().substring("JAVA_".length()).replace('_', '.')));
		}
		return level;
	}

	/**
	 * Fails unless an entry names a class declared in the test sources and, if it
	 * names a method, a test method that class declares or inherits; a class entry
	 * needs a test in that class or a class nested in it. A method of an enclosing
	 * class does not count, since the generated hook would never match it.
	 *
	 * @param field        the list the entry is in.
	 * @param entry        the entry, {@code pkg.Class} or {@code pkg.Class#m}.
	 * @param declarations the classes of the test sources.
	 * @throws SecurityException naming the list and the entry
	 */
	private static void requireMatch(@Nonnull String field, @Nonnull String entry,
			@Nonnull TestSourceDeclarations declarations) {
		int hash = entry.indexOf('#');
		Optional<TypeDeclaration<?>> testClass = declarations.findClass(hash < 0 ? entry : entry.substring(0, hash));
		boolean matches = testClass.isPresent() && (hash < 0 ? declarations.hasAnyTest(testClass.get())
				: declarations.hasTestMethod(testClass.get(), entry.substring(hash + 1)));
		if (!matches) {
			throw new SecurityException(Messages.localized("security.writer.hidden.tests.unmatched", field, entry));
		}
	}

	/**
	 * Whether the policy needs the hook: it sets the visibility and schedule
	 * category.
	 *
	 * @param configuration the policy's behaviour configuration.
	 * @return true when the category is present
	 */
	static boolean contributes(@Nonnull TestBehaviorConfiguration configuration) {
		return configuration.regardingTheVisibilityAndScheduleOfTheTestCases() != null;
	}
}
