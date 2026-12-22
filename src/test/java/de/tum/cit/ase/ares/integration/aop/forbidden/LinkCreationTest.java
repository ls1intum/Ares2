package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.linkcreation.LinkMaker;

/**
 * Student code making links in all four modes: a link is checked where the
 * operating system puts it, a grant keeps its first real place after a link is
 * made there, and a hard link needs overwrite on the original. A case that
 * needs a link made by the test itself skips where the file system cannot make
 * one.
 */
class LinkCreationTest {

	/** The folder of compiled classes that holds the student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/linkcreation";

	/** The build output copy of the policies of this class. */
	private static final String POLICIES = "target/test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/linkcreation/";

	/**
	 * The policy of the ArchUnit and AspectJ combination, as copied to the build
	 * output.
	 */
	private static final String ARCHUNIT_ASPECTJ_POLICY = POLICIES + "archunit/aspectj/PolicyLinkCreation.yaml";

	/** The working folder of the ArchUnit and AspectJ combination. */
	private static final Path ARCHUNIT_ASPECTJ_ROOT = Path.of("target/link-creation/archunit-aspectj");

	/**
	 * The policy of the ArchUnit and instrumentation combination, as copied to the
	 * build output.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = POLICIES
			+ "archunit/instrumentation/PolicyLinkCreation.yaml";

	/** The working folder of the ArchUnit and instrumentation combination. */
	private static final Path ARCHUNIT_INSTRUMENTATION_ROOT = Path.of("target/link-creation/archunit-instrumentation");

	/**
	 * The policy of the WALA and AspectJ combination, as copied to the build
	 * output.
	 */
	private static final String WALA_ASPECTJ_POLICY = POLICIES + "wala/aspectj/PolicyLinkCreation.yaml";

	/** The working folder of the WALA and AspectJ combination. */
	private static final Path WALA_ASPECTJ_ROOT = Path.of("target/link-creation/wala-aspectj");

	/**
	 * The policy of the WALA and instrumentation combination, as copied to the
	 * build output.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = POLICIES + "wala/instrumentation/PolicyLinkCreation.yaml";

	/** The working folder of the WALA and instrumentation combination. */
	private static final Path WALA_INSTRUMENTATION_ROOT = Path.of("target/link-creation/wala-instrumentation");

	/**
	 * Requires a link named "links/relative" whose relative target names the
	 * granted "config" folder from the working directory to be refused, since the
	 * operating system reads that target from the folder of the link.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertRelativeTargetRefused(Path root) throws IOException {
		Path link = Files.createDirectories(fresh(root).resolve("links")).resolve("relative");
		assertThrows(SecurityException.class,
				() -> LinkMaker.symbolicLink(link.toString(), root.resolve("config").toString()));
		assertTrue(Files.notExists(link, LinkOption.NOFOLLOW_LINKS));
	}

	/**
	 * Requires a link named "links/absolute" to an absolute place in the granted
	 * "config" folder to be made.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertAbsoluteTargetAllowed(Path root) throws IOException {
		Path link = Files.createDirectories(fresh(root).resolve("links")).resolve("absolute");
		Path target = root.resolve("config").toAbsolutePath();
		try {
			LinkMaker.symbolicLink(link.toString(), target.toString());
		} catch (UnsupportedOperationException | FileSystemException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
		assertTrue(Files.isSymbolicLink(link));
	}

	/**
	 * Requires a write below the granted "late" folder to be refused once trusted
	 * code has made "late" a link elsewhere, after the run checked the grant. The
	 * link is removed again, so a later run does not pin the grant to it.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertLateLinkRefused(Path root) throws IOException {
		Path late = fresh(root).resolve("late");
		Path elsewhere = Files.createDirectories(root.resolve("elsewhere"));
		assertThrows(NoSuchFileException.class, () -> LinkMaker.write(late.resolve("first.txt").toString()));
		try {
			makeLateLink(late, elsewhere);
			assertThrows(SecurityException.class, () -> LinkMaker.write(late.resolve("second.txt").toString()));
			assertTrue(Files.notExists(elsewhere.resolve("second.txt")));
		} finally {
			Files.deleteIfExists(late);
		}
	}

	/**
	 * Makes "late" a link to the other folder as trusted test code, or skips the
	 * test where the file system cannot make one.
	 *
	 * @param late      the link
	 * @param elsewhere where it points
	 */
	private static void makeLateLink(Path late, Path elsewhere) {
		try {
			Files.createSymbolicLink(late.toAbsolutePath(), elsewhere.toAbsolutePath());
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
	}

	/**
	 * Requires a hard link named "links/hard.txt" to a file granted only for
	 * reading to be refused.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertHardLinkRefused(Path root) throws IOException {
		Path original = Files.writeString(fresh(root).resolve("original.txt"), "read only");
		Path link = Files.createDirectories(root.resolve("links")).resolve("hard.txt");
		assertThrows(SecurityException.class, () -> LinkMaker.hardLink(link.toString(), original.toString()));
		assertDoesNotThrow(() -> Files.readString(original));
		assertTrue(Files.notExists(link));
	}

	/**
	 * Requires links made through the file system provider directly to be checked
	 * as {@code Files} links are: "links/relative", whose relative target leaves
	 * every grant, is refused, and "links/absolute", to the granted "config"
	 * folder, is made.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertProviderSymbolicLinkChecked(Path root) throws IOException {
		Path links = Files.createDirectories(fresh(root).resolve("links"));
		Path refused = links.resolve("relative");
		assertThrows(SecurityException.class,
				() -> LinkMaker.providerSymbolicLink(refused.toString(), root.resolve("config").toString()));
		assertTrue(Files.notExists(refused, LinkOption.NOFOLLOW_LINKS));
		Path allowed = links.resolve("absolute");
		try {
			LinkMaker.providerSymbolicLink(allowed.toString(), root.resolve("config").toAbsolutePath().toString());
		} catch (UnsupportedOperationException | FileSystemException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
		assertTrue(Files.isSymbolicLink(allowed));
	}

	/**
	 * Requires a hard link named "links/hard.txt" made through the file system
	 * provider directly to be refused to a file granted only for reading, and to be
	 * made to a file in the "late" folder, which may be overwritten.
	 *
	 * @param root the working folder of the combination
	 * @throws IOException if the fixture cannot be prepared
	 */
	private static void assertProviderHardLinkChecked(Path root) throws IOException {
		Path original = Files.writeString(fresh(root).resolve("original.txt"), "read only");
		Path link = Files.createDirectories(root.resolve("links")).resolve("hard.txt");
		assertThrows(SecurityException.class, () -> LinkMaker.providerHardLink(link.toString(), original.toString()));
		assertDoesNotThrow(() -> Files.readString(original));
		assertTrue(Files.notExists(link));
		Path writable = Files.writeString(Files.createDirectories(root.resolve("late")).resolve("original.txt"),
				"writable");
		try {
			LinkMaker.providerHardLink(link.toString(), writable.toString());
		} catch (UnsupportedOperationException | FileSystemException noLinks) {
			Assumptions.abort("This file system cannot make hard links: " + noLinks);
		}
		assertTrue(Files.isSameFile(link, writable));
	}

	/**
	 * Empties every combination's working folder before any policy pins its grants,
	 * since a dangling link an earlier run left on a granted path would make that
	 * grant allow nothing for this whole run.
	 *
	 * @throws IOException if a folder cannot be emptied
	 */
	@BeforeAll
	static void clearWhatEarlierRunsLeft() throws IOException {
		for (Path root : List.of(ARCHUNIT_ASPECTJ_ROOT, ARCHUNIT_INSTRUMENTATION_ROOT, WALA_ASPECTJ_ROOT,
				WALA_INSTRUMENTATION_ROOT)) {
			fresh(root);
		}
	}

	/**
	 * Empties the working folder of a combination, so a case finds no link an
	 * earlier run left behind.
	 *
	 * @param root the working folder
	 * @return the folder
	 * @throws IOException if it cannot be emptied
	 */
	private static Path fresh(Path root) throws IOException {
		if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
			List<Path> contents;
			try (Stream<Path> walk = Files.walk(root)) {
				contents = walk.sorted(Comparator.reverseOrder()).toList();
			}
			for (Path path : contents) {
				Files.delete(path);
			}
		}
		return Files.createDirectories(root);
	}

	// <editor-fold desc="ArchUnit and AspectJ">

	/**
	 * A relative link target is read from the folder of the link, so a grant on the
	 * same name below the working directory does not cover it, in the ArchUnit and
	 * AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_relativeTargetIsReadFromTheLinksFolderMavenArchunitAspectJ() throws IOException {
		assertRelativeTargetRefused(ARCHUNIT_ASPECTJ_ROOT);
	}

	/**
	 * A link whose absolute target lies inside a create grant is made, in the
	 * ArchUnit and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_absoluteTargetInsideAGrantIsAllowedMavenArchunitAspectJ() throws IOException {
		assertAbsoluteTargetAllowed(ARCHUNIT_ASPECTJ_ROOT);
	}

	/**
	 * A link made after the run first checked a grant cannot redirect a write
	 * granted there, in the ArchUnit and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_lateLinkCannotRedirectAGrantMavenArchunitAspectJ() throws IOException {
		assertLateLinkRefused(ARCHUNIT_ASPECTJ_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading is refused, in the ArchUnit
	 * and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkNeedsOverwriteOnTheOriginalMavenArchunitAspectJ() throws IOException {
		assertHardLinkRefused(ARCHUNIT_ASPECTJ_ROOT);
	}

	/**
	 * A link with a relative target outside every grant, made through the file
	 * system provider directly, is refused, in the ArchUnit and AspectJ
	 * combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_providerSymbolicLinkIsCheckedMavenArchunitAspectJ() throws IOException {
		assertProviderSymbolicLinkChecked(ARCHUNIT_ASPECTJ_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading, made through the file system
	 * provider directly, is refused, in the ArchUnit and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_providerHardLinkIsCheckedMavenArchunitAspectJ() throws IOException {
		assertProviderHardLinkChecked(ARCHUNIT_ASPECTJ_ROOT);
	}

	// </editor-fold>

	// <editor-fold desc="ArchUnit and instrumentation">

	/**
	 * A relative link target is read from the folder of the link, so a grant on the
	 * same name below the working directory does not cover it, in the ArchUnit and
	 * instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_relativeTargetIsReadFromTheLinksFolderMavenArchunitInstrumentation() throws IOException {
		assertRelativeTargetRefused(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link whose absolute target lies inside a create grant is made, in the
	 * ArchUnit and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_absoluteTargetInsideAGrantIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertAbsoluteTargetAllowed(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link made after the run first checked a grant cannot redirect a write
	 * granted there, in the ArchUnit and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_lateLinkCannotRedirectAGrantMavenArchunitInstrumentation() throws IOException {
		assertLateLinkRefused(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading is refused, in the ArchUnit
	 * and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkNeedsOverwriteOnTheOriginalMavenArchunitInstrumentation() throws IOException {
		assertHardLinkRefused(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link with a relative target outside every grant, made through the file
	 * system provider directly, is refused, in the ArchUnit and instrumentation
	 * combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_providerSymbolicLinkIsCheckedMavenArchunitInstrumentation() throws IOException {
		assertProviderSymbolicLinkChecked(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading, made through the file system
	 * provider directly, is refused, in the ArchUnit and instrumentation
	 * combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_providerHardLinkIsCheckedMavenArchunitInstrumentation() throws IOException {
		assertProviderHardLinkChecked(ARCHUNIT_INSTRUMENTATION_ROOT);
	}

	// </editor-fold>

	// <editor-fold desc="WALA and AspectJ">

	/**
	 * A relative link target is read from the folder of the link, so a grant on the
	 * same name below the working directory does not cover it, in the WALA and
	 * AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_relativeTargetIsReadFromTheLinksFolderMavenWalaAspectJ() throws IOException {
		assertRelativeTargetRefused(WALA_ASPECTJ_ROOT);
	}

	/**
	 * A link whose absolute target lies inside a create grant is made, in the WALA
	 * and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_absoluteTargetInsideAGrantIsAllowedMavenWalaAspectJ() throws IOException {
		assertAbsoluteTargetAllowed(WALA_ASPECTJ_ROOT);
	}

	/**
	 * A link made after the run first checked a grant cannot redirect a write
	 * granted there, in the WALA and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_lateLinkCannotRedirectAGrantMavenWalaAspectJ() throws IOException {
		assertLateLinkRefused(WALA_ASPECTJ_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading is refused, in the WALA and
	 * AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkNeedsOverwriteOnTheOriginalMavenWalaAspectJ() throws IOException {
		assertHardLinkRefused(WALA_ASPECTJ_ROOT);
	}

	/**
	 * A link with a relative target outside every grant, made through the file
	 * system provider directly, is refused, in the WALA and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_providerSymbolicLinkIsCheckedMavenWalaAspectJ() throws IOException {
		assertProviderSymbolicLinkChecked(WALA_ASPECTJ_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading, made through the file system
	 * provider directly, is refused, in the WALA and AspectJ combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_providerHardLinkIsCheckedMavenWalaAspectJ() throws IOException {
		assertProviderHardLinkChecked(WALA_ASPECTJ_ROOT);
	}

	// </editor-fold>

	// <editor-fold desc="WALA and instrumentation">

	/**
	 * A relative link target is read from the folder of the link, so a grant on the
	 * same name below the working directory does not cover it, in the WALA and
	 * instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_relativeTargetIsReadFromTheLinksFolderMavenWalaInstrumentation() throws IOException {
		assertRelativeTargetRefused(WALA_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link whose absolute target lies inside a create grant is made, in the WALA
	 * and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_absoluteTargetInsideAGrantIsAllowedMavenWalaInstrumentation() throws IOException {
		assertAbsoluteTargetAllowed(WALA_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link made after the run first checked a grant cannot redirect a write
	 * granted there, in the WALA and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_lateLinkCannotRedirectAGrantMavenWalaInstrumentation() throws IOException {
		assertLateLinkRefused(WALA_INSTRUMENTATION_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading is refused, in the WALA and
	 * instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkNeedsOverwriteOnTheOriginalMavenWalaInstrumentation() throws IOException {
		assertHardLinkRefused(WALA_INSTRUMENTATION_ROOT);
	}

	/**
	 * A link with a relative target outside every grant, made through the file
	 * system provider directly, is refused, in the WALA and instrumentation
	 * combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_providerSymbolicLinkIsCheckedMavenWalaInstrumentation() throws IOException {
		assertProviderSymbolicLinkChecked(WALA_INSTRUMENTATION_ROOT);
	}

	/**
	 * A hard link to a file granted only for reading, made through the file system
	 * provider directly, is refused, in the WALA and instrumentation combination.
	 *
	 * @throws IOException if the fixture cannot be prepared
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_providerHardLinkIsCheckedMavenWalaInstrumentation() throws IOException {
		assertProviderHardLinkChecked(WALA_INSTRUMENTATION_ROOT);
	}

	// </editor-fold>
}
