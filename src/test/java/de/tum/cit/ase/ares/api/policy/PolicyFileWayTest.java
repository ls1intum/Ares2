package de.tum.cit.ase.ares.api.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks what is protected on the way to a policy file: the file itself, every
 * link passed, and every folder passed that is not above the file.
 */
class PolicyFileWayTest {

	/**
	 * A policy named without links or {@code ..} needs only its real location, as
	 * the folders above it are protected with it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void aPlainPathNeedsOnlyTheFile(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path policy = Files.writeString(Files.createDirectories(folder.resolve("real")).resolve("policy.yaml"), "x");
		assertThat(PolicyFileWay.pathsOnTheWayTo(policy)).containsExactly(policy);
	}

	/**
	 * A policy named through a linked folder protects that link, named where it
	 * lies, besides the real file, also for a relative link target.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void aLinkOnTheWayIsProtected(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path policy = Files.writeString(Files.createDirectories(folder.resolve("real")).resolve("policy.yaml"), "x");
		Path way = Files.createDirectories(folder.resolve("way"));
		Path absolute = link(way.resolve("absolute"), folder.resolve("real"));
		Path relative = link(way.resolve("relative"), Path.of("..", "real"));
		assertThat(PolicyFileWay.pathsOnTheWayTo(absolute.resolve("policy.yaml"))).containsExactly(policy, absolute);
		assertThat(PolicyFileWay.pathsOnTheWayTo(relative.resolve("policy.yaml"))).containsExactly(policy, relative);
	}

	/**
	 * A link to a link protects both, and a folder passed before {@code ..} is
	 * protected too, as replacing it would change where {@code ..} leads.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void aChainOfLinksAndAParentStepAreProtected(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path policy = Files.writeString(Files.createDirectories(folder.resolve("real")).resolve("policy.yaml"), "x");
		Path second = link(folder.resolve("second"), folder.resolve("real"));
		Path first = link(folder.resolve("first"), second);
		Path passed = Files.createDirectories(folder.resolve("passed"));
		assertThat(PolicyFileWay.pathsOnTheWayTo(first.resolve("policy.yaml"))).containsExactly(policy, first, second);
		assertThat(PolicyFileWay.pathsOnTheWayTo(passed.resolve("..").resolve("real").resolve("policy.yaml")))
				.containsExactly(policy, passed);
	}

	/**
	 * A loop of links is refused rather than followed forever.
	 *
	 * @param directory the test folder
	 * @throws IOException if the links cannot be made
	 */
	@Test
	void aLoopOfLinksIsRefused(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path first = link(folder.resolve("first"), folder.resolve("second"));
		link(folder.resolve("second"), first);
		assertThatThrownBy(() -> PolicyFileWay.pathsOnTheWayTo(first.resolve("policy.yaml")))
				.isInstanceOf(IOException.class);
		assertThat(new FileSystemLoopException("x")).isInstanceOf(IOException.class);
	}

	/**
	 * A policy of another test that does not exist yet is protected where it would
	 * be created, so no code creates it there.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void aMissingPolicyIsProtectedWhereItWouldBe(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(folder.resolve("missing").resolve("policy.yaml")))
				.containsExactly(folder.resolve("missing").resolve("policy.yaml"));
	}

	/**
	 * A missing policy of another test behind a link that points to nothing is
	 * protected where the link leads, then the link itself, as either one replaced
	 * would put a different policy at the path the test names.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folders cannot be made
	 */
	@Test
	void aMissingPolicyBehindADanglingLinkIsProtectedWhereTheLinkLeads(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path missing = Files.createDirectories(folder.resolve("shared")).resolve("missing.yaml");
		Path dangling = link(Files.createDirectories(folder.resolve("rules")).resolve("later.yaml"), missing);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(dangling)).containsExactly(missing, dangling);
		assertThat(PolicyFileWay
				.pathsOnTheWayToOrWhereItWouldBe(dangling.resolveSibling("..").resolve("rules").resolve("later.yaml")))
						.containsExactly(missing, dangling);
	}

	/**
	 * Creates a symbolic link, or skips the test where links cannot be made.
	 *
	 * @param link   where the link goes
	 * @param target what it points to
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unsupported) {
			return Assumptions.abort("symbolic links cannot be created here: " + unsupported);
		}
	}
}
