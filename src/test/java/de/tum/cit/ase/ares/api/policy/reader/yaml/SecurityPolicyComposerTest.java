package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;

/**
 * Proves how a policy file is composed with its parent files and presets, and
 * that a cycle, a parent outside the folder, a link or hard link leading out,
 * an absolute, missing, invalid or folder parent, and a too-low version each
 * stop the run.
 */
class SecurityPolicyComposerTest {

	/** A fresh folder for each test's policy files. */
	@TempDir
	Path folder;

	/** The reader under test, which composes as it reads. */
	private final SecurityPolicyYAMLReader reader = new SecurityPolicyYAMLReader(new YAMLMapper());

	/**
	 * Writes a policy file granting one package import.
	 *
	 * @param file     the file.
	 * @param version  the declared version.
	 * @param topLevel extra top-level lines, such as a parent or presets.
	 * @param imported the package it grants.
	 * @return the file.
	 */
	private static Path policy(Path file, int version, String topLevel, String imported) throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, "thisPolicyFileCompliesToThePolicyVersion: " + version + "\n" + topLevel + """
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports:
				      - importTheFollowingPackage: "%s"
				    regardingTimeouts: []
				""".formatted(imported));
		return file;
	}

	/**
	 * The package imports a policy grants.
	 *
	 * @param policy the policy.
	 * @return its package imports.
	 */
	private static List<PackagePermission> imports(SecurityPolicy policy) {
		return policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted().regardingPackageImports();
	}

	/**
	 * The message of the refusal that reading a policy file throws.
	 *
	 * @param file the policy file.
	 * @return the message.
	 */
	private String refusal(Path file) {
		return assertThrows(SecurityException.class, () -> reader.readSecurityPolicyFrom(file)).getMessage();
	}

	/** A file without presets or parent is read as before. */
	@Test
	void aFileWithoutPresetsOrParentIsReadAsBefore() throws IOException {
		Path file = policy(folder.resolve("policy.yaml"), 1, "", "java.util");

		ComposedSecurityPolicy composed = reader.readComposedSecurityPolicyFrom(file, List.of());

		assertThat(imports(composed.securityPolicy())).containsExactly(new PackagePermission("java.util"));
		assertThat(composed.policyFiles()).containsExactly(file.toRealPath());
	}

	/** A three file chain merges farthest first and lists every file. */
	@Test
	void aThreeFileChainMergesFarthestFirstAndListsEveryFile() throws IOException {
		Path grandparent = policy(folder.resolve("base/shared/grandparent.yaml"), 1, "", "java.time");
		Path parent = policy(folder.resolve("base/parent.yaml"), 1,
				"extendsThePolicyFile: \"shared/grandparent.yaml\"\n", "java.text");
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"base/parent.yaml\"\n",
				"java.util");

		ComposedSecurityPolicy composed = reader.readComposedSecurityPolicyFrom(file, List.of());

		assertThat(imports(composed.securityPolicy())).containsExactly(new PackagePermission("java.time"),
				new PackagePermission("java.text"), new PackagePermission("java.util"));
		assertThat(composed.policyFiles()).containsExactly(file.toRealPath(), parent.toRealPath(),
				grandparent.toRealPath());
	}

	/** Presets come first then the parent then the file. */
	@Test
	void presetsComeFirstThenTheParentThenTheFile() throws IOException {
		policy(folder.resolve("parent.yaml"), 1, "basedOnTheFollowingPresets: [JUNIT]\n", "java.text");
		Path file = policy(folder.resolve("policy.yaml"), 1,
				"basedOnTheFollowingPresets: [MOCKITO]\nextendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		SecurityPolicy composed = reader.readComposedSecurityPolicyFrom(file, List.of(SecurityPolicyPreset.SWING))
				.securityPolicy();

		assertThat(composed.basedOnTheFollowingPresets()).containsExactly(SecurityPolicyPreset.JUNIT,
				SecurityPolicyPreset.MOCKITO, SecurityPolicyPreset.SWING);
		assertThat(imports(composed)).containsExactly(new PackagePermission("org.junit.jupiter.api"),
				new PackagePermission("org.mockito"), new PackagePermission("javax.swing"),
				new PackagePermission("java.awt"), new PackagePermission("java.text"),
				new PackagePermission("java.util"));
	}

	/** A preset named twice is merged once. */
	@Test
	void aPresetNamedTwiceIsMergedOnce() throws IOException {
		Path file = policy(folder.resolve("policy.yaml"), 1, "basedOnTheFollowingPresets: [MOCKITO]\n", "java.util");

		SecurityPolicy composed = reader.readComposedSecurityPolicyFrom(file, List.of(SecurityPolicyPreset.MOCKITO))
				.securityPolicy();

		assertThat(composed.basedOnTheFollowingPresets()).containsExactly(SecurityPolicyPreset.MOCKITO);
	}

	/** A two file cycle is refused rather than followed forever. */
	@Test
	void aTwoFileCycleIsRefusedRatherThanFollowedForever() throws IOException {
		Path other = policy(folder.resolve("other.yaml"), 1, "extendsThePolicyFile: \"policy.yaml\"\n", "java.time");
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"other.yaml\"\n", "java.util");

		assertThat(refusal(file)).isEqualTo(Messages.localized("security.policy.parent.cycle", file.toRealPath()));
		assertThat(other).exists();
	}

	/** A file naming itself is a cycle. */
	@Test
	void aFileNamingItselfIsACycle() throws IOException {
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"policy.yaml\"\n", "java.util");

		assertThat(refusal(file)).isEqualTo(Messages.localized("security.policy.parent.cycle", file.toRealPath()));
	}

	/** A parent above the folder is refused. */
	@Test
	void aParentAboveTheFolderIsRefused() throws IOException {
		policy(folder.resolve("outside.yaml"), 1, "", "java.time");
		Path file = policy(folder.resolve("exercise/policy.yaml"), 1, "extendsThePolicyFile: \"../outside.yaml\"\n",
				"java.util");

		assertThat(refusal(file))
				.isEqualTo(Messages.localized("security.policy.parent.outside", "../outside.yaml", file.toRealPath()));
	}

	/** A link leading out of the folder is refused. */
	@Test
	void aLinkLeadingOutOfTheFolderIsRefused() throws IOException {
		Path outside = policy(folder.resolve("outside.yaml"), 1, "", "java.time");
		Path exercise = Files.createDirectories(folder.resolve("exercise"));
		try {
			Files.createSymbolicLink(exercise.resolve("parent.yaml"), outside);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("The file system cannot create symbolic links here");
		}
		Path file = policy(exercise.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		assertThat(refusal(file))
				.isEqualTo(Messages.localized("security.policy.parent.outside", "parent.yaml", file.toRealPath()));
	}

	/** A hard linked parent is refused. */
	@Test
	void aHardLinkedParentIsRefused() throws IOException {
		Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("unix"),
				"Only a Unix file system says how many names a file has");
		Path outside = policy(folder.resolve("outside.yaml"), 1, "", "java.time");
		Path exercise = Files.createDirectories(folder.resolve("exercise"));
		Path link = exercise.resolve("parent.yaml");
		try {
			Files.createLink(link, outside);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("The file system cannot create hard links here");
		}
		Path file = policy(exercise.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		assertThat(refusal(file)).isEqualTo(Messages.localized("security.policy.parent.hard.link", link.toRealPath()));
	}

	/**
	 * A file system without link counts reports one name, the accepted limit on
	 * Windows. A ZIP file system stands in for one, since it has no Unix view.
	 */
	@Test
	void aFileSystemWithoutLinkCountsReportsOneName() throws IOException {
		Path archive = folder.resolve("policies.zip");
		try (FileSystem zip = FileSystems.newFileSystem(archive, Map.of("create", "true"))) {
			Path parent = Files.writeString(zip.getPath("parent.yaml"), "x");
			assertThat(zip.supportedFileAttributeViews()).doesNotContain("unix");
			assertThat(SecurityPolicyComposer.hasSeveralNames(parent)).isFalse();
		}
	}

	/** An absolute parent is refused by the schema. */
	@Test
	void anAbsoluteParentIsRefusedByTheSchema() throws IOException {
		Path outside = policy(folder.resolve("outside.yaml"), 1, "", "java.time");
		Path file = policy(folder.resolve("policy.yaml"), 1,
				"extendsThePolicyFile: \"" + outside.toAbsolutePath().toString().replace('\\', '/') + "\"\n",
				"java.util");

		assertThat(refusal(file)).contains("extendsThePolicyFile");
	}

	/** A missing parent fails naming it. */
	@Test
	void aMissingParentFailsNamingIt() throws IOException {
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"missing.yaml\"\n", "java.util");

		assertThat(refusal(file))
				.isEqualTo(Messages.localized("security.policy.parent.missing", "missing.yaml", file.toRealPath()));
	}

	/** A schema invalid parent fails naming it. */
	@Test
	void aSchemaInvalidParentFailsNamingIt() throws IOException {
		Path parent = folder.resolve("parent.yaml");
		Files.writeString(parent, "thisPolicyFileCompliesToThePolicyVersion: 1\nunknownField: true\n");
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		assertThat(refusal(file)).contains(parent.toRealPath().toString());
	}

	/** A parent that is a folder is refused. */
	@Test
	void aParentThatIsAFolderIsRefused() throws IOException {
		Files.createDirectories(folder.resolve("base"));
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"base\"\n", "java.util");

		assertThat(refusal(file))
				.isEqualTo(Messages.localized("security.policy.parent.outside", "base", file.toRealPath()));
	}

	/** A file declaring a version below its parent is refused. */
	@Test
	void aFileDeclaringAVersionBelowItsParentIsRefused() throws IOException {
		Path parent = policy(folder.resolve("parent.yaml"), 2, "", "java.time");
		Path file = policy(folder.resolve("policy.yaml"), 1, "extendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		assertThat(refusal(file)).isEqualTo(Messages.localized("security.policy.version.below.chain", file.toRealPath(),
				1, parent.toRealPath().toString(), 2));
	}

	/** A file declaring the parents version is accepted. */
	@Test
	void aFileDeclaringTheParentsVersionIsAccepted() throws IOException {
		policy(folder.resolve("parent.yaml"), 2, "", "java.time");
		Path file = policy(folder.resolve("policy.yaml"), 2, "extendsThePolicyFile: \"parent.yaml\"\n", "java.util");

		assertThat(imports(reader.readSecurityPolicyFrom(file))).hasSize(2);
	}
}
