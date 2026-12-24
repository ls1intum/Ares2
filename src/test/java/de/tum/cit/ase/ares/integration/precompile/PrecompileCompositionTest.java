package de.tum.cit.ase.ares.integration.precompile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Checks that precompile writes the composed policy: what a parent file sets
 * reaches the generated sources, and a broken parent stops the run before
 * anything is written.
 */
class PrecompileCompositionTest {

	/** The start of every policy file this test writes. */
	private static final String SCOPE = """
			regardingTheSupervisedCode:
			  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
			  theSupervisedCodeUsesTheFollowingPackage: "com.example"
			  theMainClassInsideThisPackageIs: "Main"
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
	 * Makes an empty Maven project to write into.
	 *
	 * @param folder the folder to make it in.
	 * @return the project folder.
	 */
	private static Path project(Path folder) throws IOException {
		Path project = Files.createDirectory(folder.resolve("project"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Files.createDirectories(project.resolve("src/main/java"));
		Files.createDirectories(project.resolve("src/test/java"));
		Files.createDirectories(project.resolve("target/classes"));
		return project;
	}

	/**
	 * A failure message set only in the parent file is written into the settings
	 * class.
	 */
	@Test
	void theParentsSettingIsWrittenIntoTheGeneratedSources(@TempDir Path folder) throws IOException {
		Path project = project(folder);
		Files.writeString(folder.resolve("parent.yaml"), "thisPolicyFileCompliesToThePolicyVersion: 2\n" + SCOPE + """
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheFailureFeedbackForTheTestCases:
				      onlyPrivilegedExceptionsAreReported: true
				      theFailureMessageForOtherExceptionsIs: "Message from the parent file"
				""");
		Path policy = folder.resolve("policy.yaml");
		Files.writeString(policy, "thisPolicyFileCompliesToThePolicyVersion: 2\n"
				+ "basedOnTheFollowingPresets: [JUNIT]\nextendsThePolicyFile: \"parent.yaml\"\n" + SCOPE);
		Path target = project.resolve("src/test/java");

		List<Path> written = SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy)
				.projectFolderPath(project).build().createTestCases().writeTestCases(target);

		Path settings = target.toRealPath()
				.resolve(TestBehaviorConfiguration.GENERATED_CLASS_NAME.replace('.', '/') + ".java");
		assertThat(written).contains(settings);
		assertThat(Files.readString(settings)).contains("Message from the parent file");
	}

	/** A parent that does not exist stops precompile before anything is written. */
	@Test
	void aMissingParentWritesNothing(@TempDir Path folder) throws IOException {
		Path project = project(folder);
		Path policy = folder.resolve("policy.yaml");
		Files.writeString(policy,
				"thisPolicyFileCompliesToThePolicyVersion: 2\nextendsThePolicyFile: \"missing.yaml\"\n" + SCOPE);
		Path target = project.resolve("src/test/java");

		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy)
						.projectFolderPath(project).build().createTestCases().writeTestCases(target));

		assertThat(refusal.getMessage())
				.isEqualTo(Messages.localized("security.policy.parent.missing", "missing.yaml", policy.toRealPath()));
		try (var entries = Files.list(target)) {
			assertThat(entries).isEmpty();
		}
	}
}
