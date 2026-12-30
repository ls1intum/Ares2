package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.junit.platform.launcher.LauncherSessionListener;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox.JavaAOPTestCaseToolbox;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Localisation;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.Phobos;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PolicyValueValidator;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.securitytest.java.PrecompileGuard;
import de.tum.cit.ase.ares.api.util.FileTools;

/**
 * Writes security test cases in Java programming language.
 * <p>
 * Description: This class is responsible for creating and writing security test
 * files for Java projects, including both architecture test files and AOP test
 * files.
 * <p>
 * Design Rationale: The JavaWriter implements the Writer interface following
 * the Strategy design pattern to allow for different implementation strategies
 * for writing security test cases for different programming languages and
 * frameworks.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class JavaWriter implements Writer {
	/** The settings file ArchUnit reads from the root of the class path. */
	private static final String ARCHUNIT_PROPERTIES = "archunit.properties";

	/** The ArchUnit settings Ares keeps for the checks it generates. */
	private static final String ARCHUNIT_SETTINGS_RESOURCE = "/de/tum/cit/ase/ares/api/configuration/archunit.properties";

	@Nonnull
	private final Path projectRoot;
	private final BuildToolConfiguration buildConfiguration;

	public JavaWriter() {
		this(Path.of(""));
	}

	/**
	 * Creates a writer that writes into the given project.
	 *
	 * @param projectRoot the project folder; must not be null
	 * @throws SecurityException if the project root is not a folder
	 */
	public JavaWriter(@Nonnull Path projectRoot) {
		this.buildConfiguration = null;
		this.projectRoot = BuildToolConfiguration
				.canonicalise(Objects.requireNonNull(projectRoot, "projectRoot must not be null"));
		if (!java.nio.file.Files.isDirectory(this.projectRoot)) {
			throw new SecurityException(Messages.localized("security.writer.project.root.not.directory", projectRoot));
		}
	}

	public JavaWriter(@Nonnull BuildToolConfiguration buildConfiguration) {
		this.buildConfiguration = Objects.requireNonNull(buildConfiguration, "buildConfiguration must not be null");
		this.projectRoot = buildConfiguration.projectRoot();
	}

	/**
	 * Returns the writer bound to the build configuration found for this run. A
	 * framework-default writer is rebuilt; a subclass is kept only if it holds an
	 * equal configuration, as an unbound one would look at another project. An
	 * override must return an instance bound to the given configuration.
	 *
	 * @since 2.1.0
	 * @author Markus Paulsen
	 * @param buildConfiguration the discovered configuration; not null.
	 * @return the bound writer.
	 * @throws IllegalStateException if a subclass holds no or another
	 *                               configuration.
	 */
	@Nonnull
	public JavaWriter withBuildConfiguration(@Nonnull BuildToolConfiguration buildConfiguration) {
		Objects.requireNonNull(buildConfiguration, "buildConfiguration must not be null");
		if (getClass() == JavaWriter.class) {
			return new JavaWriter(buildConfiguration);
		}
		if (!buildConfiguration.equals(this.buildConfiguration)) {
			throw new IllegalStateException(
					Messages.localized("security.policy.collaborator.unbound", getClass().getName()));
		}
		return this;
	}

	// <editor-fold desc="Helper methods">

	/**
	 * Creates Java architecture test files.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param architectureMode          the Java architecture mode to use; must not
	 *                                  be null
	 * @param packageName               the name of the package containing the main
	 *                                  class; must not be null
	 * @param mainClassInPackageName    the name of the main class; must not be null
	 * @param javaArchitectureTestCases the list of architecture test cases; must
	 *                                  not be null
	 * @param testFolderPath            the directory of the project; must not be
	 *                                  null
	 * @return a list of paths to the created files
	 */
	@Nonnull
	private List<Path> createJavaArchitectureFiles(@Nonnull ArchitectureMode architectureMode,
			@Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases, @Nonnull Path testFolderPath) {
		removeOtherEnginesTestClass(architectureMode,
				FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")));
		return Stream
				.concat(Stream.concat(
						FileTools
								.copyAndFormatFSFiles(architectureMode.fsFilesToCopy(),
										confineTargets(architectureMode.fsTargetsToCopyTo(
												FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
										architectureMode.fsFormatValues(packageName, mainClassInPackageName))
								.stream(),
						FileTools.copyAndFormatNonFSFiles(architectureMode.nonFSFilesToCopy(),
								confineTargets(architectureMode.nonFSTargetsToCopyTo(
										FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
								architectureMode.placeholderValues(),
								architectureMode.nonFSFormatValues(packageName, mainClassInPackageName)).stream()),
						Stream.of(FileTools.createThreePartedFormatStringFile(architectureMode.threePartedFileHeader(),
								architectureMode.threePartedFileBody(javaArchitectureTestCases),
								architectureMode.threePartedFileFooter(),
								confineToProject(architectureMode.targetToCopyTo(
										FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
								architectureMode.formatValues(packageName))))
				.collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
	}

	/**
	 * Removes the test class an earlier generation wrote for the other architecture
	 * engine, such as the ArchUnit one when WALA is now chosen. The guard copied
	 * into the exercise refuses a run holding both, so an exercise generated again
	 * for the other engine would otherwise run no test.
	 *
	 * @param architectureMode the engine this generation writes for
	 * @param packageFolder    the folder of the exercise package in the test
	 *                         sources
	 * @throws SecurityException if that test class cannot be removed
	 */
	private void removeOtherEnginesTestClass(@Nonnull ArchitectureMode architectureMode, @Nonnull Path packageFolder) {
		for (Path target : architectureMode.otherEnginesTargetsToCopyTo(packageFolder)) {
			Path obsolete = confineToProject(target);
			try {
				Files.deleteIfExists(obsolete);
			} catch (IOException failure) {
				throw new SecurityException(
						Messages.localized("security.writer.obsolete.test.class.removal.failed", obsolete), failure);
			}
		}
	}

	/**
	 * Creates Java AOP test files.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param aopMode                the Java AOP mode to use; must not be null
	 * @param essentialClasses       the list of essential classes; must not be null
	 * @param testClasses            the list of test classes; must not be null
	 * @param packageName            the name of the package containing the main
	 *                               class; must not be null
	 * @param mainClassInPackageName the name of the main class; must not be null
	 * @param javaAOPTestCases       the list of AOP test cases; must not be null
	 * @param testFolderPath         the directory of the project; must not be null
	 * @return a list of paths to the created files
	 */
	@Nonnull
	private List<Path> createJavaAOPFiles(@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages,
			@Nonnull List<String> essentialClasses, @Nonnull List<String> testClasses, @Nonnull String packageName,
			@Nonnull String mainClassInPackageName, @Nonnull List<JavaAOPTestCase> javaAOPTestCases,
			@Nonnull Path testFolderPath) {
		@Nonnull
		List<String> allowedClasses = Stream.concat(essentialClasses.stream(), testClasses.stream()).distinct()
				.toList();
		return Stream.concat(
				Stream.concat(
						FileTools
								.copyAndFormatFSFiles(aopMode.fsFilesToCopy(), confineTargets(aopMode.fsTargetsToCopyTo(
										FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
										aopMode.fsFormatValues(packageName, mainClassInPackageName))
								.stream(),
						FileTools.copyAndFormatNonFSFiles(aopMode.nonFSFilesToCopy(),
								confineTargets(aopMode.nonFSTargetsToCopyTo(
										FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
								aopMode.placeholderValues(),
								aopMode.nonFSFormatValues(packageName, mainClassInPackageName)).stream()),
				Stream.of(FileTools.createThreePartedFormatStringFile(aopMode.threePartedFileHeader(),
						aopMode.threePartedFileBody(
								aopMode.toString(), packageName, essentialPackages, allowedClasses, javaAOPTestCases),
						aopMode.threePartedFileFooter(),
						confineToProject(aopMode
								.targetToCopyTo(FileTools.resolveOnPath(testFolderPath, packageName.split("\\.")))),
						aopMode.formatValues(packageName))))
				.collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
	}

	/**
	 * Resolves the resources directory sibling to a source root such as
	 * {@code src/test/java}, replacing its final segment with {@code resources} -
	 * the Maven/Gradle convention. A too-shallow path (e.g. a bare project root)
	 * gets resources placed directly beneath it instead.
	 *
	 * @param testFolderPath the source root, or project root when too shallow; must
	 *                       not be null.
	 * @return the resolved resources directory.
	 */
	@Nonnull
	private Path resolveResourcesFolderPath(@Nonnull Path testFolderPath) {
		int nameCount = testFolderPath.getNameCount();
		if (testFolderPath.toString().isEmpty() || nameCount < 3) {
			return testFolderPath.resolve("resources");
		}
		Path parentPath = testFolderPath.subpath(0, nameCount - 1);
		Path root = testFolderPath.getRoot();
		return (root == null) ? Paths.get(parentPath.toString(), "resources")
				: Paths.get(root.toString(), parentPath.toString(), "resources");
	}

	/**
	 * Copies the localisation files into the resources directory sibling to
	 * {@code testFolderPath}, below the exercise package, which is where the copied
	 * {@code Messages} looks for them.
	 *
	 * @param packageName    the namespace used by generated Messages, whose path
	 *                       below the resources directory is where the bundles go;
	 *                       {@link #writeTestCases} has already required it to be a
	 *                       Java package name, so it cannot supply an absolute path
	 *                       or a traversal segment.
	 * @param testFolderPath the source root; must not be null.
	 * @param packageName    the exercise package the copied classes live in.
	 * @return the copied files' paths.
	 */
	@Nonnull
	private List<Path> createLocalisationFiles(@Nonnull String packageName, @Nonnull Path testFolderPath) {
		Path resourcesFolderPath = resolveResourcesFolderPath(testFolderPath);
		return FileTools.copyFiles(Localisation.filesToCopy(), confineTargets(
				Localisation.targetsToCopyTo(FileTools.resolveOnPath(resourcesFolderPath, packageName.split("\\.")))));
	}

	/**
	 * Writes the generated settings class, one literal field per configured
	 * setting. With nothing configured it writes nothing and deletes a class left
	 * by an earlier run, so a removed setting cannot stay in force.
	 *
	 * @since 2.2.0
	 * @author Luka Petrovic
	 * @param testBehaviorConfiguration the configuration to write; must not be null
	 * @param testFolderPath            the project's source root; must not be null
	 * @return the written file's path, or an empty list if nothing was configured
	 * @throws SecurityException if the class cannot be written
	 */
	@Nonnull
	private List<Path> createTestBehaviorSettingsFiles(@Nonnull TestBehaviorConfiguration testBehaviorConfiguration,
			@Nonnull Path testFolderPath) {
		Path target = resolveTestBehaviorSettingsTarget(testFolderPath);
		List<String> fieldAssignments = testBehaviorConfiguration.literalFieldAssignments();
		if (fieldAssignments.isEmpty()) {
			deleteStaleTestBehaviorSettings(target);
			deleteStaleCompiledTestBehaviorSettings();
			return List.of();
		}
		String fullyQualifiedName = TestBehaviorConfiguration.GENERATED_CLASS_NAME;
		int lastDot = fullyQualifiedName.lastIndexOf('.');
		String settingsPackageName = fullyQualifiedName.substring(0, lastDot);
		String simpleClassName = fullyQualifiedName.substring(lastDot + 1);
		String content = "package " + settingsPackageName + ";" + System.lineSeparator() + System.lineSeparator()
				+ "public final class " + simpleClassName + " {" + System.lineSeparator() + System.lineSeparator()
				+ "\tprivate " + simpleClassName + "() {" + System.lineSeparator()
				+ "\t\tthrow new SecurityException(\""
				+ JavaAOPTestCaseToolbox.escapeJavaString(
						Messages.localized("security.writer.settings.holder.instantiation", simpleClassName))
				+ "\");" + System.lineSeparator() + "\t}" + System.lineSeparator() + System.lineSeparator()
				+ String.join("", fieldAssignments.stream().map(assignment -> "\t" + assignment).toList()) + "}"
				+ System.lineSeparator();
		try {
			Files.createDirectories(Objects.requireNonNull(target.getParent(),
					"generated settings class target has no parent: " + target));
			Files.writeString(target, content);
		} catch (IOException failure) {
			throw new SecurityException(Messages.localized("security.writer.settings.class.write.failed", target),
					failure);
		}
		return List.of(target);
	}

	/**
	 * The fixed path of the generated settings class inside the project's source
	 * root, confined to the project.
	 *
	 * @param testFolderPath the project's source root; must not be null.
	 * @return the path of {@code GeneratedTestBehaviorSettings.java}
	 */
	@Nonnull
	private Path resolveTestBehaviorSettingsTarget(@Nonnull Path testFolderPath) {
		String fullyQualifiedName = TestBehaviorConfiguration.GENERATED_CLASS_NAME;
		return confineToProject(testFolderPath.resolve(fullyQualifiedName.replace('.', '/') + ".java"));
	}

	/**
	 * Deletes the compiled settings class an earlier build left in the test output,
	 * when the build layout is known. A build tool can keep it after its source is
	 * gone, and Ares would then still read it.
	 */
	private void deleteStaleCompiledTestBehaviorSettings() {
		if (buildConfiguration == null) {
			return;
		}
		deleteStaleTestBehaviorSettings(confineToProject(buildConfiguration.testOutputRoot()
				.resolve(TestBehaviorConfiguration.GENERATED_CLASS_NAME.replace('.', '/') + ".class")));
	}

	/**
	 * Deletes a settings file an earlier run left behind, source or compiled, if
	 * there is one. Failing to delete it stops generation, since the old settings
	 * would otherwise still apply.
	 *
	 * @param target the path of the stale file; must not be null.
	 * @throws SecurityException if an existing file cannot be deleted
	 */
	private static void deleteStaleTestBehaviorSettings(@Nonnull Path target) {
		try {
			Files.deleteIfExists(target);
		} catch (IOException failure) {
			throw new SecurityException("Unable to delete stale generated test-behaviour settings class: " + target,
					failure);
		}
	}

	/**
	 * Writes the Phobos configuration and copies the helper that hands it to
	 * Phobos. The configuration is written as it is, never run through a format
	 * string, since a {@code %n} in a permitted path would otherwise become a line
	 * break and name a second path.
	 *
	 * @param javaPhobosTestCases the cases whose permissions the file holds
	 * @param testFolderPath      the test folder the targets are resolved from
	 * @return the files written or copied
	 */
	@Nonnull
	private List<Path> createPhobosFiles(@Nonnull List<JavaPhobosTestCase> javaPhobosTestCases,
			@Nonnull Path testFolderPath) {
		List<Path> copyTargets = Phobos.targetsToCopyTo(testFolderPath).stream().map(this::confineToProject).toList();
		Path editTarget = confineToProject(Phobos.targetToCopyTo(testFolderPath));
		return Stream.concat(FileTools.copyFiles(Phobos.filesToCopy(), copyTargets).stream(),
				Stream.of(FileTools.createThreePartedFile(Phobos.threePartedFileHeader(),
						Phobos.threePartedFileBody(javaPhobosTestCases), Phobos.threePartedFileFooter(), editTarget)))
				.collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
	}

	/**
	 * Registers the copied {@link PrecompileGuard} with JUnit in the resources
	 * folder beside the test sources, so that it runs before every test run. Lines
	 * an existing registration file already holds are kept.
	 *
	 * @param packageName    the exercise package the guard was copied into
	 * @param testFolderPath the test source root
	 * @return the registration file
	 * @throws SecurityException if the file cannot be read or written
	 */
	@Nonnull
	private List<Path> createPrecompileGuardRegistration(@Nonnull String packageName, @Nonnull Path testFolderPath) {
		Path target = confineToProject(resolveResourcesFolderPath(testFolderPath)
				.resolve(Path.of("META-INF", "services", LauncherSessionListener.class.getName())));
		String guard = packageName + PrecompileGuard.class.getName().substring("de.tum.cit.ase".length());
		try {
			List<String> lines = new ArrayList<>(Files.isRegularFile(target) ? Files.readAllLines(target) : List.of());
			if (lines.stream().map(String::trim).noneMatch(guard::equals)) {
				lines.add(guard);
				Files.createDirectories(Objects.requireNonNull(target.getParent(),
						"guard registration target has no parent: " + target));
				Files.write(target, lines);
			}
		} catch (IOException failure) {
			throw new SecurityException(Messages.localized("security.writer.guard.registration.failed", target),
					failure);
		}
		return List.of(target);
	}

	/**
	 * Writes the ArchUnit settings the generated checks rely on into the resources
	 * folder beside the test sources. The build puts that folder at the root of the
	 * test class path, where ArchUnit looks for its settings file. A file already
	 * there is kept as it is; only the settings it does not name are added.
	 *
	 * @param testFolderPath the test source root
	 * @return the settings file
	 * @throws SecurityException if the file cannot be read or written
	 */
	@Nonnull
	private List<Path> createArchunitProperties(@Nonnull Path testFolderPath) {
		Path target = confineToProject(resolveResourcesFolderPath(testFolderPath).resolve(ARCHUNIT_PROPERTIES));
		try {
			Properties required = aresArchunitSettings();
			boolean present = Files.isRegularFile(target);
			Properties existing = present ? readProperties(target) : new Properties();
			List<String> missing = required.stringPropertyNames().stream().filter(key -> !existing.containsKey(key))
					.sorted().map(key -> key + "=" + required.getProperty(key)).toList();
			if (!missing.isEmpty()) {
				List<String> lines = new ArrayList<>(
						present ? Files.readAllLines(target, StandardCharsets.ISO_8859_1) : List.of());
				lines.addAll(missing);
				Files.createDirectories(Objects.requireNonNull(target.getParent(),
						"ArchUnit settings target has no parent: " + target));
				Files.write(target, lines, StandardCharsets.ISO_8859_1);
			}
		} catch (IOException | IllegalArgumentException failure) {
			throw new SecurityException(Messages.localized("security.writer.archunit.settings.failed", target),
					failure);
		}
		return List.of(target);
	}

	/**
	 * Reads the ArchUnit settings Ares ships for its own checks.
	 *
	 * @return the settings
	 * @throws IOException if they are missing or cannot be read
	 */
	@Nonnull
	private static Properties aresArchunitSettings() throws IOException {
		Properties settings = new Properties();
		try (InputStream input = JavaWriter.class.getResourceAsStream(ARCHUNIT_SETTINGS_RESOURCE)) {
			if (input == null) {
				throw new IOException(ARCHUNIT_SETTINGS_RESOURCE);
			}
			settings.load(input);
		}
		return settings;
	}

	/**
	 * Reads a settings file the way ArchUnit reads it.
	 *
	 * @param file the settings file
	 * @return the settings it holds
	 * @throws IOException if the file cannot be read
	 */
	@Nonnull
	private static Properties readProperties(@Nonnull Path file) throws IOException {
		Properties properties = new Properties();
		try (InputStream input = Files.newInputStream(file)) {
			properties.load(input);
		}
		return properties;
	}

	@Nonnull
	private List<Path> confineTargets(@Nonnull List<Path> targets) {
		return targets.stream().map(this::confineToProject).toList();
	}

	/**
	 * Resolves a target against the project root and refuses one outside it.
	 *
	 * @param targetPath the requested target, absolute or relative to the project
	 * @return the canonical target inside the project
	 * @throws SecurityException if the target lies outside the project root
	 */
	@Nonnull
	Path confineToProject(@Nonnull Path targetPath) {
		Path requested = Objects.requireNonNull(targetPath, "targetPath must not be null");
		Path resolved = requested.isAbsolute() ? requested : projectRoot.resolve(requested);
		Path canonical = BuildToolConfiguration.canonicalise(resolved);
		if (!canonical.startsWith(projectRoot)) {
			throw new SecurityException(Messages.localized("security.writer.target.outside.project", targetPath));
		}
		return canonical;
	}

	// </editor-fold>

	// <editor-fold desc="Write security test cases methods">

	/**
	 * {@inheritDoc}
	 * <p>
	 * Refuses a {@code packageName} that is not a Java package name before writing
	 * anything. Subclasses built against this signature override it, and the
	 * configuration-aware overload calls it virtually, so their override still
	 * runs.
	 */
	@Override
	@Nonnull
	public List<Path> writeTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<JavaAOPTestCase> javaAOPTestCases, @Nonnull List<JavaPhobosTestCase> javaPhobosTestCases,
			@Nonnull Path testFolderPath) {
		Objects.requireNonNull(buildMode, "buildMode must not be null");
		if (buildConfiguration != null && buildMode != buildConfiguration.buildMode()) {
			throw new SecurityException(Messages.localized("security.writer.build.mode.mismatch"));
		}
		boolean descriptorPresent = java.util.Arrays.stream(buildMode.fileName()).map(projectRoot::resolve)
				.anyMatch(java.nio.file.Files::isRegularFile);
		if (!descriptorPresent) {
			throw new SecurityException(
					Messages.localized("security.writer.build.descriptor.missing", buildMode, projectRoot));
		}
		Path validatedTestFolderPath = confineToProject(
				Objects.requireNonNull(testFolderPath, "testFolderPath must not be null"));
		PolicyValueValidator.requireMatch("packageName", packageName, PolicyValueValidator.JAVA_PACKAGE_PATTERN);
		return Stream
				.of(createJavaArchitectureFiles(architectureMode, packageName, mainClassInPackageName,
						javaArchitectureTestCases, validatedTestFolderPath).stream(),
						createJavaAOPFiles(aopMode, essentialPackages, essentialClasses, testClasses, packageName,
								mainClassInPackageName, javaAOPTestCases, validatedTestFolderPath).stream(),
						createLocalisationFiles(packageName, validatedTestFolderPath).stream(),
						createPhobosFiles(javaPhobosTestCases, validatedTestFolderPath).stream(),
						createPrecompileGuardRegistration(packageName, validatedTestFolderPath).stream(),
						createArchunitProperties(validatedTestFolderPath).stream())
				.flatMap(s -> s).collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
	}

	/**
	 * Writes security test cases to files, then adds the generated test-behaviour
	 * settings class and the generated precompile hooks. A custom I/O manager, a
	 * hidden or public entry naming no test, JUnit settings that contradict the
	 * registration, or a build naming JUnit older than 5.12 are refused before
	 * anything is written. Calls the released overload virtually first, so a
	 * subclass overriding only that one keeps its customisation, although
	 * {@code JavaTestCaseFactoryAndBuilder} calls this one.
	 *
	 * @since 2.2.0
	 * @author Luka Petrovic
	 * @param essentialClasses          the list of essential classes; must not be
	 *                                  null
	 * @param testClasses               the list of test classes; must not be null
	 * @param javaArchitectureTestCases the list of architecture test cases; must
	 *                                  not be null
	 * @param javaAOPTestCases          the list of AOP test cases; must not be null
	 * @param testBehaviorConfiguration the behavioural test-lifecycle configuration
	 *                                  to carry forward for a precompile
	 *                                  deployment; must not be null.
	 * @param testFolderPath            the directory of the project; must not be
	 *                                  null
	 * @return a list of paths to the created files
	 */
	@Override
	@Nonnull
	public List<Path> writeTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<JavaAOPTestCase> javaAOPTestCases, @Nonnull List<JavaPhobosTestCase> javaPhobosTestCases,
			@Nonnull TestBehaviorConfiguration testBehaviorConfiguration, @Nonnull Path testFolderPath) {
		return writeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses, testClasses,
				packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases,
				testBehaviorConfiguration, Optional.empty(), testFolderPath);
	}

	/**
	 * Writes security test cases and the precompile hooks like the overload without
	 * a policy file, and lets the DEBUG hints of the failure reporting name the
	 * policy's file.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param policyFile the policy's file name; empty when it is not known.
	 * @return a list of paths to the created files
	 * @see #writeTestCases(BuildMode, ArchitectureMode, AOPMode, List, List, List,
	 *      String, String, List, List, List, TestBehaviorConfiguration, Path)
	 */
	@Nonnull
	public List<Path> writeTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<JavaAOPTestCase> javaAOPTestCases, @Nonnull List<JavaPhobosTestCase> javaPhobosTestCases,
			@Nonnull TestBehaviorConfiguration testBehaviorConfiguration, @Nonnull Optional<String> policyFile,
			@Nonnull Path testFolderPath) {
		return writeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses, testClasses,
				packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases,
				testBehaviorConfiguration, policyFile, AresConstants.MINIMUM_POLICY_VERSION, testFolderPath);
	}

	/**
	 * Writes security test cases like the overload without a version, and lets the
	 * DEBUG hints propose entries that the policy's version can hold.
	 *
	 * @param policyFile    the policy's file name; empty when it is not known.
	 * @param policyVersion the version of the policy format.
	 * @return a list of paths to the created files
	 * @see #writeTestCases(BuildMode, ArchitectureMode, AOPMode, List, List, List,
	 *      String, String, List, List, List, TestBehaviorConfiguration, Path)
	 */
	@Nonnull
	public List<Path> writeTestCases(@Nonnull BuildMode buildMode, @Nonnull ArchitectureMode architectureMode,
			@Nonnull AOPMode aopMode, @Nonnull List<String> essentialPackages, @Nonnull List<String> essentialClasses,
			@Nonnull List<String> testClasses, @Nonnull String packageName, @Nonnull String mainClassInPackageName,
			@Nonnull List<JavaArchitectureTestCase> javaArchitectureTestCases,
			@Nonnull List<JavaAOPTestCase> javaAOPTestCases, @Nonnull List<JavaPhobosTestCase> javaPhobosTestCases,
			@Nonnull TestBehaviorConfiguration testBehaviorConfiguration, @Nonnull Optional<String> policyFile,
			int policyVersion, @Nonnull Path testFolderPath) {
		Objects.requireNonNull(testFolderPath, "testFolderPath must not be null");
		Objects.requireNonNull(policyFile, "policyFile must not be null");
		Path validatedTestFolderPath = confineToProject(testFolderPath);
		GeneratedHookFiles hookFiles = new GeneratedHookFiles(projectRoot, buildConfiguration, this::confineToProject);
		HiddenTestsWriter hiddenTestsWriter = new HiddenTestsWriter(hookFiles,
				() -> ExerciseLanguageLevel.of(projectRoot));
		FailureReportingWriter failureReportingWriter = new FailureReportingWriter(hookFiles);
		StrictTimeoutWriter strictTimeoutWriter = new StrictTimeoutWriter(hookFiles);
		OutputMirroringWriter.requireSupported(testBehaviorConfiguration);
		failureReportingWriter.requireSupported(testBehaviorConfiguration);
		strictTimeoutWriter.requireSupported(testBehaviorConfiguration);
		hiddenTestsWriter.requireMatches(testBehaviorConfiguration, validatedTestFolderPath);
		if (FailureReportingWriter.contributes(testBehaviorConfiguration)
				|| StrictTimeoutWriter.contributes(testBehaviorConfiguration)
				|| OutputMirroringWriter.contributes(testBehaviorConfiguration)
				|| HiddenTestsWriter.contributes(testBehaviorConfiguration)) {
			hookFiles.requireRegistrable(resolveResourcesFolderPath(validatedTestFolderPath));
			ExerciseJUnitVersion.requireIncludeFilterSupport(projectRoot);
		}
		boolean byDefault = hookFiles.allowsHooksByDefault(resolveResourcesFolderPath(validatedTestFolderPath));
		TestBehaviorConfiguration effective = byDefault ? testBehaviorConfiguration.withFailureFeedback()
				: testBehaviorConfiguration;
		List<Path> written = new ArrayList<>(writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
				essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
				javaAOPTestCases, javaPhobosTestCases, testFolderPath));
		written.addAll(createTestBehaviorSettingsFiles(effective, validatedTestFolderPath));
		GeneratedHookFiles.Contribution generated = failureReportingWriter
				.write(effective, byDefault, packageName, validatedTestFolderPath, policyFile, policyVersion)
				.and(strictTimeoutWriter.write(effective, packageName, validatedTestFolderPath))
				.and(new OutputMirroringWriter(hookFiles).write(effective, packageName, validatedTestFolderPath))
				.and(hiddenTestsWriter.write(effective, packageName, validatedTestFolderPath));
		generated = new TestGateWriter(hookFiles)
				.write(!generated.jupiterHooks().isEmpty(), effective, packageName, validatedTestFolderPath)
				.and(generated);
		written.addAll(generated.written());
		written.addAll(hookFiles.register(resolveResourcesFolderPath(validatedTestFolderPath), generated));
		return written;
	}
	// </editor-fold>
}
