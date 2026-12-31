package de.tum.cit.ase.ares.api.securitytest.java.writer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import com.github.javaparser.ParserConfiguration.LanguageLevel;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.InputOutputManagerKind;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;
import de.tum.cit.ase.ares.api.securitytest.ReservedPackageGuard;

/**
 * Checks the files every generated hook shares: one registration with JUnit for
 * all features, merged with the instructor's own entries, refused on conflict,
 * and removed again exactly.
 */
class GeneratedHookFilesTest {

	/** Fully qualified name of a first feature's JUnit hook. */
	private static final String FIRST_HOOK = "de.tum.cit.ase.ares.generated.FirstHook";

	/** Fully qualified name of a second feature's JUnit hook. */
	private static final String SECOND_HOOK = "de.tum.cit.ase.ares.generated.SecondHook";

	/** An extension the instructor registered before generation. */
	private static final String INSTRUCTOR_EXTENSION = "com.example.InstructorExtension";

	/** The exercise root of each test. */
	@TempDir
	Path projectRoot;

	/** The exercise's test resources root. */
	private Path resources;

	/**
	 * Creates the exercise's resources folder and a plain Gradle build.
	 *
	 * @throws IOException if the folders cannot be created
	 */
	@BeforeEach
	void setUp() throws IOException {
		resources = Files.createDirectories(projectRoot.resolve("src/test/resources"));
		Files.writeString(projectRoot.resolve("build.gradle"), "plugins { id 'java' }");
	}

	/**
	 * One feature's JUnit hook is registered, and auto-detection is switched on for
	 * it only.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	/**
	 * Every JAR task of the documented Gradle precompile recipe leaves the
	 * generated hooks' package out of the JAR, so a hook and its nested classes are
	 * never split between the agent and the test output, where the hook could not
	 * reach its own nested classes. A task collecting every nested class without
	 * that exclusion would split them.
	 *
	 * @throws IOException if the page cannot be read
	 */
	@Test
	void theGradleRecipeKeepsEachGeneratedHookWithItsNestedClasses() throws IOException {
		String page = Files
				.readString(Path.of("documentation/docs/instructor/protect-a-java-project/precompile/gradle.md"));
		List<String> jarTasks = Stream.of(page.split("tasks\\.register\\(")).filter(task -> task.contains(", Jar)"))
				.toList();

		assertThat(jarTasks).isNotEmpty().allSatisfy(task -> assertThat(keepsGeneratedHooksOut(task)).isTrue());
		assertThat(keepsGeneratedHooksOut("'splitting', Jar) {\n    include '**/*$*.class'\n}")).isFalse();
	}

	/**
	 * Whether a JAR task of the recipe leaves the generated hooks out: it collects
	 * only the copied Ares classes of the exercise package, or it excludes the
	 * hooks' package.
	 *
	 * @param task the text of the JAR task
	 * @return whether no generated hook ends up in its JAR
	 */
	private static boolean keepsGeneratedHooksOut(String task) {
		List<String> includes = task.lines().map(String::strip).filter(line -> line.startsWith("include '")).toList();
		return task.contains("exclude 'de/tum/cit/ase/ares/generated/**'") || (!includes.isEmpty()
				&& includes.stream().allMatch(line -> line.startsWith("include 'org/example/ares/api/")));
	}

	@Test
	void registersAJupiterHook() throws IOException {
		files(null).register(resources, contribution(List.of("FirstHook")));

		assertThat(Files.readString(jupiterServices())).contains(FIRST_HOOK);
		assertThat(Files.readString(properties())).contains("junit.jupiter.extensions.autodetection.enabled=true")
				.contains("junit.jupiter.extensions.autodetection.include=" + FIRST_HOOK);
	}

	/**
	 * Two features share one include filter, since JUnit reads it as one setting.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	@Test
	void twoFeaturesShareOneRegistration() throws IOException {
		GeneratedHookFiles.Contribution both = contribution(List.of("FirstHook"))
				.and(contribution(List.of("SecondHook")));

		files(null).register(resources, both);

		assertThat(Files.readString(properties())).contains("autodetection.include=" + FIRST_HOOK + "," + SECOND_HOOK);
		assertThat(Files.readString(jupiterServices())).contains(FIRST_HOOK).contains(SECOND_HOOK);
	}

	/**
	 * Dropping one feature leaves the other's hook registered.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	@Test
	void droppingOneFeatureKeepsTheOther() throws IOException {
		files(null).register(resources, contribution(List.of("FirstHook", "SecondHook")));

		files(null).register(resources, contribution(List.of("SecondHook")));

		assertThat(Files.readString(properties())).contains("autodetection.include=" + SECOND_HOOK)
				.doesNotContain(FIRST_HOOK);
		assertThat(Files.readString(jupiterServices())).contains(SECOND_HOOK).doesNotContain(FIRST_HOOK);
	}

	/**
	 * Registering twice duplicates nothing.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	@Test
	void aSecondRunDuplicatesNothing() throws IOException {
		files(null).register(resources, contribution(List.of("FirstHook")));
		String services = Files.readString(jupiterServices());
		String settings = Files.readString(properties());

		files(null).register(resources, contribution(List.of("FirstHook")));

		assertThat(Files.readString(jupiterServices())).isEqualTo(services);
		assertThat(Files.readString(properties())).isEqualTo(settings);
	}

	/**
	 * The instructor's own extension, registered with a trailing comment, stays
	 * registered and is included, so it keeps running.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void keepsAndIncludesTheInstructorsExtension() throws IOException {
		Files.createDirectories(jupiterServices().getParent());
		Files.writeString(jupiterServices(), INSTRUCTOR_EXTENSION + " # setup" + System.lineSeparator());

		files(null).register(resources, contribution(List.of("FirstHook")));

		assertThat(Files.readString(jupiterServices())).contains(INSTRUCTOR_EXTENSION).contains(FIRST_HOOK);
		assertThat(Files.readString(properties()))
				.contains("autodetection.include=" + FIRST_HOOK + "," + INSTRUCTOR_EXTENSION + System.lineSeparator())
				.doesNotContain("# setup");
	}

	/**
	 * The instructor's other JUnit settings stay, and auto-detection they already
	 * switched on is no conflict.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void keepsTheInstructorsOtherSettings() throws IOException {
		Files.writeString(properties(), "junit.jupiter.execution.parallel.enabled=false" + System.lineSeparator()
				+ "junit.jupiter.extensions.autodetection.enabled : TRUE" + System.lineSeparator());

		files(null).register(resources, contribution(List.of("FirstHook")));

		assertThat(Files.readString(properties())).contains("junit.jupiter.execution.parallel.enabled=false");
	}

	/**
	 * Auto-detection the instructor already switched on loaded every provider on
	 * the test class path, so the generated block adds no include filter that would
	 * narrow it.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void autodetectionTheInstructorSwitchedOnGetsNoIncludeFilter() throws IOException {
		Files.writeString(properties(),
				"junit.jupiter.extensions.autodetection.enabled : TRUE" + System.lineSeparator());

		files(null).register(resources, contribution(List.of("FirstHook")));

		assertThat(Files.readString(properties())).contains("junit.jupiter.extensions.autodetection.enabled=true")
				.doesNotContain("autodetection.include");
		assertThat(Files.readString(jupiterServices())).contains(FIRST_HOOK);
	}

	/**
	 * An extension a test dependency registers through its own service file keeps
	 * loading when the instructor had switched auto-detection on: a nested JUnit
	 * run with the generated settings resolves a parameter only that extension
	 * provides.
	 *
	 * @throws Exception if the nested run cannot be set up
	 */
	@Test
	void aDependencyExtensionKeepsLoadingWhenTheInstructorEnabledAutodetection() throws Exception {
		Files.writeString(properties(), "junit.jupiter.extensions.autodetection.enabled=true" + System.lineSeparator());
		files(null).register(resources, contribution(List.of("FirstHook")));

		runWithDependencyExtension().testEvents().assertStatistics(stats -> stats.succeeded(1).failed(0));
	}

	/**
	 * Without the instructor's switch, a dependency's extension did not load before
	 * generation and does not load after it: the include filter keeps it off.
	 *
	 * @throws Exception if the nested run cannot be set up
	 */
	@Test
	void aDependencyExtensionStaysOffWhenTheInstructorHadNotEnabledAutodetection() throws Exception {
		files(null).register(resources, contribution(List.of("FirstHook")));

		runWithDependencyExtension().testEvents().assertStatistics(stats -> stats.succeeded(0).failed(1));
	}

	/**
	 * A build file setting one of JUnit's auto-detection keys stops generation,
	 * naming the file and the key, since that setting overrides the generated one
	 * and cannot be read.
	 *
	 * @param buildFile the build file.
	 * @throws IOException if the build file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "pom.xml", "build.gradle", "build.gradle.kts" })
	void anAutodetectionSettingInABuildFileStopsGeneration(String buildFile) throws IOException {
		Files.writeString(projectRoot.resolve(buildFile),
				"systemProperty 'junit.jupiter.extensions.autodetection.include', 'com.example.*'");

		SecurityException failure = assertThrows(SecurityException.class,
				() -> files(null).register(resources, contribution(List.of("FirstHook"))));

		assertThat(failure.getMessage()).contains(buildFile).contains("junit.jupiter.extensions.autodetection.include");
		assertThat(jupiterServices()).doesNotExist();
		assertThat(properties()).doesNotExist();
	}

	/**
	 * The build-file refusal is localised: in German it still names the file and
	 * the key.
	 *
	 * @throws IOException if the build file cannot be written
	 */
	@Test
	void theBuildFileRefusalIsLocalisedInGerman() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"),
				"<junit.jupiter.extensions.autodetection.enabled>true</junit.jupiter.extensions.autodetection.enabled>");
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

			SecurityException failure = assertThrows(SecurityException.class,
					() -> files(null).register(resources, contribution(List.of("FirstHook"))));

			assertThat(failure.getMessage()).startsWith("Ares Sicherheitsfehler").contains("pom.xml")
					.contains("junit.jupiter.extensions.autodetection.enabled");
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}

	/**
	 * A build file setting is no obstacle while nothing is registered, since
	 * nothing generated depends on it then.
	 *
	 * @throws IOException if the build file cannot be written
	 */
	@Test
	void aBuildFileSettingDoesNotMatterWithoutHooks() throws IOException {
		Files.writeString(projectRoot.resolve("build.gradle"),
				"systemProperty 'junit.jupiter.extensions.autodetection.enabled', 'true'");

		assertThat(files(null).register(resources, contribution(List.of()))).isEmpty();
	}

	/**
	 * A setting that contradicts the registration stops generation, in any
	 * separator JUnit accepts, and names the file and the key.
	 *
	 * @param conflictingLine the instructor's conflicting setting.
	 * @throws IOException if the settings file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "junit.jupiter.extensions.autodetection.enabled=false",
			"junit.jupiter.extensions.autodetection.include=com.example.Other",
			"junit.jupiter.extensions.autodetection.exclude:com.example.Other",
			"junit.jupiter.extensions.autodetection.enabled false" })
	void refusesAConflictingSetting(String conflictingLine) throws IOException {
		Files.writeString(properties(), conflictingLine + System.lineSeparator());

		SecurityException failure = assertThrows(SecurityException.class,
				() -> files(null).register(resources, contribution(List.of("FirstHook"))));

		assertThat(failure.getMessage()).contains("junit-platform.properties")
				.contains(conflictingLine.split("[:= ]")[0]);
		assertThat(jupiterServices()).doesNotExist();
	}

	/**
	 * The refusal is localised: in German it still names the file and the key.
	 *
	 * @throws IOException if the settings file cannot be written
	 */
	@Test
	void theRefusalIsLocalisedInGerman() throws IOException {
		Files.writeString(properties(),
				"junit.jupiter.extensions.autodetection.enabled=false" + System.lineSeparator());
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

			SecurityException failure = assertThrows(SecurityException.class,
					() -> files(null).register(resources, contribution(List.of("FirstHook"))));

			assertThat(failure.getMessage()).startsWith("Ares Sicherheitsfehler").contains("junit-platform.properties")
					.contains("junit.jupiter.extensions.autodetection.enabled");
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}

	/**
	 * A build file that names an auto-detection setting only inside a comment is no
	 * conflict, in Maven and in Gradle, while the same setting outside a comment is
	 * refused.
	 *
	 * @param buildFile the build file.
	 * @param commented the setting inside a comment.
	 * @param active    the same setting outside one.
	 * @throws IOException if the build file cannot be written
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"pom.xml|<!-- <junit.jupiter.extensions.autodetection.enabled>true</junit.jupiter.extensions.autodetection.enabled> -->|<junit.jupiter.extensions.autodetection.enabled>true</junit.jupiter.extensions.autodetection.enabled>",
			"build.gradle|// systemProperty 'junit.jupiter.extensions.autodetection.enabled', 'true'|systemProperty 'junit.jupiter.extensions.autodetection.enabled', 'true'" })
	void aSettingInsideABuildFileCommentIsNoConflict(String buildFile, String commented, String active)
			throws IOException {
		Files.writeString(projectRoot.resolve(buildFile), commented);
		assertThat(files(null).register(resources, contribution(List.of("FirstHook")))).isNotEmpty();

		Files.writeString(projectRoot.resolve(buildFile), active);
		assertThatThrownBy(() -> files(null).register(resources, contribution(List.of("FirstHook"))))
				.isInstanceOf(SecurityException.class).hasMessageContaining(buildFile);
	}

	/**
	 * Registering nothing leaves an instructor's settings file without a generated
	 * block byte for byte as it was, a trailing space included.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void registeringNothingLeavesAFileWithoutABlockUnchanged() throws IOException {
		String own = System.lineSeparator() + "junit.jupiter.displayname.generator.default=a " + System.lineSeparator()
				+ System.lineSeparator();
		Files.writeString(properties(), own);

		files(null).register(resources, GeneratedHookFiles.Contribution.NONE);

		assertThat(Files.readString(properties())).isEqualTo(own);
	}

	/**
	 * Registering nothing removes the generated blocks and keeps the instructor's
	 * lines.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void registeringNothingRemovesOnlyWhatWasGenerated() throws IOException {
		Files.createDirectories(jupiterServices().getParent());
		Files.writeString(jupiterServices(), INSTRUCTOR_EXTENSION + System.lineSeparator());
		files(null).register(resources, contribution(List.of("FirstHook")));

		files(null).register(resources, GeneratedHookFiles.Contribution.NONE);

		assertThat(Files.readString(jupiterServices())).contains(INSTRUCTOR_EXTENSION).doesNotContain(FIRST_HOOK)
				.doesNotContain(GeneratedHookFiles.BLOCK_BEGIN);
		assertThat(properties()).doesNotExist();
	}

	/**
	 * Registering nothing also cleans the copies an earlier build left, in Maven's
	 * test output and in Gradle's test resources output.
	 *
	 * @param mode the build tool whose layout is used.
	 * @throws IOException if a file cannot be written or read
	 */
	@ParameterizedTest
	@ValueSource(strings = { "MAVEN", "GRADLE" })
	void registeringNothingCleansTheCopiedResources(String mode) throws IOException {
		BuildMode buildMode = BuildMode.valueOf(mode);
		BuildToolConfiguration layout = layout(buildMode);
		String copies = buildMode == BuildMode.MAVEN ? "target/test-classes" : "build/resources/test";
		Files.createDirectories(jupiterServices().getParent());
		Files.writeString(jupiterServices(), INSTRUCTOR_EXTENSION + System.lineSeparator());
		files(layout).register(resources, contribution(List.of("FirstHook")));
		Path copiedServices = projectRoot.resolve(copies).resolve(GeneratedHookFiles.JUPITER_SERVICE_FILE);
		Path copiedProperties = projectRoot.resolve(copies).resolve("junit-platform.properties");
		Files.createDirectories(copiedServices.getParent());
		Files.copy(jupiterServices(), copiedServices);
		Files.copy(properties(), copiedProperties);

		files(layout).register(resources, GeneratedHookFiles.Contribution.NONE);

		assertThat(Files.readString(copiedServices)).contains(INSTRUCTOR_EXTENSION).doesNotContain(FIRST_HOOK);
		assertThat(copiedProperties).doesNotExist();
	}

	/**
	 * With Gradle's build folder moved, registering nothing also cleans the copies
	 * in that folder's test resources output, while the default output is still
	 * cleaned.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void registeringNothingCleansACustomisedGradleResourcesOutput() throws IOException {
		Path main = Files.createDirectories(projectRoot.resolve("out/classes/java/main"));
		Path test = Files.createDirectories(projectRoot.resolve("out/classes/java/test"));
		BuildToolConfiguration layout = new BuildToolConfiguration(BuildMode.GRADLE, projectRoot,
				List.of(Files.createDirectories(projectRoot.resolve("src/main/java"))),
				List.of(Files.createDirectories(projectRoot.resolve("src/test/java"))), main, test);
		Files.createDirectories(jupiterServices().getParent());
		Files.writeString(jupiterServices(), INSTRUCTOR_EXTENSION + System.lineSeparator());
		files(layout).register(resources, contribution(List.of("FirstHook")));
		List<Path> copies = new ArrayList<>();
		for (String root : List.of("out/resources/test", "build/resources/test")) {
			Path copy = projectRoot.resolve(root).resolve(GeneratedHookFiles.JUPITER_SERVICE_FILE);
			Files.createDirectories(copy.getParent());
			Files.copy(jupiterServices(), copy);
			copies.add(copy);
		}

		files(layout).register(resources, GeneratedHookFiles.Contribution.NONE);

		for (Path copy : copies) {
			assertThat(Files.readString(copy)).as(copy.toString()).contains(INSTRUCTOR_EXTENSION)
					.doesNotContain(FIRST_HOOK);
		}
		assertThat(
				GeneratedHookFiles.gradleResourceCopyRoots(projectRoot, projectRoot.resolve("build/classes/java/test")))
						.containsExactly(projectRoot.resolve("build/resources/test").normalize());
		assertThat(GeneratedHookFiles.gradleResourceCopyRoots(projectRoot, projectRoot.resolve("classes")))
				.containsExactly(projectRoot.resolve("build/resources/test").normalize());
	}

	/**
	 * Deleting a generated class removes its source and its compiled class.
	 *
	 * @param mode the build tool whose layout is used.
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "MAVEN", "GRADLE" })
	void deletingAGeneratedClassRemovesSourceAndCompiledClass(String mode) throws IOException {
		BuildToolConfiguration layout = layout(BuildMode.valueOf(mode));
		Path testFolder = Files.createDirectories(projectRoot.resolve("src/test/java"));
		Path source = files(layout).writeSource(testFolder, "FirstHook", "class FirstHook {}");
		Path compiled = layout.testOutputRoot().resolve("de/tum/cit/ase/ares/generated/FirstHook.class");
		Files.createDirectories(compiled.getParent());
		Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

		files(layout).deleteGenerated(testFolder, "FirstHook");

		assertThat(source).doesNotExist();
		assertThat(compiled).doesNotExist();
	}

	/**
	 * The package the hooks are generated into is reserved, so a student class
	 * there is refused, while the hooks' own test output is not scanned.
	 *
	 * @throws IOException if the shipped prefix list cannot be read
	 */
	@Test
	void theGeneratedPackageIsReserved() throws IOException {
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.cit.ase.ares.generated.evil"))
				.isEqualTo("de.tum.cit.ase.ares.generated.");
		assertThrows(SecurityException.class, () -> ReservedPackageGuard
				.validateClassNames(List.of("de.tum.cit.ase.ares.generated.GeneratedStrictTimeout")));
		try (var list = GeneratedHookFilesTest.class.getResourceAsStream(
				"/de/tum/cit/ase/ares/api/configuration/reservedPackages/ReservedPackagePrefixes.txt")) {
			assertThat(new String(list.readAllBytes(), StandardCharsets.UTF_8).lines())
					.contains("de/tum/cit/ase/ares/generated/**");
		}
	}

	/**
	 * Runs {@link DependencyProbe} in a nested JUnit session configured with the
	 * generated settings file, as JUnit would read it, with a class path entry
	 * standing in for a dependency JAR that registers {@link DependencyExtension}
	 * through its own service file.
	 *
	 * @return the session's results
	 * @throws Exception if the run cannot be set up
	 */
	private EngineExecutionResults runWithDependencyExtension() throws Exception {
		Path dependency = Files.createDirectories(projectRoot.resolve("dependency"));
		Path services = dependency.resolve(GeneratedHookFiles.JUPITER_SERVICE_FILE);
		Files.createDirectories(services.getParent());
		Files.writeString(services, DependencyExtension.class.getName() + System.lineSeparator());
		ClassLoader original = Thread.currentThread().getContextClassLoader();
		try (URLClassLoader loader = new URLClassLoader(new URL[] { dependency.toUri().toURL() }, original)) {
			Thread.currentThread().setContextClassLoader(loader);
			return EngineTestKit.engine("junit-jupiter").configurationParameters(generatedSettings())
					.selectors(DiscoverySelectors.selectClass(DependencyProbe.class)).execute();
		} finally {
			Thread.currentThread().setContextClassLoader(original);
		}
	}

	/**
	 * The settings in the generated JUnit settings file, read the way JUnit reads
	 * the file.
	 *
	 * @return every key and its value
	 * @throws IOException if the file cannot be read
	 */
	private Map<String, String> generatedSettings() throws IOException {
		Properties settings = new Properties();
		settings.load(new StringReader(Files.readString(properties())));
		return settings.stringPropertyNames().stream().collect(Collectors.toMap(key -> key, settings::getProperty));
	}

	/**
	 * The shared file handling for this test's exercise, confining nothing.
	 *
	 * @param layout the build layout, or null.
	 * @return the file handling
	 */
	private GeneratedHookFiles files(BuildToolConfiguration layout) {
		return new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity());
	}

	/**
	 * A contribution with no written files.
	 *
	 * @param jupiterHooks the JUnit hooks' simple names.
	 * @return the contribution
	 */
	private static GeneratedHookFiles.Contribution contribution(List<String> jupiterHooks) {
		return new GeneratedHookFiles.Contribution(List.of(), jupiterHooks);
	}

	/**
	 * A build layout of this exercise, with its folders created.
	 *
	 * @param buildMode the build tool.
	 * @return the layout
	 * @throws IOException if a folder cannot be created
	 */
	private BuildToolConfiguration layout(BuildMode buildMode) throws IOException {
		boolean maven = buildMode == BuildMode.MAVEN;
		Path main = Files.createDirectories(projectRoot.resolve(maven ? "target/classes" : "build/classes/java/main"));
		Path test = Files
				.createDirectories(projectRoot.resolve(maven ? "target/test-classes" : "build/classes/java/test"));
		Path sources = Files.createDirectories(projectRoot.resolve("src/main/java"));
		Path testSources = Files.createDirectories(projectRoot.resolve("src/test/java"));
		Files.writeString(projectRoot.resolve("pom.xml"), "<project/>");
		return new BuildToolConfiguration(buildMode, projectRoot, List.of(sources), List.of(testSources), main, test);
	}

	/**
	 * The JUnit service file in the test resources.
	 *
	 * @return its path
	 */
	private Path jupiterServices() {
		return resources.resolve(GeneratedHookFiles.JUPITER_SERVICE_FILE);
	}

	/**
	 * JUnit's settings file in the test resources.
	 *
	 * @return its path
	 */
	private Path properties() {
		return resources.resolve(GeneratedHookFiles.PLATFORM_PROPERTIES);
	}

	/** What only {@link DependencyExtension} provides to a test. */
	public static final class DependencyMarker {
	}

	/**
	 * An extension a test dependency registers through its own service file,
	 * standing in for one inside a JAR.
	 */
	public static final class DependencyExtension implements ParameterResolver {

		/**
		 * Resolves only the marker.
		 *
		 * @param parameterContext the parameter.
		 * @param extensionContext the test.
		 * @return true for the marker
		 */
		@Override
		public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
			return parameterContext.getParameter().getType() == DependencyMarker.class;
		}

		/**
		 * Provides a marker.
		 *
		 * @param parameterContext the parameter.
		 * @param extensionContext the test.
		 * @return a new marker
		 */
		@Override
		public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
			return new DependencyMarker();
		}
	}

	/**
	 * A test that passes only when {@link DependencyExtension} was loaded. Run only
	 * through a nested session, never on its own.
	 */
	public static final class DependencyProbe {

		/**
		 * Needs the dependency's parameter.
		 *
		 * @param marker provided only by the dependency's extension.
		 */
		@Test
		void receivesTheDependencysParameter(DependencyMarker marker) {
			assertThat(marker).isNotNull();
		}
	}

	/**
	 * Checks that the generated hooks are refused for an exercise whose build file
	 * names a JUnit older than 5.12 or a version that is not a number, or cannot be
	 * read, under Maven and Gradle, and accepted at 5.12, above it, and when the
	 * version comes from elsewhere.
	 */
	@Nested
	class JUnitVersionCheck {

		/** The exercise's root folder. */
		@TempDir
		Path projectRoot;

		/**
		 * Hooks the policy does not ask for need a build that leaves nothing open: a
		 * JUnit version Ares can read, none older than 5.12, no old Java version and no
		 * JUnit setting of the instructor against them. Otherwise the answer is no,
		 * never a refusal.
		 *
		 * @param expected  whether the hooks are allowed.
		 * @param buildFile the build file's name.
		 * @param text      the build file's text.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"true|pom.xml|<properties><v>6.1.3</v></properties><artifactId>junit-jupiter</artifactId><version>${v}</version>",
				"true|build.gradle|ext { ver = [ junit : '6.1.3', other: '1.0' ] }; testImplementation \"org.junit.jupiter:junit-jupiter:${ver.junit}\"",
				"true|build.gradle|testImplementation 'org.junit.jupiter:junit-jupiter:5.12.0'",
				"false|build.gradle|testImplementation 'org.junit.jupiter:junit-jupiter:5.11.4'",
				"false|build.gradle|ext { ver = [ junit : '5.11.4' ] }; testImplementation \"org.junit.jupiter:junit-jupiter:${ver.junit}\"",
				"false|build.gradle|testImplementation \"org.junit.jupiter:junit-jupiter:${unknown}\"",
				"false|build.gradle|testImplementation 'org.junit.jupiter:junit-jupiter:[5.12,6)'",
				"false|build.gradle|testImplementation 'org.junit.jupiter:junit-jupiter:5.+'",
				"false|build.gradle|testImplementation 'org.junit.jupiter:junit-jupiter'",
				"false|build.gradle|sourceCompatibility = 11; testImplementation 'org.junit.jupiter:junit-jupiter:6.1.3'",
				"false|build.gradle|systemProperty 'junit.jupiter.extensions.autodetection.enabled', 'false'; testImplementation 'org.junit.jupiter:junit-jupiter:6.1.3'",
				"false|pom.xml|<project/>" })
		void hooksByDefaultNeedACertainBuild(boolean expected, String buildFile, String text) throws IOException {
			write(buildFile, text);

			assertThat(new GeneratedHookFiles(projectRoot, null, UnaryOperator.identity())
					.allowsHooksByDefault(projectRoot.resolve("src/test/resources"))).isEqualTo(expected);
		}

		/**
		 * A Maven or Gradle build naming JUnit below 5.12 is refused, naming the
		 * version; at 5.12 and above it is accepted.
		 *
		 * @param buildFile the build file's name.
		 * @param text      the build file's text, with {@code %s} for the version.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>%s</version></dependency></dependencies></project>",
				"pom.xml|<project><dependencyManagement><dependencies><dependency><groupId>org.junit</groupId><artifactId>junit-bom</artifactId><version>%s</version><type>pom</type></dependency></dependencies></dependencyManagement></project>",
				"build.gradle|dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:%s' }",
				"build.gradle.kts|dependencies { testImplementation(platform(\"org.junit:junit-bom:%s\")) }" })
		void theVersionDecides(String buildFile, String text) throws IOException {
			write(buildFile, text.formatted("5.11.4"));
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("5.11.4");
			write(buildFile, text.formatted("5.12.0"));
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
			write(buildFile, text.formatted("6.0.1"));
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A version taken from a property, a range from 5.12, a catalogue or a parent,
		 * and a project without a build file, are accepted.
		 *
		 * @param buildFile the build file's name.
		 * @param text      the build file's text.
		 * @throws IOException if a build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${junit.version}</version></dependency></dependencies></project>",
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>[5.12,6)</version></dependency></dependencies></project>",
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>5.${junit.minor}.0</version></dependency></dependencies></project>",
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><scope>test</scope></dependency></dependencies></project>",
				"build.gradle|dependencies { testImplementation libs.junit.jupiter }",
				"build.gradle|dependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$junitVersion\" }",
				"build.gradle.kts|dependencies { testImplementation(\"org.junit.jupiter:junit-jupiter:${junitVersion}\") }" })
		void aVersionFromElsewhereIsAccepted(String buildFile, String text) throws IOException {
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
			write(buildFile, text);
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A Maven range is checked by its lowest version: one below 5.12 is refused,
		 * naming the range, also through a property; one from 5.12, or one with no
		 * lowest version, is accepted.
		 *
		 * @param range   the range.
		 * @param refused whether the build is refused.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = { "[5.11.4]|true", "[5.11,6)|true", "(5.11.4,6)|true",
				"[5.12,6),[5.10,5.11)|true", "[5.12.0]|false", "[5.12,6)|false", "[5.12.0,)|false", "(,6)|false" })
		void aRangeIsCheckedByItsLowestVersion(String range, boolean refused) throws IOException {
			String direct = "<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>%s</version></dependency></dependencies></project>";
			String property = "<project><properties><junit.version>%s</junit.version></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${junit.version}</version></dependency></dependencies></project>";
			for (String text : new String[] { direct, property }) {
				write("pom.xml", text.formatted(range));
				if (refused) {
					assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
							.isInstanceOf(SecurityException.class).hasMessageContaining(range);
				} else {
					assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
							.doesNotThrowAnyException();
				}
			}
		}

		/**
		 * A Maven range with no lowest version is checked by its highest one: when
		 * every version it allows is older than 5.12 it is refused, naming the range,
		 * also through a property and as one set of several; otherwise accepted.
		 *
		 * @param range   the range.
		 * @param refused whether the build is refused.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = { "(,5.11.4]|true", "(,5.12)|true", "(,5.12.0)|true", "(,5.12-M1)|true",
				"[5.12,6),(,5.11]|true", "(,5.12]|false", "(,6)|false", "(,5.12.1)|false", "[5.12,6),(,7)|false" })
		void aRangeWithoutALowestVersionIsCheckedByItsHighest(String range, boolean refused) throws IOException {
			aRangeIsCheckedByItsLowestVersion(range, refused);
		}

		/**
		 * A Gradle coordinate with a range is read with its closing bracket and checked
		 * like a Maven range: one from 5.12 is accepted, one below it is refused.
		 *
		 * @param range   the range.
		 * @param refused whether the build is refused.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = { "[5.12,5.14)|false", "[5.12,6)|false", "[5.11,5.14)|true",
				"(,5.12)|true" })
		void aGradleRangeIsReadWithItsClosingBracket(String range, boolean refused) throws IOException {
			write("build.gradle",
					"dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:" + range + "' }");
			if (refused) {
				assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
						.isInstanceOf(SecurityException.class).hasMessageContaining(range);
			} else {
				assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
						.doesNotThrowAnyException();
			}
		}

		/**
		 * A Maven range whose only bound is not a number is refused as unreadable.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void aRangeWithoutANumberAsItsHighestIsRefused() throws IOException {
			write("pom.xml",
					"<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>(,latest]</version></dependency></dependencies></project>");
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("(,latest]");
		}

		/**
		 * A Maven range whose lowest version is not a number is refused as unreadable.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void aRangeWithoutANumberIsRefused() throws IOException {
			write("pom.xml",
					"<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>[latest,6)</version></dependency></dependencies></project>");
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("[latest,6)");
		}

		/**
		 * A version the exercise sets in its own pom properties, Gradle variables,
		 * {@code gradle.properties} or catalogue is looked up: below 5.12 it is refused
		 * in English and German, at 5.12 it is accepted.
		 *
		 * @param firstFile  the first file's path.
		 * @param firstText  its text, with {@code %s} for the version.
		 * @param secondFile the second file's path, or {@code -} for none.
		 * @param secondText its text, with {@code %s} for the version.
		 * @throws IOException if a file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><properties><junit.version>%s</junit.version></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${junit.version}</version></dependency></dependencies></project>|-|-",
				"pom.xml|<project><properties><junit.version>${junit.base}</junit.version><junit.base>%s</junit.base></properties><dependencies><dependency><artifactId>junit-bom</artifactId><version>${junit.version}</version></dependency></dependencies></project>|-|-",
				"build.gradle|dependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$junitVersion\" }|gradle.properties|junitVersion=%s",
				"build.gradle|ext.junitVersion = '%s'\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:${junitVersion}\" }|-|-",
				"build.gradle.kts|val junitVersion = \"%s\"\\ndependencies { testImplementation(\"org.junit.jupiter:junit-jupiter:$junitVersion\") }|-|-",
				"build.gradle|dependencies { testImplementation libs.junit.jupiter }|gradle/libs.versions.toml|[versions]\\njunit = \"%s\"\\n[libraries]\\njunit-jupiter = { module = \"org.junit.jupiter:junit-jupiter\", version.ref = \"junit\" }",
				"build.gradle.kts|dependencies { testImplementation(\"org.junit.jupiter:junit-jupiter:${libs.versions.junit.get()}\") }|gradle/libs.versions.toml|[versions]\\njunit = \"%s\"",
				"build.gradle|dependencies { testImplementation platform(libs.junit.bom) }|gradle/libs.versions.toml|[libraries]\\njunit-bom = { group = \"org.junit\", name = \"junit-bom\", version = \"%s\" }" })
		void aVersionTheExerciseSetsIsLookedUp(String firstFile, String firstText, String secondFile, String secondText)
				throws IOException {
			writeFiles(firstFile, firstText.formatted("5.11.4"), secondFile, secondText.formatted("5.11.4"));
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageStartingWith("Ares Security Error")
					.hasMessageContaining("5.11.4");
			inGerman(() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining("5.11.4"));
			writeFiles(firstFile, firstText.formatted("5.12.0"), secondFile, secondText.formatted("5.12.0"));
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A catalogue's {@code [versions]} header with a trailing comment or spaces
		 * inside its brackets is still read, also beside a quoted value holding a hash,
		 * so a JUnit below 5.12 set there is refused and one from 5.12 accepted.
		 *
		 * @param header the table header as written.
		 * @throws IOException if a file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = { "[versions] # pinned", "[ versions ]", "  [versions]   #" })
		void aVersionsTableWithACommentedHeaderIsRead(String header) throws IOException {
			String catalogue = header
					+ "\\nnote = \"see # below\"\\njunit = \"%s\"\\n[libraries]\\njunit-jupiter = { module = \"org.junit.jupiter:junit-jupiter\", version.ref = \"junit\" }";
			String build = "dependencies { testImplementation libs.junit.jupiter }";
			writeFiles("build.gradle", build, "gradle/libs.versions.toml", catalogue.formatted("5.11.4"));
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("5.11.4");
			writeFiles("build.gradle", build, "gradle/libs.versions.toml", catalogue.formatted("5.12.0"));
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A Gradle variable set twice is checked at every value, since a later
		 * assignment replaces an earlier one: an old JUnit in either place is refused,
		 * and two values from 5.12 are accepted.
		 *
		 * @param buildFile the build file's name.
		 * @param text      its text, with {@code %s} for the first and the second
		 *                  value.
		 * @param first     the first value.
		 * @param second    the second value.
		 * @param refused   whether the build is refused.
		 * @throws IOException if a file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"build.gradle|ext.junitVersion = '%s'\\njunitVersion = '%s'\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$junitVersion\" }|5.12.2|5.11.4|true",
				"build.gradle|ext.junitVersion = '%s'\\njunitVersion = '%s'\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$junitVersion\" }|5.11.4|5.12.2|true",
				"build.gradle.kts|var junitVersion = \"%s\"\\njunitVersion = \"%s\"\\ndependencies { testImplementation(\"org.junit.jupiter:junit-jupiter:$junitVersion\") }|5.12.2|5.11.4|true",
				"build.gradle|ext.junitVersion = '%s'\\njunitVersion = '%s'\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$junitVersion\" }|5.12.0|5.12.2|false" })
		void aVariableSetTwiceIsCheckedAtEveryValue(String buildFile, String text, String first, String second,
				boolean refused) throws IOException {
			writeFiles(buildFile, text.formatted(first, second), "-", "-");
			if (refused) {
				assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
						.isInstanceOf(SecurityException.class).hasMessageContaining("5.11.4");
			} else {
				assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
						.doesNotThrowAnyException();
			}
		}

		/**
		 * A variable set to a number and to several copies of itself is refused as
		 * unreadable within seconds, instead of building its readings exponentially,
		 * while a variable set to a handful of values is still checked at each.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void aValueThatMultipliesItselfIsRefusedQuickly() throws IOException {
			writeFiles("build.gradle",
					"ext.v = '5.12.0'\\nv = \"${v}${v}${v}${v}\"\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$v\" }",
					"-", "-");
			assertTimeoutPreemptively(Duration.ofSeconds(5),
					() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
							.isInstanceOf(SecurityException.class).hasMessageContaining("\"$v\""));
			writeFiles("build.gradle",
					"ext.v = '5.12.0'\\nv = '5.12.1'\\nv = '5.13.0'\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$v\" }",
					"-", "-");
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A value set once to many copies of itself, or two values that repeat each
		 * other, is refused as unreadable within seconds, instead of growing longer
		 * with every lookup.
		 *
		 * @param firstFile the build file's path.
		 * @param firstText its text.
		 * @throws IOException if a file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><properties><v>${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}${v}</v></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${v}</version></dependency></dependencies></project>",
				"pom.xml|<project><properties><a>${b}${b}${b}${b}${b}${b}${b}${b}</a><b>${a}${a}${a}${a}${a}${a}${a}${a}</b></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${a}</version></dependency></dependencies></project>",
				"build.gradle|ext.a = \"${b}${b}${b}\"\\next.b = \"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$a\" }" })
		void aValueThatGrowsWithEveryLookupIsRefusedQuickly(String firstFile, String firstText) throws IOException {
			writeFiles(firstFile, firstText, "-", "-");
			assertTimeoutPreemptively(Duration.ofSeconds(5),
					() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
							.isInstanceOf(SecurityException.class));
		}

		/**
		 * A value looked up through another one that the exercise sets is still checked
		 * at the number it ends in.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void aChainedValueIsStillChecked() throws IOException {
			String pom = "<project><properties><a>${b}</a><b>%s</b></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${a}</version></dependency></dependencies></project>";
			writeFiles("pom.xml", pom.formatted("5.12.0"), "-", "-");
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
			writeFiles("pom.xml", pom.formatted("5.11.4"), "-", "-");
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("5.11.4");
		}

		/**
		 * A reference the exercise's own files do not define, or a short loop, is
		 * accepted, since Ares cannot tell the version.
		 *
		 * @param firstFile  the first file's path.
		 * @param firstText  its text.
		 * @param secondFile the second file's path, or {@code -} for none.
		 * @param secondText its text.
		 * @throws IOException if a file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><properties><a>${b}</a><b>${a}</b></properties><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${a}</version></dependency></dependencies></project>|-|-",
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>${project.parent.version}</version></dependency></dependencies></project>|-|-",
				"build.gradle|ext.a = \"$b\"\\next.b = \"$a\"\\ndependencies { testImplementation \"org.junit.jupiter:junit-jupiter:$a\" }|-|-",
				"build.gradle|dependencies { testImplementation libs.junit.jupiter }|gradle/libs.versions.toml|[libraries]\\njunit-jupiter = { module = \"org.junit.jupiter:junit-jupiter\", version.ref = \"missing\" }" })
		void aReferenceAresCannotLookUpIsAccepted(String firstFile, String firstText, String secondFile,
				String secondText) throws IOException {
			writeFiles(firstFile, firstText, secondFile, secondText);
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
		}

		/**
		 * A commented-out example naming a placeholder is ignored, while the active
		 * dependency still decides.
		 *
		 * @param buildFile the build file's name.
		 * @param text      the build file's text, with the active version as a slot.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><!-- <dependency><artifactId>junit-jupiter</artifactId><version>VERSION</version></dependency> --><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>%s</version></dependency></dependencies></project>",
				"build.gradle|dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:%s' } // testImplementation 'org.junit.jupiter:junit-jupiter:VERSION'",
				"build.gradle.kts|/* testImplementation(\"org.junit.jupiter:junit-jupiter:VERSION\") */ dependencies { testImplementation(\"org.junit.jupiter:junit-jupiter:%s\") }" })
		void aCommentedOutExampleIsIgnored(String buildFile, String text) throws IOException {
			write(buildFile, text.formatted("5.12.2"));
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
			write(buildFile, text.formatted("5.10.0"));
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("5.10.0");
		}

		/**
		 * The slashes of a URL or a file pattern do not start a comment, so a version
		 * after them on the same line is still read.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void slashesOutsideACommentHideNothing() throws IOException {
			write("build.gradle",
					"repositories { maven { url 'https://repo.example/m2' } } "
							+ "sourceSets { test { java { include '**/*.java' } } } "
							+ "dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:5.10.0' } // */");
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageContaining("5.10.0");
		}

		/**
		 * A Maven or Gradle build naming a JUnit version that is not a number is
		 * refused, naming the build file and the value, in English and German.
		 *
		 * @param buildFile the build file's name.
		 * @param text      the build file's text.
		 * @param value     the value it names.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource(delimiter = '|', value = {
				"pom.xml|<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>five</version></dependency></dependencies></project>|five",
				"pom.xml|<project><dependencies><dependency><artifactId>junit-bom</artifactId><version>99999999999.1</version></dependency></dependencies></project>|99999999999.1",
				"build.gradle|dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:latest.release' }|latest.release",
				"build.gradle.kts|dependencies { testImplementation(platform(\"org.junit:junit-bom:5.x\")) }|5.x" })
		void aVersionThatIsNotANumberIsRefused(String buildFile, String text, String value) throws IOException {
			write(buildFile, text);
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageStartingWith("Ares Security Error")
					.hasMessageContaining(buildFile).hasMessageContaining("\"" + value + "\"");
			inGerman(() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining(buildFile)
					.hasMessageContaining("\"" + value + "\""));
		}

		/**
		 * A Maven or Gradle build file that exists but is not a readable file is
		 * refused, naming it, in English and German.
		 *
		 * @param buildFile the build file's name.
		 * @throws IOException if the folder cannot be created
		 */
		@ParameterizedTest
		@CsvSource({ "pom.xml", "build.gradle", "build.gradle.kts" })
		void aBuildFileThatCannotBeReadIsRefused(String buildFile) throws IOException {
			Files.createDirectory(projectRoot.resolve(buildFile));
			assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.isInstanceOf(SecurityException.class).hasMessageStartingWith("Ares Security Error")
					.hasMessageContaining(buildFile).hasMessageContaining("cannot be read");
			inGerman(() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining(buildFile)
					.hasMessageContaining("nicht gelesen"));
		}

		/**
		 * The refusal is localised in German too.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void theRefusalIsLocalisedInGerman() throws IOException {
			write("build.gradle", "dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:5.10.2' }");
			inGerman(() -> assertThatThrownBy(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining("5.10.2"));
		}

		/**
		 * Version numbers compare by major and minor, a qualifier does not count, and
		 * one too long to read is refused.
		 */
		@Test
		void versionsCompareByMajorAndMinor() {
			assertThat(ExerciseJUnitVersion.isTooOld("4.13")).isTrue();
			assertThat(ExerciseJUnitVersion.isTooOld("5.9.3")).isTrue();
			assertThat(ExerciseJUnitVersion.isTooOld("5.12")).isFalse();
			assertThat(ExerciseJUnitVersion.isTooOld("5.13.0")).isFalse();
			assertThat(ExerciseJUnitVersion.isTooOld("5.12.0-M1")).isFalse();
			assertThat(ExerciseJUnitVersion.isTooOld("5.11-RC1")).isTrue();
			assertThat(ExerciseJUnitVersion.isTooOld("99999999999999999999.1")).isTrue();
		}

		/**
		 * Runs a check with German as the display language, then restores the one
		 * before.
		 *
		 * @param check the check to run.
		 */
		private static void inGerman(Runnable check) {
			Locale original = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);
				check.run();
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, original);
			}
		}

		/**
		 * Empties the project folder, then writes up to two files, turning each written
		 * {@code \\n} into a line break.
		 *
		 * @param firstFile  the first file's path.
		 * @param firstText  its text.
		 * @param secondFile the second file's path, or {@code -} for none.
		 * @param secondText its text.
		 * @throws IOException if a file cannot be written or deleted
		 */
		private void writeFiles(String firstFile, String firstText, String secondFile, String secondText)
				throws IOException {
			try (Stream<Path> existing = Files.walk(projectRoot)) {
				for (Path path : existing.sorted(Comparator.reverseOrder()).toList()) {
					if (!path.equals(projectRoot)) {
						Files.delete(path);
					}
				}
			}
			writeOne(firstFile, firstText);
			if (!"-".equals(secondFile)) {
				writeOne(secondFile, secondText);
			}
		}

		/**
		 * A versionless dependency a parent manages passes the build file check, so
		 * every generated hook's source carries the check of the running engine that
		 * stops an old one, with no placeholder left.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void aParentManagedVersionIsLeftToTheEngineCheck() throws IOException {
			write("pom.xml",
					"<project><parent><artifactId>course-parent</artifactId></parent><dependencies><dependency><artifactId>junit-jupiter</artifactId></dependency></dependencies></project>");
			assertThatCode(() -> ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot))
					.doesNotThrowAnyException();
			String messages = "com.example.ares.api.localization.Messages";
			for (String source : new String[] { StrictTimeoutSources.jupiterHook(messages, true),
					OutputMirroringSources.jupiterHook(messages, true, true),
					FailureReportingSources.jupiterHook(messages),
					HiddenTestsSources.jupiterHook(messages, "com.example", "\"\"", "\"\"", true) }) {
				assertThat(source).contains("requireSupportedJUnitEngine(loadedJUnitEngineVersion());")
						.doesNotContain(ExerciseJUnitVersion.ENGINE_CHECK);
			}
		}

		/**
		 * Only the copied class's own suffix is cut from its name, so an exercise
		 * package that itself contains that sequence still names the copied violation
		 * classes, in the failure-feedback and the timeout hook.
		 */
		@Test
		void theCopiedPackageKeepsAnEarlierCopyOfTheSuffix() {
			String exercisePackage = "org.ares.api.localization.Messages.exercise";
			String messages = exercisePackage + ".ares.api.localization.Messages";
			for (String source : new String[] { FailureReportingSources.jupiterHook(messages),
					StrictTimeoutSources.jupiterHook(messages, true) }) {
				assertThat(source).contains("\"" + exercisePackage
						+ ".ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox\"")
						.doesNotContain("\"org.ares.api.aop.").doesNotContain("@PACKAGE@");
			}
		}

		/**
		 * Writes one file below the project folder, creating its folders.
		 *
		 * @param file the file's path.
		 * @param text its text, with {@code \\n} for a line break.
		 * @throws IOException if the file cannot be written
		 */
		private void writeOne(String file, String text) throws IOException {
			Path path = projectRoot.resolve(file);
			Files.createDirectories(path.getParent());
			Files.writeString(path, text.replace("\\n", "\n"));
		}

		/**
		 * Writes one build file and removes the others.
		 *
		 * @param buildFile the build file's name.
		 * @param text      its text.
		 * @throws IOException if a file cannot be written or deleted
		 */
		private void write(String buildFile, String text) throws IOException {
			for (String other : new String[] { "pom.xml", "build.gradle", "build.gradle.kts" }) {
				Path existing = projectRoot.resolve(other);
				if (!Files.isDirectory(existing)) {
					Files.deleteIfExists(existing);
				}
			}
			Files.writeString(projectRoot.resolve(buildFile), text);
		}
	}

	/**
	 * The exercise every generated-hook writer test writes into: a temporary
	 * project with a test source root and a plain Gradle build, or a Maven layout
	 * on request.
	 */
	abstract static class Project {

		/** The exercise package the copied Ares classes live in. */
		static final String PACKAGE = "com.example";

		/** The exercise root of each test. */
		@TempDir
		Path projectRoot;

		/** The exercise's test source root. */
		Path testFolder;

		/**
		 * Creates the exercise folders and a plain Gradle build.
		 *
		 * @throws IOException if the folders cannot be created
		 */
		@BeforeEach
		void createProject() throws IOException {
			testFolder = Files.createDirectories(projectRoot.resolve("src/test/java"));
			Files.writeString(projectRoot.resolve("build.gradle"), "plugins { id 'java' }");
		}

		/**
		 * Turns the project into a Maven one with its output folders.
		 *
		 * @return the Maven layout.
		 * @throws IOException if a folder or the build file cannot be written
		 */
		BuildToolConfiguration mavenLayout() throws IOException {
			for (String directory : List.of("src/main/java", "target/classes", "target/test-classes")) {
				Files.createDirectories(projectRoot.resolve(directory));
			}
			Files.writeString(projectRoot.resolve("pom.xml"), "<project/>");
			return new BuildToolConfiguration(BuildMode.MAVEN, projectRoot,
					List.of(projectRoot.resolve("src/main/java")), List.of(testFolder),
					projectRoot.resolve("target/classes"), projectRoot.resolve("target/test-classes"));
		}

		/**
		 * Where a generated class's source belongs.
		 *
		 * @param simpleName the class's simple name.
		 * @return the source file.
		 */
		Path source(String simpleName) {
			return testFolder.resolve("de/tum/cit/ase/ares/generated").resolve(simpleName + ".java");
		}

		/**
		 * Gives the exercise a Maven build naming the Java version its tests compile
		 * for, the way an instructor would.
		 *
		 * @param setting the Maven property, {@code source} or {@code release}.
		 * @param version the version, or empty to name none.
		 * @throws IOException if the build file cannot be written
		 */
		void compilesFor(String setting, String version) throws IOException {
			if (!version.isEmpty()) {
				Files.writeString(projectRoot.resolve("pom.xml"), "<project><properties><maven.compiler." + setting
						+ ">" + version + "</maven.compiler." + setting + "></properties></project>");
			}
		}

		/**
		 * Checks that a call is refused with the Java version message for a setting, in
		 * English and in German.
		 *
		 * @param call    the call that must be refused.
		 * @param setting the setting the message names.
		 * @param shown   the version the message names.
		 */
		static void assertRefusedBelowJava16(ThrowingCallable call, String setting, String shown) {
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				String expected = String
						.format(ResourceBundle.getBundle("de.tum.cit.ase.ares.api.localization.messages", locale)
								.getString("security.writer.hook.java.level"), setting, shown);
				Locale original = Locale.getDefault(Locale.Category.DISPLAY);
				try {
					Locale.setDefault(Locale.Category.DISPLAY, locale);
					assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessage(expected);
				} finally {
					Locale.setDefault(Locale.Category.DISPLAY, original);
				}
			}
		}
	}

	/**
	 * Checks what the failure-reporting writer generates for a precompile exercise,
	 * and that it removes exactly that again.
	 */
	@Nested
	class FailureReportingWriterTest extends GeneratedHookFilesTest.Project {

		/** Without the setting, nothing is generated or registered. */
		@Test
		void writesNothingWithoutTheSetting() {
			GeneratedHookFiles.Contribution generated = writer(null).write(TestBehaviorConfiguration.builder().build(),
					PACKAGE, testFolder);

			assertThat(generated.written()).isEmpty();
			assertThat(generated.jupiterHooks()).isEmpty();
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).doesNotExist();
		}

		/** With the setting switched off, nothing is generated or registered. */
		@Test
		void writesNothingWhenTheSettingIsFalse() {
			GeneratedHookFiles.Contribution generated = writer(null).write(configuration(false), PACKAGE, testFolder);

			assertThat(generated.written()).isEmpty();
			assertThat(generated.jupiterHooks()).isEmpty();
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * With the setting on, the JUnit extension and its sentinel are written and
		 * registered.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void writesTheJupiterExtension() throws IOException {
			GeneratedHookFiles.Contribution generated = writer(null).write(configuration(true), PACKAGE, testFolder);

			assertThat(generated.jupiterHooks()).containsExactly(FailureReportingSources.JUPITER_HOOK);
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).content()
					.contains("implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler")
					.contains("com.example.ares.api.localization.Messages.localized");
			assertThat(source(FailureReportingSources.JUPITER_SENTINEL)).content()
					.contains("class GeneratedFailureReportingSentinelTest");
		}

		/**
		 * Generating twice writes the same files.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void aSecondRunWritesTheSameFiles() throws IOException {
			writer(null).write(configuration(true), PACKAGE, testFolder);
			String hook = Files.readString(source(FailureReportingSources.JUPITER_HOOK));

			writer(null).write(configuration(true), PACKAGE, testFolder);

			assertThat(Files.readString(source(FailureReportingSources.JUPITER_HOOK))).isEqualTo(hook);
		}

		/**
		 * The fixed timeout text and the sentinel's text exist in both bundles, since
		 * precompile copies both into the exercise.
		 */
		@Test
		void theGeneratedHooksTextsExistInBothLanguages() {
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				ResourceBundle bundle = ResourceBundle.getBundle("de.tum.cit.ase.ares.api.localization.messages",
						locale);
				assertThat(bundle.getString(FailureReportingSources.TIMEOUT_KEY)).isNotBlank();
				assertThat(bundle.getString(FailureReportingSources.INACTIVE_KEY)).isNotBlank();
			}
			assertThat(ResourceBundle.getBundle("de.tum.cit.ase.ares.api.localization.messages", Locale.GERMAN)
					.getString(FailureReportingSources.TIMEOUT_KEY)).isEqualTo(
							"Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u00fchrung): Der Test hat das Zeitlimit \u00fcberschritten.");
		}

		/**
		 * Switching the setting off removes the hooks, source and compiled.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void switchingTheSettingOffRemovesTheHooks() throws IOException {
			BuildToolConfiguration layout = mavenLayout();
			writer(layout).write(configuration(true), PACKAGE, testFolder);
			Path compiled = projectRoot
					.resolve("target/test-classes/de/tum/cit/ase/ares/generated/GeneratedFailureReporting.class");
			Files.createDirectories(compiled.getParent());
			Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

			writer(layout).write(configuration(false), PACKAGE, testFolder);

			assertThat(source(FailureReportingSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(FailureReportingSources.JUPITER_SENTINEL)).doesNotExist();
			assertThat(compiled).doesNotExist();
		}

		/**
		 * An exercise compiling its tests for Java 16 or newer, or naming no version,
		 * gets the failure-reporting hook, since its records and patterns compile
		 * there.
		 *
		 * @param release the version the build names, or empty for none.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "", "16", "17", "21", "25" })
		void anExerciseOnJava16OrNewerGetsTheHook(String release) throws IOException {
			compilesFor("release", release);

			assertThatCode(() -> writer(null).requireSupported(configuration(true))).doesNotThrowAnyException();
			assertThat(writer(null).write(configuration(true), PACKAGE, testFolder).jupiterHooks())
					.containsExactly(FailureReportingSources.JUPITER_HOOK);
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).exists();
		}

		/**
		 * An exercise compiling its tests for a Java version below 16 is refused, both
		 * by the check run before anything is generated and by the write itself, with
		 * the setting and the version named in English and German; nothing is written.
		 *
		 * @param release the version the build names.
		 * @param shown   the version the message names.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource({ "11,11", "1.8,8", "15,15" })
		void anExerciseBelowJava16IsRefusedBeforeAnythingIsWritten(String release, String shown) throws IOException {
			compilesFor("source", release);

			assertRefusedBelowJava16(() -> writer(null).requireSupported(configuration(true)),
					"regardingTheFailureFeedbackForTheTestCases", shown);
			assertRefusedBelowJava16(() -> writer(null).write(configuration(true), PACKAGE, testFolder),
					"regardingTheFailureFeedbackForTheTestCases", shown);
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(FailureReportingSources.JUPITER_SENTINEL)).doesNotExist();
		}

		/**
		 * An exercise below Java 16 without the setting is not refused, since no hook
		 * is asked for.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void anOldExerciseWithoutTheSettingIsNotRefused() throws IOException {
			compilesFor("source", "11");

			assertThatCode(() -> writer(null).requireSupported(TestBehaviorConfiguration.builder().build()))
					.doesNotThrowAnyException();
			assertThat(writer(null).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder).written())
					.isEmpty();
		}

		/**
		 * The writer for this test's exercise, confining nothing.
		 *
		 * @param layout the build layout, or null.
		 * @return the writer
		 */
		private FailureReportingWriter writer(BuildToolConfiguration layout) {
			return new FailureReportingWriter(new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity()));
		}

		/**
		 * The hook is written when privileged-only reporting is on or the feedback
		 * level is not HIGH, and removed again once both are back to their defaults.
		 */
		@org.junit.jupiter.params.ParameterizedTest
		@org.junit.jupiter.params.provider.CsvSource({ "false, HIGH, false", "true, HIGH, true", "false, LOW, true",
				"false, DEBUG, true", "true, LOW, true" })
		void theHookFollowsBothSettings(boolean privilegedOnly, SecurityViolationFeedbackLevel level, boolean written) {
			writer(null)
					.write(TestBehaviorConfiguration.builder()
							.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder()
									.onlyPrivilegedExceptionsAreReported(privilegedOnly)
									.theSecurityViolationFeedbackLevelIs(level).build())
							.build(), PACKAGE, testFolder);
			assertThat(Files.exists(source(FailureReportingSources.JUPITER_HOOK))).isEqualTo(written);

			writer(null).write(configuration(false), PACKAGE, testFolder);
			assertThat(source(FailureReportingSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * The generated hook reads the level and knows the copied violation classes.
		 */
		@Test
		void theHookReadsTheLevelAndTheCopiedViolations() throws IOException {
			writer(null).write(TestBehaviorConfiguration.builder()
					.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder()
							.theSecurityViolationFeedbackLevelIs(SecurityViolationFeedbackLevel.LOW).build())
					.build(), PACKAGE, testFolder);
			assertThat(Files.readString(source(FailureReportingSources.JUPITER_HOOK)))
					.contains(TestBehaviorConfiguration.FAILURE_FEEDBACK_LEVEL_FIELD_NAME)
					.contains(PACKAGE + ".ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation")
					.contains(PACKAGE + ".ares.api.aop.java.instrumentation.advice.AresSecurityViolation")
					.contains(PACKAGE
							+ ".ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox")
					.contains("registerGeneratedHookLoader").contains("generated.hook.registration.failed")
					.doesNotContain("@PACKAGE@").doesNotContain("@LEVEL@");
		}

		/**
		 * The DEBUG hints name the policy file when the generator knows it, and say
		 * only "the security policy" otherwise.
		 */
		@Test
		void theHookNamesThePolicyFileWhenKnown() throws IOException {
			TestBehaviorConfiguration debug = TestBehaviorConfiguration.builder()
					.regardingTheFailureFeedbackForTheTestCases(FailureFeedbackConfiguration.builder()
							.theSecurityViolationFeedbackLevelIs(SecurityViolationFeedbackLevel.DEBUG).build())
					.build();
			writer(null).write(debug, false, PACKAGE, testFolder, Optional.of("Exercise.yaml"), 1);
			assertThat(Files.readString(source(FailureReportingSources.JUPITER_HOOK)))
					.contains("String file = \"Exercise.yaml\";").doesNotContain("@POLICY_FILE@");
			writer(null).write(debug, PACKAGE, testFolder);
			assertThat(Files.readString(source(FailureReportingSources.JUPITER_HOOK))).contains("String file = null;")
					.doesNotContain("@POLICY_FILE@");
		}

		/**
		 * A file name with a quote, a backslash, a line break or other characters
		 * becomes escapes, so it cannot end the generated literal or add code.
		 */
		@Test
		void aPolicyFileNameBecomesASafeLiteral() {
			assertThat(FailureReportingSources.javaLiteral("a\"b\\c\nd\u00e9\u4e2d (1).yaml"))
					.isEqualTo("\"a\\042b\\134c\\012d\\351\\u4e2d (1).yaml\"");
		}

		/**
		 * A configuration with privileged-exceptions-only reporting switched on or off.
		 *
		 * @param enabled whether reporting is restricted.
		 * @return the configuration
		 */
		private static TestBehaviorConfiguration configuration(boolean enabled) {
			return TestBehaviorConfiguration.builder()
					.regardingTheFailureFeedbackForTheTestCases(
							FailureFeedbackConfiguration.builder().onlyPrivilegedExceptionsAreReported(enabled)
									.theFailureMessageForOtherExceptionsIs("Ask your tutor.").build())
					.build();
		}
	}

	/**
	 * Checks what the hidden-test writer generates for a precompile exercise, that
	 * it refuses entries no test source matches, and that it removes exactly what
	 * it wrote again.
	 */
	@Nested
	class HiddenTestsWriterTest {

		/** The exercise package the copied Ares classes live in. */
		private static final String PACKAGE = "com.example";

		/** The exercise root of each test. */
		@TempDir
		Path projectRoot;

		/** The exercise's test source root. */
		private Path testFolder;

		/**
		 * Creates the exercise's test source folder: a test class holding a nested
		 * class, a comment and a call, and a test class inheriting methods from a
		 * superclass in another package and from interfaces.
		 *
		 * @throws IOException if it cannot be created
		 */
		@BeforeEach
		void setUp() throws IOException {
			testFolder = Files.createDirectories(projectRoot.resolve("src/test/java"));
			Path folder = Files.createDirectories(testFolder.resolve("com/example"));
			Files.writeString(folder.resolve("PenguinTest.java"), """
					package com.example;

					class PenguinTest {
						// ghost() was removed.
						@org.junit.jupiter.api.Test
						void name() {
							Helper.called();
						}

						@org.junit.jupiter.api.Nested
						class Inner {
							@org.junit.jupiter.api.Test
							void deep() {
							}
						}
					}
					""");
			Path base = Files.createDirectories(folder.resolve("base"));
			Files.writeString(base.resolve("AbstractBirdTest.java"), """
					package com.example.base;

					public abstract class AbstractBirdTest {
						@org.junit.jupiter.api.Test
						void flies() {
						}
					}
					""");
			Files.writeString(folder.resolve("Gliding.java"), """
					package com.example;

					public interface Gliding {
						@org.junit.jupiter.api.Test
						default void glides() {
						}
					}
					""");
			Path birds = Files.createDirectories(folder.resolve("birds"));
			Files.writeString(birds.resolve("Flying.java"), """
					package com.example.birds;

					import com.example.*;

					public interface Flying extends Gliding {
					}
					""");
			Files.writeString(base.resolve("Containers.java"), """
					package com.example.base;

					public final class Containers {
						public abstract static class Base {
							@org.junit.jupiter.api.Test
							void checks() {
							}
						}

						public abstract static class Other {
							@org.junit.jupiter.api.Test
							void swims() {
							}
						}
					}
					""");
			Files.writeString(folder.resolve("ChecksTest.java"), """
					package com.example;

					import static com.example.base.Containers.Base;

					class ChecksTest extends Base {
					}
					""");
			Files.writeString(folder.resolve("SwimsTest.java"), """
					package com.example;

					import static com.example.base.Containers.*;

					class SwimsTest extends Other {
					}
					""");
			Files.writeString(folder.resolve("ParrotTest.java"), """
					package com.example;

					import com.example.base.AbstractBirdTest;
					import com.example.birds.Flying;

					class ParrotTest extends AbstractBirdTest implements Flying {
					}
					""");
		}

		/** Without the setting, nothing is generated or registered. */
		@Test
		void writesNothingWithoutTheSetting() {
			GeneratedHookFiles.Contribution generated = writer(null).write(TestBehaviorConfiguration.builder().build(),
					PACKAGE, testFolder);

			assertThat(generated.written()).isEmpty();
			assertThat(generated.jupiterHooks()).isEmpty();
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * With the setting, the extension and its sentinel are written and the
		 * extension registered.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void writesTheExtensionAndItsSentinel() throws IOException {
			GeneratedHookFiles.Contribution generated = writer(null).write(configured("com.example.PenguinTest#name"),
					PACKAGE, testFolder);

			assertThat(generated.jupiterHooks()).containsExactly(HiddenTestsSources.JUPITER_HOOK);
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).content().contains("implements InvocationInterceptor")
					.contains(
							"com.example.ares.api.localization.Messages.localized(\"test_guard.hidden_test_before_deadline_message\", de.tum.cit.ase.ares.generated.GeneratedTestBehaviorSettings.REGARDING_THE_VISIBILITY_AND_SCHEDULE_THE_DEADLINE_TEXT)")
					.contains(
							"private static final List<String> HIDDEN = List.of((\"com.example.PenguinTest#name\").split(");
			assertThat(source(HiddenTestsSources.JUPITER_SENTINEL)).exists();
		}

		/**
		 * Entries naming a class, a method, a nested class, a method in a nested class,
		 * a method inherited from a superclass in another package, one inherited from
		 * an interface through another interface, and one inherited from a nested class
		 * brought in by a static single or wildcard import all match.
		 *
		 * @param entry the entry.
		 */
		@ParameterizedTest
		@ValueSource(strings = { "com.example.PenguinTest", "com.example.PenguinTest#name",
				"com.example.PenguinTest.Inner", "com.example.PenguinTest.Inner#deep", "com.example.ParrotTest#flies",
				"com.example.ParrotTest#glides", "com.example.ChecksTest#checks", "com.example.SwimsTest#swims" })
		void matchingEntriesAreAccepted(String entry) {
			assertThat(writer(null).write(configured(entry), PACKAGE, testFolder).jupiterHooks()).isNotEmpty();
		}

		/**
		 * An entry no test source matches stops the generator, naming the entry: a
		 * method of the enclosing class is not a method of the nested one, and a name
		 * in a comment or a call is not a declaration.
		 *
		 * @param entry the entry.
		 */
		@ParameterizedTest
		@ValueSource(strings = { "com.example.PenguinTset", "com.example.PenguinTest#nmae",
				"com.example.PenguinTest.Outer", "org.example.PenguinTest", "com.example.PenguinTest.Inner#name",
				"com.example.PenguinTest#ghost", "com.example.PenguinTest#called" })
		void anUnmatchedEntryStopsTheGenerator(String entry) {
			assertThatThrownBy(() -> writer(null).write(configured(entry), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining(entry);
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * An entry naming no test JUnit runs stops the generator, naming the entry: a
		 * test a subclass overrides with a method that is not a test, also through
		 * either side of a diamond of interfaces, and a class whose only tests sit in
		 * an inner class without {@code @Nested}.
		 *
		 * @param entry the entry.
		 * @throws IOException if the sources cannot be written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "com.example.SealTest#dives", "com.example.OtterTest",
				"com.example.BlockFirstTest#check", "com.example.PassFirstTest#check" })
		void anEntryNamingNoTestJUnitRunsStopsTheGenerator(String entry) throws IOException {
			writeOverridesAndInnerClasses();

			assertThatThrownBy(() -> writer(null).write(configured(entry), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining(entry);
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * A test the subclass inherits without overriding it, also beside an overload
		 * or a same-named method in another package that cannot override it, and a
		 * class whose tests sit in a {@code @Nested} class, directly or through an
		 * annotation of the test sources, are accepted.
		 *
		 * @param entry the entry.
		 * @throws IOException if the sources cannot be written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "com.example.SealTest#swims", "com.example.BeaverTest", "com.example.SealTest#rests",
				"com.example.other.FarSealTest#hides", "com.example.MoleTest" })
		void anInheritedTestAndANestedClassAreAccepted(String entry) throws IOException {
			writeOverridesAndInnerClasses();

			assertThat(writer(null).write(configured(entry), PACKAGE, testFolder).jupiterHooks()).isNotEmpty();
		}

		/**
		 * Writes test classes overriding inherited tests or declaring overloads and
		 * same-named methods beside them, a diamond of interfaces in both orders, and
		 * classes whose tests sit in plain, {@code @Nested} and composed nested inner
		 * classes.
		 *
		 * @throws IOException if a source cannot be written
		 */
		private void writeOverridesAndInnerClasses() throws IOException {
			Files.writeString(testFolder.resolve("com/example/SealTest.java"), """
					package com.example;
					import org.junit.jupiter.api.Test;
					public abstract class DivingTest {
						@Test void dives() {}
						@Test void swims() {}
						@Test void rests() {}
						@Test void hides() {}
					}
					class SealTest extends DivingTest {
						@Override void dives() {}
						void rests(int minutes) {}
					}
					""");
			Path other = Files.createDirectories(testFolder.resolve("com/example/other"));
			Files.writeString(other.resolve("FarSealTest.java"), """
					package com.example.other;
					class FarSealTest extends com.example.DivingTest {
						void hides() {}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/BlockFirstTest.java"), """
					package com.example;
					import org.junit.jupiter.api.Test;
					interface Root {
						@Test default void check() {}
					}
					interface Block extends Root {
						@Override default void check() {}
					}
					interface Pass extends Root {
					}
					class BlockFirstTest implements Block, Pass {
					}
					class PassFirstTest implements Pass, Block {
					}
					""");
			Files.writeString(testFolder.resolve("com/example/MoleTest.java"), """
					package com.example;
					import java.lang.annotation.Retention;
					import java.lang.annotation.RetentionPolicy;
					import org.junit.jupiter.api.Nested;
					import org.junit.jupiter.api.Test;
					@Retention(RetentionPolicy.RUNTIME)
					@Nested
					@interface Burrow {
					}
					class MoleTest {
						@Burrow class Tunnel {
							@Test void digs() {}
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/OtterTest.java"), """
					package com.example;
					import org.junit.jupiter.api.Test;
					class OtterTest {
						class Plain {
							@Test void floats() {}
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/BeaverTest.java"), """
					package com.example;
					import org.junit.jupiter.api.Nested;
					import org.junit.jupiter.api.Test;
					class BeaverTest {
						@Nested class Deep {
							@Test void builds() {}
						}
					}
					""");
		}

		/**
		 * A source whose folder says one package but which declares another stops the
		 * generator under either name, so the hook can never see a different class than
		 * the one the entry was checked against.
		 *
		 * @throws IOException if the source cannot be written
		 */
		@Test
		void aSourceWhosePackageDiffersFromItsFolderIsRefused() throws IOException {
			Path folder = Files.createDirectories(testFolder.resolve("org/example"));
			Files.writeString(folder.resolve("PenguinTest.java"), "package com.example; class PenguinTest {}");
			Files.delete(testFolder.resolve("com/example/PenguinTest.java"));

			assertThatThrownBy(() -> writer(null).write(configured("org.example.PenguinTest"), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining("org.example.PenguinTest");
			assertThatThrownBy(() -> writer(null).write(configured("com.example.PenguinTest"), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining("com.example.PenguinTest");
		}

		/**
		 * Secondary top-level tests and their inherited methods resolve by declaration.
		 */
		@Test
		void secondaryTopLevelDeclarationsAreAccepted() throws IOException {
			Files.writeString(testFolder.resolve("com/example/PenguinTest.java"), """
					package com.example;
					abstract class BaseBirdTest {
						@org.junit.jupiter.api.Test void flies() {}
					}
					class PenguinTest extends BaseBirdTest {}
					class OtherBirdTest {
						@org.junit.jupiter.api.Test void sings() {}
					}
					""");
			assertThat(
					writer(null).write(configured("com.example.PenguinTest#flies"), PACKAGE, testFolder).jupiterHooks())
							.isNotEmpty();
			assertThat(writer(null).write(configured("com.example.OtherBirdTest#sings"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
		}

		/**
		 * A listed test using a Java 21 record pattern is read at the version the
		 * exercise's build names.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void aListedTestUsingARecordPatternIsReadAtTheExercisesVersion() throws IOException {
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><properties><maven.compiler.release>21</maven.compiler.release></properties></project>");
			Files.writeString(testFolder.resolve("com/example/PointTest.java"), """
					package com.example;

					class PointTest {
						record Point(int x, int y) {}

						@org.junit.jupiter.api.Test
						void sum() {
							Object value = new Point(1, 2);
							if (!(value instanceof Point(int x, int y) && x + y == 3)) {
								throw new AssertionError("wrong sum");
							}
						}
					}
					""");

			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_21);
			assertThat(writer(null).write(configured("com.example.PointTest#sum"), PACKAGE, testFolder).jupiterHooks())
					.isNotEmpty();
		}

		/**
		 * A method entry has to name a test: one naming a helper without a test
		 * annotation is refused in both languages, naming the entry, while the test
		 * beside it is accepted.
		 *
		 * @throws IOException if the source cannot be written
		 */
		@Test
		void anEntryNamingAHelperMethodIsRefused() throws IOException {
			Files.writeString(testFolder.resolve("com/example/HelperTest.java"), """
					package com.example;

					class HelperTest {
						@org.junit.jupiter.api.Test
						void real() {
						}

						int helper() {
							return 1;
						}
					}
					""");
			Locale original = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
				assertThatThrownBy(
						() -> writer(null).write(configured("com.example.HelperTest#helper"), PACKAGE, testFolder))
								.isInstanceOf(SecurityException.class).hasMessageStartingWith("Ares Security Error")
								.hasMessageContaining("com.example.HelperTest#helper");
				Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);
				assertThatThrownBy(
						() -> writer(null).write(configured("com.example.HelperTest#helper"), PACKAGE, testFolder))
								.isInstanceOf(SecurityException.class).hasMessageStartingWith("Ares Sicherheitsfehler")
								.hasMessageContaining("com.example.HelperTest#helper");
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, original);
			}
			assertThat(
					writer(null).write(configured("com.example.HelperTest#real"), PACKAGE, testFolder).jupiterHooks())
							.isNotEmpty();
		}

		/**
		 * A method carrying an annotation of the test sources that is marked as a JUnit
		 * test, through another such annotation, is accepted; one carrying only an
		 * unrelated annotation is refused.
		 *
		 * @throws IOException if a source cannot be written
		 */
		@Test
		void aComposedTestAnnotationIsAccepted() throws IOException {
			Files.writeString(testFolder.resolve("com/example/Fast.java"), """
					package com.example;

					@org.junit.jupiter.api.Test
					@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
					public @interface Fast {
					}
					""");
			Files.writeString(testFolder.resolve("com/example/VeryFast.java"), """
					package com.example;

					@Fast
					@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
					public @interface VeryFast {
					}
					""");
			Files.writeString(testFolder.resolve("com/example/ComposedTest.java"), """
					package com.example;

					class ComposedTest {
						@VeryFast
						void quick() {
						}

						@Deprecated
						void old() {
						}
					}
					""");

			assertThat(writer(null).write(configured("com.example.ComposedTest#quick"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThatThrownBy(
					() -> writer(null).write(configured("com.example.ComposedTest#old"), PACKAGE, testFolder))
							.isInstanceOf(SecurityException.class).hasMessageContaining("com.example.ComposedTest#old");
		}

		/**
		 * A test annotation is recognised by what its name resolves to: JUnit's own,
		 * written in full, imported singly or by a wildcard, makes a test, while an
		 * annotation of the test sources merely named {@code Test} does not.
		 *
		 * @throws IOException if the sources cannot be written
		 */
		@Test
		void aTestAnnotationIsRecognisedByWhatItsNameResolvesTo() throws IOException {
			Path other = Files.createDirectories(testFolder.resolve("com/example/other"));
			Files.writeString(other.resolve("Test.java"), """
					package com.example.other;

					public @interface Test {
					}
					""");
			Files.writeString(other.resolve("ShadowTest.java"), """
					package com.example.other;

					import org.junit.jupiter.api.*;

					class ShadowTest {
						@Test
						void fake() {
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/ImportedTest.java"), """
					package com.example;

					import org.junit.jupiter.api.Test;
					import org.junit.jupiter.params.*;

					class ImportedTest {
						@Test
						void single() {
						}

						@ParameterizedTest
						void wildcard(int value) {
						}
					}
					""");

			assertThat(writer(null).write(configured("com.example.ImportedTest#single"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThat(writer(null).write(configured("com.example.ImportedTest#wildcard"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThatThrownBy(
					() -> writer(null).write(configured("com.example.other.ShadowTest#fake"), PACKAGE, testFolder))
							.isInstanceOf(SecurityException.class)
							.hasMessageContaining("com.example.other.ShadowTest#fake");
		}

		/**
		 * A static import of a field named like an annotation binds no type, so the
		 * wildcard import still makes {@code @Test} JUnit's, while a static import of
		 * an annotation of the test sources binds the name and the method is no test.
		 *
		 * @throws IOException if the sources cannot be written
		 */
		@Test
		void aStaticImportBindsAnAnnotationNameOnlyWhenItNamesAType() throws IOException {
			Path flags = Files.createDirectories(testFolder.resolve("com/example/flags"));
			Files.writeString(flags.resolve("Flags.java"), """
					package com.example.flags;

					public final class Flags {
						public static final int Test = 1;

						public @interface Fake {
						}
					}
					""");
			Files.writeString(flags.resolve("FlagTest.java"), """
					package com.example.flags;

					import static com.example.flags.Flags.Test;

					import org.junit.jupiter.api.*;

					class FlagTest {
						@Test
						void real() {
						}
					}
					""");
			Files.writeString(flags.resolve("Holder.java"), """
					package com.example.flags;

					public final class Holder {
						public @interface Test {
						}
					}
					""");
			Files.writeString(flags.resolve("HeldTest.java"), """
					package com.example.flags;

					import static com.example.flags.Holder.Test;

					import org.junit.jupiter.api.*;

					class HeldTest {
						@Test
						void fake() {
						}
					}
					""");

			assertThat(writer(null).write(configured("com.example.flags.FlagTest#real"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThatThrownBy(
					() -> writer(null).write(configured("com.example.flags.HeldTest#fake"), PACKAGE, testFolder))
							.isInstanceOf(SecurityException.class)
							.hasMessageContaining("com.example.flags.HeldTest#fake");
		}

		/**
		 * A supertype imported singly from outside the test sources is not mistaken for
		 * a class of the same name in the test class's own package, so a test inherited
		 * only from that class is refused while the class's own is kept.
		 *
		 * @throws IOException if the sources cannot be written
		 */
		@Test
		void aSingleImportWinsOverAClassOfTheSamePackage() throws IOException {
			Files.writeString(testFolder.resolve("com/example/Base.java"), """
					package com.example;

					public abstract class Base {
						@org.junit.jupiter.api.Test
						void fromThePackage() {
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/ImportedBaseTest.java"), """
					package com.example;

					import org.example.library.Base;

					class ImportedBaseTest extends Base {
						@org.junit.jupiter.api.Test
						void own() {
						}
					}
					""");

			assertThat(writer(null).write(configured("com.example.ImportedBaseTest#own"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThatThrownBy(() -> writer(null).write(configured("com.example.ImportedBaseTest#fromThePackage"),
					PACKAGE, testFolder)).isInstanceOf(SecurityException.class)
							.hasMessageContaining("com.example.ImportedBaseTest#fromThePackage");
		}

		/**
		 * A class entry needs a test the hook can apply it to: a class with only a
		 * nested test class, or with an inherited test, is accepted, while a helper
		 * class without any test is refused, naming the entry.
		 *
		 * @throws IOException if the sources cannot be written
		 */
		@Test
		void aClassEntryNeedsATestInItsScope() throws IOException {
			Files.writeString(testFolder.resolve("com/example/Helpers.java"), """
					package com.example;

					final class Helpers {
						static int answer() {
							return 42;
						}

						static final class Inner {
							void notATest() {
							}
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/OuterTest.java"), """
					package com.example;

					class OuterTest {
						@org.junit.jupiter.api.Nested
						class Inner {
							@org.junit.jupiter.api.Test
							void deep() {
							}
						}
					}
					""");
			Files.writeString(testFolder.resolve("com/example/HeirTest.java"), """
					package com.example;

					class HeirTest extends com.example.base.AbstractBirdTest {
					}
					""");

			assertThat(writer(null).write(configured("com.example.OuterTest"), PACKAGE, testFolder).jupiterHooks())
					.isNotEmpty();
			assertThat(writer(null).write(configured("com.example.HeirTest"), PACKAGE, testFolder).jupiterHooks())
					.isNotEmpty();
			assertThatThrownBy(() -> writer(null).write(configured("com.example.Helpers"), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining("com.example.Helpers");
		}

		/**
		 * An exercise compiling its tests for Java 16 or newer, or naming no version,
		 * gets the hook, since the hook's records and patterns compile there.
		 *
		 * @param release the version the build names, or empty for none.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "", "16", "17", "21", "25" })
		void anExerciseOnJava16OrNewerGetsTheHook(String release) throws IOException {
			if (!release.isEmpty()) {
				Files.writeString(projectRoot.resolve("pom.xml"), "<project><properties><maven.compiler.release>"
						+ release + "</maven.compiler.release></properties></project>");
			}

			assertThat(
					writer(null).write(configured("com.example.PenguinTest#name"), PACKAGE, testFolder).jupiterHooks())
							.containsExactly(HiddenTestsSources.JUPITER_HOOK);
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).exists();
		}

		/**
		 * An exercise compiling its tests for a Java version below 16 is refused before
		 * its sources are read or anything is written, with the version named in
		 * English and German, since the generated hook would not compile there.
		 *
		 * @param release the version the build names.
		 * @param shown   the version the message names.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource({ "11,11", "1.8,8", "15,15" })
		void anExerciseBelowJava16IsRefusedBeforeAnythingIsWritten(String release, String shown) throws IOException {
			Files.writeString(projectRoot.resolve("pom.xml"), "<project><properties><maven.compiler.source>" + release
					+ "</maven.compiler.source></properties></project>");
			Files.writeString(testFolder.resolve("com/example/BrokenTest.java"), "class BrokenTest {");

			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				String expected = String.format(
						ResourceBundle.getBundle("de.tum.cit.ase.ares.api.localization.messages", locale)
								.getString("security.writer.hook.java.level"),
						"regardingTheVisibilityAndScheduleOfTheTestCases", shown);
				Locale original = Locale.getDefault(Locale.Category.DISPLAY);
				try {
					Locale.setDefault(Locale.Category.DISPLAY, locale);
					assertThatThrownBy(
							() -> writer(null).write(configured("com.example.PenguinTest#name"), PACKAGE, testFolder))
									.isInstanceOf(SecurityException.class).hasMessage(expected);
				} finally {
					Locale.setDefault(Locale.Category.DISPLAY, original);
				}
			}
			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(HiddenTestsSources.JUPITER_SENTINEL)).doesNotExist();
		}

		/**
		 * The level check compares versions, not names: Java 16 passes and Java 15 is
		 * refused, the boundary the hook's syntax sets.
		 */
		@Test
		void theMinimumLevelIsJava16() {
			assertThat(HiddenTestsWriter.requireSupported(LanguageLevel.JAVA_16)).isEqualTo(LanguageLevel.JAVA_16);
			assertThat(HiddenTestsWriter.requireSupported(LanguageLevel.JAVA_25)).isEqualTo(LanguageLevel.JAVA_25);
			assertThatThrownBy(() -> HiddenTestsWriter.requireSupported(LanguageLevel.JAVA_15))
					.isInstanceOf(SecurityException.class).hasMessageContaining("Java 15");
		}

		/**
		 * Without a version in the build, or with one newer than the parser knows, the
		 * sources are read at Java 25; Gradle's toolchain and Maven's source setting
		 * are read as well.
		 *
		 * @throws IOException if a build file cannot be written
		 */
		@Test
		void theLanguageLevelFallsBackToJava25() throws IOException {
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_25);
			Files.writeString(projectRoot.resolve("build.gradle"),
					"java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_17);
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><properties><maven.compiler.source>99</maven.compiler.source></properties></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_25);
		}

		/**
		 * Without the visibility setting the writer never reads the exercise's Java
		 * version, so a build file it could not decode does not stop the run; with the
		 * setting it is read.
		 */
		@Test
		void theLanguageLevelIsReadOnlyForTheVisibilitySetting() {
			java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
			HiddenTestsWriter lazy = new HiddenTestsWriter(
					new GeneratedHookFiles(projectRoot, null, UnaryOperator.identity()), () -> {
						reads.incrementAndGet();
						return LanguageLevel.JAVA_25;
					});
			TestBehaviorConfiguration without = TestBehaviorConfiguration.builder().build();

			lazy.requireMatches(without, testFolder);
			assertThat(lazy.write(without, PACKAGE, testFolder).written()).isEmpty();
			assertThat(reads).hasValue(0);

			assertThatThrownBy(() -> lazy.requireMatches(configured("com.example.Missing"), testFolder))
					.isInstanceOf(SecurityException.class);
			assertThat(reads).hasValue(1);
		}

		/**
		 * Maven compiles the test sources for the test release when one is set, so it
		 * decides over the main release, and a test release below 16 is refused even
		 * when the main release is newer.
		 *
		 * @throws IOException if a build file cannot be written
		 */
		@Test
		void theTestReleaseDecidesTheLanguageLevel() throws IOException {
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><properties><maven.compiler.release>11</maven.compiler.release>"
							+ "<maven.compiler.testRelease>17</maven.compiler.testRelease></properties></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_17);
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration>"
							+ "<release>21</release><testRelease>11</testRelease></configuration></plugin></plugins>"
							+ "</build></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_11);
			assertThatThrownBy(() -> HiddenTestsWriter.requireSupported(ExerciseLanguageLevel.of(projectRoot)))
					.isInstanceOf(SecurityException.class);
		}

		/**
		 * A compiler setting inside a Maven profile is not read, since a profile may
		 * not be active, so a lower test release there does not stop generation.
		 *
		 * @throws IOException if a build file cannot be written
		 */
		@Test
		void aProfileSettingDoesNotDecideTheLanguageLevel() throws IOException {
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><properties><maven.compiler.testRelease>17</maven.compiler.testRelease></properties>"
							+ "<profiles><profile><id>old</id><properties>"
							+ "<maven.compiler.testRelease>11</maven.compiler.testRelease></properties></profile>"
							+ "</profiles></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_17);
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><profiles><profile><id>old</id><properties>"
							+ "<maven.compiler.testRelease>11</maven.compiler.testRelease></properties></profile>"
							+ "</profiles><properties><maven.compiler.release>17</maven.compiler.release>"
							+ "</properties></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_17);
		}

		/**
		 * A commented-out compiler setting before the active one is ignored, in Maven
		 * and in Gradle, so the active version decides.
		 *
		 * @throws IOException if a build file cannot be written
		 */
		@Test
		void aCommentedOutLanguageLevelIsIgnored() throws IOException {
			Files.writeString(projectRoot.resolve("pom.xml"),
					"<project><properties><!-- <maven.compiler.release>17</maven.compiler.release> -->"
							+ "<maven.compiler.release>21</maven.compiler.release></properties></project>");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_21);
			Files.delete(projectRoot.resolve("pom.xml"));
			Files.writeString(projectRoot.resolve("build.gradle"),
					"// java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }\n"
							+ "java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }");
			assertThat(ExerciseLanguageLevel.of(projectRoot)).isEqualTo(LanguageLevel.JAVA_21);
		}

		/**
		 * A test source that is not valid Java stops the generator, naming the file,
		 * rather than letting an entry pass unchecked.
		 *
		 * @throws IOException if the source cannot be written
		 */
		@Test
		void anUnparsableSourceStopsTheGenerator() throws IOException {
			Files.writeString(testFolder.resolve("com/example/BrokenTest.java"), "class BrokenTest {");

			assertThatThrownBy(() -> writer(null).write(configured("com.example.BrokenTest"), PACKAGE, testFolder))
					.isInstanceOf(SecurityException.class).hasMessageContaining("BrokenTest.java");
		}

		/**
		 * Public entries are checked like hidden ones: a matching one is accepted, an
		 * unmatched one stops the generator, naming the list and the entry.
		 */
		@Test
		void publicEntriesAreCheckedLikeHiddenOnes() {
			assertThat(writer(null).write(configuredPublic("com.example.ParrotTest#glides"), PACKAGE, testFolder)
					.jupiterHooks()).isNotEmpty();
			assertThatThrownBy(() -> writer(null).write(configuredPublic("com.example.PenguinTest.Inner#name"), PACKAGE,
					testFolder)).isInstanceOf(SecurityException.class)
							.hasMessageContaining("com.example.PenguinTest.Inner#name")
							.hasMessageContaining("theFollowingTestsArePublic");
		}

		/**
		 * The public-list refusal is localised: in German it names the list and the
		 * entry.
		 */
		@Test
		void thePublicRefusalIsLocalisedInGerman() {
			Locale original = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

				assertThatThrownBy(
						() -> writer(null).write(configuredPublic("com.example.Nothing"), PACKAGE, testFolder))
								.hasMessageStartingWith("Ares Sicherheitsfehler")
								.hasMessageContaining("com.example.Nothing")
								.hasMessageContaining("theFollowingTestsArePublic");
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, original);
			}
		}

		/**
		 * The generated hook holds the public list itself, reads the switch, and names
		 * the exercise's own generated security tests by their exact names.
		 *
		 * @throws IOException if the written hook cannot be read
		 */
		@Test
		void theHookReadsTheVisibilitySettings() throws IOException {
			writer(null).write(configuredPublic(), PACKAGE, testFolder);

			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).content()
					.contains("private static final List<String> PUBLIC = List.of((\"\").split(")
					.contains("REGARDING_THE_VISIBILITY_AND_SCHEDULE_TESTS_NOT_LISTED_HERE_ARE_HIDDEN")
					.contains("\"com.example.ares.api.architecture.java.archunit.JavaArchunitTestCase\"")
					.contains("\"com.example.ares.api.architecture.java.wala.JavaWalaTestCase\"")
					.doesNotContain("@EXERCISE_PACKAGE@").doesNotContain("@PUBLIC@").doesNotContain("@UNLISTED@");
		}

		/** The refusal is localised: in German it is the German text. */
		@Test
		void theRefusalIsLocalisedInGerman() {
			Locale original = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);

				assertThatThrownBy(() -> writer(null).write(configured("com.example.Nothing"), PACKAGE, testFolder))
						.hasMessageStartingWith("Ares Sicherheitsfehler").hasMessageContaining("com.example.Nothing");
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, original);
			}
		}

		/**
		 * Generating twice writes the same files.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void aSecondRunWritesTheSameFiles() throws IOException {
			writer(null).write(configured("com.example.PenguinTest"), PACKAGE, testFolder);
			String hook = Files.readString(source(HiddenTestsSources.JUPITER_HOOK));

			writer(null).write(configured("com.example.PenguinTest"), PACKAGE, testFolder);

			assertThat(Files.readString(source(HiddenTestsSources.JUPITER_HOOK))).isEqualTo(hook);
		}

		/**
		 * Removing the setting removes the extension and its sentinel, source and
		 * compiled, in the Maven layout.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void removingTheSettingRemovesTheHookUnderMaven() throws IOException {
			assertRemoval(BuildMode.MAVEN, "pom.xml", "target/classes", "target/test-classes");
		}

		/**
		 * Removing the setting removes the extension and its sentinel, source and
		 * compiled, in the Gradle layout.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void removingTheSettingRemovesTheHookUnderGradle() throws IOException {
			assertRemoval(BuildMode.GRADLE, "build.gradle", "build/classes/java/main", "build/classes/java/test");
		}

		/**
		 * Generates the hook in a build layout, then removes the setting and checks
		 * that source and compiled class are gone.
		 *
		 * @param buildMode  the build tool.
		 * @param descriptor the build file.
		 * @param classes    the production output folder.
		 * @param tests      the test output folder.
		 * @throws IOException if a file cannot be written
		 */
		private void assertRemoval(BuildMode buildMode, String descriptor, String classes, String tests)
				throws IOException {
			for (String directory : List.of("src/main/java", classes, tests)) {
				Files.createDirectories(projectRoot.resolve(directory));
			}
			Files.writeString(projectRoot.resolve(descriptor), "");
			BuildToolConfiguration layout = new BuildToolConfiguration(buildMode, projectRoot,
					List.of(projectRoot.resolve("src/main/java")), List.of(testFolder), projectRoot.resolve(classes),
					projectRoot.resolve(tests));
			writer(layout).write(configured("com.example.PenguinTest"), PACKAGE, testFolder);
			Path compiled = projectRoot.resolve(tests + "/de/tum/cit/ase/ares/generated/GeneratedHiddenTests.class");
			Files.createDirectories(compiled.getParent());
			Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

			writer(layout).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder);

			assertThat(source(HiddenTestsSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(HiddenTestsSources.JUPITER_SENTINEL)).doesNotExist();
			assertThat(compiled).doesNotExist();
		}

		/**
		 * The writer for this test's exercise, confining nothing.
		 *
		 * @param layout the build layout, or null.
		 * @return the writer
		 */
		private HiddenTestsWriter writer(BuildToolConfiguration layout) {
			return new HiddenTestsWriter(new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity()),
					ExerciseLanguageLevel.of(projectRoot));
		}

		/**
		 * A configuration hiding the given tests.
		 *
		 * @param entries the hidden-test entries.
		 * @return the configuration
		 */
		private static TestBehaviorConfiguration configured(String... entries) {
			return TestBehaviorConfiguration.builder()
					.regardingTheVisibilityAndScheduleOfTheTestCases(
							VisibilityAndScheduleConfiguration.builder().theDeadlineIs("2000-01-01 00:00 UTC")
									.testsNotListedHereAreHidden(false).hiddenTests(entries).build())
					.build();
		}

		/**
		 * A configuration hiding unlisted tests and making the given tests public.
		 *
		 * @param entries the public-test entries.
		 * @return the configuration
		 */
		private static TestBehaviorConfiguration configuredPublic(String... entries) {
			return TestBehaviorConfiguration.builder()
					.regardingTheVisibilityAndScheduleOfTheTestCases(
							VisibilityAndScheduleConfiguration.builder().theDeadlineIs("2000-01-01 00:00 UTC")
									.testsNotListedHereAreHidden(true).publicTests(entries).build())
					.build();
		}

		/**
		 * Where a generated class's source belongs.
		 *
		 * @param simpleName the class's simple name.
		 * @return the source path
		 */
		private Path source(String simpleName) {
			return testFolder.resolve("de/tum/cit/ase/ares/generated").resolve(simpleName + ".java");
		}
	}

	/**
	 * Checks what the output-mirroring writer generates for a precompile exercise,
	 * and that it removes exactly that again.
	 */
	@Nested
	class OutputMirroringWriterTest extends GeneratedHookFilesTest.Project {

		/** Without the setting, nothing is generated or registered. */
		@Test
		void writesNothingWithoutTheSetting() {
			GeneratedHookFiles.Contribution generated = writer(null).write(TestBehaviorConfiguration.builder().build(),
					PACKAGE, testFolder);

			assertThat(generated.written()).isEmpty();
			assertThat(generated.jupiterHooks()).isEmpty();
			assertThat(source(OutputMirroringSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * With the setting, the extension and its sentinel are written and the
		 * extension registered.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void writesTheExtensionAndItsSentinel() throws IOException {
			GeneratedHookFiles.Contribution generated = writer(null).write(configured(), PACKAGE, testFolder);

			assertThat(generated.jupiterHooks()).containsExactly(OutputMirroringSources.JUPITER_HOOK);
			assertThat(source(OutputMirroringSources.JUPITER_HOOK)).content()
					.contains("implements BeforeEachCallback, AfterEachCallback")
					.contains("com.example.ares.api.localization.Messages.localized(limitMessageKey")
					.contains("\"output_tester.output_maxExceeded\"")
					.contains("\"output_tester.error_output_maxExceeded\"")
					.contains("REGARDING_THE_OUTPUT_THE_MAXIMUM_NUMBER_OF_OUTPUT_CHARACTERS");
			assertThat(source(OutputMirroringSources.JUPITER_SENTINEL)).exists();
		}

		/**
		 * Generating twice writes the same files.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void aSecondRunWritesTheSameFiles() throws IOException {
			writer(null).write(configured(), PACKAGE, testFolder);
			String hook = Files.readString(source(OutputMirroringSources.JUPITER_HOOK));

			writer(null).write(configured(), PACKAGE, testFolder);

			assertThat(Files.readString(source(OutputMirroringSources.JUPITER_HOOK))).isEqualTo(hook);
		}

		/**
		 * Removing the setting removes the extension and its sentinel, source and
		 * compiled.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void removingTheSettingRemovesTheHook() throws IOException {
			BuildToolConfiguration layout = mavenLayout();
			writer(layout).write(configured(), PACKAGE, testFolder);
			Path compiled = projectRoot
					.resolve("target/test-classes/de/tum/cit/ase/ares/generated/GeneratedOutputMirroring.class");
			Files.createDirectories(compiled.getParent());
			Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

			writer(layout).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder);

			assertThat(source(OutputMirroringSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(OutputMirroringSources.JUPITER_SENTINEL)).doesNotExist();
			assertThat(compiled).doesNotExist();
		}

		/** With NONE, no output hook is written, and an earlier one is removed. */
		@Test
		void noneWritesNoOutputHook() {
			writer(null).write(configured(), PACKAGE, testFolder);
			GeneratedHookFiles.Contribution generated = writer(null).write(
					TestBehaviorConfiguration.builder()
							.regardingTheOutputOfTheTestCases(OutputConfiguration.builder()
									.theInputAndOutputAreManagedBy(InputOutputManagerKind.NONE).build())
							.build(),
					PACKAGE, testFolder);
			assertThat(generated.written()).isEmpty();
			assertThat(testFolder
					.resolve("de/tum/cit/ase/ares/generated/" + OutputMirroringSources.JUPITER_HOOK + ".java"))
							.doesNotExist();
		}

		/**
		 * CUSTOM stops the generator in both languages, since precompile has no
		 * IOManager.
		 */
		@Test
		void customStopsTheGenerator() {
			java.util.Locale previous = java.util.Locale.getDefault();
			try {
				for (java.util.Locale locale : List.of(java.util.Locale.ENGLISH, java.util.Locale.GERMAN)) {
					java.util.Locale.setDefault(locale);
					org.assertj.core.api.Assertions.assertThatThrownBy(() -> writer(null).write(
							TestBehaviorConfiguration.builder()
									.regardingTheOutputOfTheTestCases(OutputConfiguration.builder()
											.theInputAndOutputAreManagedBy(InputOutputManagerKind.CUSTOM)
											.theCustomInputAndOutputManagerIs("org.example.Manager").build())
									.build(),
							PACKAGE, testFolder)).isInstanceOf(SecurityException.class).hasMessageContaining("CUSTOM");
				}
			} finally {
				java.util.Locale.setDefault(previous);
			}
		}

		/**
		 * The writer for this test's exercise, confining nothing.
		 *
		 * @param layout the build layout, or null.
		 * @return the writer
		 */
		private OutputMirroringWriter writer(BuildToolConfiguration layout) {
			return new OutputMirroringWriter(new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity()));
		}

		/**
		 * A configuration with the category set.
		 *
		 * @return the configuration
		 */
		private static TestBehaviorConfiguration configured() {
			return TestBehaviorConfiguration.builder().regardingTheOutputOfTheTestCases(
					OutputConfiguration.builder().theMaximumNumberOfOutputCharactersIs(10L).build()).build();
		}
	}

	/**
	 * Checks what the strict-timeout writer generates for a precompile exercise,
	 * and that it removes exactly that again.
	 */
	@Nested
	class StrictTimeoutWriterTest extends GeneratedHookFilesTest.Project {

		/** Without the setting, nothing is generated or registered. */
		@Test
		void writesNothingWithoutTheSetting() {
			GeneratedHookFiles.Contribution generated = writer(null).write(TestBehaviorConfiguration.builder().build(),
					PACKAGE, testFolder);

			assertThat(generated.written()).isEmpty();
			assertThat(generated.jupiterHooks()).isEmpty();
			assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).doesNotExist();
		}

		/**
		 * With the setting, the JUnit interceptor and its sentinel are written and
		 * registered.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void writesTheJupiterInterceptor() throws IOException {
			GeneratedHookFiles.Contribution generated = writer(null).write(configured(), PACKAGE, testFolder);

			assertThat(generated.jupiterHooks()).containsExactly(StrictTimeoutSources.JUPITER_HOOK);
			assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).content()
					.contains("public final class GeneratedStrictTimeout implements InvocationInterceptor")
					.contains("private static <T> T executeWithTimeout(")
					.contains("future.get(timeoutNanos, TimeUnit.NANOSECONDS)")
					.contains("com.example.ares.api.localization.Messages.localized(\"timeout.failure_message\"")
					.contains(
							"de.tum.cit.ase.ares.generated.GeneratedTestBehaviorSettings.REGARDING_THE_STRICT_TIMEOUT_THE_STRICT_TIMEOUT_NANOS");
			assertThat(source(StrictTimeoutSources.JUPITER_SENTINEL)).content()
					.contains("class GeneratedStrictTimeoutSentinelTest");
		}

		/**
		 * Generating twice writes the same files, and the hook registers its loader
		 * with the copied thread checks of both backends.
		 *
		 * @throws IOException if a written file cannot be read
		 */
		@Test
		void aSecondRunWritesTheSameFiles() throws IOException {
			writer(null).write(configured(), PACKAGE, testFolder);
			String hook = Files.readString(source(StrictTimeoutSources.JUPITER_HOOK));
			assertThat(hook).contains("registerGeneratedHookLoader").contains("generated.hook.registration.failed")
					.contains(PACKAGE
							+ ".ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions");

			writer(null).write(configured(), PACKAGE, testFolder);

			assertThat(Files.readString(source(StrictTimeoutSources.JUPITER_HOOK))).isEqualTo(hook);
		}

		/**
		 * Removing the setting removes the hooks, source and compiled.
		 *
		 * @throws IOException if a file cannot be written
		 */
		@Test
		void removingTheSettingRemovesTheHooks() throws IOException {
			BuildToolConfiguration layout = mavenLayout();
			writer(layout).write(configured(), PACKAGE, testFolder);
			Path compiled = projectRoot
					.resolve("target/test-classes/de/tum/cit/ase/ares/generated/GeneratedStrictTimeout.class");
			Files.createDirectories(compiled.getParent());
			Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

			writer(layout).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder);

			assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(StrictTimeoutSources.JUPITER_SENTINEL)).doesNotExist();
			assertThat(compiled).doesNotExist();
		}

		/**
		 * An exercise compiling its tests for Java 16 or newer, or naming no version,
		 * gets the strict-timeout hook, since its records and patterns compile there.
		 *
		 * @param release the version the build names, or empty for none.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "", "16", "17", "21", "25" })
		void anExerciseOnJava16OrNewerGetsTheHook(String release) throws IOException {
			compilesFor("release", release);

			assertThatCode(() -> writer(null).requireSupported(configured())).doesNotThrowAnyException();
			assertThat(writer(null).write(configured(), PACKAGE, testFolder).jupiterHooks())
					.containsExactly(StrictTimeoutSources.JUPITER_HOOK);
			assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).exists();
		}

		/**
		 * An exercise compiling its tests for a Java version below 16 is refused, both
		 * by the check run before anything is generated and by the write itself, with
		 * the setting and the version named in English and German; nothing is written.
		 *
		 * @param release the version the build names.
		 * @param shown   the version the message names.
		 * @throws IOException if the build file cannot be written
		 */
		@ParameterizedTest
		@CsvSource({ "11,11", "1.8,8", "15,15" })
		void anExerciseBelowJava16IsRefusedBeforeAnythingIsWritten(String release, String shown) throws IOException {
			compilesFor("source", release);

			assertRefusedBelowJava16(() -> writer(null).requireSupported(configured()),
					"regardingTheStrictTimeoutForTheTestCases", shown);
			assertRefusedBelowJava16(() -> writer(null).write(configured(), PACKAGE, testFolder),
					"regardingTheStrictTimeoutForTheTestCases", shown);
			assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).doesNotExist();
			assertThat(source(StrictTimeoutSources.JUPITER_SENTINEL)).doesNotExist();
		}

		/**
		 * An exercise below Java 16 without the setting is not refused, since no hook
		 * is asked for.
		 *
		 * @throws IOException if the build file cannot be written
		 */
		@Test
		void anOldExerciseWithoutTheSettingIsNotRefused() throws IOException {
			compilesFor("source", "11");

			assertThatCode(() -> writer(null).requireSupported(TestBehaviorConfiguration.builder().build()))
					.doesNotThrowAnyException();
			assertThat(writer(null).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder).written())
					.isEmpty();
		}

		/**
		 * The writer for this test's exercise, confining nothing.
		 *
		 * @param layout the build layout, or null.
		 * @return the writer
		 */
		private StrictTimeoutWriter writer(BuildToolConfiguration layout) {
			return new StrictTimeoutWriter(new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity()));
		}

		/**
		 * A configuration with a strict timeout.
		 *
		 * @return the configuration
		 */
		private static TestBehaviorConfiguration configured() {
			return TestBehaviorConfiguration.builder().regardingTheStrictTimeoutForTheTestCases(
					StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build()).build();
		}
	}
}
