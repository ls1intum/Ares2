package de.tum.cit.ase.ares.api.securitytest.java.writer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox.JavaAOPTestCaseToolbox;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.Phobos;
import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.InputOutputManagerKind;
import de.tum.cit.ase.ares.api.policy.policySubComponents.OutputConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;
import de.tum.cit.ase.ares.api.util.FileTools;

@DisplayName("JavaWriter Tests")
public class JavaWriterTest {

	private JavaWriter javaWriter;
	private BuildMode buildMode;
	private ArchitectureMode architectureMode;
	private AOPMode aopMode;
	private List<String> essentialPackages;
	private List<String> essentialClasses;
	private List<String> testClasses;
	private String packageName;
	private String mainClassInPackageName;
	private List<JavaArchitectureTestCase> javaArchitectureTestCases;
	private List<JavaAOPTestCase> javaAOPTestCases;
	private List<JavaPhobosTestCase> javaPhobosTestCases;
	/** A behaviour configuration with nothing configured. */
	private TestBehaviorConfiguration emptyTestBehaviorConfiguration;

	@TempDir
	Path tempDir;

	@BeforeEach
	void setUp() throws IOException {
		Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
		Files.writeString(tempDir.resolve("build.gradle"), "plugins { id 'java' }");
		javaWriter = new JavaWriter(tempDir);
		buildMode = BuildMode.MAVEN;
		architectureMode = mock(ArchitectureMode.class);
		aopMode = mock(AOPMode.class);
		essentialPackages = List.of("java.lang", "java.util");
		essentialClasses = List.of("java.lang.String", "java.util.List");
		testClasses = List.of("TestClass1", "TestClass2");
		packageName = "com.example";
		mainClassInPackageName = "MainClass";
		javaArchitectureTestCases = List.of(mock(JavaArchitectureTestCase.class), mock(JavaArchitectureTestCase.class));
		javaAOPTestCases = List.of(mock(JavaAOPTestCase.class), mock(JavaAOPTestCase.class));
		javaPhobosTestCases = List.of(mock(JavaPhobosTestCase.class), mock(JavaPhobosTestCase.class));
		emptyTestBehaviorConfiguration = TestBehaviorConfiguration.builder().build();
	}

	/**
	 * Writes resource bundles where the generated namespace can load both locales.
	 */
	@Test
	void writesLocalisationIntoTheGeneratedNamespace() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of(), List.of(),
				List.of(), "exercise.security", "Main", List.of(), List.of(), List.of(), sourceRoot);
		Path bundles = tempDir.resolve("src/test/resources/exercise/security/ares/api/localization");
		for (String name : List.of("messages.properties", "messages_de.properties")) {
			var messages = new java.util.Properties();
			try (var input = Files.newInputStream(bundles.resolve(name))) {
				messages.load(input);
			}
			assertNotNull(messages.getProperty("security.advice.trusted.startup.missing"));
			assertNotNull(messages.getProperty("security.advice.startup.properties.unavailable"));
			assertNotNull(messages.getProperty("security.advice.temp.directory.holder.unreadable"));
			assertNotNull(messages.getProperty("security.advice.denial.reason.target.not.allowed.file"));
		}
	}

	/**
	 * Writes the ArchUnit settings the generated checks rely on at the root of the
	 * test resources, which the build puts at the root of the test class path, the
	 * one place ArchUnit reads them from.
	 */
	@Test
	void writesTheArchunitSettingsWhereArchunitReadsThem() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		List<Path> returned = javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ,
				List.of(), List.of(), List.of(), "exercise.security", "Main", List.of(), List.of(), List.of(),
				sourceRoot);
		Path settings = tempDir.resolve("src/test/resources/archunit.properties");
		java.util.Properties written = new java.util.Properties();
		try (var input = Files.newInputStream(settings)) {
			written.load(input);
		}
		assertEquals("false", written.getProperty("archRule.failOnEmptyShould"));
		assertEquals("false", written.getProperty("resolveMissingDependenciesFromClassPath"));
		assertTrue(returned.contains(settings.toRealPath()), returned.toString());
		assertFalse(Files.exists(tempDir.resolve("src/test/java/exercise/security/ares/api/archunit.properties")));
	}

	/**
	 * An instructor's own ArchUnit settings are kept line for line, their own value
	 * included, and only the settings the file does not name are added.
	 */
	@Test
	void keepsTheInstructorsArchunitSettingsAndAddsOnlyMissingOnes() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		Path settings = Files.createDirectories(tempDir.resolve("src/test/resources")).resolve("archunit.properties");
		List<String> instructorLines = List.of("# the instructor's own settings", "archRule.failOnEmptyShould=true",
				"freeze.store.default.path=frozen");
		Files.write(settings, instructorLines);
		for (int run = 0; run < 2; run++) {
			javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.WALA, AOPMode.INSTRUMENTATION, List.of(),
					List.of(), List.of(), "exercise.security", "Main", List.of(), List.of(), List.of(), sourceRoot);
		}
		List<String> lines = Files.readAllLines(settings);
		assertEquals(instructorLines, lines.subList(0, instructorLines.size()));
		assertEquals(List.of("resolveMissingDependenciesFromClassPath=false"),
				lines.subList(instructorLines.size(), lines.size()));
	}

	/**
	 * Generating again for the other engine removes the test class the earlier
	 * generation wrote, in both directions, and leaves the instructor's own test
	 * class beside it alone.
	 */
	@Test
	void removesTheTestClassOfTheOtherEngineWhenGeneratingAgain() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		Path generated = sourceRoot.resolve("exercise/security/ares/api/architecture/java");
		Path archunit = generated.resolve("archunit/JavaArchunitTestCase.java");
		Path wala = generated.resolve("wala/JavaWalaTestCase.java");
		Path instructors = Files.createDirectories(sourceRoot.resolve("exercise/security")).resolve("MainTest.java");
		Files.writeString(instructors, "package exercise.security; class MainTest { }");
		for (ArchitectureMode engine : List.of(ArchitectureMode.ARCHUNIT, ArchitectureMode.WALA,
				ArchitectureMode.ARCHUNIT)) {
			javaWriter.writeTestCases(BuildMode.MAVEN, engine, AOPMode.INSTRUMENTATION, List.of(), List.of(), List.of(),
					"exercise.security", "Main", List.of(), List.of(), List.of(), sourceRoot);
			assertEquals(engine == ArchitectureMode.ARCHUNIT, Files.isRegularFile(archunit), engine.name());
			assertEquals(engine == ArchitectureMode.WALA, Files.isRegularFile(wala), engine.name());
		}
		assertTrue(Files.isRegularFile(instructors));
	}

	/**
	 * Requires the returned paths to name every localisation bundle written below
	 * the resources folder, so the caller can list or clean them up.
	 */
	@Test
	void returnsTheCopiedLocalisationBundles() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		List<Path> returned = javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ,
				List.of(), List.of(), List.of(), "exercise.security", "Main", List.of(), List.of(), List.of(),
				sourceRoot);
		List<Path> bundles;
		try (var walk = Files.walk(tempDir.resolve("src/test/resources/exercise/security"))) {
			bundles = walk.filter(Files::isRegularFile).toList();
		}
		assertFalse(bundles.isEmpty());
		Set<Path> returnedReal = new HashSet<>();
		for (Path path : returned) {
			if (path.toString().contains("localization")) {
				assertTrue(Files.exists(path), path.toString());
				returnedReal.add(path.toRealPath());
			}
		}
		for (Path bundle : bundles) {
			assertTrue(returnedReal.contains(bundle.toRealPath()), bundle.toString());
		}
	}

	/**
	 * A package name that is not a Java package, such as an absolute path inside
	 * the project, is refused before anything is written, so it cannot steer the
	 * generated files out of their directories.
	 */
	@Test
	void refusesAPackageNameThatIsNotAJavaPackage() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		String escaping = tempDir.resolve("src/main/java").toString();
		assertThrows(IllegalArgumentException.class,
				() -> javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of(),
						List.of(), List.of(), escaping, "Main", List.of(), List.of(), List.of(), sourceRoot));
		assertFalse(Files.exists(tempDir.resolve("src/test/resources")));
		assertFalse(Files.exists(tempDir.resolve("src/main")));
	}

	/**
	 * A misspelled field in a policy without test behaviour stops precompile before
	 * anything is written. The refusal has stage Creation and names the unknown
	 * field and the known ones in its first line, in English and German. The file
	 * is named by its real path, which on Windows may differ from the temporary
	 * one.
	 */
	@Test
	void refusesAMisspelledPolicyFieldWithItsCauseAndWritesNoFiles() throws IOException {
		Path policy = Files.writeString(tempDir.resolve("SecurityPolicy.yaml"), """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: com.example
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteraction: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""");
		Path testFolder = Files.createDirectories(tempDir.resolve("src/test/java"));
		String policyName = policy.toRealPath().toString();
		Set<Path> before = filesBelow(tempDir);
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			String message = AdviceActionWording.inLocale(locale,
					() -> assertThrows(SecurityException.class,
							() -> new SecurityPolicyReaderAndDirector(policy, tempDir).createTestCases()
									.writeTestCases(testFolder)).getMessage());
			String expected = AdviceActionWording.inLocale(locale,
					() -> Messages.localized("security.policy.data.bind.failed", policyName,
							Messages.localized("policy.schema.unknown.field",
									"theFollowingResourceAccessesArePermitted", "regardingFileSystemInteraction",
									"regardingCommandExecutions, regardingFileSystemInteractions, "
											+ "regardingNetworkConnections, regardingPackageImports, "
											+ "regardingThreadCreations, regardingTimeouts")));
			assertEquals(expected, message, locale.toString());
			assertTrue(message.startsWith(
					Locale.GERMAN.equals(locale) ? "Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Erstellung): "
							: "Ares Security Error (Reason: Ares-Code; Stage: Creation): "),
					message);
		}
		assertEquals(before, filesBelow(tempDir));
	}

	/**
	 * Lists every regular file below a folder.
	 *
	 * @param folder the folder.
	 * @return the files.
	 * @throws IOException if the folder cannot be walked.
	 */
	private static Set<Path> filesBelow(Path folder) throws IOException {
		try (Stream<Path> walk = Files.walk(folder)) {
			return walk.filter(Files::isRegularFile).collect(Collectors.toSet());
		}
	}

	/**
	 * Requires the Phobos configuration on disk to name each permitted path exactly
	 * as the policy does. A path holding {@code %n}, {@code %%}, {@code %s} or a
	 * lone {@code %} must reach the file unchanged, since a format string would
	 * turn the first into a line break that names a second path.
	 */
	@Test
	void writesPercentSignsIntoThePhobosConfigurationUnchanged() throws IOException {
		Path sourceRoot = Files.createDirectories(tempDir.resolve("src/test/java"));
		List<String> paths = List.of("/tmp/a%n/etc", "/tmp/b%%", "/tmp/c%s", "/tmp/d100%");
		List<JavaPhobosTestCase> phobos = List
				.of(JavaPhobosTestCase.builder()
						.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION)
						.resourceAccessSupplier(() -> paths.stream()
								.map(path -> new FilePermission(path, false, true, false, false, false)).toList())
						.build());
		javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of(), List.of(),
				List.of(), "exercise.security", "Main", List.of(), List.of(), phobos, sourceRoot);
		String configuration = Files.readString(tempDir.resolve("SpecificExercise.cfg"));
		assertTrue(configuration.contains("[write]\n/tmp/a%n/etc\n/tmp/b%%\n/tmp/c%s\n/tmp/d100%\n"), configuration);
	}

	@Nested
	@DisplayName("writeTestCases() Tests")
	class WriteTestCasesTests {

		/**
		 * The English bundle below a resources folder, for the package
		 * exercise.security.
		 */
		private static final String LOCALISATION_BUNDLE = "resources/exercise/security/ares/api/localization/messages.properties";

		@Test
		void confinesRelativeAbsoluteTraversalSiblingAndSymlinkTargets() throws IOException {
			Path inside = Files.createDirectories(tempDir.resolve("inside"));
			assertEquals(inside.toRealPath(), javaWriter.confineToProject(Path.of("inside")));
			assertEquals(inside.toRealPath(), javaWriter.confineToProject(inside));
			assertThrows(SecurityException.class, () -> javaWriter.confineToProject(Path.of("../outside")));
			Path siblingPrefix = Files.createDirectory(tempDir.resolveSibling(tempDir.getFileName() + "-sibling"));
			assertThrows(SecurityException.class, () -> javaWriter.confineToProject(siblingPrefix));

			Path external = Files.createDirectory(tempDir.resolveSibling(tempDir.getFileName() + "-external"));
			Path link = tempDir.resolve("external-link");
			try {
				Files.createSymbolicLink(link, external);
				assertThrows(SecurityException.class, () -> javaWriter.confineToProject(link.resolve("new-file")));
			} catch (UnsupportedOperationException exception) {
				org.junit.jupiter.api.Assumptions.abort("Symbolic links are unsupported on this platform");
			}
		}

		/**
		 * A path of another file system, here the Java runtime image, is refused as
		 * escaping the project, while an absolute path inside the project is accepted.
		 */
		@Test
		void refusesAPathOfAnotherFileSystem() throws IOException {
			Path inside = Files.createDirectories(tempDir.resolve("inside"));
			assertEquals(inside.toRealPath(), javaWriter.confineToProject(inside.toAbsolutePath()));
			Path runtimeImage = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules");
			SecurityException refused = assertThrows(SecurityException.class,
					() -> javaWriter.confineToProject(runtimeImage));
			assertEquals(Messages.localized("security.writer.target.outside.project", "/modules"),
					refused.getMessage());
		}

		/**
		 * A test folder three names below the file-system root gets its resources
		 * folder beside it, not inside it. The Phobos helper three folders up is then
		 * refused, after the files are written. It needs a project root two names deep,
		 * as a temporary folder under /tmp on Linux, and is skipped elsewhere.
		 */
		@Test
		void placesTheResourcesBesideATestFolderThreeNamesDeep() throws IOException {
			Path projectRoot = tempDir.toRealPath();
			assumeTrue(projectRoot.getNameCount() == 2, "needs a project root two names below the file-system root");
			Path testFolder = Files.createDirectories(projectRoot.resolve("src"));
			SecurityException refused = assertThrows(SecurityException.class, () -> writeRealFilesInto(testFolder));
			assertEquals(Messages.localized("security.writer.target.outside.project",
					testFolder.resolve("../../../PhobosCopyTool.sh")), refused.getMessage());
			assertTrue(Files.isRegularFile(projectRoot.resolve(LOCALISATION_BUNDLE)));
			assertFalse(Files.exists(testFolder.resolve("resources")));
		}

		/**
		 * A test folder with fewer than three names gets its resources folder inside
		 * it, as the writer then does not step up to the parent folder. The Phobos
		 * helper three folders up is then refused, after the bundles are written. It
		 * needs such a shallow project root and is skipped elsewhere.
		 */
		@Test
		void placesTheResourcesInsideATestFolderAtMostTwoNamesDeep() throws IOException {
			Path projectRoot = tempDir.toRealPath();
			assumeTrue(projectRoot.getNameCount() <= 2,
					"needs a project root at most two names below the file-system root");
			SecurityException refused = assertThrows(SecurityException.class, () -> writeRealFilesInto(projectRoot));
			assertEquals(Messages.localized("security.writer.target.outside.project",
					projectRoot.resolve("../../../PhobosCopyTool.sh")), refused.getMessage());
			assertTrue(Files.isRegularFile(projectRoot.resolve(LOCALISATION_BUNDLE)));
		}

		/**
		 * Writes the real ArchUnit and AspectJ files of the package
		 * {@code exercise.security} into the given test folder.
		 *
		 * @param testFolder the test folder to write into
		 * @return the written files
		 */
		private List<Path> writeRealFilesInto(Path testFolder) {
			return javaWriter.writeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of(),
					List.of(), List.of(), "exercise.security", "Main", List.of(), List.of(), List.of(), testFolder);
		}

		/**
		 * A Maven write into a project without a {@code pom.xml} is refused.
		 */
		@Test
		void rejectsASelectedBuildModeWithoutItsDescriptor() throws IOException {
			Files.delete(tempDir.resolve("pom.xml"));
			assertThrows(SecurityException.class,
					() -> javaWriter.writeTestCases(BuildMode.MAVEN, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassInPackageName,
							javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases,
							emptyTestBehaviorConfiguration, tempDir));
		}

		@Test
		@DisplayName("Should implement Writer interface")
		void shouldImplementWriterInterface() {
			// Assert
			assertTrue(javaWriter instanceof Writer);
		}

		@Test
		@DisplayName("Should reject a null test folder before creating any files")
		void shouldRejectNullTestFolderBeforeCreatingFiles() {
			NullPointerException failure = assertThrows(NullPointerException.class,
					() -> javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassInPackageName,
							javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases,
							emptyTestBehaviorConfiguration, null));
			assertEquals("testFolderPath must not be null", failure.getMessage());
			verifyNoInteractions(architectureMode, aopMode);
		}

		@Test
		@DisplayName("Should write test cases and return file paths")
		void shouldWriteTestCasesAndReturnFilePaths() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				// Arrange
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				// Act
				List<Path> result = javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, emptyTestBehaviorConfiguration, sourceRoot());

				// Assert
				assertNotNull(result);
				assertEquals(5, result.size()); // arch, AOP, Phobos, the guard registration and the ArchUnit settings

				// Verify mocks were called correctly
				verify(architectureMode).fsFilesToCopy();
				verify(architectureMode).nonFSFilesToCopy();
				verify(architectureMode).fsTargetsToCopyTo(any());
				verify(architectureMode).nonFSTargetsToCopyTo(any());
				verify(architectureMode).placeholderValues();
				verify(architectureMode).fsFormatValues(packageName, mainClassInPackageName);
				verify(architectureMode).nonFSFormatValues(packageName, mainClassInPackageName);
				verify(architectureMode).threePartedFileHeader();
				verify(architectureMode).threePartedFileBody(javaArchitectureTestCases);
				verify(architectureMode).threePartedFileFooter();
				verify(architectureMode).targetToCopyTo(any());
				verify(architectureMode).formatValues(packageName);

				verify(aopMode).fsFilesToCopy();
				verify(aopMode).nonFSFilesToCopy();
				verify(aopMode).fsTargetsToCopyTo(any());
				verify(aopMode).nonFSTargetsToCopyTo(any());
				verify(aopMode).placeholderValues();
				verify(aopMode).fsFormatValues(packageName, mainClassInPackageName);
				verify(aopMode).nonFSFormatValues(packageName, mainClassInPackageName);
				verify(aopMode).threePartedFileHeader();
				verify(aopMode).threePartedFileFooter();
				verify(aopMode).targetToCopyTo(any());
				verify(aopMode).formatValues(packageName);
			}
		}

		// Removed null-path test; JavaWriter delegates to FileTools.resolveOnPath which
		// requires non-null Path

		@Test
		@DisplayName("Should handle empty lists")
		void shouldHandleEmptyLists() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				// Arrange
				List<String> emptyPackages = List.of();
				List<String> emptyClasses = List.of();
				List<String> emptyTestClasses = List.of();
				List<JavaArchitectureTestCase> emptyArchTestCases = List.of();
				List<JavaAOPTestCase> emptyAOPTestCases = List.of();

				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				// Act
				List<Path> result = javaWriter.writeTestCases(buildMode, architectureMode, aopMode, emptyPackages,
						emptyClasses, emptyTestClasses, packageName, mainClassInPackageName, emptyArchTestCases,
						emptyAOPTestCases, javaPhobosTestCases, emptyTestBehaviorConfiguration, sourceRoot());

				// Assert
				assertNotNull(result);
				verify(architectureMode).threePartedFileBody(emptyArchTestCases);
				verify(aopMode).threePartedFileBody(eq("INSTRUMENTATION"), eq(packageName), any(), any(),
						eq(emptyAOPTestCases));
			}
		}

		@Test
		@DisplayName("Should keep essential packages apart and merge essential and test classes")
		void shouldMergeEssentialClassesAndTestClassesCorrectly() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				// Act
				javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
						testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases,
						javaPhobosTestCases, emptyTestBehaviorConfiguration, sourceRoot());

				verify(aopMode).threePartedFileBody(eq("INSTRUMENTATION"), eq(packageName), eq(essentialPackages),
						argThat(list -> {
							List<String> allowedClasses = (List<String>) list;
							return allowedClasses.containsAll(essentialClasses)
									&& allowedClasses.containsAll(testClasses)
									&& allowedClasses.stream().noneMatch(essentialPackages::contains)
									&& allowedClasses.size() == essentialClasses.size() + testClasses.size();
						}), eq(javaAOPTestCases));
			}
		}

		@Test
		@DisplayName("Should handle different build modes")
		void shouldHandleDifferentBuildModes() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				// Act & Assert - should work with different build modes
				assertDoesNotThrow(() -> {
					javaWriter.writeTestCases(BuildMode.GRADLE, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassInPackageName,
							javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases,
							emptyTestBehaviorConfiguration, sourceRoot());
				});
			}
		}

		/** With nothing configured, no settings class is written. */
		@Test
		@DisplayName("Should write nothing extra when no behavioural category is configured")
		void shouldWriteNothingExtraWhenTestBehaviorEmpty() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, emptyTestBehaviorConfiguration, sourceRoot());

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
			}
		}

		/** The released signature still writes its outputs and no settings class. */
		@Test
		@DisplayName("Should write the settings class and the hidden-test hook when the category is configured")
		void shouldWriteTheHiddenTestsHookWhenConfigured() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = writeWith(hiddenTestsConfigured());

				assertEquals(10, result.size(), "5 released outputs, the settings class, 2 sources, 2 registrations");
				assertTrue(Files.readString(generatedSettingsClassPath())
						.contains("REGARDING_THE_VISIBILITY_AND_SCHEDULE_THE_DEADLINE = 946684800000L;"));
				assertTrue(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedHiddenTests.java")));
			}
		}

		@Test
		@DisplayName("Should remove the hidden-test hook when regenerated without the category")
		void shouldRemoveTheHiddenTestsHookWhenRegeneratedWithout() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(hiddenTestsConfigured());

				List<Path> result = writeWith(emptyTestBehaviorConfiguration);

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
				assertFalse(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedHiddenTests.java")));
			}
		}

		/**
		 * A refused setting stops the generator before it changes any earlier output,
		 * so a refused run leaves the previous hooks and their settings as they were.
		 *
		 * @param refused the configuration the generator refuses.
		 * @throws IOException if the settings class cannot be read
		 */
		@ParameterizedTest
		@MethodSource("refusedConfigurations")
		@DisplayName("Should change nothing when the generator refuses a setting")
		void shouldChangeNothingWhenASettingIsRefused(TestBehaviorConfiguration refused) throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(hiddenTestsConfigured());
				String before = Files.readString(generatedSettingsClassPath());
				clearInvocations(architectureMode, aopMode);

				assertThrows(SecurityException.class, () -> writeWith(refused));

				assertEquals(before, Files.readString(generatedSettingsClassPath()));
				assertTrue(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedHiddenTests.java")));
				verifyNoInteractions(architectureMode, aopMode);
			}
		}

		/**
		 * A build naming JUnit older than 5.12, which ignores the include filter of the
		 * generated registration, stops the generator before it changes anything.
		 *
		 * @throws IOException if a file cannot be read or written
		 */
		@Test
		@DisplayName("Should change nothing when the build names JUnit older than 5.12")
		void shouldChangeNothingWhenTheBuildNamesAnOldJUnit() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(hiddenTestsConfigured());
				String before = Files.readString(generatedSettingsClassPath());
				clearInvocations(architectureMode, aopMode);
				Files.writeString(tempDir.resolve("pom.xml"),
						"<project><dependencies><dependency><artifactId>junit-jupiter</artifactId><version>5.11.4</version></dependency></dependencies></project>");

				SecurityException refused = assertThrows(SecurityException.class,
						() -> writeWith(hiddenTestsConfigured()));

				assertTrue(refused.getMessage().contains("5.11.4"));
				assertEquals(before, Files.readString(generatedSettingsClassPath()));
				verifyNoInteractions(architectureMode, aopMode);
			}
		}

		/**
		 * JUnit settings of the instructor's that contradict the registration stop the
		 * generator before it writes a new hook or settings class.
		 *
		 * @throws IOException if a file cannot be read or written
		 */
		@Test
		@DisplayName("Should change nothing when the instructor's JUnit settings conflict")
		void shouldChangeNothingWhenJUnitSettingsConflict() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				Path properties = writeWith(hiddenTestsConfigured()).stream()
						.filter(path -> path.endsWith("junit-platform.properties")).findFirst().orElseThrow();
				Files.writeString(properties, "junit.jupiter.extensions.autodetection.exclude=com.example.Other"
						+ System.lineSeparator() + Files.readString(properties));
				String before = Files.readString(generatedSettingsClassPath());

				assertThrows(SecurityException.class, () -> writeWith(strictTimeoutConfigured()));

				assertEquals(before, Files.readString(generatedSettingsClassPath()));
				assertFalse(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedStrictTimeout.java")));
			}
		}

		/**
		 * Settings the generator refuses: a hidden entry naming no test, and a custom
		 * I/O manager.
		 *
		 * @return the configurations.
		 */
		static Stream<TestBehaviorConfiguration> refusedConfigurations() {
			return Stream.of(
					TestBehaviorConfiguration.builder()
							.regardingTheVisibilityAndScheduleOfTheTestCases(VisibilityAndScheduleConfiguration
									.builder().theDeadlineIs("2000-01-01 00:00 UTC").testsNotListedHereAreHidden(false)
									.hiddenTests("com.example.Nothing#missing").build())
							.build(),
					TestBehaviorConfiguration.builder()
							.regardingTheOutputOfTheTestCases(OutputConfiguration.builder()
									.theInputAndOutputAreManagedBy(InputOutputManagerKind.CUSTOM)
									.theCustomInputAndOutputManagerIs("com.example.Manager").build())
							.build());
		}

		/**
		 * Runs the configuration-aware {@code writeTestCases} into
		 * {@link #sourceRoot()} with this class's fixed inputs.
		 *
		 * @param testBehaviorConfiguration the behaviour configuration to write.
		 * @return the written files.
		 */
		private List<Path> writeWith(TestBehaviorConfiguration testBehaviorConfiguration) {
			return javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
					testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases,
					javaPhobosTestCases, testBehaviorConfiguration, sourceRoot());
		}

		/**
		 * A configuration with a deadline at the start of 2000 and no hidden tests.
		 *
		 * @return the configuration.
		 */
		private TestBehaviorConfiguration hiddenTestsConfigured() {
			return TestBehaviorConfiguration
					.builder().regardingTheVisibilityAndScheduleOfTheTestCases(VisibilityAndScheduleConfiguration
							.builder().theDeadlineIs("2000-01-01 00:00 UTC").testsNotListedHereAreHidden(false).build())
					.build();
		}

		@Test
		@DisplayName("Should write the settings class and the strict-timeout hooks when a strict timeout is configured")
		void shouldWriteTheStrictTimeoutHooksWhenConfigured() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = writeWith(strictTimeoutConfigured());

				assertEquals(10, result.size(), "5 released outputs, the settings class, 2 sources, 2 registrations");
				assertTrue(Files.readString(generatedSettingsClassPath())
						.contains("REGARDING_THE_STRICT_TIMEOUT_THE_STRICT_TIMEOUT_NANOS = 2000000000L;"));
				assertTrue(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedStrictTimeout.java")));
			}
		}

		@Test
		@DisplayName("Should remove the strict-timeout hooks when regenerated without the setting")
		void shouldRemoveTheStrictTimeoutHooksWhenRegeneratedWithout() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(strictTimeoutConfigured());

				List<Path> result = writeWith(emptyTestBehaviorConfiguration);

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
				assertFalse(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedStrictTimeout.java")));
			}
		}

		/**
		 * A configuration with a two-second strict timeout.
		 *
		 * @return the configuration.
		 */
		private TestBehaviorConfiguration strictTimeoutConfigured() {
			return TestBehaviorConfiguration.builder().regardingTheStrictTimeoutForTheTestCases(
					StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build()).build();
		}

		@Test
		@DisplayName("Should write the settings class and the output-mirroring hook when the category is configured")
		void shouldWriteTheOutputMirroringHookWhenConfigured() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = writeWith(outputMirroringConfigured());

				assertEquals(10, result.size(), "5 released outputs, the settings class, 2 sources, 2 registrations");
				assertTrue(Files.readString(generatedSettingsClassPath())
						.contains("REGARDING_THE_OUTPUT_THE_MAXIMUM_NUMBER_OF_OUTPUT_CHARACTERS = 10L;"));
				assertTrue(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedOutputMirroring.java")));
			}
		}

		@Test
		@DisplayName("Should remove the output-mirroring hook when regenerated without the category")
		void shouldRemoveTheOutputMirroringHookWhenRegeneratedWithout() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(outputMirroringConfigured());

				List<Path> result = writeWith(emptyTestBehaviorConfiguration);

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
				assertFalse(Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedOutputMirroring.java")));
			}
		}

		/**
		 * A configuration limiting output to 10 per stream.
		 *
		 * @return the configuration.
		 */
		private TestBehaviorConfiguration outputMirroringConfigured() {
			return TestBehaviorConfiguration.builder().regardingTheOutputOfTheTestCases(
					OutputConfiguration.builder().theMaximumNumberOfOutputCharactersIs(10L).build()).build();
		}

		/**
		 * The generated settings holder's constructor throws the catalogue message,
		 * escaped as a Java string literal.
		 */
		@Test
		@DisplayName("Should write a settings holder whose constructor refuses with the Ares error template")
		void writesASettingsHolderWhoseConstructorRefusesWithTheTemplate() throws IOException {
			List<Path> result = writeWithOneSetting();

			String name = TestBehaviorConfiguration.GENERATED_CLASS_NAME;
			String expected = JavaAOPTestCaseToolbox.escapeJavaString(Messages.localized(
					"security.writer.settings.holder.instantiation", name.substring(name.lastIndexOf('.') + 1)));
			String written = Files.readString(generatedSettingsClassPath());
			assertTrue(written.contains("throw new SecurityException(\"" + expected + "\");"));
			assertTrue(written.contains("\tpublic static final int LIMIT = 1;"), written);
			assertTrue(result.contains(generatedSettingsClassPath().toRealPath()), result.toString());
		}

		/**
		 * A settings holder that cannot be written is refused with its target, and the
		 * reason is kept as the cause.
		 *
		 * @throws IOException if the blocking folder cannot be created
		 */
		@Test
		void refusesASettingsHolderThatCannotBeWritten() throws IOException {
			Path blocked = Files.createDirectories(generatedSettingsClassPath()).toRealPath();

			SecurityException refused = assertThrows(SecurityException.class, this::writeWithOneSetting);

			assertEquals(Messages.localized("security.writer.settings.class.write.failed", blocked),
					refused.getMessage());
			assertInstanceOf(IOException.class, refused.getCause());
		}

		/**
		 * Writes the test cases with a test behaviour that contributes one field, with
		 * the files other than the settings holder stubbed out.
		 *
		 * @return the written files
		 */
		private List<Path> writeWithOneSetting() {
			TestBehaviorConfiguration configured = mock(TestBehaviorConfiguration.class);
			when(configured.literalFieldAssignments())
					.thenReturn(List.of("public static final int LIMIT = 1;" + System.lineSeparator()));
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				return javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, configured, sourceRoot());
			}
		}

		@Test
		@DisplayName("Should still write the released outputs when called through the pre-release signature directly")
		void preReleaseSignatureStillWritesTheReleasedOutputs() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = javaWriter.writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, sourceRoot());

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
			}
		}

		/**
		 * Where the generated settings class lands below {@link #sourceRoot()}.
		 *
		 * @return the path of the generated settings class.
		 */
		private Path generatedSettingsClassPath() {
			String fullyQualifiedName = TestBehaviorConfiguration.GENERATED_CLASS_NAME;
			int lastDot = fullyQualifiedName.lastIndexOf('.');
			String settingsPackagePath = fullyQualifiedName.substring(0, lastDot).replace('.', '/');
			String simpleClassName = fullyQualifiedName.substring(lastDot + 1);
			return sourceRoot().resolve(settingsPackagePath).resolve(simpleClassName + ".java");
		}

		/**
		 * The test source root the writes go to, {@code src/test/java} inside the
		 * project, so the test resources beside it stay inside the project too.
		 *
		 * @return the created test source root.
		 */
		private Path sourceRoot() {
			try {
				return Files.createDirectories(tempDir.resolve("src/test/java"));
			} catch (IOException exception) {
				throw new UncheckedIOException(exception);
			}
		}

		/**
		 * A subclass overriding only the released overload is still called through the
		 * configuration-aware one.
		 */
		@Test
		@DisplayName("Should invoke a subclass override of the released overload before adding behaviour outputs")
		void configurationAwareOverloadInvokesASubclassOverrideOfTheReleasedOneFirst() {
			class LegacySubclassWriter extends JavaWriter {

				private boolean releasedOverloadInvoked;

				LegacySubclassWriter(Path projectRoot) {
					super(projectRoot);
				}

				@Override
				public List<Path> writeTestCases(BuildMode buildMode, ArchitectureMode architectureMode,
						AOPMode aopMode, List<String> essentialPackages, List<String> essentialClasses,
						List<String> testClasses, String packageName, String mainClassInPackageName,
						List<JavaArchitectureTestCase> javaArchitectureTestCases,
						List<JavaAOPTestCase> javaAOPTestCases, List<JavaPhobosTestCase> phobosTestCases,
						Path testFolderPath) {
					releasedOverloadInvoked = true;
					return List.of();
				}
			}

			LegacySubclassWriter legacySubclassWriter = new LegacySubclassWriter(tempDir);

			List<Path> result = legacySubclassWriter.writeTestCases(buildMode, architectureMode, aopMode,
					essentialPackages, essentialClasses, testClasses, packageName, mainClassInPackageName,
					javaArchitectureTestCases, javaAOPTestCases, javaPhobosTestCases, emptyTestBehaviorConfiguration,
					sourceRoot());

			assertTrue(legacySubclassWriter.releasedOverloadInvoked);
			assertEquals(List.of(), result);
		}

		/**
		 * A configured category is written as literal constants into the generated
		 * settings class.
		 */
		@Test
		@DisplayName("Should write the generated test-behaviour settings class when configured")
		void shouldWriteGeneratedSettingsClassWhenPrivilegedExceptionsConfigured() throws IOException {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				List<Path> result = writeWith(privilegedExceptionsConfigured());

				assertEquals(10, result.size(), "5 released outputs, the settings class and 4 failure-reporting files");
				assertTrue(result.stream().anyMatch(path -> path.endsWith("GeneratedFailureReporting.java")));
				Path written = generatedSettingsClassPath();
				assertTrue(Files.exists(written));
				String content = Files.readString(written);
				assertTrue(content.contains("public static final boolean "
						+ TestBehaviorConfiguration.FAILURE_FEEDBACK_PRIVILEGED_ONLY_FIELD_NAME + " = true;"));
				assertTrue(content.contains("public static final String "
						+ TestBehaviorConfiguration.FAILURE_FEEDBACK_MESSAGE_FIELD_NAME + " = \"Custom message\";"));
			}
		}

		/**
		 * Regenerating after the setting was removed deletes the class the earlier run
		 * wrote, so the removed setting does not stay in force.
		 */
		@Test
		@DisplayName("Should delete an earlier generated settings class when regenerated without configuration")
		void regeneratingWithoutConfigurationDeletesTheEarlierSettingsClass() {
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);
				writeWith(privilegedExceptionsConfigured());
				assertTrue(Files.exists(generatedSettingsClassPath()));

				List<Path> result = writeWith(emptyTestBehaviorConfiguration);

				assertEquals(5, result.size());
				assertFalse(Files.exists(generatedSettingsClassPath()));
				assertFalse(
						Files.exists(generatedSettingsClassPath().resolveSibling("GeneratedFailureReporting.java")));
			}
		}

		/**
		 * With a known build layout, regenerating without configuration also deletes
		 * the compiled settings class an earlier build left in the test output.
		 */
		@Test
		@DisplayName("Should delete a stale compiled settings class from the test output when regenerated without configuration")
		void regeneratingWithoutConfigurationDeletesTheStaleCompiledSettingsClass() throws IOException {
			for (String directory : List.of("src/main/java", "src/test/java", "target/classes",
					"target/test-classes")) {
				Files.createDirectories(tempDir.resolve(directory));
			}
			BuildToolConfiguration mavenLayout = new BuildToolConfiguration(BuildMode.MAVEN, tempDir,
					List.of(tempDir.resolve("src/main/java")), List.of(tempDir.resolve("src/test/java")),
					tempDir.resolve("target/classes"), tempDir.resolve("target/test-classes"));
			Path staleClass = tempDir.resolve("target/test-classes")
					.resolve(TestBehaviorConfiguration.GENERATED_CLASS_NAME.replace('.', '/') + ".class");
			Files.createDirectories(staleClass.getParent());
			Files.write(staleClass, new byte[] { (byte) 0xCA, (byte) 0xFE });
			try (MockedStatic<FileTools> mockedFileTools = mockStatic(FileTools.class);
					MockedStatic<Phobos> mockedPhobos = mockStatic(Phobos.class)) {
				stubArchitectureModeDefaults();
				stubAopModeDefaults();
				stubFileToolsDefaults(mockedFileTools);
				stubPhobosDefaults(mockedPhobos);

				new JavaWriter(mavenLayout).writeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, emptyTestBehaviorConfiguration,
						tempDir.resolve("src/test/java"));

				assertFalse(Files.exists(staleClass));
			}
		}

		/**
		 * A configuration enabling privileged-exceptions-only reporting with the
		 * message {@code Custom message}.
		 *
		 * @return the configuration.
		 */
		private TestBehaviorConfiguration privilegedExceptionsConfigured() {
			return TestBehaviorConfiguration.builder()
					.regardingTheFailureFeedbackForTheTestCases(
							FailureFeedbackConfiguration.builder().onlyPrivilegedExceptionsAreReported(true)
									.theFailureMessageForOtherExceptionsIs("Custom message").build())
					.build();
		}
	}

	/** Checks that the writer refuses a null project root. */
	@Test
	void constructorRejectsANullProjectRoot() {
		assertThrows(NullPointerException.class, () -> new JavaWriter((Path) null));
	}

	/** Checks that the writer refuses a project root that is a file. */
	@Test
	void constructorRejectsAProjectRootThatIsNotADirectory() throws IOException {
		Path file = Files.createFile(tempDir.resolve("not-a-directory.txt"));
		assertThrows(SecurityException.class, () -> new JavaWriter(file));
	}

	/**
	 * Checks that a writer bound to a Maven configuration refuses a Gradle write
	 * request with a SecurityException.
	 */
	@Test
	void writeTestCasesRejectsABuildModeThatMismatchesTheConfiguration() {
		BuildToolConfiguration configuration = new BuildToolConfiguration(BuildMode.MAVEN, tempDir, List.of(tempDir),
				List.of(tempDir), tempDir.resolve("classes"), tempDir.resolve("test-classes"));
		JavaWriter configured = new JavaWriter(configuration);
		SecurityException failure = assertThrows(SecurityException.class,
				() -> configured.writeTestCases(BuildMode.GRADLE, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, tempDir));
		assertEquals(Messages.localized("security.writer.build.mode.mismatch"), failure.getMessage());
	}

	/**
	 * Checks that a matching build mode passes the mismatch check, so the request
	 * fails later, at the missing build descriptor, instead.
	 */
	@Test
	void writeTestCasesWithAMatchingBuildModePassesTheConfigurationGuard() throws IOException {
		Path emptyRoot = Files.createDirectories(tempDir.resolve("empty-root"));
		BuildToolConfiguration configuration = new BuildToolConfiguration(BuildMode.MAVEN, emptyRoot,
				List.of(emptyRoot), List.of(emptyRoot), emptyRoot.resolve("classes"),
				emptyRoot.resolve("test-classes"));
		JavaWriter configured = new JavaWriter(configuration);
		SecurityException failure = assertThrows(SecurityException.class,
				() -> configured.writeTestCases(BuildMode.MAVEN, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases, javaPhobosTestCases, emptyRoot));
		assertEquals(
				Messages.localized("security.writer.build.descriptor.missing", BuildMode.MAVEN, emptyRoot.toRealPath()),
				failure.getMessage());
	}

	private void stubArchitectureModeDefaults() {
		when(architectureMode.fsFilesToCopy()).thenReturn(List.of());
		when(architectureMode.nonFSFilesToCopy()).thenReturn(List.of());
		when(architectureMode.fsTargetsToCopyTo(any())).thenReturn(List.of());
		when(architectureMode.nonFSTargetsToCopyTo(any())).thenReturn(List.of());
		when(architectureMode.placeholderValues()).thenReturn(List.of());
		when(architectureMode.fsFormatValues(any(), any()))
				.thenReturn(List.<String[]>of(new String[] { "pkg", "pkg", "Main" }));
		when(architectureMode.nonFSFormatValues(any(), any()))
				.thenReturn(List.<String[]>of(new String[] { "pkg", "pkg", "Main" }));
		when(architectureMode.threePartedFileHeader()).thenReturn(tempDir.resolve("header.java"));
		when(architectureMode.threePartedFileBody(any())).thenReturn("body");
		when(architectureMode.threePartedFileFooter()).thenReturn(tempDir.resolve("footer.java"));
		when(architectureMode.targetToCopyTo(any())).thenReturn(tempDir.resolve("arch.java"));
		when(architectureMode.formatValues(any())).thenReturn(new String[] { "pkg", "pkg" });
	}

	private void stubAopModeDefaults() {
		when(aopMode.fsFilesToCopy()).thenReturn(List.of());
		when(aopMode.nonFSFilesToCopy()).thenReturn(List.of());
		when(aopMode.fsTargetsToCopyTo(any())).thenReturn(List.of());
		when(aopMode.nonFSTargetsToCopyTo(any())).thenReturn(List.of());
		when(aopMode.placeholderValues()).thenReturn(List.of());
		when(aopMode.fsFormatValues(any(), any())).thenReturn(List.<String[]>of(new String[] { "pkg", "pkg", "Main" }));
		when(aopMode.nonFSFormatValues(any(), any()))
				.thenReturn(List.<String[]>of(new String[] { "pkg", "pkg", "Main" }));
		when(aopMode.threePartedFileHeader()).thenReturn(tempDir.resolve("header.java"));
		when(aopMode.threePartedFileBody(any(), any(), any(), any(), any())).thenReturn("body");
		when(aopMode.threePartedFileFooter()).thenReturn(tempDir.resolve("footer.java"));
		when(aopMode.targetToCopyTo(any())).thenReturn(tempDir.resolve("aop.java"));
		when(aopMode.formatValues(any())).thenReturn(new String[] { "pkg" });
		when(aopMode.toString()).thenReturn("INSTRUMENTATION");
	}

	private void stubFileToolsDefaults(MockedStatic<FileTools> mockedFileTools) {
		mockedFileTools.when(() -> FileTools.copyAndFormatFSFiles(any(), any(), any())).thenReturn(List.of());
		mockedFileTools.when(() -> FileTools.copyAndFormatNonFSFiles(any(), any(), any(), any())).thenReturn(List.of());
		mockedFileTools.when(() -> FileTools.createThreePartedFormatStringFile(any(), any(), any(), any(), any()))
				.thenReturn(tempDir.resolve("test.java"));
		mockedFileTools.when(() -> FileTools.createThreePartedFile(any(), any(), any(), any()))
				.thenReturn(tempDir.resolve("phobos-target.java"));
		mockedFileTools.when(() -> FileTools.copyFiles(any(), any())).thenReturn(List.of());
	}

	private void stubPhobosDefaults(MockedStatic<Phobos> mockedPhobos) {
		mockedPhobos.when(() -> Phobos.filesToCopy()).thenReturn(List.of());
		mockedPhobos.when(() -> Phobos.targetsToCopyTo(any())).thenReturn(List.of());
		mockedPhobos.when(() -> Phobos.threePartedFileHeader()).thenReturn(tempDir.resolve("phobos-header.java"));
		mockedPhobos.when(() -> Phobos.threePartedFileBody(any())).thenReturn("phobos-body");
		mockedPhobos.when(() -> Phobos.threePartedFileFooter()).thenReturn(tempDir.resolve("phobos-footer.java"));
		mockedPhobos.when(() -> Phobos.targetToCopyTo(any())).thenReturn(tempDir.resolve("phobos-target.java"));
	}
}
