package de.tum.cit.ase.ares.api.policy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import de.tum.cit.ase.ares.api.policy.director.SecurityPolicyDirector;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;

@DisplayName("SecurityPolicyReaderAndDirector Tests")
public class SecurityPolicyReaderAndDirectorTest {

	@Mock
	private SecurityPolicyReader mockSecurityPolicyReader;
	@Mock
	private SecurityPolicyDirector mockSecurityPolicyDirector;
	@Mock
	private SecurityPolicy mockSecurityPolicy;
	@Mock
	private TestCaseAbstractFactoryAndBuilder mockFactoryAndBuilder;

	@TempDir
	Path tempDir;

	private Path securityPolicyFilePath;
	private Path projectFolderPath;

	@BeforeEach
	void setUp() throws Exception {
		MockitoAnnotations.openMocks(this);
		securityPolicyFilePath = tempDir.resolve("security-policy.yaml");
		projectFolderPath = tempDir.resolve("project");
		Files.createFile(securityPolicyFilePath);
		Files.createDirectories(projectFolderPath);
	}

	@Nested
	@DisplayName("Constructor Tests")
	class ConstructorTests {

		@Test
		@DisplayName("Should create instance with valid parameters")
		void shouldCreateInstanceWithValidParameters() {
			// Act
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath);

			// Assert
			assertNotNull(instance);
		}

		@Test
		@DisplayName("Should create instance with null parameters")
		void shouldCreateInstanceWithNullParameters() {
			// Act
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(null, null);

			// Assert
			assertNotNull(instance);
		}
	}

	@Nested
	@DisplayName("Builder Tests")
	class BuilderTests {

		@Test
		@DisplayName("Should build instance using builder pattern")
		void shouldBuildInstanceUsingBuilderPattern() {
			// Act
			SecurityPolicyReaderAndDirector instance = SecurityPolicyReaderAndDirector.builder()
					.securityPolicyFilePath(securityPolicyFilePath).projectFolderPath(projectFolderPath).build();

			// Assert
			assertNotNull(instance);
		}

		@Test
		@DisplayName("Should build instance with null values")
		void shouldBuildInstanceWithNullValues() {
			// Act
			SecurityPolicyReaderAndDirector instance = SecurityPolicyReaderAndDirector.builder()
					.securityPolicyFilePath(null).projectFolderPath(null).build();

			// Assert
			assertNotNull(instance);
		}

		@Test
		@DisplayName("Builder should return non-null builder")
		void builderShouldReturnNonNullBuilder() {
			// Act
			SecurityPolicyReaderAndDirector.Builder builder = SecurityPolicyReaderAndDirector.builder();

			// Assert
			assertNotNull(builder);
		}
	}

	@Nested
	@DisplayName("CreateTestCases Tests")
	class CreateTestCasesTests {

		@Test
		@DisplayName("Should create test cases when security policy file exists")
		void shouldCreateTestCasesWhenSecurityPolicyFileExists() {
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				// Arrange
				stubReaderAndDirectorChain(readerMock, directorMock);

				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
						projectFolderPath);

				// Act
				SecurityPolicyReaderAndDirector result = instance.createTestCases();

				// Assert
				assertNotNull(result);
				assertSame(instance, result);
				verify(mockSecurityPolicyReader).readSecurityPolicyFrom(securityPolicyFilePath);
				verify(mockSecurityPolicyDirector).createTestCases(mockSecurityPolicy, projectFolderPath, Path.of(""));
			}
		}

		@Test
		@DisplayName("Should handle null security policy file path")
		void shouldHandleNullSecurityPolicyFilePath() {
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				// Arrange
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(null))
						.thenReturn(mockSecurityPolicyDirector);
				when(mockSecurityPolicyDirector.createTestCases(null, projectFolderPath, Path.of("")))
						.thenReturn(mockFactoryAndBuilder);

				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(null, projectFolderPath);

				// Act
				SecurityPolicyReaderAndDirector result = instance.createTestCases();

				// Assert
				assertNotNull(result);
				assertSame(instance, result);
				verify(mockSecurityPolicyDirector).createTestCases(null, projectFolderPath, Path.of(""));
			}
		}

		/**
		 * Without a project folder, the policy's placeholders and the director both use
		 * the working directory, so they cannot disagree about the project root.
		 */
		@Test
		@DisplayName("Should give reader and director the working directory when no project folder is set")
		void shouldResolveNullProjectFolderPathToTheWorkingDirectoryForBoth() {
			Path workingDirectory = Path.of("").toAbsolutePath();
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock, workingDirectory);
				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
						null);

				SecurityPolicyReaderAndDirector result = instance.createTestCases();

				assertSame(instance, result);
				readerMock.verify(() -> SecurityPolicyReader.selectSecurityPolicyReader(securityPolicyFilePath,
						workingDirectory));
				verify(mockSecurityPolicyDirector).createTestCases(mockSecurityPolicy, workingDirectory, Path.of(""));
			}
		}

		/**
		 * Checks that the constructor taking only a policy path reads the policy with
		 * the working directory and passes an empty {@code withinPath} to the director.
		 */
		@Test
		@DisplayName("Should use the working directory and an empty withinPath for the single-path constructor")
		void singlePathConstructorUsesTheWorkingDirectoryAndTheEmptyWithinPath() {
			Path workingDirectory = Path.of("").toAbsolutePath();
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock, workingDirectory);
				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath);

				SecurityPolicyReaderAndDirector result = instance.createTestCases();

				assertSame(instance, result);
				readerMock.verify(() -> SecurityPolicyReader.selectSecurityPolicyReader(securityPolicyFilePath,
						workingDirectory));
				verify(mockSecurityPolicyDirector).createTestCases(mockSecurityPolicy, workingDirectory, Path.of(""));
			}
		}

		/**
		 * Checks that an empty, non-null policy path skips reading, so the director is
		 * given no policy, and that the {@code withinPath} set on the builder reaches
		 * the director unchanged.
		 */
		@Test
		@DisplayName("Should skip reading for a non-null empty policy path and forward the builder's withinPath")
		void emptyPolicyPathSkipsReadingAndBuilderForwardsWithinPath() {
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(null))
						.thenReturn(mockSecurityPolicyDirector);
				Path withinPath = Path.of("classes", "student");
				when(mockSecurityPolicyDirector.createTestCases(null, projectFolderPath, withinPath))
						.thenReturn(mockFactoryAndBuilder);

				SecurityPolicyReaderAndDirector instance = SecurityPolicyReaderAndDirector.builder()
						.securityPolicyFilePath(Path.of("")).projectFolderPath(projectFolderPath).withinPath(withinPath)
						.build();

				instance.createTestCases();

				verify(mockSecurityPolicyDirector).createTestCases(null, projectFolderPath, withinPath);
			}
		}
	}

	@Nested
	@DisplayName("WriteTestCases Tests")
	class WriteTestCasesTests {

		@Test
		@DisplayName("Should write test cases successfully")
		void shouldWriteTestCasesSuccessfully() {
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				// Arrange
				List<Path> expectedPaths = Arrays.asList(tempDir.resolve("test1.java"), tempDir.resolve("test2.java"));

				stubReaderAndDirectorChain(readerMock, directorMock);
				when(mockFactoryAndBuilder.writeTestCases(any(Path.class))).thenReturn(expectedPaths);

				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
						projectFolderPath);
				instance.createTestCases();

				Path testFolderPath = tempDir.resolve("test");

				// Act
				List<Path> result = instance.writeTestCases(testFolderPath);

				// Assert
				assertNotNull(result);
				assertEquals(expectedPaths, result);
				verify(mockFactoryAndBuilder).writeTestCases(testFolderPath);
			}
		}

		@Test
		@DisplayName("Should throw when factory not initialized (fail closed)")
		void shouldThrowExceptionWhenFactoryNotInitialized() {
			// Arrange
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath);
			Path testFolderPath = tempDir.resolve("test");

			// Act & Assert: writeTestCases must fail closed when createTestCases() was not
			// called first, rather than silently writing zero security tests.
			assertThrows(NullPointerException.class, () -> instance.writeTestCases(testFolderPath));
		}
	}

	@Nested
	@DisplayName("WriteTestCasesAndContinue Tests")
	class WriteTestCasesAndContinueTests {

		@Test
		@DisplayName("Should write test cases and continue")
		void shouldWriteTestCasesAndContinue() {
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				// Arrange
				List<Path> expectedPaths = List.of(tempDir.resolve("test1.java"));

				stubReaderAndDirectorChain(readerMock, directorMock);
				when(mockFactoryAndBuilder.writeTestCases(any(Path.class))).thenReturn(expectedPaths);

				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
						projectFolderPath);
				instance.createTestCases();

				Path testFolderPath = tempDir.resolve("test");

				// Act
				SecurityPolicyReaderAndDirector result = instance.writeTestCasesAndContinue(testFolderPath);

				// Assert
				assertNotNull(result);
				assertSame(instance, result);
				verify(mockFactoryAndBuilder).writeTestCases(testFolderPath);
			}
		}

		@Test
		@DisplayName("Should throw exception when factory not initialized")
		void shouldThrowExceptionWhenFactoryNotInitializedForContinue() {
			// Arrange
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath);
			Path testFolderPath = tempDir.resolve("test");

			// Act & Assert
			assertThrows(NullPointerException.class, () -> instance.writeTestCasesAndContinue(testFolderPath));
		}
	}

	@Nested
	@DisplayName("ExecuteTestCases Tests")
	class ExecuteTestCasesTests {

		@Test
		@DisplayName("Should execute test cases successfully")
		void shouldExecuteTestCasesSuccessfully() {
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				// Arrange
				stubReaderAndDirectorChain(readerMock, directorMock);

				SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
						projectFolderPath);
				instance.createTestCases();

				// Act
				SecurityPolicyReaderAndDirector result = instance.executeTestCases();

				// Assert
				assertNotNull(result);
				assertSame(instance, result);
				verify(mockFactoryAndBuilder).executeTestCases();
			}
		}

		@Test
		@DisplayName("Should throw exception when factory not initialized")
		void shouldThrowExceptionWhenFactoryNotInitializedForExecute() {
			// Arrange
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath);

			// Act & Assert
			assertThrows(NullPointerException.class, () -> instance.executeTestCases());
		}
	}

	/**
	 * A policy file rewritten between two reads is read afresh, an unchanged one is
	 * handed out again, and dropping the kept policy changes no result.
	 *
	 * @throws Exception if the policy cannot be written or the cache not reached
	 */
	@Test
	@DisplayName("Should read a rewritten policy file afresh and reuse an unchanged one")
	void shouldReadARewrittenPolicyFileAfresh() throws Exception {
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			Files.writeString(securityPolicyFilePath, policyNaming("TestClass1"));
			SecurityPolicy first = readThroughTheDirector();
			SecurityPolicy unchanged = readThroughTheDirector();
			Files.writeString(securityPolicyFilePath, policyNaming("TestClass2"));
			SecurityPolicy rewritten = readThroughTheDirector();

			assertSame(first, unchanged);
			assertEquals(List.of("TestClass2"),
					rewritten.regardingTheSupervisedCode().theFollowingClassesAreTestClasses());

			readPolicies().clear();
			SecurityPolicy reread = readThroughTheDirector();
			assertNotSame(rewritten, reread);
			assertEquals(rewritten, reread);
		}
	}

	/**
	 * A system property a placeholder expands to is part of what a kept policy
	 * depends on, so a changed value is read afresh.
	 *
	 * @throws Exception if the policy cannot be written
	 */
	@Test
	@DisplayName("Should read a policy afresh when a placeholder's property changed")
	void shouldReadAPolicyAfreshWhenAPlaceholderChanged() throws Exception {
		String userHome = System.getProperty("user.home");
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			Files.writeString(securityPolicyFilePath, policyNaming("${user.home}"));
			System.setProperty("user.home", "FirstHome");
			SecurityPolicy first = readThroughTheDirector();
			System.setProperty("user.home", "SecondHome");
			SecurityPolicy second = readThroughTheDirector();

			assertEquals(List.of("FirstHome"), first.regardingTheSupervisedCode().theFollowingClassesAreTestClasses());
			assertEquals(List.of("SecondHome"),
					second.regardingTheSupervisedCode().theFollowingClassesAreTestClasses());
		} finally {
			System.setProperty("user.home", userHome);
		}
	}

	/**
	 * Created test cases apply again only while the policy file holds the content
	 * they were read from and the factory reports its own input unchanged; arming
	 * again is left to the factory.
	 *
	 * @throws Exception if the policy cannot be written
	 */
	@Test
	@DisplayName("Should reuse test cases only while the policy and the factory's input are unchanged")
	void shouldReuseTestCasesOnlyWhileTheirInputIsUnchanged() throws Exception {
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			Files.writeString(securityPolicyFilePath, policyNaming("ReuseTest"));
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath).createTestCases();
			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(true);
			assertTrue(instance.analysisStillApplies());

			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(false);
			assertFalse(instance.analysisStillApplies());

			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(true);
			Files.writeString(securityPolicyFilePath, policyNaming("ReuseTestChanged"));
			assertFalse(instance.analysisStillApplies());

			instance.rearmTestCases();
			verify(mockFactoryAndBuilder).rearmTestCases();
		}
	}

	/**
	 * A later creation that does not finish leaves nothing to reuse: neither when
	 * reading its policy fails and the file then holds the earlier content again,
	 * nor when its policy was read but creating its test cases failed.
	 *
	 * @throws Exception if the policy cannot be written
	 */
	@Test
	@DisplayName("Should not reuse test cases once a later creation on the same instance failed")
	void shouldNotReuseTestCasesOnceALaterCreationFailed() throws Exception {
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			Files.writeString(securityPolicyFilePath, policyNaming("FirstCreation"));
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(securityPolicyFilePath,
					projectFolderPath).createTestCases();
			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(true);
			assertTrue(instance.analysisStillApplies());

			Files.writeString(securityPolicyFilePath, "not: [a policy");
			assertThrows(RuntimeException.class, instance::createTestCases);
			Files.writeString(securityPolicyFilePath, policyNaming("FirstCreation"));
			assertFalse(instance.analysisStillApplies());

			instance.createTestCases();
			assertTrue(instance.analysisStillApplies());
			Files.writeString(securityPolicyFilePath, policyNaming("SecondCreation"));
			when(mockSecurityPolicyDirector.createTestCases(any(), eq(projectFolderPath), eq(Path.of(""))))
					.thenThrow(new SecurityException("creating the test cases failed"));
			assertThrows(SecurityException.class, instance::createTestCases);
			assertFalse(instance.analysisStillApplies());
		}
	}

	/** Test cases created without a policy file are never reused. */
	@Test
	@DisplayName("Should never reuse test cases created without a policy file")
	void shouldNeverReuseTestCasesWithoutAPolicyFile() {
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(null))
					.thenReturn(mockSecurityPolicyDirector);
			when(mockSecurityPolicyDirector.createTestCases(null, projectFolderPath, Path.of("")))
					.thenReturn(mockFactoryAndBuilder);
			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(true);
			assertFalse(new SecurityPolicyReaderAndDirector(null, projectFolderPath).createTestCases()
					.analysisStillApplies());
		}
	}

	/**
	 * Lets the director accept any policy for the project folder set up before each
	 * test.
	 *
	 * @param directorMock the static mock of the director selection
	 */
	private void stubDirectorForAnyPolicy(MockedStatic<SecurityPolicyDirector> directorMock) {
		directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(any()))
				.thenReturn(mockSecurityPolicyDirector);
		when(mockSecurityPolicyDirector.createTestCases(any(), eq(projectFolderPath), eq(Path.of(""))))
				.thenReturn(mockFactoryAndBuilder);
	}

	/**
	 * Creates test cases from the policy file with the real reader and returns the
	 * policy the director was given.
	 *
	 * @return the policy read
	 */
	private SecurityPolicy readThroughTheDirector() {
		new SecurityPolicyReaderAndDirector(securityPolicyFilePath, projectFolderPath).createTestCases();
		ArgumentCaptor<SecurityPolicy> policy = ArgumentCaptor.forClass(SecurityPolicy.class);
		verify(mockSecurityPolicyDirector, atLeastOnce()).createTestCases(policy.capture(), eq(projectFolderPath),
				eq(Path.of("")));
		return policy.getValue();
	}

	/**
	 * Returns the kept policies.
	 *
	 * @return the cache
	 * @throws ReflectiveOperationException if the field cannot be read
	 */
	private static java.util.Map<?, ?> readPolicies() throws ReflectiveOperationException {
		java.lang.reflect.Field cache = SecurityPolicyReaderAndDirector.class.getDeclaredField("READ_POLICIES");
		cache.setAccessible(true);
		return (java.util.Map<?, ?>) cache.get(null);
	}

	/**
	 * Builds a minimal policy naming one test class.
	 *
	 * @param testClass the test class's name
	 * @return the policy's text
	 */
	private static String policyNaming(String testClass) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: "com.example"
				  theMainClassInsideThisPackageIs: "Main"
				  theFollowingClassesAreTestClasses: ["%s"]
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""".formatted(testClass);
	}

	/**
	 * Stubs the reader and the director for the project folder set up before each
	 * test, with the director stubbed for an empty {@code withinPath}.
	 */
	private void stubReaderAndDirectorChain(MockedStatic<SecurityPolicyReader> readerMock,
			MockedStatic<SecurityPolicyDirector> directorMock) {
		stubReaderAndDirectorChain(readerMock, directorMock, projectFolderPath);
	}

	/**
	 * Stubs the reader and the director for the given project folder, with the
	 * director stubbed for an empty {@code withinPath}.
	 */
	private void stubReaderAndDirectorChain(MockedStatic<SecurityPolicyReader> readerMock,
			MockedStatic<SecurityPolicyDirector> directorMock, Path projectFolder) {
		readerMock.when(() -> SecurityPolicyReader.selectSecurityPolicyReader(securityPolicyFilePath, projectFolder))
				.thenReturn(mockSecurityPolicyReader);
		when(mockSecurityPolicyReader.readSecurityPolicyFrom(securityPolicyFilePath)).thenReturn(mockSecurityPolicy);
		directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(mockSecurityPolicy))
				.thenReturn(mockSecurityPolicyDirector);
		when(mockSecurityPolicyDirector.createTestCases(mockSecurityPolicy, projectFolder, Path.of("")))
				.thenReturn(mockFactoryAndBuilder);
	}
}
