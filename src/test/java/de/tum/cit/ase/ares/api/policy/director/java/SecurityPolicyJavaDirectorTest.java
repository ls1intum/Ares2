package de.tum.cit.ase.ares.api.policy.director.java;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;
import de.tum.cit.ase.ares.api.securitytest.java.JavaTestCaseFactoryAndBuilder;
import de.tum.cit.ase.ares.api.securitytest.java.creator.JavaCreator;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialClasses;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialPackages;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.yaml.EssentialDataYAMLReader;
import de.tum.cit.ase.ares.api.securitytest.java.executer.JavaExecuter;
import de.tum.cit.ase.ares.api.securitytest.java.projectScanner.JavaProgrammingExerciseProjectScanner;
import de.tum.cit.ase.ares.api.securitytest.java.projectScanner.JavaProjectScanner;
import de.tum.cit.ase.ares.api.securitytest.java.writer.JavaWriter;

@DisplayName("SecurityPolicyJavaDirector Tests")
public class SecurityPolicyJavaDirectorTest {

	@Mock
	private JavaCreator mockCreator;
	@Mock
	private JavaWriter mockWriter;
	@Mock
	private JavaExecuter mockExecuter;
	@Mock
	private EssentialDataYAMLReader mockEssentialDataReader;
	@Mock
	private JavaProjectScanner mockProjectScanner;
	@Mock
	private SecurityPolicy mockSecurityPolicy;

	@TempDir
	Path tempDir;

	private Path essentialPackagesPath;
	private Path essentialClassesPath;
	private Path projectPath;

	/** A compiled fixture without nested classes, standing in for a test class. */
	private static final String TEST_CLASS = "example.nest.NestHostFixture$Evil";

	// Real SupervisedCode instance for testing
	private SupervisedCode supervisedCodeWithValidConfig;

	@BeforeEach
	void setUp() throws Exception {
		MockitoAnnotations.openMocks(this);
		essentialPackagesPath = tempDir.resolve("essential-packages.yaml");
		essentialClassesPath = tempDir.resolve("essential-classes.yaml");
		projectPath = tempDir.resolve("project");

		Files.createFile(essentialPackagesPath);
		Files.createFile(essentialClassesPath);
		Files.createDirectories(projectPath);
		Files.writeString(projectPath.resolve("pom.xml"), "<project/>");
		Files.writeString(projectPath.resolve("build.gradle"), "plugins { id 'java' }");
		compileFixtureInto(projectPath.resolve("target/test-classes"));
		compileFixtureInto(projectPath.resolve("build/classes/java/test"));

		// Setup mock for EssentialDataYAMLReader to return valid mock objects
		setupEssentialDataMocks();

		// Setup mock for JavaProjectScanner to return valid values
		setupProjectScannerMocks();

		// Create real SupervisedCode instances for testing
		setupSupervisedCodeInstances();
	}

	/**
	 * Places the compiled test-class fixture where a build tool keeps compiled
	 * tests.
	 */
	private static void compileFixtureInto(Path testOutput) throws IOException {
		Path file = testOutput.resolve("example/nest/NestHostFixture$Evil.class");
		Files.createDirectories(file.getParent());
		try (InputStream input = SecurityPolicyJavaDirectorTest.class.getClassLoader()
				.getResourceAsStream("example/nest/NestHostFixture$Evil.class")) {
			Files.write(file, Objects.requireNonNull(input, "the fixture is compiled").readAllBytes());
		}
	}

	private void setupSupervisedCodeInstances() {
		// Create a SupervisedCode instance with valid configuration
		ResourceAccesses validResourceAccesses = ResourceAccesses.builder().regardingFileSystemInteractions(List.of())
				.regardingNetworkConnections(List.of()).regardingCommandExecutions(List.of())
				.regardingThreadCreations(List.of()).regardingPackageImports(List.of()).build();

		supervisedCodeWithValidConfig = new SupervisedCode(
				ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ, "de.example.test", "MainClass",
				List.of(TEST_CLASS), validResourceAccesses, null);

		// Note: We cannot create a SupervisedCode with null config directly
		// because the Record constructor validates parameters.
		// We'll handle the null case differently in the tests.
	}

	private SupervisedCode createSupervisedCodeWithConfig(ProgrammingLanguageConfiguration config) {
		ResourceAccesses resourceAccesses = ResourceAccesses.builder().regardingFileSystemInteractions(List.of())
				.regardingNetworkConnections(List.of()).regardingCommandExecutions(List.of())
				.regardingThreadCreations(List.of()).regardingPackageImports(List.of()).build();

		return new SupervisedCode(config, "de.example.test", "MainClass", List.of(TEST_CLASS), resourceAccesses, null);
	}

	private void setupEssentialDataMocks() {
		// Create mock EssentialPackages
		EssentialPackages mockEssentialPackages = EssentialPackages.builder()
				.essentialJavaPackages(List.of("java.lang", "java.util"))
				.essentialArchunitPackages(List.of("com.tngtech.archunit"))
				.essentialWalaPackages(List.of("com.ibm.wala")).essentialAspectJPackages(List.of("org.aspectj"))
				.essentialInstrumentationPackages(List.of("java.lang.instrument"))
				.essentialAresPackages(List.of("de.tum.cit.ase.ares")).essentialJUnitPackages(List.of("org.junit"))
				.build();

		// Create mock EssentialClasses
		EssentialClasses mockEssentialClasses = EssentialClasses.builder()
				.essentialJavaClasses(List.of("java.lang.Object", "java.lang.String"))
				.essentialArchunitClasses(List.of("com.tngtech.archunit.core.domain.JavaClass"))
				.essentialWalaClasses(List.of("com.ibm.wala.classLoader.IClass"))
				.essentialAspectJClasses(List.of("org.aspectj.lang.ProceedingJoinPoint"))
				.essentialInstrumentationClasses(List.of("java.lang.instrument.Instrumentation"))
				.essentialAresClasses(List.of("de.tum.cit.ase.ares.api.Ares"))
				.essentialJUnitClasses(List.of("org.junit.jupiter.api.Test")).build();

		// Setup mocks to return these objects
		when(mockEssentialDataReader.readEssentialPackagesFrom(any(Path.class))).thenReturn(mockEssentialPackages);
		when(mockEssentialDataReader.readEssentialClassesFrom(any(Path.class))).thenReturn(mockEssentialClasses);
	}

	/**
	 * Stubs the scanner with valid results and makes the creator, writer and
	 * scanner mocks return themselves from withBuildConfiguration, as an injected
	 * instance bound to the discovered configuration does. A bare mock would return
	 * null.
	 */
	private void setupProjectScannerMocks() {
		when(mockProjectScanner.scanForTestClasses()).thenReturn(new String[] { "TestClass1", "TestClass2" });
		when(mockProjectScanner.scanForPackageName()).thenReturn("com.example.package");
		when(mockProjectScanner.scanForMainClassInPackage()).thenReturn("MainClass");
		when(mockCreator.withBuildConfiguration(any())).thenReturn(mockCreator);
		when(mockWriter.withBuildConfiguration(any())).thenReturn(mockWriter);
		when(mockProjectScanner.withBuildConfiguration(any())).thenReturn(mockProjectScanner);
	}

	@Nested
	@DisplayName("Constructor Tests")
	class ConstructorTests {

		@Test
		@DisplayName("Should create instance with valid parameters")
		void shouldCreateInstanceWithValidParameters() {
			// Act
			SecurityPolicyJavaDirector director = new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter,
					mockEssentialDataReader, mockProjectScanner, essentialPackagesPath, essentialClassesPath);

			// Assert
			assertNotNull(director);
		}
	}

	@Nested
	@DisplayName("Builder Tests")
	class BuilderTests {

		@Test
		@DisplayName("Should build instance using builder pattern")
		void shouldBuildInstanceUsingBuilderPattern() {
			// Act
			SecurityPolicyJavaDirector director = SecurityPolicyJavaDirector.javaBuilder().creator(mockCreator)
					.writer(mockWriter).executer(mockExecuter).essentialDataReader(mockEssentialDataReader)
					.javaScanner(mockProjectScanner).essentialPackagesPath(essentialPackagesPath)
					.essentialClassesPath(essentialClassesPath).build();

			// Assert
			assertNotNull(director);
		}

		@Test
		@DisplayName("Should return non-null builder")
		void shouldReturnNonNullBuilder() {
			// Act
			SecurityPolicyJavaDirector.Builder builder = SecurityPolicyJavaDirector.javaBuilder();

			// Assert
			assertNotNull(builder);
		}

		@Test
		@DisplayName("Should throw exception when building with null creator")
		void shouldThrowExceptionWhenBuildingWithNullCreator() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> SecurityPolicyJavaDirector.javaBuilder().writer(mockWriter)
					.executer(mockExecuter).essentialDataReader(mockEssentialDataReader).javaScanner(mockProjectScanner)
					.essentialPackagesPath(essentialPackagesPath).essentialClassesPath(essentialClassesPath).build());
		}

		@Test
		@DisplayName("Should throw exception when building with null writer")
		void shouldThrowExceptionWhenBuildingWithNullWriter() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> SecurityPolicyJavaDirector.javaBuilder().creator(mockCreator)
					.executer(mockExecuter).essentialDataReader(mockEssentialDataReader).javaScanner(mockProjectScanner)
					.essentialPackagesPath(essentialPackagesPath).essentialClassesPath(essentialClassesPath).build());
		}

		@Test
		@DisplayName("Should throw exception when building without setting all required fields")
		void shouldThrowExceptionWhenBuildingWithoutAllRequiredFields() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> SecurityPolicyJavaDirector.javaBuilder().build());
		}

		@ParameterizedTest
		@ValueSource(strings = { "creator", "writer", "executer", "essentialDataReader", "javaScanner",
				"essentialPackagesPath", "essentialClassesPath" })
		void rejectsEveryIndividuallyMissingBuilderDependency(String missing) {
			SecurityPolicyJavaDirector.Builder builder = SecurityPolicyJavaDirector.javaBuilder();
			if (!"creator".equals(missing)) {
				builder.creator(mockCreator);
			}
			if (!"writer".equals(missing)) {
				builder.writer(mockWriter);
			}
			if (!"executer".equals(missing)) {
				builder.executer(mockExecuter);
			}
			if (!"essentialDataReader".equals(missing)) {
				builder.essentialDataReader(mockEssentialDataReader);
			}
			if (!"javaScanner".equals(missing)) {
				builder.javaScanner(mockProjectScanner);
			}
			if (!"essentialPackagesPath".equals(missing)) {
				builder.essentialPackagesPath(essentialPackagesPath);
			}
			if (!"essentialClassesPath".equals(missing)) {
				builder.essentialClassesPath(essentialClassesPath);
			}
			NullPointerException failure = assertThrows(NullPointerException.class, builder::build);
			assertTrue(failure.getMessage().contains(missing));
		}

		@Test
		void rejectsEveryNullConstructorDependency() {
			assertAll(() -> assertThrows(NullPointerException.class,
					() -> new SecurityPolicyJavaDirector(null, mockWriter, mockExecuter, mockEssentialDataReader,
							mockProjectScanner, essentialPackagesPath, essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, null, mockExecuter,
									mockEssentialDataReader, mockProjectScanner, essentialPackagesPath,
									essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, mockWriter, null, mockEssentialDataReader,
									mockProjectScanner, essentialPackagesPath, essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter, null,
									mockProjectScanner, essentialPackagesPath, essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter,
									mockEssentialDataReader, null, essentialPackagesPath, essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter,
									mockEssentialDataReader, mockProjectScanner, null, essentialClassesPath)),
					() -> assertThrows(NullPointerException.class,
							() -> new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter,
									mockEssentialDataReader, mockProjectScanner, essentialPackagesPath, null)));
		}

		@Test
		@DisplayName("Should allow chaining builder methods")
		void shouldAllowChainingBuilderMethods() {
			// Act
			SecurityPolicyJavaDirector.Builder builder = SecurityPolicyJavaDirector.javaBuilder().creator(mockCreator)
					.writer(mockWriter).executer(mockExecuter).essentialDataReader(mockEssentialDataReader)
					.javaScanner(mockProjectScanner).essentialPackagesPath(essentialPackagesPath)
					.essentialClassesPath(essentialClassesPath);

			// Assert
			assertNotNull(builder);
			SecurityPolicyJavaDirector director = builder.build();
			assertNotNull(director);
		}
	}

	@Nested
	@DisplayName("CreateTestCases Tests")
	class CreateTestCasesTests {

		private SecurityPolicyJavaDirector director;

		@BeforeEach
		void setUp() {
			director = new SecurityPolicyJavaDirector(mockCreator, mockWriter, mockExecuter, mockEssentialDataReader,
					mockProjectScanner, essentialPackagesPath, essentialClassesPath);
		}

		@Test
		@DisplayName("Should fall back to the default configuration when the security policy is null")
		void shouldFallBackToDefaultConfigurationWhenCreatingTestCasesWithNullSecurityPolicy() throws Exception {
			Path maven = Files.createDirectory(tempDir.resolve("default-maven-project"));
			Files.writeString(maven.resolve("pom.xml"), "<project/>");
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(null, maven);
			assertEquals(BuildMode.MAVEN, result.buildMode());
			assertEquals(ArchitectureMode.ARCHUNIT, result.architectureMode());
			assertEquals(AOPMode.ASPECTJ, result.aopMode());
		}

		@ParameterizedTest
		@EnumSource(ProgrammingLanguageConfiguration.class)
		void selectsEveryExplicitModeExactly(ProgrammingLanguageConfiguration configuration) {
			SecurityPolicy policy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(createSupervisedCodeWithConfig(configuration)).build();
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(policy, projectPath);
			String name = configuration.name();
			assertEquals(name.contains("MAVEN") ? BuildMode.MAVEN : BuildMode.GRADLE, result.buildMode());
			assertEquals(name.contains("ARCHUNIT") ? ArchitectureMode.ARCHUNIT : ArchitectureMode.WALA,
					result.architectureMode());
			assertEquals(name.contains("ASPECTJ") ? AOPMode.ASPECTJ : AOPMode.INSTRUMENTATION, result.aopMode());
		}

		/**
		 * Checks that the Java director hands withinPath to the factory as its project
		 * path, so the analysis covers only that subpath. The base three-argument
		 * overload in SecurityPolicyDirector refuses any non-empty scope, so this
		 * guards the Java director's own override.
		 */
		@Test
		@DisplayName("Should forward withinPath to the factory as its projectPath")
		void createTestCasesForwardsWithinPathAsProjectPath() throws Exception {
			SecurityPolicy securityPolicy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(supervisedCodeWithValidConfig).build();
			Path withinPath = Path.of("classes", "student");
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath,
					withinPath);
			Field projectPathField = TestCaseAbstractFactoryAndBuilder.class.getDeclaredField("projectPath");
			projectPathField.setAccessible(true);
			assertEquals(withinPath, projectPathField.get(result));
		}

		/**
		 * The Java director hands the test classes a build plugin found to the factory,
		 * which exempts them beside the ones the policy lists.
		 */
		@Test
		@DisplayName("Should hand the test classes the build plugin found to the factory")
		void createTestCasesHandsTheFoundTestClassesToTheFactory() {
			SecurityPolicy securityPolicy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(supervisedCodeWithValidConfig).build();
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath,
					Path.of(""), List.of("example.FoundTest"));
			assertTrue(result.testClasses().contains("example.FoundTest"));
			assertTrue(result.testClasses()
					.containsAll(supervisedCodeWithValidConfig.theFollowingClassesAreTestClasses()));
		}

		/**
		 * Checks that the director passes on what injected creator and writer
		 * subclasses return from withBuildConfiguration, here themselves, as a bound
		 * subclass does, rather than replacing them. The mocks stub that method.
		 */
		@Test
		@DisplayName("Should preserve injected creator and writer subclasses instead of rebuilding them")
		void createTestCasesPreservesInjectedCreatorAndWriterSubclasses() throws Exception {
			JavaCreator customCreator = mock(CustomJavaCreator.class);
			JavaWriter customWriter = mock(CustomJavaWriter.class);
			when(customCreator.withBuildConfiguration(any())).thenReturn(customCreator);
			when(customWriter.withBuildConfiguration(any())).thenReturn(customWriter);
			SecurityPolicyJavaDirector customDirector = new SecurityPolicyJavaDirector(customCreator, customWriter,
					mockExecuter, mockEssentialDataReader, mockProjectScanner, essentialPackagesPath,
					essentialClassesPath);
			SecurityPolicy securityPolicy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(supervisedCodeWithValidConfig).build();

			TestCaseAbstractFactoryAndBuilder result = customDirector.createTestCases(securityPolicy, projectPath);

			Field creatorField = TestCaseAbstractFactoryAndBuilder.class.getDeclaredField("creator");
			creatorField.setAccessible(true);
			Field writerField = TestCaseAbstractFactoryAndBuilder.class.getDeclaredField("writer");
			writerField.setAccessible(true);
			assertSame(customCreator, creatorField.get(result));
			assertSame(customWriter, writerField.get(result));
		}

		/**
		 * Without a policy, a Maven project is recognised, while a Gradle project is
		 * refused unless Gradle reported its source folders to this JVM, which the test
		 * JVM does not do; ambiguous and unsupported projects are rejected.
		 *
		 * @throws Exception if the fixtures cannot be written
		 */
		@Test
		void recognisesBothNoPolicyBuildToolsAndRejectsInvalidDiscovery() throws Exception {
			Path maven = Files.createDirectory(tempDir.resolve("maven-project"));
			Files.writeString(maven.resolve("pom.xml"), "<project/>");
			Path gradle = Files.createDirectory(tempDir.resolve("gradle-project"));
			Files.writeString(gradle.resolve("build.gradle.kts"), "plugins { java }");
			TestCaseAbstractFactoryAndBuilder mavenFactory = director.createTestCases(null, maven);
			assertEquals(BuildMode.MAVEN, mavenFactory.buildMode());
			assertEquals(ArchitectureMode.ARCHUNIT, mavenFactory.architectureMode());
			assertEquals(AOPMode.ASPECTJ, mavenFactory.aopMode());
			SecurityException unreported = assertThrows(SecurityException.class,
					() -> director.createTestCases(null, gradle));
			assertTrue(unreported.getMessage().contains("GradleSourceRoots.gradle"), unreported.getMessage());

			Path ambiguous = Files.createDirectory(tempDir.resolve("ambiguous-project"));
			Files.writeString(ambiguous.resolve("pom.xml"), "<project/>");
			Files.writeString(ambiguous.resolve("build.gradle"), "plugins { id 'java' }");
			Path unsupported = Files.createDirectory(tempDir.resolve("unsupported-project"));
			assertThrows(IllegalStateException.class, () -> director.createTestCases(null, ambiguous));
			assertThrows(IllegalStateException.class, () -> director.createTestCases(null, unsupported));
		}

		@Test
		@DisplayName("Should create test cases for MAVEN_ARCHUNIT_ASPECTJ configuration")
		void shouldCreateTestCasesForMavenArchunitAspectJConfiguration() {
			// Arrange
			SecurityPolicy securityPolicy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(supervisedCodeWithValidConfig).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for MAVEN_ARCHUNIT_INSTRUMENTATION configuration")
		void shouldCreateTestCasesForMavenArchunitInstrumentationConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for MAVEN_WALA_ASPECTJ configuration")
		void shouldCreateTestCasesForMavenWalaAspectJConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_WALA_AND_ASPECTJ);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for MAVEN_WALA_INSTRUMENTATION configuration")
		void shouldCreateTestCasesForMavenWalaInstrumentationConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for GRADLE_ARCHUNIT_ASPECTJ configuration")
		void shouldCreateTestCasesForGradleArchunitAspectJConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for GRADLE_ARCHUNIT_INSTRUMENTATION configuration")
		void shouldCreateTestCasesForGradleArchunitInstrumentationConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for GRADLE_WALA_ASPECTJ configuration")
		void shouldCreateTestCasesForGradleWalaAspectJConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_GRADLE_WALA_AND_ASPECTJ);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should create test cases for GRADLE_WALA_INSTRUMENTATION configuration")
		void shouldCreateTestCasesForGradleWalaInstrumentationConfiguration() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, projectPath);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should handle null project folder path")
		void shouldHandleNullProjectFolderPath() {
			// Arrange
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ);
			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(supervisedCode).build();

			// Act
			TestCaseAbstractFactoryAndBuilder result = director.createTestCases(securityPolicy, null);

			// Assert
			assertNotNull(result);
			assertInstanceOf(JavaTestCaseFactoryAndBuilder.class, result);
		}

		@Test
		@DisplayName("Should throw exception when supervised code is null")
		void shouldThrowExceptionWhenSupervisedCodeIsNull() {
			// Arrange
			SecurityPolicy securityPolicy = mock(SecurityPolicy.class);
			when(securityPolicy.regardingTheSupervisedCode()).thenReturn(null);

			// Act & Assert
			assertThrows(NullPointerException.class, () -> director.createTestCases(securityPolicy, projectPath));
		}

		@Test
		@DisplayName("Should throw exception when programming language configuration is null")
		void shouldThrowExceptionWhenProgrammingLanguageConfigurationIsNull() {
			// Arrange
			// Da SupervisedCode ein Record ist, können wir nicht das Verhalten mit Mockito
			// steuern
			// Stattdessen müssen wir eine spezielle Testsituation simulieren

			// Erstelle ein Security Policy mit einem gemockten SupervisedCode (verwendet
			// ein reales Objekt mit Spy)
			SupervisedCode supervisedCode = createSupervisedCodeWithConfig(
					ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ);
			SupervisedCode spyCode = spy(supervisedCode);

			// Simuliere, dass die Programmiersprachen-Konfiguration null ist
			doReturn(null).when(spyCode).theFollowingProgrammingLanguageConfigurationIsUsed();

			SecurityPolicy securityPolicy = SecurityPolicy.builder().regardingTheSupervisedCode(spyCode).build();

			// Act & Assert
			assertThrows(NullPointerException.class, () -> director.createTestCases(securityPolicy, projectPath));
		}
	}

	@Nested
	@DisplayName("Default Constants Tests")
	class DefaultConstantsTests {

		@Test
		@DisplayName("Should have non-null default essential packages path")
		void shouldHaveNonNullDefaultEssentialPackagesPath() {
			assertTrue(Files.isReadable(SecurityPolicyJavaDirector.DEFAULT_ESSENTIAL_PACKAGES_PATH));
			assertFalse(new EssentialDataYAMLReader()
					.readEssentialPackagesFrom(SecurityPolicyJavaDirector.DEFAULT_ESSENTIAL_PACKAGES_PATH)
					.getEssentialPackages().isEmpty());
		}

		@Test
		@DisplayName("Should have non-null default essential classes path")
		void shouldHaveNonNullDefaultEssentialClassesPath() {
			assertTrue(Files.isReadable(SecurityPolicyJavaDirector.DEFAULT_ESSENTIAL_CLASSES_PATH));
			assertFalse(new EssentialDataYAMLReader()
					.readEssentialClassesFrom(SecurityPolicyJavaDirector.DEFAULT_ESSENTIAL_CLASSES_PATH)
					.getEssentialClasses().isEmpty());
		}
	}

	/**
	 * Named JavaCreator subclass so it is not exactly JavaCreator.class.
	 */
	static class CustomJavaCreator extends JavaCreator {

		/** Creates an unbound custom creator. */
		CustomJavaCreator() {
			super();
		}

		/**
		 * Creates a custom creator bound to a configuration.
		 *
		 * @param configuration the configuration it is bound to
		 */
		CustomJavaCreator(BuildToolConfiguration configuration) {
			super(configuration);
		}
	}

	/**
	 * Named JavaWriter subclass so it is not exactly JavaWriter.class.
	 */
	static class CustomJavaWriter extends JavaWriter {

		/** Creates an unbound custom writer. */
		CustomJavaWriter() {
			super();
		}

		/**
		 * Creates a custom writer bound to a configuration.
		 *
		 * @param configuration the configuration it is bound to
		 */
		CustomJavaWriter(BuildToolConfiguration configuration) {
			super(configuration);
		}
	}

	/**
	 * Named JavaProjectScanner subclass so it is not exactly
	 * JavaProjectScanner.class.
	 */
	static class CustomJavaProjectScanner extends JavaProjectScanner {

		/** Creates an unbound custom scanner. */
		CustomJavaProjectScanner() {
			super();
		}

		/**
		 * Creates a custom scanner bound to a configuration.
		 *
		 * @param configuration the configuration it is bound to
		 */
		CustomJavaProjectScanner(BuildToolConfiguration configuration) {
			super(configuration);
		}
	}

	/**
	 * Named JavaProgrammingExerciseProjectScanner subclass so it is not exactly
	 * that class, exercising the further-subclass branch of the override.
	 */
	static class CustomExerciseScanner extends JavaProgrammingExerciseProjectScanner {

		/** Creates an unbound custom exercise scanner. */
		CustomExerciseScanner() {
			super();
		}

		/**
		 * Creates a custom exercise scanner bound to a configuration.
		 *
		 * @param configuration the configuration it is bound to
		 */
		CustomExerciseScanner(BuildToolConfiguration configuration) {
			super(configuration);
		}
	}

	/**
	 * Custom scanner that binds itself by overriding withBuildConfiguration, as the
	 * contract asks of a subclass that wants the discovered configuration.
	 */
	static class SelfBindingScanner extends JavaProjectScanner {

		/** The configuration this scanner was bound to, or null when unbound. */
		private final BuildToolConfiguration boundTo;

		/** Creates an unbound self-binding scanner. */
		SelfBindingScanner() {
			super();
			this.boundTo = null;
		}

		/**
		 * Creates a self-binding scanner bound to a configuration.
		 *
		 * @param configuration the configuration it is bound to
		 */
		SelfBindingScanner(BuildToolConfiguration configuration) {
			super(configuration);
			this.boundTo = configuration;
		}

		/**
		 * Returns a new instance of this type bound to the given configuration.
		 *
		 * @param buildConfiguration the discovered configuration
		 * @return the bound scanner
		 */
		@Override
		public JavaProjectScanner withBuildConfiguration(BuildToolConfiguration buildConfiguration) {
			return new SelfBindingScanner(buildConfiguration);
		}

		/**
		 * Returns the configuration this scanner was bound to.
		 *
		 * @return the configuration, or null when unbound
		 */
		BuildToolConfiguration boundTo() {
			return boundTo;
		}
	}

	/**
	 * Checks that each collaborator is bound to the configuration the director
	 * discovered, and that a custom subclass which is not bound to it is refused
	 * rather than left to look at another project.
	 */
	@Nested
	@DisplayName("withBuildConfiguration Tests")
	class WithBuildConfigurationTests {

		/** The configuration discovered for the run under test. */
		private BuildToolConfiguration configuration;

		/** Builds the discovered configuration for a project inside the temp dir. */
		@BeforeEach
		void setUp() {
			configuration = configurationFor(tempDir.resolve("bound-project"), "target");
		}

		/**
		 * Builds a Maven configuration for a project root with the given output
		 * directory.
		 *
		 * @param root      the project root
		 * @param outputDir the build output directory below the root
		 * @return the configuration
		 */
		private BuildToolConfiguration configurationFor(Path root, String outputDir) {
			return new BuildToolConfiguration(BuildMode.MAVEN, root, List.of(root.resolve("src/main/java")),
					List.of(root.resolve("src/test/java")), root.resolve(outputDir + "/classes"),
					root.resolve(outputDir + "/test-classes"));
		}

		/** An exact framework type is rebuilt as a fresh instance of its own type. */
		@Test
		@DisplayName("Should rebind an exact framework-default type to a fresh instance of the same type")
		void rebindsExactFrameworkTypes() {
			JavaCreator creator = new JavaCreator();
			JavaWriter writer = new JavaWriter();
			JavaProjectScanner scanner = new JavaProjectScanner();
			JavaProgrammingExerciseProjectScanner exerciseScanner = new JavaProgrammingExerciseProjectScanner();

			JavaCreator reboundCreator = creator.withBuildConfiguration(configuration);
			JavaWriter reboundWriter = writer.withBuildConfiguration(configuration);
			JavaProjectScanner reboundScanner = scanner.withBuildConfiguration(configuration);
			JavaProjectScanner reboundExerciseScanner = exerciseScanner.withBuildConfiguration(configuration);

			assertNotSame(creator, reboundCreator);
			assertSame(JavaCreator.class, reboundCreator.getClass());
			assertNotSame(writer, reboundWriter);
			assertSame(JavaWriter.class, reboundWriter.getClass());
			assertNotSame(scanner, reboundScanner);
			assertSame(JavaProjectScanner.class, reboundScanner.getClass());
			assertNotSame(exerciseScanner, reboundExerciseScanner);
			assertSame(JavaProgrammingExerciseProjectScanner.class, reboundExerciseScanner.getClass());
		}

		/**
		 * A subclass already bound to an equal, though distinct, configuration is kept
		 * as injected.
		 */
		@Test
		@DisplayName("Should keep a custom subclass already bound to an equal configuration")
		void keepsSubclassesBoundToAnEqualConfiguration() {
			BuildToolConfiguration equal = configurationFor(tempDir.resolve("bound-project"), "target");
			assertNotSame(configuration, equal);
			JavaCreator customCreator = new CustomJavaCreator(equal);
			JavaWriter customWriter = new CustomJavaWriter(equal);
			JavaProjectScanner customScanner = new CustomJavaProjectScanner(equal);
			JavaProgrammingExerciseProjectScanner customExerciseScanner = new CustomExerciseScanner(equal);

			assertSame(customCreator, customCreator.withBuildConfiguration(configuration));
			assertSame(customWriter, customWriter.withBuildConfiguration(configuration));
			assertSame(customScanner, customScanner.withBuildConfiguration(configuration));
			assertSame(customExerciseScanner, customExerciseScanner.withBuildConfiguration(configuration));
		}

		/** A custom subclass without any configuration is refused. */
		@Test
		@DisplayName("Should refuse a custom subclass that is not bound to any configuration")
		void refusesUnboundSubclasses() {
			assertRefusesAll(new CustomJavaCreator(), new CustomJavaWriter(), new CustomJavaProjectScanner(),
					new CustomExerciseScanner());
		}

		/** A custom subclass bound to another project root is refused. */
		@Test
		@DisplayName("Should refuse a custom subclass bound to another project root")
		void refusesSubclassesBoundToAnotherRoot() {
			BuildToolConfiguration other = configurationFor(tempDir.resolve("other-project"), "target");
			assertRefusesAll(new CustomJavaCreator(other), new CustomJavaWriter(other),
					new CustomJavaProjectScanner(other), new CustomExerciseScanner(other));
		}

		/** A custom subclass with the same root but other output roots is refused. */
		@Test
		@DisplayName("Should refuse a custom subclass bound to the same root with other output roots")
		void refusesSubclassesWithOtherOutputRoots() {
			BuildToolConfiguration other = configurationFor(tempDir.resolve("bound-project"), "build");
			assertRefusesAll(new CustomJavaCreator(other), new CustomJavaWriter(other),
					new CustomJavaProjectScanner(other), new CustomExerciseScanner(other));
		}

		/**
		 * Asserts that each collaborator refuses to be used with the discovered
		 * configuration.
		 *
		 * @param creator         the custom creator
		 * @param writer          the custom writer
		 * @param scanner         the custom scanner
		 * @param exerciseScanner the custom exercise scanner
		 */
		private void assertRefusesAll(JavaCreator creator, JavaWriter writer, JavaProjectScanner scanner,
				JavaProgrammingExerciseProjectScanner exerciseScanner) {
			assertThrows(IllegalStateException.class, () -> creator.withBuildConfiguration(configuration));
			assertThrows(IllegalStateException.class, () -> writer.withBuildConfiguration(configuration));
			assertThrows(IllegalStateException.class, () -> scanner.withBuildConfiguration(configuration));
			assertThrows(IllegalStateException.class, () -> exerciseScanner.withBuildConfiguration(configuration));
		}

		/** Every implementation refuses a null configuration. */
		@Test
		@DisplayName("Should reject a null configuration in every implementation")
		void rejectsNullConfiguration() {
			assertThrows(NullPointerException.class, () -> new JavaCreator().withBuildConfiguration(null));
			assertThrows(NullPointerException.class, () -> new JavaWriter().withBuildConfiguration(null));
			assertThrows(NullPointerException.class, () -> new JavaProjectScanner().withBuildConfiguration(null));
			assertThrows(NullPointerException.class,
					() -> new JavaProgrammingExerciseProjectScanner().withBuildConfiguration(null));
		}

		/**
		 * The director refuses an injected custom scanner that is not bound to the
		 * project it was asked to scan.
		 */
		@Test
		@DisplayName("Should make the director refuse an unbound custom scanner")
		void directorRefusesAnUnboundCustomScanner() {
			SecurityPolicyJavaDirector customDirector = new SecurityPolicyJavaDirector(mockCreator, mockWriter,
					mockExecuter, mockEssentialDataReader, new CustomJavaProjectScanner(), essentialPackagesPath,
					essentialClassesPath);
			assertThrows(IllegalStateException.class, () -> customDirector.createTestCases(null, projectPath));
		}

		/**
		 * The director uses what an overriding custom scanner returns, bound to the
		 * project it was asked to scan.
		 */
		@Test
		@DisplayName("Should make the director honour a custom scanner that binds itself")
		void directorHonoursASelfBindingCustomScanner() throws Exception {
			SecurityPolicyJavaDirector customDirector = new SecurityPolicyJavaDirector(mockCreator, mockWriter,
					mockExecuter, mockEssentialDataReader, new SelfBindingScanner(), essentialPackagesPath,
					essentialClassesPath);
			SecurityPolicy securityPolicy = SecurityPolicy.builder()
					.regardingTheSupervisedCode(supervisedCodeWithValidConfig).build();

			TestCaseAbstractFactoryAndBuilder result = customDirector.createTestCases(securityPolicy, projectPath);

			Field scannerField = TestCaseAbstractFactoryAndBuilder.class.getDeclaredField("projectScanner");
			scannerField.setAccessible(true);
			SelfBindingScanner used = assertInstanceOf(SelfBindingScanner.class, scannerField.get(result));
			assertEquals(projectPath.toRealPath(), used.boundTo().projectRoot());
		}
	}
}
