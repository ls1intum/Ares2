package de.tum.cit.ase.ares.api.policy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import de.tum.cit.ase.ares.api.policy.director.SecurityPolicyDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.securitytest.TestCaseAbstractFactoryAndBuilder;
import de.tum.cit.ase.ares.api.util.YamlPlaceholderResolver;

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

		/**
		 * The policy file read is protected from change under its real path, with its
		 * links resolved.
		 */
		@Test
		@DisplayName("Should protect the real path of the policy file it read")
		void shouldProtectTheRealPathOfThePolicyFile() throws Exception {
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock);

				new SecurityPolicyReaderAndDirector(securityPolicyFilePath, projectFolderPath).createTestCases();

				verify(mockFactoryAndBuilder).protectFromChange(PolicyFileWay.pathsOnTheWayTo(securityPolicyFilePath));
			}
		}

		/**
		 * The policy files of the other tests of the run are protected too, after the
		 * policy file read.
		 */
		@Test
		@DisplayName("Should also protect the policy files of the other tests")
		void shouldAlsoProtectThePolicyFilesOfTheOtherTests() throws Exception {
			Path other = Files.writeString(tempDir.resolve("other-policy.yaml"), "other");
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock);
				readerMock.when(() -> SecurityPolicyReader.selectSecurityPolicyReader(other, projectFolderPath))
						.thenReturn(mockSecurityPolicyReader);

				SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(securityPolicyFilePath)
						.projectFolderPath(projectFolderPath).otherPolicyFilePaths(testClasses -> List.of(other))
						.build().createTestCases();

				List<Path> expected = new java.util.ArrayList<>(PolicyFileWay.pathsOnTheWayTo(securityPolicyFilePath));
				PolicyFileWay.pathsOnTheWayTo(other).stream().filter(path -> !expected.contains(path))
						.forEach(expected::add);
				verify(mockFactoryAndBuilder).protectFromChange(expected);
			}
		}

		/**
		 * Every policy file the reader composed the policy from, parents included, is
		 * protected under its real path, the policy file and the way to it first.
		 */
		@Test
		@DisplayName("Should protect every file of the parent chain")
		void shouldProtectEveryFileOfTheParentChain() throws Exception {
			Path parent = Files.createFile(tempDir.resolve("parent.yaml"));
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock);
				when(mockSecurityPolicyReader.readComposedSecurityPolicyFrom(securityPolicyFilePath, List.of()))
						.thenReturn(new ComposedSecurityPolicy(mockSecurityPolicy,
								List.of(securityPolicyFilePath.toRealPath(), parent.toRealPath())));

				new SecurityPolicyReaderAndDirector(securityPolicyFilePath, projectFolderPath).createTestCases();

				List<Path> expected = new ArrayList<>(PolicyFileWay.pathsOnTheWayTo(securityPolicyFilePath));
				expected.add(parent.toRealPath());
				verify(mockFactoryAndBuilder).protectFromChange(expected);
			}
		}

		/**
		 * The parents of this test's policy and of another test's policy are protected
		 * together with the links their names pass, even a parent that does not exist
		 * yet. A policy that cannot be read ends its own chain only.
		 */
		@Test
		@DisplayName("Should protect the way to every parent, also for the policies of the other tests")
		void shouldProtectTheWayToEveryParent() throws Exception {
			String head = "thisPolicyFileCompliesToThePolicyVersion: 1\n";
			Path folder = tempDir.toRealPath();
			Path parent = Files.writeString(folder.resolve("parent.yaml"), head);
			Path link = Files.createSymbolicLink(folder.resolve("link.yaml"), parent);
			Files.writeString(securityPolicyFilePath, head + "extendsThePolicyFile: link.yaml\n");
			Path other = Files.writeString(folder.resolve("other.yaml"), head + "extendsThePolicyFile: middle.yaml\n");
			Path middle = Files.writeString(folder.resolve("middle.yaml"), head + "extendsThePolicyFile: later.yaml\n");
			Path broken = Files.writeString(folder.resolve("broken.yaml"), "extendsThePolicyFile: [");
			Path unknown = Files.writeString(folder.resolve("policy.txt"), "extendsThePolicyFile: parent.yaml");
			Path loop = Files.writeString(folder.resolve("loop.yaml"), "extendsThePolicyFile: loop.yaml");
			Path own = folder.resolve(securityPolicyFilePath.getFileName());
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(any()))
						.thenReturn(mockSecurityPolicyDirector);
				when(mockSecurityPolicyDirector.createTestCases(any(), any(), any())).thenReturn(mockFactoryAndBuilder);

				SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(null)
						.projectFolderPath(projectFolderPath)
						.otherPolicyFilePaths(testClasses -> List.of(own, other, broken, unknown, loop)).build()
						.createTestCases();

				verify(mockFactoryAndBuilder).protectFromChange(
						List.of(own, parent, link, other, middle, folder.resolve("later.yaml"), broken, unknown, loop));
			}
		}

		/**
		 * The parent of another test's policy is found also where the name of the field
		 * is written with an escaped letter, as the loading of that policy finds it.
		 * The link its name passes is protected too.
		 *
		 * @param field how the field is written
		 */
		@ParameterizedTest
		@ValueSource(strings = { "extendsThePolicyFile", "\"extends\\u0054hePolicyFile\"",
				"\"extends\\x54hePolicyFile\"" })
		@DisplayName("Should find the parent of another policy in every spelling of the field")
		void shouldFindTheParentInEverySpellingOfTheField(String field) throws Exception {
			String policy = Files.readString(Path.of("src/main/resources/ExampleConfiguration.yaml"));
			Path folder = tempDir.toRealPath();
			Path parent = Files.writeString(folder.resolve("parent.yaml"), policy);
			Path link = Files.createSymbolicLink(folder.resolve("link.yaml"), parent);
			Path other = Files.writeString(folder.resolve("other.yaml"), policy + "\n" + field + ": link.yaml\n");

			assertEquals(List.of(other, parent), SecurityPolicyReader.selectSecurityPolicyReader(other, folder)
					.readComposedSecurityPolicyFrom(other, List.of()).policyFiles());
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(any()))
						.thenReturn(mockSecurityPolicyDirector);
				when(mockSecurityPolicyDirector.createTestCases(any(), any(), any())).thenReturn(mockFactoryAndBuilder);

				SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(null)
						.projectFolderPath(projectFolderPath).otherPolicyFilePaths(testClasses -> List.of(other))
						.build().createTestCases();

				verify(mockFactoryAndBuilder).protectFromChange(List.of(other, parent, link));
			}
		}

		/**
		 * A policy of another test that lies behind a loop of links refuses the run
		 * without naming its path or a cause, as that test may be hidden.
		 */
		@Test
		@DisplayName("Should refuse an unreachable policy file of another test without naming it")
		void shouldRefuseAnUnreachablePolicyOfAnotherTestWithoutNamingIt() throws Exception {
			Path loop = Files.createSymbolicLink(tempDir.resolve("loop"), tempDir.resolve("loop"));
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(any()))
						.thenReturn(mockSecurityPolicyDirector);
				when(mockSecurityPolicyDirector.createTestCases(any(), any(), any())).thenReturn(mockFactoryAndBuilder);
				SecurityPolicyReaderAndDirector director = SecurityPolicyReaderAndDirector.builder()
						.securityPolicyFilePath(null).projectFolderPath(projectFolderPath)
						.otherPolicyFilePaths(testClasses -> List.of(loop.resolve("secret.yaml"))).build();

				SecurityException refusal = assertThrows(SecurityException.class, director::createTestCases);

				assertEquals(de.tum.cit.ase.ares.api.localization.Messages.localized("security.policy.run.unreadable"),
						refusal.getMessage());
				assertNull(refusal.getCause());
			}
		}

		/** The presets of the test's annotation reach the reader. */
		@Test
		@DisplayName("Should pass the annotation presets to the reader")
		void shouldPassTheAnnotationPresetsToTheReader() {
			List<SecurityPolicyPreset> presets = List.of(SecurityPolicyPreset.SWING);
			try (MockedStatic<SecurityPolicyReader> readerMock = mockStatic(SecurityPolicyReader.class);
					MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				stubReaderAndDirectorChain(readerMock, directorMock);
				when(mockSecurityPolicyReader.readComposedSecurityPolicyFrom(securityPolicyFilePath, presets))
						.thenReturn(new ComposedSecurityPolicy(mockSecurityPolicy, List.of(securityPolicyFilePath)));

				SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(securityPolicyFilePath)
						.projectFolderPath(projectFolderPath).annotationPresets(presets).build().createTestCases();

				verify(mockSecurityPolicyReader).readComposedSecurityPolicyFrom(securityPolicyFilePath, presets);
			}
		}

		/** Presets cannot stand without a policy file naming the supervised code. */
		@Test
		@DisplayName("Should refuse annotation presets without a policy file")
		void shouldRefuseAnnotationPresetsWithoutAPolicyFile() {
			List<SecurityPolicyPreset> presets = List.of(SecurityPolicyPreset.SWING);

			SecurityException refusal = assertThrows(SecurityException.class,
					() -> new SecurityPolicyReaderAndDirector(null, projectFolderPath, Path.of(""), presets));

			assertEquals(de.tum.cit.ase.ares.api.localization.Messages
					.localized("security.policy.annotation.presets.without.file", presets), refusal.getMessage());
		}

		/** A policy file whose real location cannot be found stops the run. */
		@Test
		@DisplayName("Should refuse a policy file it cannot resolve")
		void shouldRefuseAPolicyFileItCannotResolve() {
			Path missing = tempDir.resolve("missing.yaml");
			SecurityPolicyReaderAndDirector instance = new SecurityPolicyReaderAndDirector(missing, projectFolderPath);

			SecurityException refusal = assertThrows(SecurityException.class, instance::createTestCases);

			assertEquals(de.tum.cit.ase.ares.api.localization.Messages
					.localized("security.policy.reader.path.unresolvable", missing), refusal.getMessage());
		}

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
				verify(mockSecurityPolicyReader).readComposedSecurityPolicyFrom(securityPolicyFilePath, List.of());
				verify(mockSecurityPolicyDirector).createTestCases(mockSecurityPolicy, projectFolderPath, Path.of(""));
			}
		}

		/**
		 * The test classes a build plugin found reach the director's overload that
		 * exempts them, so they are trusted like the ones a policy lists.
		 */
		@Test
		@DisplayName("Should hand the test classes the build plugin found to the director")
		void shouldHandTheFoundTestClassesToTheDirector() {
			try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
				List<String> found = List.of("example.FoundTest");
				directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(null))
						.thenReturn(mockSecurityPolicyDirector);
				when(mockSecurityPolicyDirector.createTestCases(null, projectFolderPath, Path.of(""), found))
						.thenReturn(mockFactoryAndBuilder);

				SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(null)
						.projectFolderPath(projectFolderPath).additionalTestClasses(found).build().createTestCases();

				verify(mockSecurityPolicyDirector).createTestCases(null, projectFolderPath, Path.of(""), found);
				verify(mockSecurityPolicyDirector, never()).createTestCases(null, projectFolderPath, Path.of(""));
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
				verify(mockFactoryAndBuilder).protectFromChange(List.of());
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
	 * A setting a placeholder expands to keeps the value from its first use, so
	 * code that changes it later changes no policy, neither one read again nor one
	 * read for the first time.
	 *
	 * @throws Exception if the policy cannot be written
	 */
	@Test
	@DisplayName("Should keep a placeholder's value when its property changed")
	void shouldKeepThePlaceholderValueWhenItsPropertyChanged() throws Exception {
		String userHome = System.getProperty("user.home");
		String expected = YamlPlaceholderResolver.expand("${user.home}");
		String policy = policyNaming("PersonTest").replace("regardingFileSystemInteractions: []", """
				regardingFileSystemInteractions:
				      - onThisPathAndAllPathsBelow: "${user.home}"
				        readAllFiles: true
				        overwriteAllFiles: false
				        createAllFiles: false
				        executeAllFiles: false
				        deleteAllFiles: false""");
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			for (String content : List.of(policy, policy, policy + "\n")) {
				System.setProperty("user.home", "ChangedHome" + content.length());
				Files.writeString(securityPolicyFilePath, content);
				assertEquals(expected,
						readThroughTheDirector().regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
								.regardingFileSystemInteractions().get(0).onThisPathAndAllPathsBelow());
			}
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

	/**
	 * A changed parent file ends the reuse although the policy file itself is
	 * unchanged, and so does another policy file of the run to protect.
	 *
	 * @throws Exception if a policy cannot be written
	 */
	@Test
	@DisplayName("Should not reuse test cases once a parent or another policy file of the run changed")
	void shouldNotReuseTestCasesOnceAParentOrAnotherPolicyFileChanged() throws Exception {
		Path folder = securityPolicyFilePath.toAbsolutePath().getParent();
		Path parent = folder.resolve("ParentPolicy.yaml");
		Path otherPolicy = folder.resolve("OtherPolicy.yaml");
		java.util.List<Path> others = new java.util.ArrayList<>();
		try (MockedStatic<SecurityPolicyDirector> directorMock = mockStatic(SecurityPolicyDirector.class)) {
			stubDirectorForAnyPolicy(directorMock);
			Files.writeString(parent, policyNaming("ParentTest").replace("Version: 1", "Version: 2"));
			Files.writeString(otherPolicy, policyNaming("OtherTest"));
			Files.writeString(securityPolicyFilePath, policyNaming("ChildTest").replace("Version: 1", "Version: 2")
					+ "extendsThePolicyFile: \"ParentPolicy.yaml\"\n");
			SecurityPolicyReaderAndDirector instance = SecurityPolicyReaderAndDirector.builder()
					.securityPolicyFilePath(securityPolicyFilePath).projectFolderPath(projectFolderPath)
					.withinPath(Path.of("")).otherPolicyFilePaths(testClasses -> others).build().createTestCases();
			when(mockFactoryAndBuilder.analysisStillApplies()).thenReturn(true);
			assertTrue(instance.analysisStillApplies());

			others.add(otherPolicy);
			assertFalse(instance.analysisStillApplies());
			others.clear();
			assertTrue(instance.analysisStillApplies());

			Files.writeString(parent, policyNaming("ChangedParentTest").replace("Version: 1", "Version: 2"));
			assertFalse(instance.analysisStillApplies());
		} finally {
			Files.deleteIfExists(parent);
			Files.deleteIfExists(otherPolicy);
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
		java.lang.reflect.Field cache = de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReader.class
				.getDeclaredField("READ_POLICIES");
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
		when(mockSecurityPolicyReader.readComposedSecurityPolicyFrom(securityPolicyFilePath, List.of()))
				.thenReturn(new ComposedSecurityPolicy(mockSecurityPolicy, List.of(securityPolicyFilePath)));
		directorMock.when(() -> SecurityPolicyDirector.selectSecurityPolicyDirector(mockSecurityPolicy))
				.thenReturn(mockSecurityPolicyDirector);
		when(mockSecurityPolicyDirector.createTestCases(mockSecurityPolicy, projectFolder, Path.of("")))
				.thenReturn(mockFactoryAndBuilder);
	}
}
