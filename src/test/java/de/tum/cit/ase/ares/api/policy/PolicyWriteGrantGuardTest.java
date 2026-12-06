package de.tum.cit.ase.ares.api.policy;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;

/**
 * Checks that a policy granting overwrite or create on its own file or folder
 * is refused, links followed, and that wider or unrelated grants are accepted.
 */
class PolicyWriteGrantGuardTest {

	/** The folder all files of a test live in. */
	@TempDir
	Path root;

	/** The folder of the policy file. */
	private Path policyFolder;

	/** The policy file. */
	private Path policyFile;

	/** The caller's locale, restored after each test. */
	private Locale originalLocale;

	/**
	 * Writes a policy file into its own folder.
	 *
	 * @throws IOException if it cannot be written
	 */
	@BeforeEach
	void writeThePolicyFile() throws IOException {
		originalLocale = Locale.getDefault();
		policyFolder = Files.createDirectories(root.resolve("policies"));
		policyFile = Files.writeString(policyFolder.resolve("Policy.yaml"), "rules");
	}

	/** Restores the locale. */
	@AfterEach
	void restoreTheLocale() {
		Locale.setDefault(originalLocale);
	}

	/**
	 * An overwrite or create grant on the file or its folder is refused.
	 *
	 * @param overwrite whether the grant overwrites rather than creates
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aGrantOnTheFileOrFolderIsRefused(boolean overwrite) {
		assertRefused(policyFile, grant(policyFile.toString(), overwrite));
		assertRefused(policyFile, grant(policyFolder.toString(), overwrite));
	}

	/**
	 * A grant on the folder through a chain of links is refused.
	 *
	 * @throws IOException if a link cannot be made
	 */
	@Test
	void aGrantThroughAChainOfLinksIsRefused() throws IOException {
		Path second = link(root.resolve("second"), policyFolder);
		Path first = link(root.resolve("first"), second);
		assertRefused(policyFile, grant(first.toString(), true));
	}

	/**
	 * The policy named through a link before {@code ..} is protected on both
	 * routes: the one the name takes and the one with {@code ..} removed first.
	 *
	 * @throws IOException if a link or folder cannot be made
	 */
	@Test
	void aLinkBeforeDotDotProtectsBothRoutes() throws IOException {
		Path deep = Files.createDirectories(root.resolve("elsewhere/deep"));
		Path link = link(root.resolve("hop"), deep);
		Path routedFolder = Files.createDirectories(root.resolve("elsewhere/policies"));
		Path routedPolicy = Files.writeString(routedFolder.resolve("Policy.yaml"), "rules");
		Path named = link.resolve("../policies/Policy.yaml");
		Assumptions.assumeTrue(Files.isSameFile(named, routedPolicy), "The route through the link does not exist");
		assertRefused(named, grant(routedFolder.toString(), true));
		assertRefused(named, grant(policyFolder.toString(), true));
	}

	/**
	 * A folder whose name ends in a space is matched exactly as written.
	 *
	 * @throws IOException if the folder cannot be made
	 */
	@Test
	void aNameEndingInASpaceIsMatchedExactly() throws IOException {
		Path spaced = folderEndingInASpace();
		Path policy = Files.writeString(spaced.resolve("Policy.yaml"), "rules");
		assertRefused(policy, grant(spaced.toString(), true));
		assertAccepted(policy, grant(root.resolve("spaced").toString(), true));
	}

	/**
	 * Makes a folder whose name ends in a space, or skips the test where the file
	 * system refuses such a name.
	 *
	 * @return the folder
	 * @throws IOException if the folder cannot be made for another reason
	 */
	private Path folderEndingInASpace() throws IOException {
		try {
			return Files.createDirectories(root.resolve("spaced "));
		} catch (InvalidPathException refused) {
			Assumptions.abort("This file system refuses a name ending in a space: " + refused.getMessage());
			return root;
		}
	}

	/**
	 * A grant on a second name of the policy folder is refused.
	 *
	 * @throws IOException if the link cannot be made
	 */
	@Test
	void aGrantOnASecondNameIsRefused() throws IOException {
		Path secondName = link(root.resolve("alias"), policyFolder);
		assertRefused(secondName.resolve("Policy.yaml"), grant(policyFolder.toString(), true));
		assertRefused(policyFile, grant(secondName.toString(), true));
	}

	/** A grant on every path, on a folder above, or elsewhere is accepted. */
	@Test
	void widerAndUnrelatedGrantsAreAccepted() {
		assertAccepted(policyFile, grant("*", true));
		assertAccepted(policyFile, grant(root.toString(), true));
		assertAccepted(policyFile, grant(root.resolve("other").toString(), true));
	}

	/** A read, run or delete grant on the file is not a write grant. */
	@Test
	void aGrantThatDoesNotWriteIsAccepted() {
		FilePermission readRunDelete = new FilePermission(policyFile.toString(), true, false, false, true, true);
		assertAccepted(policyFile, readRunDelete);
	}

	/**
	 * A link loop on the way to the policy is refused as unresolvable.
	 *
	 * @throws IOException if a link cannot be made
	 */
	@Test
	void anUnresolvableLocationIsRefused() throws IOException {
		Path loop = root.resolve("loop");
		link(loop, loop);
		Path named = loop.resolve("Policy.yaml");
		assertThatThrownBy(() -> PolicyWriteGrantGuard.requireNoWriteGrantOnThePolicy(named,
				policyOf(grant(policyFolder.toString(), true)))).isInstanceOf(SecurityException.class).hasMessage(
						Messages.localized("policy.write.grant.unresolvable", named, policyFolder.toString()));
	}

	/**
	 * The refusal reads in the selected language.
	 *
	 * @param language the language
	 */
	@ParameterizedTest
	@ValueSource(strings = { "en", "de" })
	void theRefusalUsesTheSelectedLanguage(String language) {
		Locale.setDefault(Locale.forLanguageTag(language));
		assertThatThrownBy(() -> PolicyWriteGrantGuard.requireNoWriteGrantOnThePolicy(policyFile,
				policyOf(grant(policyFolder.toString(), true)))).isInstanceOf(SecurityException.class).hasMessage(
						Messages.localized("policy.write.grant.policy", policyFile, policyFolder.toString()));
	}

	/**
	 * Requires the guard to refuse a grant.
	 *
	 * @param policyPath the policy file, as named
	 * @param grant      the grant
	 */
	private static void assertRefused(Path policyPath, FilePermission grant) {
		assertThatThrownBy(() -> PolicyWriteGrantGuard.requireNoWriteGrantOnThePolicy(policyPath, policyOf(grant)))
				.isInstanceOf(SecurityException.class).hasMessage(Messages.localized("policy.write.grant.policy",
						policyPath, grant.onThisPathAndAllPathsBelow()));
	}

	/**
	 * Requires the guard to accept a grant.
	 *
	 * @param policyPath the policy file, as named
	 * @param grant      the grant
	 */
	private static void assertAccepted(Path policyPath, FilePermission grant) {
		assertThatCode(() -> PolicyWriteGrantGuard.requireNoWriteGrantOnThePolicy(policyPath, policyOf(grant)))
				.doesNotThrowAnyException();
	}

	/**
	 * An overwrite or create grant on one path.
	 *
	 * @param path      the path, as written
	 * @param overwrite whether it overwrites rather than creates
	 * @return the grant
	 */
	private static FilePermission grant(String path, boolean overwrite) {
		return new FilePermission(path, false, overwrite, !overwrite, false, false);
	}

	/**
	 * A policy with one file grant.
	 *
	 * @param grant the grant
	 * @return the policy
	 */
	private static SecurityPolicy policyOf(FilePermission grant) {
		ResourceAccesses accesses = ResourceAccesses.builder().regardingFileSystemInteractions(List.of(grant))
				.regardingNetworkConnections(List.of()).regardingCommandExecutions(List.of())
				.regardingThreadCreations(List.of()).regardingPackageImports(List.of()).build();
		SupervisedCode code = new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
				"de.example.test", "Main", List.of(), accesses, null);
		return SecurityPolicy.builder().regardingTheSupervisedCode(code).build();
	}

	/**
	 * Makes a symbolic link, or skips the test where the file system cannot.
	 *
	 * @param link   the link
	 * @param target where it points
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
			return link;
		}
	}
}
