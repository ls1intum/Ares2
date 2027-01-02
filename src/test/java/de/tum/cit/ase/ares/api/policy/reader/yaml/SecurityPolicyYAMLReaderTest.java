package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.scanner.ScannerException;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.io.ContentReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.InputOutputManagerKind;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ThreadPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicySchemaValidator;
import de.tum.cit.ase.ares.api.util.FileTools;

@DisplayName("SecurityPolicyYAMLReader Tests")
public class SecurityPolicyYAMLReaderTest {

	private SecurityPolicyYAMLReader reader;
	private YAMLMapper yamlMapper;

	@BeforeEach
	void setUp() {
		yamlMapper = new YAMLMapper();
		reader = new SecurityPolicyYAMLReader(yamlMapper);
	}

	/**
	 * A reader with a mapper of the caller's reads a file afresh every time, since
	 * that mapper may bind it differently, while the reader Ares selects reads a
	 * file once per project folder and keeps that reading when the file changes.
	 *
	 * @param tempDir a folder for the policy file
	 * @throws IOException if the file cannot be written
	 */
	@Test
	@DisplayName("Should reuse a read policy only with the reader's own mapper")
	void shouldReuseAReadPolicyOnlyWithItsOwnMapper(@TempDir Path tempDir) throws IOException {
		Path policyFile = tempDir.resolve("security-policy.yaml");
		Files.writeString(policyFile, """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: "com.example"
				  theMainClassInsideThisPackageIs: "Main"
				  theFollowingClassesAreTestClasses: ["ReadOnce"]
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""");
		SecurityPolicyYAMLReader reusing = SecurityPolicyYAMLReader.reusingReadPolicies(tempDir);

		SecurityPolicy first = reusing.readSecurityPolicyFrom(policyFile);
		assertSame(first, SecurityPolicyYAMLReader.reusingReadPolicies(tempDir).readSecurityPolicyFrom(policyFile));
		SecurityPolicy ownMapper = reader.readSecurityPolicyFrom(policyFile);
		assertNotSame(ownMapper, reader.readSecurityPolicyFrom(policyFile));
		assertEquals(first, ownMapper);

		assertNotSame(first, SecurityPolicyYAMLReader.reusingReadPolicies(tempDir.resolve("other"))
				.readSecurityPolicyFrom(policyFile));

		Files.writeString(policyFile, "not: a policy");
		assertSame(first, reusing.readSecurityPolicyFrom(policyFile));
		assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(policyFile));
	}

	/**
	 * A refused policy file is not remembered: the refusal names the file, and the
	 * file is read once it is right.
	 *
	 * @param tempDir a folder for the policy file
	 * @throws IOException if the file cannot be written
	 */
	@Test
	@DisplayName("Should not remember a refused policy file")
	void shouldNotRememberARefusedPolicyFile(@TempDir Path tempDir) throws IOException {
		Path policyFile = Files.writeString(tempDir.resolve("security-policy.yaml"), "not: a policy");
		SecurityPolicyYAMLReader reusing = SecurityPolicyYAMLReader.reusingReadPolicies(tempDir);

		SecurityException refused = assertThrows(SecurityException.class,
				() -> reusing.readSecurityPolicyFrom(policyFile));
		assertTrue(refused.getMessage().contains(policyFile.toRealPath().toString()), refused.getMessage());

		Files.copy(Path.of("src/main/resources/ExampleConfiguration.yaml"), policyFile,
				java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		assertNotNull(reusing.readSecurityPolicyFrom(policyFile));
	}

	/**
	 * Which parent a file names is read once, also that it names none, while a
	 * reader with the caller's mapper reads it every time. A file that cannot be
	 * read names no parent and is not remembered.
	 *
	 * @param tempDir a folder for the policy files
	 * @throws IOException if a file cannot be written
	 */
	@Test
	@DisplayName("Should read the named parent of a policy file once")
	void shouldReadTheNamedParentOnce(@TempDir Path tempDir) throws IOException {
		Path folder = tempDir.toRealPath();
		Path child = Files.writeString(folder.resolve("child.yaml"), "extendsThePolicyFile: first.yaml");
		Path alone = Files.writeString(folder.resolve("alone.yaml"), "name: alone");
		Path broken = Files.writeString(folder.resolve("broken.yaml"), "extendsThePolicyFile: [");
		SecurityPolicyYAMLReader reusing = SecurityPolicyYAMLReader.reusingReadPolicies(folder);
		assertEquals(List.of(folder.resolve("first.yaml")), reusing.parentFilesNamedBy(child));
		assertEquals(List.of(), reusing.parentFilesNamedBy(alone));
		assertEquals(List.of(), reusing.parentFilesNamedBy(broken));

		for (Path file : List.of(child, alone, broken)) {
			Files.writeString(file, "extendsThePolicyFile: second.yaml");
		}

		assertEquals(List.of(folder.resolve("first.yaml")), reusing.parentFilesNamedBy(child));
		assertEquals(List.of(), reusing.parentFilesNamedBy(alone));
		assertEquals(List.of(folder.resolve("second.yaml")), reusing.parentFilesNamedBy(broken));
		assertEquals(List.of(folder.resolve("second.yaml")), reader.parentFilesNamedBy(child));
	}

	@Nested
	@DisplayName("Constructor Tests")
	class ConstructorTests {

		@Test
		@DisplayName("Should create instance with valid YAMLMapper")
		void shouldCreateInstanceWithValidYAMLMapper() {
			// Act
			SecurityPolicyYAMLReader testReader = new SecurityPolicyYAMLReader(yamlMapper);

			// Assert
			assertNotNull(testReader);
		}

		@Test
		@DisplayName("Should throw NullPointerException when YAMLMapper is null")
		void shouldThrowNullPointerExceptionWhenYAMLMapperIsNull() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> new SecurityPolicyYAMLReader(null));
		}
	}

	@Nested
	@DisplayName("Builder Tests")
	class BuilderTests {

		@Test
		@DisplayName("Should create builder instance")
		void shouldCreateBuilderInstance() {
			// Act
			SecurityPolicyYAMLReader.Builder builder = SecurityPolicyYAMLReader.yamlBuilder();

			// Assert
			assertNotNull(builder);
		}

		@Test
		@DisplayName("Should build instance with valid YAMLMapper")
		void shouldBuildInstanceWithValidYAMLMapper() {
			// Act
			SecurityPolicyYAMLReader testReader = SecurityPolicyYAMLReader.yamlBuilder().yamlMapper(yamlMapper).build();

			// Assert
			assertNotNull(testReader);
		}

		@Test
		@DisplayName("Should throw NullPointerException when building without YAMLMapper")
		void shouldThrowNullPointerExceptionWhenBuildingWithoutYAMLMapper() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> SecurityPolicyYAMLReader.yamlBuilder().build());
		}

		@Test
		@DisplayName("Should throw NullPointerException when setting null YAMLMapper")
		void shouldThrowNullPointerExceptionWhenSettingNullYAMLMapper() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> SecurityPolicyYAMLReader.yamlBuilder().yamlMapper(null));
		}

		@Test
		@DisplayName("Should allow method chaining")
		void shouldAllowMethodChaining() {
			// Act
			SecurityPolicyYAMLReader testReader = SecurityPolicyYAMLReader.yamlBuilder().yamlMapper(yamlMapper).build();

			// Assert
			assertNotNull(testReader);
		}
	}

	@Nested
	@DisplayName("readSecurityPolicyFrom() Tests")
	class ReadSecurityPolicyFromTests {

		/**
		 * Checked-in policies that are broken on purpose, so that a test can show the
		 * refusal Ares gives for them.
		 */
		private static final Set<String> DELIBERATELY_BROKEN_POLICIES = Set
				.of("PolicyFailureMessageShapeMisspelledField.yaml", "PolicyUnknownPreset.yaml");

		@Test
		void shouldReadEveryCheckedInSecurityPolicy() throws IOException {
			Path examplePolicy = Path.of("src/main/resources/ExampleConfiguration.yaml");
			Path testPolicies = Path.of("src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies");
			try (Stream<Path> files = Stream.concat(Stream.of(examplePolicy), Files.walk(testPolicies))) {
				files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".yaml"))
						.filter(path -> !DELIBERATELY_BROKEN_POLICIES.contains(path.getFileName().toString()))
						.forEach(path -> assertDoesNotThrow(() -> reader.readSecurityPolicyFrom(path), path::toString));
			}
		}

		@Test
		@DisplayName("Should throw NullPointerException when path is null")
		void shouldThrowNullPointerExceptionWhenPathIsNull() {
			// Act & Assert
			assertThrows(NullPointerException.class, () -> reader.readSecurityPolicyFrom(null));
		}

		@Test
		@DisplayName("Should throw SecurityException when file does not exist")
		void shouldThrowSecurityExceptionWhenFileDoesNotExist(@TempDir Path tempDir) {
			Path nonExistentPath = tempDir.resolve("guaranteed-absent-policy.yaml");
			assertFalse(Files.exists(nonExistentPath));
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(nonExistentPath));
		}

		@Test
		@DisplayName("Should read valid security policy from YAML file")
		void shouldReadValidSecurityPolicyFromYAMLFile(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path policyFile = tempDir.resolve("security-policy.yaml");
			String yamlContent = """
					thisPolicyFileCompliesToThePolicyVersion: 1
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
					  theSupervisedCodeUsesTheFollowingPackage: "com.example"
					  theMainClassInsideThisPackageIs: "Main"
					  theFollowingClassesAreTestClasses: ["TestClass1", "TestClass2"]
					  theFollowingResourceAccessesArePermitted:
					    regardingFileSystemInteractions: []
					    regardingNetworkConnections: []
					    regardingCommandExecutions: []
					    regardingThreadCreations: []
					    regardingPackageImports: []
					    regardingTimeouts: []
					""";
			Files.writeString(policyFile, yamlContent);

			// Act
			SecurityPolicy policy = reader.readSecurityPolicyFrom(policyFile);

			// Assert
			assertNotNull(policy);
			assertNotNull(policy.regardingTheSupervisedCode());
			assertEquals(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
					policy.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed());
			assertEquals("com.example", policy.regardingTheSupervisedCode().theSupervisedCodeUsesTheFollowingPackage());
			assertEquals("Main", policy.regardingTheSupervisedCode().theMainClassInsideThisPackageIs());
			assertEquals(List.of("TestClass1", "TestClass2"),
					policy.regardingTheSupervisedCode().theFollowingClassesAreTestClasses());
		}

		@Test
		@DisplayName("Should read minimal security policy from YAML file")
		void shouldReadMinimalSecurityPolicyFromYAMLFile(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path policyFile = tempDir.resolve("minimal-policy.yaml");
			String yamlContent = """
					thisPolicyFileCompliesToThePolicyVersion: 1
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
					  theFollowingClassesAreTestClasses: []
					  theFollowingResourceAccessesArePermitted:
					    regardingFileSystemInteractions: []
					    regardingNetworkConnections: []
					    regardingCommandExecutions: []
					    regardingThreadCreations: []
					    regardingPackageImports: []
					    regardingTimeouts: []
					""";
			Files.writeString(policyFile, yamlContent);

			// Act
			SecurityPolicy policy = reader.readSecurityPolicyFrom(policyFile);

			// Assert
			assertNotNull(policy);
			assertNotNull(policy.regardingTheSupervisedCode());
			assertEquals(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
					policy.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed());
		}

		@Test
		@DisplayName("Should throw SecurityException when YAML is malformed")
		void shouldThrowSecurityExceptionWhenYAMLIsMalformed(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path malformedFile = tempDir.resolve("malformed.yaml");
			String malformedYaml = "regardingTheSupervisedCode: [unterminated\n";
			Files.writeString(malformedFile, malformedYaml);

			// Act & Assert
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(malformedFile));
		}

		@Test
		@DisplayName("Should throw SecurityException when YAML has invalid structure")
		void shouldThrowSecurityExceptionWhenYAMLHasInvalidStructure(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path invalidFile = tempDir.resolve("invalid-structure.yaml");
			String invalidYaml = """
					# This YAML structure doesn't match SecurityPolicy
					wrongField: "value"
					anotherWrongField: 123
					""";
			Files.writeString(invalidFile, invalidYaml);

			// Act & Assert
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(invalidFile));
		}

		/**
		 * A policy in UTF-16 is refused when it is read, so no test runs under it and
		 * the parent it names needs no protection.
		 */
		@Test
		@DisplayName("Should refuse a policy file in UTF-16")
		void shouldRefuseAPolicyFileInUtf16(@TempDir Path tempDir) throws IOException {
			Path policy = Files.writeString(tempDir.resolve("utf16.yaml"),
					Files.readString(Path.of("src/main/resources/ExampleConfiguration.yaml"))
							+ "\nextendsThePolicyFile: parent.yaml\n",
					StandardCharsets.UTF_16);
			SecurityPolicyYAMLReader reader = new SecurityPolicyYAMLReader(new YAMLMapper());

			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(policy));
			assertEquals(List.of(), reader.parentFilesNamedBy(policy));
		}

		@Test
		@DisplayName("Should throw SecurityException when file is not readable")
		void shouldThrowSecurityExceptionWhenFileIsNotReadable(@TempDir Path tempDir) throws IOException {
			Path unreadableFile = tempDir.resolve("unreadable.yaml");
			Files.writeString(unreadableFile, minimalPolicy());
			try {
				Files.setPosixFilePermissions(unreadableFile, EnumSet.noneOf(PosixFilePermission.class));
				org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(unreadableFile),
						"The platform or current user cannot enforce an unreadable fixture");
				SecurityException failure = assertThrows(SecurityException.class,
						() -> reader.readSecurityPolicyFrom(unreadableFile));
				assertNotNull(failure.getCause());
			} catch (UnsupportedOperationException exception) {
				org.junit.jupiter.api.Assumptions.abort("POSIX permissions are unavailable");
			} finally {
				try {
					Files.setPosixFilePermissions(unreadableFile,
							EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
				} catch (UnsupportedOperationException ignored) {
					unreadableFile.toFile().setReadable(true);
				}
			}
		}

		@Test
		void literalNullRootUsesTheDocumentedSecurityException(@TempDir Path tempDir) throws IOException {
			Path nullPolicy = tempDir.resolve("null.yaml");
			Files.writeString(nullPolicy, "null\n");
			SecurityException failure = assertThrows(SecurityException.class,
					() -> reader.readSecurityPolicyFrom(nullPolicy));
			assertTrue(failure.getMessage().contains(nullPolicy.toRealPath().toString()));
			assertNotNull(failure.getCause());
		}

		@Test
		@DisplayName("Should handle different programming language configurations")
		void shouldHandleDifferentProgrammingLanguageConfigurations(@TempDir Path tempDir) throws IOException {
			for (ProgrammingLanguageConfiguration config : ProgrammingLanguageConfiguration.values()) {
				// Arrange
				Path policyFile = tempDir.resolve("policy-" + config.name() + ".yaml");
				String yamlContent = String.format("""
						thisPolicyFileCompliesToThePolicyVersion: 1
						regardingTheSupervisedCode:
						  theFollowingProgrammingLanguageConfigurationIsUsed: %s
						  theFollowingClassesAreTestClasses: []
						  theFollowingResourceAccessesArePermitted:
						    regardingFileSystemInteractions: []
						    regardingNetworkConnections: []
						    regardingCommandExecutions: []
						    regardingThreadCreations: []
						    regardingPackageImports: []
						    regardingTimeouts: []
						""", config.name());
				Files.writeString(policyFile, yamlContent);

				// Act
				SecurityPolicy policy = reader.readSecurityPolicyFrom(policyFile);

				// Assert
				assertNotNull(policy);
				assertEquals(config,
						policy.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed());
			}
		}
	}

	@Nested
	@DisplayName("Integration Tests")
	class IntegrationTests {

		@Test
		@DisplayName("Should work with SecurityPolicyReader factory method")
		void shouldWorkWithSecurityPolicyReaderFactoryMethod(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path policyFile = tempDir.resolve("integration-test.yaml");
			String yamlContent = """
					thisPolicyFileCompliesToThePolicyVersion: 1
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
					  theFollowingClassesAreTestClasses: []
					  theFollowingResourceAccessesArePermitted:
					    regardingFileSystemInteractions: []
					    regardingNetworkConnections: []
					    regardingCommandExecutions: []
					    regardingThreadCreations: []
					    regardingPackageImports: []
					    regardingTimeouts: []
					""";
			Files.writeString(policyFile, yamlContent);

			// Act
			SecurityPolicy policy = reader.readSecurityPolicyFrom(policyFile);

			// Assert
			assertNotNull(policy);
			assertNotNull(policy.regardingTheSupervisedCode());
		}
	}

	@Nested
	@DisplayName("Error Handling Tests")
	class ErrorHandlingTests {

		@Test
		@DisplayName("Should provide meaningful error message for missing required fields")
		void shouldProvideMeaningfulErrorMessageForMissingRequiredFields(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path incompleteFile = tempDir.resolve("incomplete.yaml");
			String incompleteYaml = """
					thisPolicyFileCompliesToThePolicyVersion: 1
					regardingTheSupervisedCode:
					  # Missing required fields
					  theSupervisedCodeUsesTheFollowingPackage: "com.example"
					""";
			Files.writeString(incompleteFile, incompleteYaml);

			// Act & Assert
			SecurityException exception = assertThrows(SecurityException.class,
					() -> reader.readSecurityPolicyFrom(incompleteFile));
			assertNotNull(exception.getMessage());
		}

		@Test
		@DisplayName("Should handle empty file gracefully")
		void shouldHandleEmptyFileGracefully(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path emptyFile = tempDir.resolve("empty.yaml");
			Files.writeString(emptyFile, "");

			// Act & Assert
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(emptyFile));
		}

		@Test
		@DisplayName("Should handle file with only comments")
		void shouldHandleFileWithOnlyComments(@TempDir Path tempDir) throws IOException {
			// Arrange
			Path commentsOnlyFile = tempDir.resolve("comments-only.yaml");
			String commentsOnlyYaml = """
					# This file contains only comments
					# No actual content
					# Should be treated as empty
					""";
			Files.writeString(commentsOnlyFile, commentsOnlyYaml);

			// Act & Assert
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(commentsOnlyFile));
		}

		/**
		 * Checks that when the file parses and validates but turning it into a policy
		 * object yields {@code null}, the reader throws a {@link SecurityException}
		 * rather than returning {@code null}.
		 */
		@Test
		@DisplayName("Should wrap a null binding result as a SecurityException")
		void wrapsNullBindingResultAsSecurityException(@TempDir Path tempDir) throws Exception {
			Path policyFile = tempDir.resolve("policy.yaml");
			Files.writeString(policyFile, minimalPolicy());
			YAMLMapper spyMapper = spy(new YAMLMapper());
			SecurityPolicyYAMLReader spyReader = new SecurityPolicyYAMLReader(spyMapper, tempDir);
			doReturn(null).when(spyMapper).treeToValue(any(JsonNode.class), eq(SecurityPolicy.class));

			assertThrows(SecurityException.class, () -> spyReader.readSecurityPolicyFrom(policyFile));
		}

		/**
		 * Checks that an {@link UnsupportedOperationException} thrown while turning the
		 * file into a policy object reaches the caller as a {@link SecurityException}.
		 */
		@Test
		@DisplayName("Should wrap an UnsupportedOperationException as a SecurityException")
		void wrapsUnsupportedOperationAsSecurityException(@TempDir Path tempDir) throws Exception {
			Path policyFile = tempDir.resolve("policy.yaml");
			Files.writeString(policyFile, minimalPolicy());
			YAMLMapper spyMapper = spy(new YAMLMapper());
			SecurityPolicyYAMLReader spyReader = new SecurityPolicyYAMLReader(spyMapper, tempDir);
			doThrow(new UnsupportedOperationException("boom")).when(spyMapper).treeToValue(any(JsonNode.class),
					eq(SecurityPolicy.class));

			assertThrows(SecurityException.class, () -> spyReader.readSecurityPolicyFrom(policyFile));
		}
	}

	/** Reading and validating {@code theFollowingTestBehaviorIsConfigured}. */
	@Nested
	@DisplayName("theFollowingTestBehaviorIsConfigured Tests")
	class TestBehaviorConfigurationTests {

		/**
		 * A policy without {@code theFollowingTestBehaviorIsConfigured} has no
		 * behaviour configuration.
		 *
		 * @param tempDir the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@Test
		@DisplayName("Should parse a policy without the behavioural wrapper exactly as before")
		void wrapperAbsentParsesAsBefore(@TempDir Path tempDir) throws IOException {
			assertNull(
					read(tempDir, minimalPolicy()).regardingTheSupervisedCode().theFollowingTestBehaviorIsConfigured());
		}

		/**
		 * An empty wrapper, as 2.2.1 accepted it, sets neither category.
		 *
		 * @param tempDir the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@Test
		@DisplayName("Should parse the wrapper with no category, as released in 2.2.1")
		void emptyWrapperParses(@TempDir Path tempDir) throws IOException {
			TestBehaviorConfiguration behavior = read(tempDir,
					minimalPolicy().stripTrailing() + "\n  theFollowingTestBehaviorIsConfigured: {}\n")
							.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfigured();
			assertNull(behavior.regardingTheStrictTimeoutForTheTestCases());
			assertNull(behavior.regardingTheOutputOfTheTestCases());
			assertNull(behavior.regardingTheFailureFeedbackForTheTestCases());
			assertNull(behavior.regardingTheVisibilityAndScheduleOfTheTestCases());
		}

		/**
		 * Both categories are read with every field.
		 *
		 * @param tempDir the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@Test
		@DisplayName("Should parse all four categories with every field")
		void allFourCategoriesParse(@TempDir Path tempDir) throws IOException {
			TestBehaviorConfiguration behavior = behavior(tempDir, """

					    regardingTheStrictTimeoutForTheTestCases:
					      theStrictTimeoutIs: "2 SECONDS"
					      theGracePeriodIs: "500 MILLISECONDS"
					    regardingTheOutputOfTheTestCases:
					      theOutputIsMirrored: true
					      theMaximumNumberOfOutputCharactersIs: 1000
					      theInputAndOutputAreManagedBy: IO_TESTER
					    regardingTheFailureFeedbackForTheTestCases:
					      onlyPrivilegedExceptionsAreReported: true
					      theFailureMessageForOtherExceptionsIs: "Nope."
					      theSecurityViolationFeedbackLevelIs: DEBUG
					    regardingTheVisibilityAndScheduleOfTheTestCases:
					      theDeadlineIs: "2000-01-01 00:00 UTC"
					      theDeadlineIsExtendedBy: "36 HOURS"
					      theHiddenTestsAreRunBefore: "1990-01-01 00:00 UTC"
					      testsNotListedHereAreHidden: false
					      theFollowingTestsAreHidden: ["org.example.A#m"]
					      theFollowingTestsArePublic: ["org.example.B"]
					""");
			assertEquals(Duration.ofSeconds(2), behavior.regardingTheStrictTimeoutForTheTestCases().timeout());
			assertEquals(Optional.of(Duration.ofMillis(500)),
					behavior.regardingTheStrictTimeoutForTheTestCases().terminationGrace());
			assertTrue(behavior.regardingTheOutputOfTheTestCases().mirrored());
			assertEquals(1000, behavior.regardingTheOutputOfTheTestCases().maximumCharacterCount());
			assertEquals(InputOutputManagerKind.IO_TESTER, behavior.regardingTheOutputOfTheTestCases().managerKind());
			assertTrue(behavior.regardingTheFailureFeedbackForTheTestCases().privilegedOnly());
			assertEquals("Nope.",
					behavior.regardingTheFailureFeedbackForTheTestCases().theFailureMessageForOtherExceptionsIs());
			assertEquals(SecurityViolationFeedbackLevel.DEBUG,
					behavior.regardingTheFailureFeedbackForTheTestCases().feedbackLevel());
			assertEquals(List.of("org.example.A#m"),
					behavior.regardingTheVisibilityAndScheduleOfTheTestCases().theFollowingTestsAreHidden());
		}

		/**
		 * An empty output category and a failure-feedback category with a blank message
		 * give the defaults: no mirroring, the IO tester's limit, the IO tester, no
		 * privileged-only reporting, the default message and HIGH.
		 *
		 * @param tempDir the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@Test
		@DisplayName("Should default every optional field to today's behaviour")
		void emptyOptionalCategoriesDefault(@TempDir Path tempDir) throws IOException {
			TestBehaviorConfiguration behavior = behavior(tempDir, """

					    regardingTheOutputOfTheTestCases: {}
					    regardingTheFailureFeedbackForTheTestCases:
					      theFailureMessageForOtherExceptionsIs: "  "
					""");
			assertFalse(behavior.regardingTheOutputOfTheTestCases().mirrored());
			assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT,
					behavior.regardingTheOutputOfTheTestCases().maximumCharacterCount());
			assertEquals(InputOutputManagerKind.IO_TESTER, behavior.regardingTheOutputOfTheTestCases().managerKind());
			assertFalse(behavior.regardingTheFailureFeedbackForTheTestCases().privilegedOnly());
			assertEquals("Test failed.",
					behavior.regardingTheFailureFeedbackForTheTestCases().theFailureMessageForOtherExceptionsIs());
			assertEquals(SecurityViolationFeedbackLevel.HIGH,
					behavior.regardingTheFailureFeedbackForTheTestCases().feedbackLevel());
		}

		/**
		 * Every malformed section is refused when the policy is read.
		 *
		 * @param description what is wrong with the section.
		 * @param section     the section's YAML.
		 * @param tempDir     the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("Should reject every malformed test-behaviour section")
		@CsvSource(delimiter = '|', value = { "wrapper not an object | []", "wrapper explicit null | null",
				"unknown category | { regardingSomethingElse: {} }",
				"category explicit null | { regardingTheOutputOfTheTestCases: null }",
				"field explicit null | { regardingTheOutputOfTheTestCases: { theOutputIsMirrored: null } }",
				"strict timeout explicit null | { regardingTheStrictTimeoutForTheTestCases: null }",
				"strict timeout field explicit null | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1 SECONDS', theGracePeriodIs: null } }",
				"strict timeout missing timeout | { regardingTheStrictTimeoutForTheTestCases: { theGracePeriodIs: '1 SECONDS' } }",
				"strict timeout not a duration | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: 'soon' } }",
				"strict timeout a number | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: 2 } }",
				"strict timeout zero | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '0 SECONDS' } }",
				"strict timeout units out of order | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1s 1m' } }",
				"strict timeout repeated unit | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1s 2s' } }",
				"strict timeout old format | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '2s' } }",
				"strict timeout lower-case unit | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '2 seconds' } }",
				"strict timeout two amounts | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1 DAYS 12 HOURS' } }",
				"grace above one day | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1 SECONDS', theGracePeriodIs: '2 DAYS' } }",
				"mirroring not a boolean | { regardingTheOutputOfTheTestCases: { theOutputIsMirrored: 'yes' } }",
				"limit not a number | { regardingTheOutputOfTheTestCases: { theMaximumNumberOfOutputCharactersIs: 'many' } }",
				"limit zero | { regardingTheOutputOfTheTestCases: { theMaximumNumberOfOutputCharactersIs: 0 } }",
				"unknown manager | { regardingTheOutputOfTheTestCases: { theInputAndOutputAreManagedBy: OTHER } }",
				"custom without class | { regardingTheOutputOfTheTestCases: { theInputAndOutputAreManagedBy: CUSTOM } }",
				"class without custom | { regardingTheOutputOfTheTestCases: { theCustomInputAndOutputManagerIs: 'org.example.M' } }",
				"none with mirroring | { regardingTheOutputOfTheTestCases: { theInputAndOutputAreManagedBy: NONE, theOutputIsMirrored: false } }",
				"failure feedback explicit null | { regardingTheFailureFeedbackForTheTestCases: null }",
				"failure feedback field explicit null | { regardingTheFailureFeedbackForTheTestCases: { onlyPrivilegedExceptionsAreReported: null } }",
				"privileged not a boolean | { regardingTheFailureFeedbackForTheTestCases: { onlyPrivilegedExceptionsAreReported: 1 } }",
				"message not text | { regardingTheFailureFeedbackForTheTestCases: { theFailureMessageForOtherExceptionsIs: 1 } }",
				"unknown level | { regardingTheFailureFeedbackForTheTestCases: { theSecurityViolationFeedbackLevelIs: LOUD } }",
				"visibility without deadline | { regardingTheVisibilityAndScheduleOfTheTestCases: { testsNotListedHereAreHidden: false } }",
				"visibility without switch | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC' } }",
				"extension not a duration | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, theDeadlineIsExtendedBy: 'later' } }",
				"hidden list not a list | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, theFollowingTestsAreHidden: 'org.example.A' } }" })
		void malformedSectionsAreRejected(String description, String section, @TempDir Path tempDir)
				throws IOException {
			Path policyFile = tempDir.resolve("malformed.yaml");
			Files.writeString(policyFile,
					minimalPolicy(2).stripTrailing() + "\n  theFollowingTestBehaviorIsConfigured: " + section + "\n");
			assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(policyFile), description);
		}

		/**
		 * Every field of the category is read into the record.
		 *
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@Test
		@DisplayName("Should parse the visibility category with every field")
		void theVisibilityCategoryParses(@TempDir Path tempDir) throws IOException {
			TestBehaviorConfiguration behavior = behavior(tempDir, """

					    regardingTheVisibilityAndScheduleOfTheTestCases:
					      theDeadlineIs: "2000-01-01 00:00 UTC"
					      theDeadlineIsExtendedBy: "36 HOURS"
					      theHiddenTestsAreRunBefore: "1990-01-01 00:00 UTC"
					      testsNotListedHereAreHidden: false
					      theFollowingTestsAreHidden: ["org.example.A#m"]
					      theFollowingTestsArePublic: ["org.example.B"]
					""");
			VisibilityAndScheduleConfiguration visibility = behavior.regardingTheVisibilityAndScheduleOfTheTestCases();
			assertEquals(ZonedDateTime.parse("2000-01-02T12:00Z[UTC]"), visibility.effectiveDeadline());
			assertEquals(Optional.of(Duration.ofHours(36)), visibility.extension());
			assertEquals(Optional.of(ZonedDateTime.parse("1990-01-01T00:00Z[UTC]")), visibility.alwaysRunBefore());
			assertEquals(Boolean.FALSE, visibility.testsNotListedHereAreHidden());
			assertEquals(List.of("org.example.A#m"), visibility.theFollowingTestsAreHidden());
			assertEquals(List.of("org.example.B"), visibility.theFollowingTestsArePublic());
		}

		/**
		 * Every malformed section is refused when the policy is read, naming the
		 * offending field or key.
		 *
		 * @param description the case.
		 * @param section     the section text.
		 * @param named       the field or key the refusal names.
		 * @param tempDir     where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("Should reject every malformed visibility section, naming the offender")
		@CsvSource(delimiter = '|', value = { "wrapper not an object | [] | theFollowingTestBehaviorIsConfigured",
				"wrapper explicit null | null | theFollowingTestBehaviorIsConfigured",
				"unknown category | { regardingSomethingElse: {} } | regardingSomethingElse",
				"category explicit null | { regardingTheVisibilityAndScheduleOfTheTestCases: null } | regardingTheVisibilityAndScheduleOfTheTestCases",
				"field explicit null | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: null } } | testsNotListedHereAreHidden",
				"visibility without deadline | { regardingTheVisibilityAndScheduleOfTheTestCases: { testsNotListedHereAreHidden: false } } | theDeadlineIs",
				"visibility without switch | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC' } } | testsNotListedHereAreHidden",
				"extension not a duration | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, theDeadlineIsExtendedBy: 'later' } } | theDeadlineIsExtendedBy",
				"hidden list not a list | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, theFollowingTestsAreHidden: 'org.example.A' } } | theFollowingTestsAreHidden" })
		void malformedVisibilitySectionsAreRejected(String description, String section, String named,
				@TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("malformed.yaml");
			Files.writeString(policyFile,
					minimalPolicy(2).stripTrailing() + "\n  theFollowingTestBehaviorIsConfigured: " + section + "\n");
			assertRefusalNames(policyFile, named);
		}

		/**
		 * A quoted visibility switch is refused as a required true or false, without
		 * suggesting to leave out a field the category requires.
		 *
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@Test
		@DisplayName("Should refuse a quoted visibility switch as required")
		void aQuotedVisibilitySwitchIsRefusedAsRequired(@TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("switch.yaml");
			Files.writeString(policyFile, minimalPolicy(2).stripTrailing()
					+ "\n  theFollowingTestBehaviorIsConfigured: { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: 'true' } }\n");
			Locale displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
				String refusal = assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(policyFile))
						.getMessage();
				assertTrue(refusal.contains("testsNotListedHereAreHidden")
						&& refusal.contains("written without quotes.") && !refusal.contains("left out"), refusal);
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, displayLocale);
			}
		}

		/**
		 * A date the policy cannot use is refused with a first line naming its field,
		 * not only the inner parser's text: one that is not a date, and one the clocks
		 * skip or repeat in its time zone.
		 *
		 * @param field   the date's field.
		 * @param value   the date.
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "[{index}] {0} = {1}")
		@DisplayName("Should name the field of a date it cannot use")
		@CsvSource(delimiter = '|', value = { "theDeadlineIs | 2000-13-01 00:00 UTC",
				"theHiddenTestsAreRunBefore | 2000-13-01 00:00 UTC", "theDeadlineIs | 2026-03-29 02:30 Europe/Berlin",
				"theHiddenTestsAreRunBefore | 2026-10-25 02:30 Europe/Berlin" })
		void anUnusableDateNamesItsField(String field, String value, @TempDir Path tempDir) throws IOException {
			String deadline = "theDeadlineIs".equals(field) ? value : "2000-01-01 00:00 UTC";
			String before = "theHiddenTestsAreRunBefore".equals(field) ? ", theHiddenTestsAreRunBefore: '" + value + "'"
					: "";
			Path policyFile = tempDir.resolve("date.yaml");
			Files.writeString(policyFile, minimalPolicy(2).stripTrailing()
					+ "\n  theFollowingTestBehaviorIsConfigured: { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '"
					+ deadline + "', testsNotListedHereAreHidden: false" + before + " } }\n");
			Locale displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
			try {
				Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
				SecurityException refused = assertThrows(SecurityException.class,
						() -> reader.readSecurityPolicyFrom(policyFile));
				assertTrue(
						refused.getMessage().lines().findFirst().orElseThrow()
								.contains("regardingTheVisibilityAndScheduleOfTheTestCases." + field + " is"),
						refused::getMessage);
			} finally {
				Locale.setDefault(Locale.Category.DISPLAY, displayLocale);
			}
		}

		/**
		 * Category names that were never released are refused.
		 *
		 * @param category the old category name.
		 * @param body     the category's YAML.
		 * @param tempDir  the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("Should reject the unreleased keys the separate pull requests used")
		@CsvSource(delimiter = '|', value = { "regardingStrictTimeouts | { theStrictTimeoutIs: '1 SECONDS' }",
				"regardingOutputMirroring | { theOutputIsMirrored: true }",
				"regardingPrivilegedExceptions | { onlyPrivilegedExceptionsAreReported: true }",
				"regardingHiddenTests | { theDeadlineIs: '2000-01-01 00:00 UTC', unlistedTestsAreHidden: false }" })
		void oldCategoryKeysAreRejected(String category, String body, @TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("old.yaml");
			Files.writeString(policyFile, minimalPolicy(2).stripTrailing()
					+ "\n  theFollowingTestBehaviorIsConfigured: { " + category + ": " + body + " }\n");
			assertRefusalNames(policyFile, category);
		}

		/**
		 * A field name from an earlier draft of the format is refused, naming it.
		 *
		 * @param field   the old field name.
		 * @param section the section using it.
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("Should reject the unreleased field names inside the new categories")
		@CsvSource(delimiter = '|', value = {
				"theTimeUnitIs | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1 SECONDS', theTimeUnitIs: SECONDS } }",
				"theTerminationGraceUnitIs | { regardingTheStrictTimeoutForTheTestCases: { theStrictTimeoutIs: '1 SECONDS', theTerminationGraceUnitIs: SECONDS } }",
				"theMaximumCharacterCountIs | { regardingTheOutputOfTheTestCases: { theMaximumCharacterCountIs: 5 } }",
				"theFailureMessageIs | { regardingTheFailureFeedbackForTheTestCases: { theFailureMessageIs: 'x' } }",
				"unlistedTestsAreHidden | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, unlistedTestsAreHidden: false } }",
				"hiddenTestsAlwaysRunBefore | { regardingTheVisibilityAndScheduleOfTheTestCases: { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false, hiddenTestsAlwaysRunBefore: '1990-01-01 00:00 UTC' } }" })
		void oldFieldNamesAreRejected(String field, String section, @TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("old-field.yaml");
			Files.writeString(policyFile,
					minimalPolicy(2).stripTrailing() + "\n  theFollowingTestBehaviorIsConfigured: " + section + "\n");
			assertRefusalNames(policyFile, field);
		}

		/**
		 * Asserts that reading a policy is refused as a policy error and that the
		 * refusal, or one of its causes, names the field or key.
		 *
		 * @param policyFile the policy.
		 * @param named      the field or key.
		 */
		private void assertRefusalNames(Path policyFile, String named) {
			SecurityException refused = assertThrows(SecurityException.class,
					() -> reader.readSecurityPolicyFrom(policyFile));
			assertTrue(
					Stream.iterate((Throwable) refused, java.util.Objects::nonNull, Throwable::getCause)
							.map(Throwable::getMessage).anyMatch(text -> text != null && text.contains(named)),
					() -> "no cause names " + named + ": " + refused);
		}

		/**
		 * A version 1 policy file that sets a test-behaviour category is refused, and
		 * the refusal the instructor sees names the version it needs.
		 *
		 * @param category the category's policy key.
		 * @param body     the category's YAML.
		 * @param tempDir  the folder for the policy file.
		 * @throws IOException if the policy file cannot be written
		 */
		@ParameterizedTest(name = "[{index}] {0}")
		@DisplayName("Should refuse a test-behaviour category in a version 1 policy")
		@CsvSource(delimiter = '|', value = {
				"regardingTheStrictTimeoutForTheTestCases | { theStrictTimeoutIs: '2 SECONDS' }",
				"regardingTheOutputOfTheTestCases | {}", "regardingTheFailureFeedbackForTheTestCases | {}",
				"regardingTheVisibilityAndScheduleOfTheTestCases | { theDeadlineIs: '2000-01-01 00:00 UTC', testsNotListedHereAreHidden: false }" })
		void aVersionOneFileRefusesTheCategory(String category, String body, @TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("version-one.yaml");
			Files.writeString(policyFile, minimalPolicy().stripTrailing()
					+ "\n  theFollowingTestBehaviorIsConfigured: { " + category + ": " + body + " }\n");
			SecurityException failure = assertThrows(SecurityException.class,
					() -> reader.readSecurityPolicyFrom(policyFile));
			String expected = Messages.localized("policy.version.test.behavior", 1, category,
					AresConstants.TEST_BEHAVIOR_POLICY_VERSION);
			assertTrue(Stream.iterate((Throwable) failure, Objects::nonNull, Throwable::getCause)
					.map(Throwable::getMessage).anyMatch(message -> message != null && message.contains(expected)),
					"the refusal names the version: " + expected);
		}

		/** Reads a policy text from a temporary file. */
		private SecurityPolicy read(Path tempDir, String text) throws IOException {
			Path policyFile = tempDir.resolve("policy.yaml");
			Files.writeString(policyFile, text);
			return reader.readSecurityPolicyFrom(policyFile);
		}

		/** Reads the test behaviour of the minimal policy with the given section. */
		private TestBehaviorConfiguration behavior(Path tempDir, String section) throws IOException {
			return read(tempDir,
					minimalPolicy(2).stripTrailing() + "\n  theFollowingTestBehaviorIsConfigured: " + section + "\n")
							.regardingTheSupervisedCode().theFollowingTestBehaviorIsConfigured();
		}
	}

	/**
	 * Checks that every error raised while reading or validating the policy names
	 * the file and the concrete cause in its first line, with stage Creation, one
	 * prefix only, short field paths, and the original exception kept as cause.
	 */
	@Nested
	@DisplayName("First line names the cause")
	class FirstLineCauseTests {

		/** The English start of a reader error. */
		private static final String ENGLISH_PREFIX = "Ares Security Error (Reason: Ares-Code; Stage: Creation): ";

		/** The German start of a reader error. */
		private static final String GERMAN_PREFIX = "Ares Sicherheitsfehler (Grund: Ares-Code; Phase: Erstellung): ";

		/** Any Ares prefix, used to count them in one message. */
		private static final Pattern ANY_PREFIX = Pattern.compile("Ares (Security Error|Sicherheitsfehler) \\(");

		/**
		 * Reads the policy, which must be refused, in the given language.
		 *
		 * @param policy the policy file.
		 * @param locale the language.
		 * @return the refusal.
		 */
		private SecurityException refusal(Path policy, Locale locale) {
			SecurityException[] refused = new SecurityException[1];
			AdviceActionWording.inLocale(locale, () -> {
				refused[0] = assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(policy));
				return refused[0].getMessage();
			});
			return refused[0];
		}

		/**
		 * Checks what every reader error shares: the prefix with stage Creation in the
		 * language, a single prefix, no {@code $.} paths and a kept cause.
		 *
		 * @param refused the refusal.
		 * @param locale  the language it was raised in.
		 */
		private void assertShape(SecurityException refused, Locale locale) {
			String message = refused.getMessage();
			assertTrue(message.startsWith(Locale.GERMAN.equals(locale) ? GERMAN_PREFIX : ENGLISH_PREFIX), message);
			Matcher prefixes = ANY_PREFIX.matcher(message);
			int count = 0;
			while (prefixes.find()) {
				count++;
			}
			assertEquals(1, count, message);
			assertFalse(message.contains("$."), message);
			assertFalse(message.contains("regardingTheSupervisedCode."), message);
			assertNotNull(refused.getCause(), message);
		}

		/**
		 * Checks, in English and German, that the refusal of the policy reads exactly
		 * as the reader key with the file and the given cause.
		 *
		 * @param policy the policy file.
		 * @param key    the reader's {@code security.policy.*} key.
		 * @param cause  computes the expected cause in the current language.
		 */
		private void assertFirstLine(Path policy, String key, Supplier<String> cause) {
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				SecurityException refused = refusal(policy, locale);
				String expected = AdviceActionWording.inLocale(locale,
						() -> Messages.localized(key, policy.toString(), cause.get()));
				assertEquals(expected, refused.getMessage(), locale.toString());
				assertShape(refused, locale);
			}
		}

		/**
		 * Writes a policy file and returns its real path, the one the reader names in
		 * its messages (on Windows a temporary folder may be given in short form).
		 *
		 * @param folder  where to write it.
		 * @param content the YAML text.
		 * @return the file's real path.
		 * @throws IOException if it cannot be written.
		 */
		private Path policy(Path folder, String content) throws IOException {
			return Files.writeString(folder.resolve("policy.yaml"), content).toRealPath();
		}

		@Test
		void anUnknownFieldIsNamedWithTheKnownFields(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir,
					minimalPolicy().replace("regardingFileSystemInteractions:", "regardingFileSystemInteraction:"));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized("policy.schema.unknown.field", "theFollowingResourceAccessesArePermitted",
							"regardingFileSystemInteraction",
							"regardingCommandExecutions, regardingFileSystemInteractions, "
									+ "regardingNetworkConnections, regardingPackageImports, "
									+ "regardingThreadCreations, regardingTimeouts"));
		}

		@Test
		void aWrongTypeQuotesTheValueUnderItsShortPath(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, minimalPolicy().replace("regardingFileSystemInteractions: []", """
					regardingFileSystemInteractions:
					      - onThisPathAndAllPathsBelow: /tmp/data
					        readAllFiles: "yes"
					        overwriteAllFiles: false
					        createAllFiles: false
					        executeAllFiles: false
					        deleteAllFiles: false"""));
			assertFirstLine(policy, "security.policy.data.bind.failed", () -> Messages
					.localized("policy.schema.boolean", "regardingFileSystemInteractions[0].readAllFiles", "\"yes\""));
		}

		@Test
		void aMissingRequiredFieldNamesTheFieldAndItsObject(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, minimalPolicy().replace("  theFollowingClassesAreTestClasses: []\n", ""));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized("policy.schema.missing.field", "regardingTheSupervisedCode",
							"theFollowingClassesAreTestClasses"));
		}

		/**
		 * Checks that a negative thread count is refused under its short path, with the
		 * value.
		 */
		@Test
		void aNegativeThreadCountNamesTheEntryAndTheValue(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, minimalPolicy().replace("regardingThreadCreations: []", """
					regardingThreadCreations:
					      - createTheFollowingNumberOfThreads: -1
					        ofThisClass: java.lang.Thread"""));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized("policy.schema.thread.count",
							"regardingThreadCreations[0].createTheFollowingNumberOfThreads", "-1"));
		}

		/**
		 * Checks that a refusal raised while a record is built keeps one Ares prefix
		 * and loses Jackson's framing, with Jackson's failure and the original one kept
		 * as causes.
		 */
		@Test
		void aRecordRefusalLosesJacksonsFramingAndTheInnerPrefix(@TempDir Path tempDir) throws IOException {
			SimpleModule module = new SimpleModule();
			module.addDeserializer(ThreadPermission.class, new StdDeserializer<>(ThreadPermission.class) {
				@Override
				public ThreadPermission deserialize(JsonParser parser, DeserializationContext context)
						throws IOException {
					parser.skipChildren();
					return (ThreadPermission) context.handleInstantiationProblem(ThreadPermission.class, null,
							new IllegalArgumentException(
									Messages.localized("policy.permission.thread.count.negative", -1)));
				}
			});
			YAMLMapper mapper = new YAMLMapper();
			mapper.registerModule(module);
			reader = new SecurityPolicyYAMLReader(mapper);
			Path policy = policy(tempDir, minimalPolicy().replace("regardingThreadCreations: []", """
					regardingThreadCreations:
					      - createTheFollowingNumberOfThreads: 1
					        ofThisClass: java.lang.Thread"""));
			assertFirstLine(policy, "security.policy.data.bind.failed", () -> {
				String inner = Messages.localized("policy.permission.thread.count.negative", -1);
				return inner.substring(inner.indexOf("): ") + 3);
			});
			SecurityException refused = refusal(policy, Locale.ENGLISH);
			assertInstanceOf(ValueInstantiationException.class, refused.getCause());
			String framed = refused.getCause().getMessage();
			assertTrue(framed.contains("Cannot construct instance") && framed.contains("problem:"), framed);
			assertFalse(refused.getMessage().contains("Cannot construct instance"), refused.getMessage());
			assertFalse(refused.getMessage().contains("problem:"), refused.getMessage());
			assertInstanceOf(IllegalArgumentException.class, refused.getCause().getCause());
		}

		/**
		 * Checks, through the real reader, that numbers written in a way YAML reads as
		 * a decimal, a text or a too large integer are refused under their short path.
		 *
		 * @param written  the YAML spelling of the value.
		 * @param field    which of the three number fields it is put into.
		 * @param key      the expected schema key.
		 * @param rendered the value as the message quotes it.
		 * @param tempDir  where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "{1}: {0}")
		@CsvSource(delimiter = '|', value = { "1.0|port|policy.schema.integer|1.0",
				"-0.0|port|policy.schema.integer|-0.0", "1e3|port|policy.schema.integer|1000.0",
				"\"443\"|port|policy.schema.integer|\"443\"",
				"18446744073709551617|port|policy.schema.port|18446744073709551617",
				"4294967296|threads|policy.schema.thread.count|4294967296", "-0|timeout|policy.schema.timeout|0",
				"18446744073709551617|timeout|policy.schema.timeout|18446744073709551617" })
		void aNumberOutsideItsRangeOrNotWholeIsRefusedUnderItsPath(String written, String field, String key,
				String rendered, @TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, numbers("0", "0", "1").replace(numberLine(field, numberDefault(field)),
					numberLine(field, written)));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized(key, numberPath(field), rendered));
		}

		/**
		 * Checks that a port, a thread count and a timeout on the edge of their ranges
		 * are accepted and bound as written, -0 as 0.
		 */
		@Test
		void numbersOnTheBoundariesAreAcceptedAndBoundAsWritten(@TempDir Path tempDir) throws IOException {
			ResourceAccesses upper = reader
					.readSecurityPolicyFrom(policy(tempDir, numbers("65535", "2147483647", "9223372036854775807")))
					.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();
			assertEquals(65535, upper.regardingNetworkConnections().get(0).onThePort());
			assertEquals(Integer.MAX_VALUE,
					upper.regardingThreadCreations().get(0).createTheFollowingNumberOfThreads());
			assertEquals(Long.MAX_VALUE, upper.regardingTimeouts().get(0).timeout());
			ResourceAccesses lower = reader.readSecurityPolicyFrom(policy(tempDir, numbers("-0", "-0", "1")))
					.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();
			assertEquals(0, lower.regardingNetworkConnections().get(0).onThePort());
			assertEquals(0, lower.regardingThreadCreations().get(0).createTheFollowingNumberOfThreads());
			assertEquals(1L, lower.regardingTimeouts().get(0).timeout());
		}

		/**
		 * Checks that a refused path under a long project root is quoted with its end,
		 * where the part written after the placeholder sits.
		 */
		@Test
		void aLongProjectRootKeepsTheWrittenEndOfARefusedPath(@TempDir Path tempDir) throws IOException {
			Path projectRoot = tempDir.resolve("r".repeat(120));
			reader = new SecurityPolicyYAMLReader(yamlMapper, projectRoot);
			Path policy = policy(tempDir, minimalPolicy().replace("regardingFileSystemInteractions: []", """
					regardingFileSystemInteractions:
					      - onThisPathAndAllPathsBelow: ${PROJECT_ROOT}/../secret
					        readAllFiles: true
					        overwriteAllFiles: false
					        createAllFiles: false
					        executeAllFiles: false
					        deleteAllFiles: false"""));
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				SecurityException refused = refusal(policy, locale);
				String message = refused.getMessage();
				assertTrue(message.contains("..." + "r".repeat(20)), message);
				assertTrue(message.contains("r/../secret\","), message);
				assertShape(refused, locale);
			}
		}

		/**
		 * Checks that a file the parser cannot read is refused with the line and column
		 * the parser reported, worked out by hand for each file, and its own text.
		 *
		 * @param content the YAML text.
		 * @param line    the expected line, counted from 1.
		 * @param column  the expected column, counted from 1.
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "line {1}, column {2}")
		@MethodSource("de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReaderTest#unreadableFiles")
		void anUnreadableFileNamesTheLineAndColumnTheParserReported(String content, int line, int column,
				@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, content);
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				SecurityException refused = refusal(policy, locale);
				String start = AdviceActionWording.inLocale(locale,
						() -> Messages.localized("security.policy.parse.failed.at", policy.toString(), line, column, "")
								.stripTrailing());
				assertTrue(refused.getMessage().startsWith(start), refused.getMessage());
				String parserText = refused.getMessage().substring(start.length()).strip();
				assertFalse(parserText.isEmpty(), refused.getMessage());
				assertFalse(parserText.matches("(?s)\\w+Exception: .*"), parserText);
				assertShape(refused, locale);
			}
		}

		/**
		 * Checks that an alias is refused at its own line and column rather than read
		 * as its name.
		 *
		 * @param content the YAML text.
		 * @param line    the line of the alias, counted from 1.
		 * @param column  the column of the alias, counted from 1.
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written.
		 */
		@ParameterizedTest(name = "line {1}, column {2}")
		@MethodSource("de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReaderTest#filesWithAnAlias")
		void anAliasIsRefusedWithItsLineAndColumn(String content, int line, int column, @TempDir Path tempDir)
				throws IOException {
			Path policy = policy(tempDir, content);
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				SecurityException refused = refusal(policy, locale);
				String alias = AdviceActionWording.inLocale(locale,
						() -> Messages.localized("security.file-tools.yaml.alias", "d"));
				String expected = AdviceActionWording.inLocale(locale,
						() -> Messages.localized("security.policy.parse.failed.at", policy.toString(), line, column,
								alias.substring(alias.indexOf("): ") + 3)));
				assertEquals(expected, refused.getMessage());
				assertShape(refused, locale);
			}
		}

		/**
		 * Checks that a quoted text starting with an asterisk and an anchor nobody
		 * refers to are read as before.
		 *
		 * @param tempDir where the policy is written.
		 * @throws IOException if the policy cannot be written or read.
		 */
		@Test
		void aQuotedAsteriskAndAnUnusedAnchorAreRead(@TempDir Path tempDir) throws IOException {
			Path file = Files.writeString(tempDir.resolve("texts.yaml"), "all: \"*\"\nname: '*d'\nmarked: &d x\n");

			JsonNode tree = FileTools.readYamlTree(file.toFile(), new YAMLMapper(), tempDir);

			assertEquals("*", tree.get("all").textValue());
			assertEquals("*d", tree.get("name").textValue());
			assertEquals("x", tree.get("marked").textValue());
		}

		@Test
		void anUnknownLanguageConfigurationListsTheKnownOnes(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, minimalPolicy().replace("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
					"JAVA_USING_GRADLE_ARCHUNIT_AND_SPRINGAOP"));
			String known = Stream.of(ProgrammingLanguageConfiguration.values()).map(Enum::name)
					.collect(Collectors.joining(", "));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized("policy.schema.configuration",
							"theFollowingProgrammingLanguageConfigurationIsUsed",
							"\"JAVA_USING_GRADLE_ARCHUNIT_AND_SPRINGAOP\"", known));
		}

		@Test
		void aWrongVersionNamesTheSupportedOne(@TempDir Path tempDir) throws IOException {
			org.junit.jupiter.api.Assumptions.assumeTrue(
					AresConstants.MINIMUM_POLICY_VERSION == AresConstants.MAXIMUM_POLICY_VERSION,
					"Ares supports more than one policy version");
			Path policy = policy(tempDir, minimalPolicy().replace("thisPolicyFileCompliesToThePolicyVersion: 1",
					"thisPolicyFileCompliesToThePolicyVersion: 7"));
			assertFirstLine(policy, "security.policy.data.bind.failed",
					() -> Messages.localized("policy.schema.version.single", "7",
							String.valueOf(AresConstants.MAXIMUM_POLICY_VERSION)));
		}

		/**
		 * Checks that an unfinished list is refused with the line and column the parser
		 * reported and the parser's own text.
		 */
		@Test
		void malformedYamlNamesTheParserErrorAndItsLine(@TempDir Path tempDir) throws IOException {
			Path policy = policy(tempDir, "regardingTheSupervisedCode: [unterminated\n");
			for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
				SecurityException refused = refusal(policy, locale);
				String start = AdviceActionWording.inLocale(locale, () -> Messages
						.localized("security.policy.parse.failed.at", policy.toString(), 2, 1, "").stripTrailing());
				String message = refused.getMessage();
				assertTrue(message.startsWith(start), message);
				assertTrue(message.contains("expected ',' or ']', but got <stream end>"), message);
				assertShape(refused, locale);
			}
		}

		@Test
		void aMissingFileNamesTheExceptionAndThePath(@TempDir Path tempDir) {
			Path absent = tempDir.resolve("guaranteed-absent-policy.yaml");
			assertFalse(Files.exists(absent));
			assertFirstLine(absent, "security.policy.io.exception.cause",
					() -> "NoSuchFileException: " + absent.normalize());
		}
	}

	/**
	 * Checks how the reader finds where the parser stopped: SnakeYAML's own mark
	 * first, Jackson's location only as the fallback, and no position at all rather
	 * than a wrong one.
	 */
	@Nested
	@DisplayName("Parser problem position")
	class ParserProblemTests {

		/**
		 * Builds a SnakeYAML failure with its problem mark at the given place.
		 *
		 * @param line   the mark's line, counted from 0.
		 * @param column the mark's column, counted from 0.
		 * @param cause  the failure underneath, or null.
		 * @return the failure.
		 */
		private MarkedYAMLException markedFailure(int line, int column, Throwable cause) {
			Mark mark = new Mark("reader", 0, line, column, new int[] { ' ' }, 0);
			return new MarkedYAMLException("while scanning", mark, "found a tab", mark, cause) {
				/** Serialisation version, fixed so the class can be serialised safely. */
				private static final long serialVersionUID = 1L;
			};
		}

		/**
		 * Builds a Jackson parse failure at the given place.
		 *
		 * @param message the failure's text.
		 * @param line    the line, counted from 1, or -1 for unknown.
		 * @param column  the column, counted from 1, or -1 for unknown.
		 * @param cause   the failure underneath, or null.
		 * @return the failure.
		 */
		private JsonParseException jacksonFailure(String message, int line, int column, Throwable cause) {
			return new JsonParseException((JsonParser) null, message,
					new JsonLocation(ContentReference.unknown(), -1L, line, column), cause);
		}

		/**
		 * Checks that SnakeYAML's mark is used rather than Jackson's location, which
		 * points past a SnakeYAML failure.
		 */
		@Test
		void snakeYamlsMarkWinsOverJacksonsLocation() {
			MarkedYAMLException scanner = markedFailure(2, 0, null);
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(3, 1, scanner.getMessage().strip()),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("wrapped", 10, 59, scanner)));
		}

		/**
		 * Checks that of two SnakeYAML failures in the chain, the innermost one gives
		 * the position.
		 */
		@Test
		void theInnermostMarkWins() {
			MarkedYAMLException outer = markedFailure(1, 1, markedFailure(4, 6, null));
			SecurityPolicyYAMLReader.ParserProblem problem = SecurityPolicyYAMLReader
					.parserProblemOf(jacksonFailure("wrapped", 10, 59, outer));
			assertEquals(5, problem.line());
			assertEquals(7, problem.column());
		}

		/**
		 * Checks that a SnakeYAML failure without a mark leaves the position to
		 * Jackson's location.
		 */
		@Test
		void aMissingMarkFallsBackToJacksonsLocation() {
			ScannerException scanner = new ScannerException("while scanning", null, "found a tab", null);
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(12, 21, "Duplicate field 'x'"),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("Duplicate field 'x'", 12, 21, scanner)));
		}

		/**
		 * Checks that a location without a column gives no position rather than a half
		 * one.
		 */
		@Test
		void anUnknownColumnGivesNoPosition() {
			assertNull(SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("broken", 12, -1, null)));
		}

		/**
		 * Checks that a failure without any location gives no position.
		 */
		@Test
		void noLocationGivesNoPosition() {
			assertNull(SecurityPolicyYAMLReader
					.parserProblemOf(new JsonParseException((JsonParser) null, "broken", (JsonLocation) null)));
		}

		/**
		 * Checks that a cause chain that loops back on itself is walked once and then
		 * left.
		 */
		@Test
		void aCyclicCauseChainEnds() {
			IllegalStateException around = new IllegalStateException("around");
			JsonParseException failure = jacksonFailure("broken", 2, 3, around);
			around.initCause(failure);
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(2, 3, "broken"),
					SecurityPolicyYAMLReader.parserProblemOf(failure));
		}

		/**
		 * Checks that a blank parser text is replaced by the failure's class name, so
		 * the message never ends empty.
		 */
		@Test
		void aBlankParserTextFallsBackToTheClassName() {
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(1, 1, "JsonParseException"),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("  ", 1, 1, null)));
		}

		/**
		 * Checks that a missing parser text is replaced by the failure's class name
		 * too.
		 */
		@Test
		void aMissingParserTextFallsBackToTheClassName() {
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(1, 1, "JsonParseException"),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure(null, 1, 1, null)));
		}

		/**
		 * Checks that a Jackson line or column of zero or below gives no position, as
		 * both count from 1.
		 *
		 * @param line   the line, counted from 1.
		 * @param column the column, counted from 1.
		 */
		@ParameterizedTest(name = "line {0}, column {1}")
		@CsvSource({ "0, 5", "-1, 5", "3, 0" })
		void aJacksonPositionBelowOneGivesNoPosition(int line, int column) {
			assertNull(SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("broken", line, column, null)));
		}

		/**
		 * Checks that a SnakeYAML mark on its first line and column is still used, as
		 * SnakeYAML counts from 0.
		 */
		@Test
		void aMarkAtTheVeryStartIsUsed() {
			MarkedYAMLException scanner = markedFailure(0, 0, null);
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(1, 1, scanner.getMessage().strip()),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("wrapped", 10, 59, scanner)));
		}

		/**
		 * Checks that a SnakeYAML mark with a negative line or column is not trusted,
		 * so Jackson's location gives the position.
		 *
		 * @param line   the mark's line, counted from 0.
		 * @param column the mark's column, counted from 0.
		 */
		@ParameterizedTest(name = "mark line {0}, column {1}")
		@CsvSource({ "-1, 2", "2, -1" })
		void aNegativeMarkFallsBackToJacksonsLocation(int line, int column) {
			MarkedYAMLException scanner = markedFailure(line, column, null);
			assertEquals(new SecurityPolicyYAMLReader.ParserProblem(12, 21, "wrapped"),
					SecurityPolicyYAMLReader.parserProblemOf(jacksonFailure("wrapped", 12, 21, scanner)));
		}

		/**
		 * Checks that a cause without text, or with blank text, is named by its class
		 * alone.
		 *
		 * @param text the cause's text, or null.
		 */
		@ParameterizedTest(name = "text \"{0}\"")
		@CsvSource(value = { "NULL", "'  '" }, nullValues = "NULL")
		void aCauseWithoutTextIsNamedByItsClass(String text) {
			assertEquals("IllegalStateException", SecurityPolicyYAMLReader.causeOf(new IllegalStateException(text)));
		}

		/**
		 * Checks that the cause chain of the named cause is walked once although it
		 * loops back, and that its innermost failure is named.
		 */
		@Test
		void aCyclicChainNamesItsInnermostCause() {
			IllegalStateException outer = new IllegalStateException("outer");
			IllegalArgumentException inner = new IllegalArgumentException("inner", outer);
			outer.initCause(inner);
			assertEquals("IllegalArgumentException: inner", SecurityPolicyYAMLReader.causeOf(outer));
		}

		/**
		 * Checks that an Ares message in the chain is quoted without its prefix, even
		 * when a failure without text lies underneath it.
		 */
		@Test
		void anAresCauseIsQuotedWithoutItsPrefix() {
			RuntimeException denied = new RuntimeException(
					"Ares Security Error (Reason: Student-Code; Stage: Execution): access denied",
					new IllegalStateException());
			assertEquals("access denied", SecurityPolicyYAMLReader.causeOf(denied));
		}

		/**
		 * Checks that without a trustworthy position the reader keeps its general
		 * reading failure.
		 */
		@Test
		void withoutAPositionTheReaderKeepsItsGeneralMessage(@TempDir Path tempDir) {
			Path policy = tempDir.resolve("policy.yaml");
			JsonParseException failure = jacksonFailure("broken", 12, -1, null);
			assertEquals(
					Messages.localized("security.policy.read.failed", policy.toString(),
							SecurityPolicyYAMLReader.causeOf(failure)),
					SecurityPolicyYAMLReader.parseFailureMessage(policy, failure));
		}
	}

	/**
	 * Lists files the parser cannot read, each with the line and column the parser
	 * reports for it: the culprit's own place, or the place just after it, which is
	 * why the message tells the reader to check the lines above as well.
	 *
	 * @return the text, the line and the column.
	 */
	static Stream<Arguments> unreadableFiles() {
		return Stream.of(
				Arguments.of("thisPolicyFileCompliesToThePolicyVersion: 1\nregardingTheSupervisedCode:\n"
						+ "\ttheFollowingClassesAreTestClasses: []\n", 3, 1),
				Arguments.of(
						"thisPolicyFileCompliesToThePolicyVersion: 1\nthisPolicyFileCompliesToThePolicyVersion: 1\n", 2,
						41),
				Arguments.of("a: 1\nb:2\nc: 3\n", 3, 1), Arguments.of("a:\n  - b: 1\n   c: 2\n", 3, 4),
				Arguments.of("a: \"x\nb: \"y\"\n", 2, 5), Arguments.of("? [a, b]\n: 1\n", 1, 4),
				Arguments.of("a: &d x\n*d : y\n", 2, 3));
	}

	/**
	 * Lists files that refer to another place with an alias, each with the line and
	 * column of the alias.
	 *
	 * @return the text, the line and the column.
	 */
	static Stream<Arguments> filesWithAnAlias() {
		return Stream.of(Arguments.of("a: &d x\nb: *d\n", 2, 4), Arguments.of("a: &d x\nb:\n  - y\n  - *d\n", 4, 5),
				Arguments.of("a: &d {x: 1}\nb:\n  <<: *d\n", 3, 7));
	}

	/**
	 * Builds a minimal policy with one network, one thread and one timeout entry.
	 *
	 * @param port        the port as written.
	 * @param threadCount the thread count as written.
	 * @param timeout     the timeout as written.
	 * @return the policy text.
	 */
	private static String numbers(String port, String threadCount, String timeout) {
		return minimalPolicy().replace("regardingNetworkConnections: []", """
				regardingNetworkConnections:
				      - onTheHost: localhost
				        %s
				        openConnections: true
				        sendData: false
				        receiveData: false""".formatted(numberLine("port", port)))
				.replace("regardingThreadCreations: []", """
						regardingThreadCreations:
						      - %s
						        ofThisClass: java.lang.Thread""".formatted(numberLine("threads", threadCount)))
				.replace("regardingTimeouts: []", """
						regardingTimeouts:
						      - %s""".formatted(numberLine("timeout", timeout)));
	}

	/**
	 * Writes one number field as a YAML line, without its indentation.
	 *
	 * @param field   port, threads or timeout.
	 * @param written the value as written.
	 * @return the line.
	 */
	private static String numberLine(String field, String written) {
		return switch (field) {
		case "port" -> "onThePort: " + written;
		case "threads" -> "createTheFollowingNumberOfThreads: " + written;
		default -> "timeout: " + written;
		};
	}

	/**
	 * Returns the value {@link #numbers} is called with for a field in the cases.
	 *
	 * @param field port, threads or timeout.
	 * @return its default.
	 */
	private static String numberDefault(String field) {
		return "timeout".equals(field) ? "1" : "0";
	}

	/**
	 * Returns the short path a refusal names for a number field.
	 *
	 * @param field port, threads or timeout.
	 * @return the short path.
	 */
	private static String numberPath(String field) {
		return switch (field) {
		case "port" -> "regardingNetworkConnections[0].onThePort";
		case "threads" -> "regardingThreadCreations[0].createTheFollowingNumberOfThreads";
		default -> "regardingTimeouts[0].timeout";
		};
	}

	@Nested
	@DisplayName("Preset and parent file keys")
	class PresetTests {

		/** Everything of a minimal policy below its version line. */
		private static final String BODY = """
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""";

		/**
		 * Writes a minimal policy with extra top-level lines and reads it.
		 *
		 * @param tempDir  the folder to write it in.
		 * @param topLevel the extra top-level lines.
		 * @return the policy as read.
		 * @throws IOException if the file cannot be written.
		 */
		private SecurityPolicy read(Path tempDir, String topLevel) throws IOException {
			Path policyFile = tempDir.resolve("policy.yaml");
			Files.writeString(policyFile, "thisPolicyFileCompliesToThePolicyVersion: 1\n" + topLevel + BODY);
			return reader.readSecurityPolicyFrom(policyFile);
		}

		/**
		 * The message of the refusal that reading such a policy throws.
		 *
		 * @param tempDir  the folder to write it in.
		 * @param topLevel the extra top-level lines.
		 * @return the message.
		 */
		private String rejection(Path tempDir, String topLevel) {
			return assertThrows(SecurityException.class, () -> read(tempDir, topLevel)).getMessage();
		}

		/** Should accept an empty preset list and leave the policy unchanged. */
		@Test
		@DisplayName("Should accept an empty preset list and leave the policy unchanged")
		void shouldAcceptAnEmptyPresetList(@TempDir Path tempDir) throws IOException {
			SecurityPolicy policy = read(tempDir, "basedOnTheFollowingPresets: []\n");

			assertTrue(policy.basedOnTheFollowingPresets().isEmpty());
			assertTrue(policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
					.regardingPackageImports().isEmpty());
		}

		/** Should merge every listed preset into the read policy. */
		@Test
		@DisplayName("Should merge every listed preset into the read policy")
		void shouldMergeEveryListedPreset(@TempDir Path tempDir) throws IOException {
			SecurityPolicy policy = read(tempDir, "basedOnTheFollowingPresets: [MOCKITO, JUNIT]\n");

			assertEquals(List.of(SecurityPolicyPreset.MOCKITO, SecurityPolicyPreset.JUNIT),
					policy.basedOnTheFollowingPresets());
			assertEquals(List.of(new PackagePermission("org.mockito"), new PackagePermission("org.junit.jupiter.api")),
					policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
							.regardingPackageImports());
		}

		/** Should default to no preset and no parent when the keys are absent. */
		@Test
		@DisplayName("Should default to no preset and no parent when the keys are absent")
		void shouldNotRequireEitherKey(@TempDir Path tempDir) throws IOException {
			Path policyFile = tempDir.resolve("no-preset.yaml");
			Files.writeString(policyFile, minimalPolicy());

			SecurityPolicy policy = reader.readSecurityPolicyFrom(policyFile);

			assertTrue(policy.basedOnTheFollowingPresets().isEmpty());
			assertNull(policy.extendsThePolicyFile());
		}

		/** Should reject an unknown preset name, naming the entry. */
		@Test
		@DisplayName("Should reject an unknown preset name, naming the entry")
		void shouldRejectAnUnknownPresetName(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "basedOnTheFollowingPresets: [MOCKITO, DOES_NOT_EXIST]\n"))
					.contains("basedOnTheFollowingPresets[1]").contains("DOES_NOT_EXIST");
		}

		/** Should reject an explicit null preset list. */
		@Test
		@DisplayName("Should reject an explicit null preset list")
		void shouldRejectANullPresetList(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "basedOnTheFollowingPresets: null\n"))
					.contains(Messages.localized("policy.schema.null.list", "basedOnTheFollowingPresets"));
		}

		/** Should reject a single preset name written without a list. */
		@Test
		@DisplayName("Should reject a single preset name written without a list")
		void shouldRejectAPresetNameThatIsNoList(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "basedOnTheFollowingPresets: MOCKITO\n"))
					.contains("basedOnTheFollowingPresets").contains("MOCKITO");
		}

		/** Should reject the unreleased singular key as unknown. */
		@Test
		@DisplayName("Should reject the unreleased singular key as unknown")
		void shouldRejectTheSingularKey(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "basedOnTheFollowingPreset: MOCKITO\n"))
					.contains(Messages.localized("policy.schema.unknown.field",
							Messages.localized("policy.schema.root"), "basedOnTheFollowingPreset",
							"basedOnTheFollowingPresets, extendsThePolicyFile, regardingTheSupervisedCode, "
									+ "thisPolicyFileCompliesToThePolicyVersion"));
		}

		/** Should reject a blank parent file. */
		@Test
		@DisplayName("Should reject a blank parent file")
		void shouldRejectABlankParentFile(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "extendsThePolicyFile: \"  \"\n")).contains("extendsThePolicyFile");
		}

		/** Should reject an absolute parent file. */
		@Test
		@DisplayName("Should reject an absolute parent file")
		void shouldRejectAnAbsoluteParentFile(@TempDir Path tempDir) {
			assertThat(rejection(tempDir, "extendsThePolicyFile: \"/etc/policy.yaml\"\n")).contains(Messages
					.localized("policy.schema.parent.absolute", "extendsThePolicyFile", "\"/etc/policy.yaml\""));
		}

		/**
		 * Reads a standalone policy stored as an entry of a JAR, which has no real
		 * path, and checks that the composed result names the path as given.
		 */
		@Test
		@DisplayName("Should still read a standalone policy from a JAR entry")
		void shouldReadAStandalonePolicyFromAJarEntry(@TempDir Path tempDir) throws IOException {
			Path jar = tempDir.resolve("fixture.jar");
			try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
				out.putNextEntry(new JarEntry("policy.yaml"));
				out.write(minimalPolicy().getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
			Path entry = jar.resolve("policy.yaml");

			assertNotNull(reader.readSecurityPolicyFrom(entry));
			assertEquals(List.of(entry), reader.readComposedSecurityPolicyFrom(entry, List.of()).policyFiles());
		}

		/**
		 * Reads a policy stored as an entry of a JAR that names a parent stored next to
		 * it, and checks that the parent is refused, since an entry has no folder on
		 * disk to look the parent up in.
		 */
		@Test
		@DisplayName("Should refuse a parent named by a policy in a JAR entry")
		void shouldRefuseAParentNamedByAPolicyInAJarEntry(@TempDir Path tempDir) throws IOException {
			Path jar = tempDir.resolve("fixture.jar");
			try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
				out.putNextEntry(new JarEntry("policy.yaml"));
				out.write(("thisPolicyFileCompliesToThePolicyVersion: 1\nextendsThePolicyFile: \"base.yaml\"\n" + BODY)
						.getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
				out.putNextEntry(new JarEntry("base.yaml"));
				out.write(minimalPolicy().getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
			Path entry = jar.resolve("policy.yaml");

			SecurityException refusal = assertThrows(SecurityException.class,
					() -> reader.readComposedSecurityPolicyFrom(entry, List.of()));
			assertEquals(Messages.localized("security.policy.parent.missing", "base.yaml", entry),
					refusal.getMessage());
		}

		/**
		 * Reads a policy through a link and checks that the file listed for protection
		 * is the file the link pointed at when it was read.
		 */
		@Test
		@DisplayName("Should list the real file it read when the policy is named through a link")
		void shouldListTheRealFileReadThroughALink(@TempDir Path tempDir) throws IOException {
			Path target = tempDir.resolve("target.yaml");
			Files.writeString(target, minimalPolicy());
			Path link = tempDir.resolve("link.yaml");
			try {
				Files.createSymbolicLink(link, target);
			} catch (UnsupportedOperationException | IOException unsupported) {
				Assumptions.abort("symbolic links are not supported here");
			}

			assertEquals(List.of(target.toRealPath()),
					reader.readComposedSecurityPolicyFrom(link, List.of()).policyFiles());
		}

		/**
		 * Checks that the default composed read, for a format without composition,
		 * reads the policy and lists its real path rather than the name it was given.
		 */
		@Test
		@DisplayName("Should list the real path from the default composed read")
		void shouldListTheRealPathFromTheDefaultComposedRead(@TempDir Path tempDir) throws IOException {
			Files.createDirectories(tempDir.resolve("sub"));
			Path policyFile = tempDir.resolve("policy.yaml");
			Files.writeString(policyFile, minimalPolicy());
			SecurityPolicyReader plain = new SecurityPolicyReader(yamlMapper) {
				/**
				 * Hands the reading to this test's YAML reader.
				 *
				 * @param securityPolicyPath the policy file.
				 * @return the policy as read.
				 */
				@Override
				public SecurityPolicy readSecurityPolicyFrom(Path securityPolicyPath) {
					return reader.readSecurityPolicyFrom(securityPolicyPath);
				}
			};

			assertEquals(List.of(policyFile.toRealPath()), plain
					.readComposedSecurityPolicyFrom(tempDir.resolve("sub/../policy.yaml"), List.of()).policyFiles());
		}

		/** Should reject both keys inside a preset file. */
		@Test
		@DisplayName("Should reject both keys inside a preset file")
		void shouldRejectBothKeysInsideAPreset() throws IOException {
			for (String key : List.of("basedOnTheFollowingPresets: [JUNIT]", "extendsThePolicyFile: \"base.yaml\"")) {
				JsonNode presetRoot = yamlMapper
						.readTree("thisPolicyFileCompliesToThePolicyVersion: 1\n" + key + "\n" + BODY);

				assertThrows(MismatchedInputException.class,
						() -> SecurityPolicySchemaValidator.validate(presetRoot, false), key);
			}
		}
	}

	private static String minimalPolicy() {
		return minimalPolicy(1);
	}

	/**
	 * The smallest valid policy, declaring the given policy-format version.
	 *
	 * @param version the declared version.
	 * @return the policy text.
	 */
	private static String minimalPolicy(int version) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: %d
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				""".formatted(version);
	}
}
