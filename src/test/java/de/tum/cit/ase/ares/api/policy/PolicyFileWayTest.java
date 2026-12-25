package de.tum.cit.ase.ares.api.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.FileTools;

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
	}

	/**
	 * A loop of links on the way to the policy of another test refuses the run, as
	 * it does for the policy of the running test, rather than protecting less.
	 *
	 * @param directory the test folder
	 * @throws IOException if the links cannot be made
	 */
	@Test
	void aLoopOfLinksToThePolicyOfAnotherTestIsRefused(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path first = link(folder.resolve("first"), folder.resolve("second"));
		link(folder.resolve("second"), first);
		Path other = first.resolve("policy.yaml");
		assertThatThrownBy(() -> PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(other, new HashSet<>()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.reader.path.unresolvable", other))
				.hasCauseInstanceOf(IOException.class);
	}

	/**
	 * A way to the policy of another test that passes a file as if it were a folder
	 * cannot be walked, and refuses the run too.
	 *
	 * @param directory the test folder
	 * @throws IOException if the file cannot be made
	 */
	@Test
	void anUnwalkableWayToThePolicyOfAnotherTestIsRefused(@TempDir Path directory) throws IOException {
		Path file = Files.writeString(directory.toRealPath().resolve("file.txt"), "x");
		Path other = file.resolve("policy.yaml");
		assertThatThrownBy(() -> PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(other, new HashSet<>()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.reader.path.unresolvable", other));
	}

	/**
	 * A policy inside a JAR file is read by opening the JAR file, so the JAR file
	 * and the way to it are protected, for this test and for another.
	 *
	 * @param directory the test folder
	 * @throws IOException if the JAR file cannot be made
	 */
	@Test
	void aPolicyInsideAJarFileProtectsTheJarFile(@TempDir Path directory) throws IOException {
		Path jar = directory.toRealPath().resolve("policies.jar");
		try (OutputStream file = Files.newOutputStream(jar); JarOutputStream archive = new JarOutputStream(file)) {
			archive.putNextEntry(new JarEntry("config/policy.yaml"));
			archive.write("name: inside".getBytes(StandardCharsets.UTF_8));
			archive.closeEntry();
		}
		Path entry = jar.resolve("config").resolve("policy.yaml");
		assertThat(PolicyFileWay.pathsOnTheWayTo(entry)).containsExactly(jar);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(entry, new HashSet<>())).containsExactly(jar);
		assertThat(FileTools.readYamlTree(FileTools.readFile(entry), new YAMLMapper(), directory).get("name").asText())
				.isEqualTo("inside");
	}

	/**
	 * Where a link is followed before {@code ..}, the reader takes the policy where
	 * the link leads, not the file the path names by its letters, and that is the
	 * file protected. Skips where {@code ..} is applied first, as on Windows.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void theFileReadIsTheFileProtected(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path base = Files.createDirectories(folder.resolve("base"));
		Path inner = Files.createDirectories(folder.resolve("else").resolve("inner"));
		Path linked = Files.writeString(inner.resolveSibling("policy.yaml"), "name: linked");
		Files.writeString(base.resolve("policy.yaml"), "name: lexical");
		Path named = link(base.resolve("link"), inner).resolve("..").resolve("policy.yaml");
		Assumptions.assumeTrue(Files.isSameFile(named, linked), "this file system applies .. before it follows a link");
		assertThat(FileTools.readYamlTree(FileTools.readFile(named), new YAMLMapper(), folder).get("name").asText())
				.isEqualTo("linked");
		assertThat(PolicyFileWay.pathsOnTheWayTo(named).get(0)).isEqualTo(linked);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(named, new HashSet<>()).get(0)).isEqualTo(linked);
	}

	/**
	 * A policy of another test that does not exist yet is protected where it would
	 * be created, and so is each missing folder above it, so no code creates the
	 * file there or a folder or link that leads elsewhere.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void aMissingPolicyIsProtectedWhereItWouldBe(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path missing = folder.resolve("missing");
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(missing.resolve("middle").resolve("policy.yaml"),
				new HashSet<>())).containsExactly(missing.resolve("middle").resolve("policy.yaml"), missing,
						missing.resolve("middle"));
	}

	/**
	 * Missing folders behind a link are protected where the link leads, beside the
	 * link and the place of the file.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folders cannot be made
	 */
	@Test
	void missingFoldersBehindALinkAreProtectedWhereTheLinkLeads(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path shared = Files.createDirectories(folder.resolve("shared"));
		Path rules = link(folder.resolve("rules"), shared);
		Path pending = shared.resolve("pending");
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(
				rules.resolve("pending").resolve("middle").resolve("later.yaml"), new HashSet<>())).containsExactly(
						pending.resolve("middle").resolve("later.yaml"), rules, pending, pending.resolve("middle"));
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
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(dangling, new HashSet<>())).containsExactly(missing,
				dangling);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(
				dangling.resolveSibling("..").resolve("rules").resolve("later.yaml"), new HashSet<>()))
						.containsExactly(missing, dangling);
	}

	/**
	 * Sharing the passed folders between the policy files of one search protects
	 * the same paths as asking about each file alone, for plain, linked, missing
	 * and {@code ..} ways through the same folders, in either order.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void sharingThePassedFoldersProtectsTheSamePaths(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path real = Files.createDirectories(folder.resolve("real").resolve("inner"));
		Path policy = Files.writeString(real.resolve("policy.yaml"), "x");
		Path linkedFolder = link(real.resolve("linked"), folder.resolve("real"));
		Path linkedFile = link(real.resolve("alias.yaml"), policy);
		Path dangling = link(real.resolve("dangling.yaml"), real.resolve("gone").resolve("later.yaml"));
		List<Path> ways = List.of(policy, real.resolve("missing.yaml"), linkedFile, dangling,
				linkedFolder.resolve("inner").resolve("policy.yaml"), linkedFolder.resolve("inner").resolve("new.yaml"),
				real.resolve("..").resolve("inner").resolve("policy.yaml"), real.resolve("gone").resolve("later.yaml"));
		Set<String> forwards = new HashSet<>();
		Set<String> backwards = new HashSet<>();
		for (int index = 0; index < ways.size(); index++) {
			Path first = ways.get(index);
			Path last = ways.get(ways.size() - 1 - index);
			assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(first, forwards))
					.isEqualTo(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(first, new HashSet<>()));
			assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(last, backwards))
					.isEqualTo(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(last, new HashSet<>()));
		}
	}

	/**
	 * A folder passed once is not asked about again in the same search. If it is
	 * replaced by a link meanwhile, it is still protected, and so is the real file.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void aPassedFolderIsAskedAboutOncePerSearch(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path shared = Files.createDirectories(folder.resolve("shared"));
		Path policy = Files.writeString(shared.resolve("policy.yaml"), "x");
		Set<String> search = new HashSet<>();
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, search)).containsExactly(policy);
		Path moved = Files.move(shared, folder.resolve("moved"));
		link(shared, moved);
		Path movedPolicy = moved.resolve("policy.yaml");
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, search)).containsExactly(movedPolicy, shared,
				policy);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, new HashSet<>())).containsExactly(movedPolicy,
				shared);
	}

	/**
	 * The policy file itself is asked about each time, also in the same search, so
	 * one deleted or replaced by a link meanwhile is still protected.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be made
	 */
	@Test
	void thePolicyFileItselfIsAskedAboutEachTime(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path policy = Files.writeString(folder.resolve("policy.yaml"), "x");
		Set<String> search = new HashSet<>();
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, search)).containsExactly(policy);
		Path moved = Files.move(policy, folder.resolve("moved.yaml"));
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, search)).containsExactly(policy);
		link(policy, moved);
		assertThat(PolicyFileWay.pathsOnTheWayToOrWhereItWouldBe(policy, search)).containsExactly(moved, policy);
	}

	/**
	 * Creates a symbolic link, or skips the test where links cannot be made. A
	 * refusal by Ares is no missing support and fails the test.
	 *
	 * @param link   where the link goes
	 * @param target what it points to
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException unsupported) {
			return Assumptions.abort("symbolic links cannot be created here: " + unsupported);
		}
	}
}
