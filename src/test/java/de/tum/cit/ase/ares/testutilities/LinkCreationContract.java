package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.spi.FileSystemProvider;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;

/**
 * Checks, against both runtime backends, that a link is checked where the
 * operating system puts it and that a grant keeps meaning the real place it had
 * when the run first installed it, even after a link is made there.
 */
public abstract class LinkCreationContract {

	/** The folder all files of a test live in. */
	@TempDir
	protected Path root;

	/**
	 * Supplies the backend under test.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode mode();

	/**
	 * Wraps a path in the backend's own file target, the form a value takes once
	 * Ares has read it.
	 *
	 * @param path the path
	 * @return the file target
	 */
	protected abstract Object fileTarget(Path path);

	/** Starts every test without a policy. */
	@BeforeEach
	void clearThePolicyBefore() {
		Messages.localized("security.advice.illegal.file.execution");
		AOPMode.ASPECTJ.reset();
	}

	/** Clears the policy again. */
	@AfterEach
	void clearThePolicyAfter() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * A relative target is read from the link's folder: a grant on the same name
	 * below the working directory no longer covers it.
	 *
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void aRelativeTargetIsReadFromTheLinksFolder() throws IOException {
		Path link = root.resolve("work/link");
		String name = uniqueName();
		install(new String[] { link.toString(), Path.of(name).toAbsolutePath().toString() }, new String[0]);

		assertThatThrownBy(() -> check("create", symbolicLink(link, Path.of(name))))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining(root.toRealPath().resolve("work").resolve(name).toString());
	}

	/**
	 * A link given as a bare name reads a relative target from the working
	 * directory.
	 */
	@Test
	void aBareLinkNameReadsItsTargetFromTheWorkingDirectory() {
		String linkName = uniqueName();
		String targetName = uniqueName();
		install(new String[] { Path.of(linkName).toAbsolutePath().toString(),
				Path.of(targetName).toAbsolutePath().toString() }, new String[0]);

		assertThatCode(() -> check("create", symbolicLink(Path.of(linkName), Path.of(targetName))))
				.doesNotThrowAnyException();
	}

	/**
	 * An absolute target is checked as it is, and a refusal names its real place,
	 * so on Windows the long name rather than a short one such as RUNNER~1.
	 *
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void anAbsoluteTargetIsCheckedAsItIs() throws IOException {
		Path link = root.resolve("work/link");
		install(new String[] { link.toString(), root.resolve("allowed").toString() }, new String[0]);

		assertThatCode(() -> check("create", symbolicLink(link, root.resolve("allowed/inside"))))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> check("create", symbolicLink(link, root.resolve("elsewhere"))))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining(root.toRealPath().resolve("elsewhere").toString());
	}

	/**
	 * A grant on a place that did not exist keeps its first meaning after a link is
	 * made there, also when the policy is installed again for a later test.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkMadeLaterCannotRedirectAGrant() throws IOException {
		Path link = root.resolve("work/link");
		Path config = Files.createDirectories(root.resolve("config"));
		Files.createDirectories(root.resolve("work"));
		install(new String[] { link.toString() }, new String[] { link.toString() });
		makeLink(link, config);

		assertThatThrownBy(() -> check("overwrite", write(link.resolve("x")))).isInstanceOf(SecurityException.class);
		install(new String[] { link.toString() }, new String[] { link.toString() });
		assertThatThrownBy(() -> check("overwrite", write(link.resolve("x")))).isInstanceOf(SecurityException.class);
	}

	/**
	 * A grant on a folder that is made later as a real folder keeps working.
	 *
	 * @throws IOException if the folder cannot be made
	 */
	@Test
	void aFolderMadeLaterKeepsItsGrant() throws IOException {
		Path out = root.resolve("target/out");
		install(new String[] { out.toString() }, new String[] { out.toString() });
		Files.createDirectories(out);

		assertThatCode(() -> check("overwrite", write(out.resolve("x")))).doesNotThrowAnyException();
	}

	/**
	 * A hard link needs overwrite on the original besides create on its name.
	 *
	 * @throws IOException if the original cannot be written
	 */
	@Test
	void aHardLinkNeedsOverwriteOnTheOriginal() throws IOException {
		Path original = Files.writeString(root.resolve("original.txt"), "read only");
		Path link = root.resolve("hard.txt");
		install(new String[] { link.toString() }, new String[0]);
		assertThatThrownBy(() -> check("create", hardLink(link, original))).isInstanceOf(SecurityException.class)
				.hasMessageContaining(original.toString());

		install(new String[] { link.toString() }, new String[] { original.toString() });
		assertThatCode(() -> check("create", hardLink(link, original))).doesNotThrowAnyException();
	}

	/**
	 * A relative target with {@code ..} is read from the real place of the link's
	 * folder, its links followed first, as the operating system reads it: a grant
	 * on the name the folder's link spelling suggests does not cover it.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aRelativeTargetFollowsALinkedFolderFirst() throws IOException {
		Path deep = Files.createDirectories(root.resolve("other/deep"));
		Path alias = root.resolve("alias");
		makeLink(alias, deep);
		Path link = alias.resolve("new");
		install(new String[] { link.toString(), root.resolve("allowed").toString() }, new String[0]);

		assertThatThrownBy(() -> check("create", symbolicLink(link, Path.of("../allowed"))))
				.isInstanceOf(SecurityException.class);
		install(new String[] { link.toString(), root.resolve("other/allowed").toString() }, new String[0]);
		assertThatCode(() -> check("create", symbolicLink(link, Path.of("../allowed")))).doesNotThrowAnyException();
	}

	/**
	 * A hard link may not make the original readable through a readable new name
	 * when the original itself may not be read.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aHardLinkCannotMakeAnUnreadableOriginalReadable() throws IOException {
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Path secret = Files.writeString(root.resolve("secret.txt"), "secret");
		Path link = scratch.resolve("link");
		install(new String[] { scratch.toString() }, new String[] { scratch.toString() },
				new String[] { secret.toString() });

		assertThatThrownBy(() -> check("create", hardLink(link, secret))).isInstanceOf(SecurityException.class)
				.hasMessageContaining(secret.toString());
		install(new String[] { scratch.toString(), secret.toString() }, new String[] { scratch.toString() },
				new String[] { secret.toString() });
		assertThatCode(() -> check("create", hardLink(link, secret))).doesNotThrowAnyException();
	}

	/**
	 * A hard link to a symbolic link is checked where that link points, since some
	 * systems link the file it points to: a readable new name may not reach an
	 * unreadable file through it. Once that file may be read, the link is allowed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aHardLinkToALinkCannotMakeWhatItPointsToReadable() throws IOException {
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Path secret = Files.writeString(root.resolve("secret.txt"), "secret");
		Path pointer = scratch.resolve("pointer");
		makeLink(pointer, secret);
		Path link = scratch.resolve("link");
		install(new String[] { scratch.toString() }, new String[] { scratch.toString() },
				new String[] { secret.toString() });

		assertThatThrownBy(() -> check("create", hardLink(link, pointer))).isInstanceOf(SecurityException.class)
				.hasMessageContaining(pointer.toString());
		install(new String[] { scratch.toString(), secret.toString() }, new String[] { scratch.toString() },
				new String[] { secret.toString() });
		assertThatCode(() -> check("create", hardLink(link, pointer))).doesNotThrowAnyException();
	}

	/**
	 * A move may not make a file readable through a readable new place when the
	 * file itself may not be read, so a hard link made in an unreadable folder
	 * cannot be renamed into a readable one, also through a file system provider,
	 * which names its own class. Once the file may be read, the move is allowed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMoveCannotMakeAnUnreadableFileReadable() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Path secret = Files.writeString(hidden.resolve("linked-secret.txt"), "secret");
		Path moved = scratch.resolve("moved");
		String[] both = new String[] { scratch.toString(), hidden.toString() };
		install(new String[] { scratch.toString() }, both, both);

		assertThatThrownBy(() -> check("overwrite", move(secret, moved))).isInstanceOf(SecurityException.class)
				.hasMessageContaining("linked-secret.txt");
		assertThatThrownBy(() -> check("overwrite", renameTo(secret.toFile(), moved.toFile())))
				.isInstanceOf(SecurityException.class);
		assertThatThrownBy(() -> check("overwrite", providerMove(secret, moved))).isInstanceOf(SecurityException.class)
				.hasMessageContaining("linked-secret.txt");
		install(both, both, both);
		assertThatCode(() -> check("overwrite", move(secret, moved))).doesNotThrowAnyException();
		assertThatCode(() -> check("overwrite", providerMove(secret, moved))).doesNotThrowAnyException();
		assertThatCode(() -> check("overwrite", renameTo(secret.toFile(), moved.toFile()))).doesNotThrowAnyException();
	}

	/**
	 * Renaming a file needs what moving it needs: reading and deleting it at its
	 * old place, and creating or overwriting the new one. No rule for changing the
	 * old place is asked for.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aRenameNeedsTheRulesOfAMove() throws IOException {
		Path from = Files.createDirectories(root.resolve("from"));
		Path to = Files.createDirectories(root.resolve("to"));
		Path source = Files.writeString(from.resolve("source.txt"), "text");
		Path replaced = Files.writeString(to.resolve("replaced.txt"), "text");
		Call toNew = renameTo(source.toFile(), to.resolve("new.txt").toFile());
		Call toExisting = renameTo(source.toFile(), replaced.toFile());
		install(new String[] { to.toString() }, new String[] { to.toString() }, new String[0]);

		assertThatThrownBy(() -> check("read", toNew)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("source.txt");
		assertThatThrownBy(() -> check("delete", toNew)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("source.txt");
		install(new String[] { "*" }, new String[] { to.toString() }, new String[0]);
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted",
				JavaAOPTestCaseSettings.pinnedPaths(new String[] { from.toString() }));
		for (String action : new String[] { "read", "overwrite", "delete" }) {
			assertThatCode(() -> check(action, toNew)).doesNotThrowAnyException();
		}
		assertThatThrownBy(() -> check("overwrite", toExisting)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("replaced.txt");
	}

	/**
	 * A move into a place that may not be read needs no read permission on the
	 * moved file, so moving a file out of sight stays allowed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMoveIntoAnUnreadablePlaceNeedsNoRead() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path outbox = Files.createDirectories(root.resolve("outbox"));
		Path file = Files.writeString(hidden.resolve("file"), "text");
		String[] both = new String[] { outbox.toString(), hidden.toString() };
		install(new String[] { root.resolve("elsewhere").toString() }, both, both);

		assertThatCode(() -> check("overwrite", move(file, outbox.resolve("file")))).doesNotThrowAnyException();
	}

	/**
	 * Moving a folder onto a place a read permission names something inside of
	 * needs the file that lands there to be readable already, so a folder cannot
	 * carry an unreadable file into a readable name. Once it may be read, the move
	 * is allowed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aFolderMoveCannotMakeAFileInsideItReadable() throws IOException {
		Path folder = Files.createDirectories(root.resolve("hidden/folder"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Files.writeString(folder.resolve("secret.txt"), "secret");
		Path moved = scratch.resolve("moved");
		String[] both = new String[] { scratch.toString(), root.resolve("hidden").toString() };
		install(new String[] { moved.resolve("secret.txt").toString() }, both, both);

		assertThatThrownBy(() -> check("overwrite", move(folder, moved))).isInstanceOf(SecurityException.class)
				.hasMessageContaining("secret.txt");
		assertThatThrownBy(() -> check("overwrite", renameTo(folder.toFile(), moved.toFile())))
				.isInstanceOf(SecurityException.class);
		install(new String[] { moved.resolve("secret.txt").toString(), folder.toString() }, both, both);
		assertThatCode(() -> check("overwrite", move(folder, moved))).doesNotThrowAnyException();
	}

	/**
	 * A move onto a link replaces the link itself, so the readable name it leaves
	 * counts, not the unreadable file the link points to: an unreadable file cannot
	 * be moved there.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMoveOntoALinkChecksTheNameItLeaves() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path shown = Files.createDirectories(root.resolve("shown"));
		Path secret = Files.writeString(hidden.resolve("secret.txt"), "secret");
		Path alias = shown.resolve("alias");
		makeLink(alias, Files.writeString(hidden.resolve("target"), "target"));
		String[] both = new String[] { shown.toString(), hidden.toString() };
		install(new String[] { shown.toString() }, both, both);

		assertThatThrownBy(() -> check("overwrite", move(secret, alias))).isInstanceOf(SecurityException.class)
				.hasMessageContaining("secret.txt");
	}

	/**
	 * A move onto a link in a place that may not be read needs no read permission,
	 * even when the link points to a readable file, since the link is replaced.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMoveOntoALinkInAnUnreadablePlaceNeedsNoRead() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path dark = Files.createDirectories(root.resolve("dark"));
		Path shown = Files.createDirectories(root.resolve("shown"));
		Path file = Files.writeString(hidden.resolve("file"), "text");
		Path alias = dark.resolve("alias");
		makeLink(alias, Files.writeString(shown.resolve("target"), "target"));
		String[] all = new String[] { hidden.toString(), dark.toString(), shown.toString() };
		install(new String[] { shown.toString() }, all, all);

		assertThatCode(() -> check("overwrite", move(file, alias))).doesNotThrowAnyException();
	}

	/**
	 * A link inside a relative target is followed before the {@code ..} after it,
	 * as the operating system does: {@code alias/../allowed} from {@code work} lies
	 * beside the folder the alias points to, not in {@code work}.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkInsideARelativeTargetIsFollowedBeforeItsParentStep() throws IOException {
		Path deep = Files.createDirectories(root.resolve("other/deep"));
		Path work = Files.createDirectories(root.resolve("work"));
		makeLink(work.resolve("alias"), deep);
		Path link = work.resolve("new");
		install(new String[] { link.toString(), work.resolve("allowed").toString() }, new String[0]);

		assertThatThrownBy(() -> check("create", symbolicLink(link, Path.of("alias/../allowed"))))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining(root.toRealPath().resolve("other/allowed").toString());
		install(new String[] { link.toString(), root.resolve("other/allowed").toString() }, new String[0]);
		assertThatCode(() -> check("create", symbolicLink(link, Path.of("alias/../allowed"))))
				.doesNotThrowAnyException();
	}

	/**
	 * A link inside an absolute target is followed before the {@code ..} after it
	 * too.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkInsideAnAbsoluteTargetIsFollowedBeforeItsParentStep() throws IOException {
		Path deep = Files.createDirectories(root.resolve("outside/deep"));
		Path allowed = Files.createDirectories(root.resolve("allowed"));
		makeLink(allowed.resolve("pivot"), deep);
		Path link = allowed.resolve("new");
		install(new String[] { allowed.toString() }, new String[0]);

		assertThatThrownBy(
				() -> check("create", symbolicLink(link, allowed.toAbsolutePath().resolve("pivot/../secret"))))
						.isInstanceOf(SecurityException.class)
						.hasMessageContaining(root.toRealPath().resolve("outside/secret").toString());
	}

	/**
	 * A link's own folder is walked as the operating system walks it, so a
	 * {@code ..} after a linked folder in the link's name leaves that folder's real
	 * place.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aParentStepInTheLinksNameLeavesALinkedFolder() throws IOException {
		Path deep = Files.createDirectories(root.resolve("outside/deep"));
		Path work = Files.createDirectories(root.resolve("work"));
		makeLink(work.resolve("link"), deep);
		install(new String[] { work.toString() }, new String[0]);

		assertThatThrownBy(() -> check("create", symbolicLink(work.resolve("link/../l"), Path.of("x"))))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * A {@code ..} after a linked folder in the link's name leaves that folder's
	 * real place even when the target itself is allowed, so the link cannot be made
	 * outside the granted folder. Skipped where the system applies {@code ..}
	 * first, as Windows does, since the name then stays in the granted folder.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aParentStepInTheLinksNameIsWalkedForAnAllowedTarget() throws IOException {
		Path deep = Files.createDirectories(root.resolve("outside/deep"));
		Path allowed = Files.createDirectories(root.resolve("allowed"));
		makeLink(allowed.resolve("pivot"), deep);
		Assumptions.assumeTrue(Files.isDirectory(allowed.resolve("pivot/../deep")),
				"this system applies .. before it follows a link, so the name stays in the granted folder");
		install(new String[] { allowed.toString() }, new String[0]);

		assertThatThrownBy(() -> check("create",
				symbolicLink(allowed.resolve("pivot/../new"), allowed.toAbsolutePath().resolve("target"))))
						.isInstanceOf(SecurityException.class)
						.hasMessageContaining(allowed.resolve("pivot/../new").toString());
		assertThatCode(
				() -> check("create", symbolicLink(allowed.resolve("new"), allowed.toAbsolutePath().resolve("target"))))
						.doesNotThrowAnyException();
	}

	/**
	 * Moving a folder onto a place a read permission names something inside of is
	 * allowed when the folder does not hold that file, since nothing lands there
	 * and the move adds no access.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aFolderMoveIgnoresAGrantForAFileTheFolderDoesNotHold() throws IOException {
		Path folder = Files.createDirectories(root.resolve("hidden/folder"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Path moved = scratch.resolve("moved");
		String[] both = new String[] { scratch.toString(), root.resolve("hidden").toString() };
		install(new String[] { moved.resolve("report.txt").toString() }, both, both);

		assertThatCode(() -> check("overwrite", move(folder, moved))).doesNotThrowAnyException();
	}

	/**
	 * A file the folder may hold counts even when its presence cannot be told, here
	 * because a folder inside may not be searched, so hiding a file that way cannot
	 * carry it into a readable name. Skipped where search permission cannot be
	 * removed, as on Windows or for the root user.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aFolderMoveChecksAFileWhosePresenceCannotBeTold() throws IOException {
		Path folder = Files.createDirectories(root.resolve("hidden/folder"));
		Path inner = Files.createDirectories(folder.resolve("inner"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Files.writeString(inner.resolve("secret.txt"), "secret");
		Path moved = scratch.resolve("moved");
		String[] both = new String[] { scratch.toString(), root.resolve("hidden").toString() };
		install(new String[] { moved.resolve("inner/secret.txt").toString() }, both, both);
		Set<PosixFilePermission> searchable = forbidSearching(inner);
		try {
			assertThatThrownBy(() -> check("overwrite", move(folder, moved))).isInstanceOf(SecurityException.class)
					.hasMessageContaining("secret.txt");
		} finally {
			Files.setPosixFilePermissions(inner, searchable);
		}
	}

	/**
	 * A link target inside a folder that may not be searched cannot be followed,
	 * since a link hidden there could lead anywhere, so making a link to it is
	 * refused even where every place may be created. Skipped where search
	 * permission cannot be removed, as on Windows or for the root user.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkTargetInAFolderThatMayNotBeSearchedIsRefused() throws IOException {
		Path inner = Files.createDirectories(root.resolve("hidden/inner"));
		Path link = Files.createDirectories(root.resolve("scratch")).resolve("link");
		String[] everywhere = new String[] { root.toString() };
		install(everywhere, everywhere);
		Set<PosixFilePermission> searchable = forbidSearching(inner);
		try {
			assertThatThrownBy(() -> check("create", symbolicLink(link, inner.resolve("x"))))
					.isInstanceOf(SecurityException.class);
		} finally {
			Files.setPosixFilePermissions(inner, searchable);
		}
		assertThatCode(() -> check("create", symbolicLink(link, inner.resolve("x")))).doesNotThrowAnyException();
	}

	/**
	 * Takes search permission from a folder, or skips the test where that does not
	 * hide what the folder holds.
	 *
	 * @param folder the folder
	 * @return its permissions before, to restore
	 * @throws IOException if they cannot be read or changed
	 */
	private static Set<PosixFilePermission> forbidSearching(Path folder) throws IOException {
		Assumptions.assumeTrue(Files.getFileStore(folder).supportsFileAttributeView(PosixFileAttributeView.class),
				"this file system has no search permission");
		Set<PosixFilePermission> before = Files.getPosixFilePermissions(folder);
		Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rw-------"));
		Path probe = folder.resolve("secret.txt");
		if (Files.exists(probe, LinkOption.NOFOLLOW_LINKS) || Files.notExists(probe, LinkOption.NOFOLLOW_LINKS)) {
			Files.setPosixFilePermissions(folder, before);
			Assumptions.abort("this user can still look inside a folder that may not be searched");
		}
		return before;
	}

	/**
	 * Moving or renaming a link that points nowhere checks the link itself, so it
	 * is allowed where both folders may be changed and refused where the new folder
	 * may not.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aMoveOfADanglingLinkChecksTheLinkItself() throws IOException {
		Path from = Files.createDirectories(root.resolve("from"));
		Path to = Files.createDirectories(root.resolve("to"));
		Path link = from.resolve("link");
		makeLink(link, root.resolve("missing"));
		String[] both = new String[] { from.toString(), to.toString() };
		install(both, both);

		assertThatCode(() -> check("overwrite", move(link, to.resolve("moved")))).doesNotThrowAnyException();
		assertThatCode(() -> check("overwrite", renameTo(link.toFile(), to.resolve("moved").toFile())))
				.doesNotThrowAnyException();
		install(new String[] { from.toString() }, new String[] { from.toString() });
		assertThatThrownBy(() -> check("overwrite", move(link, to.resolve("moved"))))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * Moving a file onto a link that points nowhere replaces the link, so the link
	 * itself is checked: allowed where its folder may be changed, refused where it
	 * may not.
	 *
	 * @throws IOException if a file cannot be made
	 */
	@Test
	void aMoveOntoADanglingLinkChecksTheLinkItself() throws IOException {
		Path from = Files.createDirectories(root.resolve("from"));
		Path to = Files.createDirectories(root.resolve("to"));
		Path file = Files.writeString(from.resolve("file.txt"), "text");
		Path link = to.resolve("link");
		makeLink(link, root.resolve("missing"));
		String[] both = new String[] { from.toString(), to.toString() };
		install(both, both);

		assertThatCode(() -> check("overwrite", move(file, link))).doesNotThrowAnyException();
		install(new String[] { from.toString() }, new String[] { from.toString() });
		assertThatThrownBy(() -> check("overwrite", move(file, link))).isInstanceOf(SecurityException.class);
	}

	/**
	 * Moving a link that points nowhere into a folder that may be read is still
	 * refused when the link may not be read at its old place, so a move of a link
	 * keeps the check that it adds no read access.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aMoveOfADanglingLinkKeepsTheReadCheck() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path open = Files.createDirectories(root.resolve("open"));
		Path link = hidden.resolve("link");
		makeLink(link, root.resolve("missing"));
		String[] both = new String[] { hidden.toString(), open.toString() };
		install(new String[] { open.toString() }, both, both);

		assertThatThrownBy(() -> check("overwrite", move(link, open.resolve("moved"))))
				.isInstanceOf(SecurityException.class).hasMessageContaining("link");
		install(both, both, both);
		assertThatCode(() -> check("overwrite", move(link, open.resolve("moved")))).doesNotThrowAnyException();
	}

	/**
	 * A write that deletes its file on close checks the file for deleting, and not
	 * the written text, so an allowed file passes and a file without a delete
	 * permission is still refused.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void aDeleteOnCloseWriteChecksOnlyItsFile() throws IOException {
		Path file = Files.writeString(Files.createDirectories(root.resolve("out")).resolve("file.txt"), "text");
		String[] out = new String[] { root.resolve("out").toString() };
		install(out, out);
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted", JavaAOPTestCaseSettings.pinnedPaths(out));

		assertThatCode(() -> check("overwrite", deleteOnCloseWrite(file))).doesNotThrowAnyException();
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted", new String[0]);
		assertThatThrownBy(() -> check("overwrite", deleteOnCloseWrite(file))).isInstanceOf(SecurityException.class)
				.hasMessageContaining("file.txt");
	}

	/**
	 * A file target handed in for the file, holding a path type of its own, is
	 * refused before Ares touches that path, so none of its code runs, even where
	 * every place may be written. As the value of an attribute it names no file, so
	 * Ares does not look at it at all.
	 */
	@Test
	void aFileTargetValueWithAForeignPathIsRefusedUntouched() {
		AtomicBoolean touched = new AtomicBoolean();
		Path foreign = (Path) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { Path.class },
				(proxy, method, arguments) -> {
					touched.set(true);
					throw new IllegalStateException("touched");
				});
		install(new String[] { "*" }, new String[] { "*" }, new String[] { "*" });

		assertThatThrownBy(() -> check("overwrite", setAttribute(fileTarget(foreign), "value")))
				.isInstanceOf(SecurityException.class).hasMessageContaining("not a JDK type");
		assertThatCode(() -> check("overwrite", setAttribute(root.resolve("file"), fileTarget(foreign))))
				.doesNotThrowAnyException();
		assertThat(touched).isFalse();
	}

	/**
	 * A target that cannot be told is refused: a loop of links, and a {@code ..}
	 * after a name that does not exist yet, which a link made there later could
	 * redirect.
	 *
	 * @throws IOException if a link cannot be made
	 */
	@Test
	void aTargetThatCannotBeToldIsRefused() throws IOException {
		Path work = Files.createDirectories(root.resolve("work"));
		makeLink(work.resolve("a"), work.resolve("b"));
		makeLink(work.resolve("b"), work.resolve("a"));
		Path link = work.resolve("new");
		install(new String[] { "*" }, new String[0]);

		assertThatThrownBy(() -> check("create", symbolicLink(link, Path.of("a/x"))))
				.isInstanceOf(SecurityException.class);
		assertThatThrownBy(() -> check("create", symbolicLink(link, Path.of("missing/../x"))))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * Installs a policy granting reading everywhere, creating and overwriting on
	 * the given places, pinned as the policy installation pins them.
	 *
	 * @param create    the places that may be created
	 * @param overwrite the places that may be overwritten
	 */
	private void install(String[] create, String[] overwrite) {
		install(new String[] { "*" }, create, overwrite);
	}

	/**
	 * Installs a policy granting reading, creating and overwriting on the given
	 * places, pinned as the policy installation pins them.
	 *
	 * @param read      the places that may be read
	 * @param create    the places that may be created
	 * @param overwrite the places that may be overwritten
	 */
	protected void install(String[] read, String[] create, String[] overwrite) {
		AOPMode.ASPECTJ.reset();
		AdviceSettings.set(mode(), "allowedListedClasses", new String[0]);
		AdviceSettings.set(mode(), "pathsAllowedToBeRead", JavaAOPTestCaseSettings.pinnedPaths(read));
		AdviceSettings.set(mode(), "pathsAllowedToBeCreated", JavaAOPTestCaseSettings.pinnedPaths(create));
		AdviceSettings.set(mode(), "pathsAllowedToBeOverwritten", JavaAOPTestCaseSettings.pinnedPaths(overwrite));
		AdviceSettings.set(mode(), "aopMode", mode().name());
		AdviceSettings.set(mode(), "restrictedPackage", "example.student");
	}

	/**
	 * Lets one place be run, beside what the installed policy grants.
	 *
	 * @param place the place
	 */
	protected void grantExecution(Path place) {
		AdviceSettings.set(mode(), "pathsAllowedToBeExecuted",
				JavaAOPTestCaseSettings.pinnedPaths(new String[] { place.toString() }));
	}

	/**
	 * Runs one call through the backend.
	 *
	 * @param action the action
	 * @param call   the call
	 */
	protected void check(String action, Call call) {
		BaselineAdviceProbe.check(mode(), action, call);
	}

	/**
	 * A {@code Files.createSymbolicLink} call.
	 *
	 * @param link   the link
	 * @param target its target
	 * @return the call
	 */
	private static Call symbolicLink(Path link, Path target) {
		return new Call(Files.class, "createSymbolicLink", "(Ljava/nio/file/Path;Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, Path.class, FileAttribute[].class },
				new Object[] { link, target, new FileAttribute<?>[0] }, null);
	}

	/**
	 * A {@code Files.createLink} call.
	 *
	 * @param link     the new name
	 * @param original the existing file
	 * @return the call
	 */
	private static Call hardLink(Path link, Path original) {
		return new Call(Files.class, "createLink", "(Ljava/nio/file/Path;Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, Path.class }, new Object[] { link, original }, null);
	}

	/**
	 * A {@code Files.move} call without options.
	 *
	 * @param source      the file to move
	 * @param destination its new place
	 * @return the call
	 */
	private static Call move(Path source, Path destination) {
		return new Call(Files.class, "move", "(Ljava/nio/file/Path;Ljava/nio/file/Path;[Ljava/nio/file/CopyOption;)",
				new Class<?>[] { Path.class, Path.class, CopyOption[].class },
				new Object[] { source, destination, new CopyOption[0] }, null);
	}

	/**
	 * A {@code move} call on the default file system's provider, named by the
	 * provider's own class, as the instrumentation names it.
	 *
	 * @param source      the file to move
	 * @param destination its new place
	 * @return the call
	 */
	private static Call providerMove(Path source, Path destination) {
		FileSystemProvider provider = source.getFileSystem().provider();
		return new Call(provider.getClass(), "move",
				"(Ljava/nio/file/Path;Ljava/nio/file/Path;[Ljava/nio/file/CopyOption;)",
				new Class<?>[] { Path.class, Path.class, CopyOption[].class },
				new Object[] { source, destination, new CopyOption[0] }, provider);
	}

	/**
	 * A {@code File.renameTo} call.
	 *
	 * @param source      the file to move, the receiver
	 * @param destination its new place
	 * @return the call
	 */
	private static Call renameTo(File source, File destination) {
		return new Call(File.class, "renameTo", "(Ljava/io/File;)", new Class<?>[] { File.class },
				new Object[] { destination }, source);
	}

	/**
	 * A {@code Files.write} call without options.
	 *
	 * @param file the file
	 * @return the call
	 */
	private static Call write(Path file) {
		return new Call(Files.class, "write", "(Ljava/nio/file/Path;[B)",
				new Class<?>[] { Path.class, byte[].class, java.nio.file.OpenOption[].class },
				new Object[] { file, new byte[0], new java.nio.file.OpenOption[0] }, null);
	}

	/**
	 * A {@code Files.writeString} call that deletes the file on close.
	 *
	 * @param file the file
	 * @return the call
	 */
	private static Call deleteOnCloseWrite(Path file) {
		return new Call(Files.class, "writeString",
				"(java.nio.file.Path,java.lang.CharSequence,[Ljava.nio.file.OpenOption;)",
				new Class<?>[] { Path.class, CharSequence.class, OpenOption[].class },
				new Object[] { file, "", new OpenOption[] { StandardOpenOption.DELETE_ON_CLOSE } }, null);
	}

	/**
	 * A {@code Files.setAttribute} call.
	 *
	 * @param file  the file
	 * @param value the attribute value
	 * @return the call
	 */
	private static Call setAttribute(Object file, Object value) {
		return new Call(Files.class, "setAttribute",
				"(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/Object;[Ljava/nio/file/LinkOption;)",
				new Class<?>[] { Path.class, String.class, Object.class, LinkOption[].class },
				new Object[] { file, "basic:lastModifiedTime", value, new LinkOption[0] }, null);
	}

	/**
	 * Makes a symbolic link as trusted test code, or skips the test where the file
	 * system cannot. An Ares refusal is not a file system limit, so it fails the
	 * test.
	 *
	 * @param link   the link
	 * @param target where it points
	 */
	private static void makeLink(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
	}

	/**
	 * A file name no other test uses, below the working directory, never created.
	 *
	 * @return the name
	 */
	private static String uniqueName() {
		return "link-target-" + UUID.randomUUID();
	}
}
