package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.testutilities.PolicyFiles;

/**
 * Checks that the security extension reads each policy file once per run and
 * keeps the reading, so a file changed while tests run changes nothing.
 */
class JupiterSecurityExtensionPolicyReadingTest {

	/** The folder of the policy files of a test. */
	@TempDir
	Path folder;

	/** The first reading is kept after the file is rewritten. */
	@Test
	void theFirstReadingIsKeptAfterARewrite() {
		Path policy = PolicyFiles.write(folder.resolve("Policy.yaml"), "de.example.original");
		SecurityPolicy first = JupiterSecurityExtension.keptReading(policy, Path.of(""));
		PolicyFiles.write(policy, "de.example.rewritten");

		SecurityPolicy later = JupiterSecurityExtension.keptReading(policy, Path.of(""));

		assertThat(later).isSameAs(first);
		assertThat(PolicyFiles.packageOf(later)).isEqualTo("de.example.original");
	}

	/** Another within-path is a reading of its own. */
	@Test
	void anotherWithinPathIsASeparateReading() {
		Path policy = PolicyFiles.write(folder.resolve("Policy.yaml"), "de.example.original");
		SecurityPolicy whole = JupiterSecurityExtension.keptReading(policy, Path.of(""));
		SecurityPolicy narrowed = JupiterSecurityExtension.keptReading(policy, Path.of("test-classes/example"));

		assertThat(narrowed).isNotSameAs(whole);
		assertThat(JupiterSecurityExtension.keptReading(policy, Path.of("test-classes/example"))).isSameAs(narrowed);
	}

	/**
	 * The same file named by its own path, through a symbolic link to it and
	 * through a symbolic link to its folder shares one reading.
	 *
	 * @throws IOException if a link cannot be read back
	 */
	@Test
	void namesThroughLinksShareOneReading() throws IOException {
		Path policy = PolicyFiles.write(folder.resolve("real/Policy.yaml"), "de.example.original");
		Path fileLink = link(folder.resolve("Link.yaml"), policy);
		Path folderLink = link(folder.resolve("alias"), policy.getParent());
		Assumptions.assumeTrue(Files.isSameFile(fileLink, policy) && Files.isSameFile(folderLink, policy.getParent()),
				"The links do not lead to the policy on this file system");

		SecurityPolicy direct = JupiterSecurityExtension.keptReading(policy, Path.of(""));

		assertThat(JupiterSecurityExtension.keptReading(fileLink, Path.of(""))).isSameAs(direct);
		assertThat(JupiterSecurityExtension.keptReading(folderLink.resolve("Policy.yaml"), Path.of("")))
				.isSameAs(direct);
	}

	/** A broken policy stays refused with the same exception after it is fixed. */
	@Test
	void aBrokenPolicyStaysRefused() throws IOException {
		Path policy = Files.writeString(folder.resolve("Broken.yaml"), "this: [is not a policy");
		Throwable first = catchThrowable(() -> JupiterSecurityExtension.keptReading(policy, Path.of("")));
		PolicyFiles.write(policy, "de.example.fixed");

		Throwable later = catchThrowable(() -> JupiterSecurityExtension.keptReading(policy, Path.of("")));

		assertThat(first).isNotNull();
		assertThat(later).isSameAs(first);
	}

	/** A policy granting overwrite on its own folder is refused at its reading. */
	@Test
	void aWriteGrantOnThePolicyFolderIsRefusedAtTheReading() {
		Path policy = PolicyFiles.writeWithFileGrant(folder.resolve("Granting.yaml"), "de.example.granting",
				folder.toString());

		Throwable refused = catchThrowable(() -> JupiterSecurityExtension.keptReading(policy, Path.of("")));

		assertThat(refused).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("policy.write.grant.policy", policy, folder.toString()));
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
		} catch (UnsupportedOperationException | IOException | SecurityException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
			return link;
		}
	}
}
