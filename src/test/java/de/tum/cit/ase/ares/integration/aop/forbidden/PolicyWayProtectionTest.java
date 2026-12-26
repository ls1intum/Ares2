package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyWay.PolicyWayMain;

/**
 * A test may name its policy through a link. Student code must then not move
 * the folder holding that link, or the link itself, as it could put a different
 * policy under the name the test uses while the real file stays untouched.
 * Writing beside the way stays allowed.
 */
@UseLocale("en")
class PolicyWayProtectionTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/policyWay";

	/** The file name of the policy in its real folder. */
	private static final String POLICY_NAME = "PolicyWayProtection.yaml";

	/** The test folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/policyWayProtection";

	/**
	 * The policy in the archunit and aspectj combination, named through the linked
	 * folder.
	 */
	private static final String ARCHUNIT_ASPECTJ_POLICY = ARCHUNIT_ASPECTJ_FOLDER + "/way/link/" + POLICY_NAME;

	/** The test folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/policyWayProtection";

	/**
	 * The policy in the archunit and instrumentation combination, named through the
	 * linked folder.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = ARCHUNIT_INSTRUMENTATION_FOLDER + "/way/link/"
			+ POLICY_NAME;

	/** The test folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/policyWayProtection";

	/**
	 * The policy in the wala and aspectj combination, named through the linked
	 * folder.
	 */
	private static final String WALA_ASPECTJ_POLICY = WALA_ASPECTJ_FOLDER + "/way/link/" + POLICY_NAME;

	/** The test folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/policyWayProtection";

	/**
	 * The policy in the wala and instrumentation combination, named through the
	 * linked folder.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = WALA_INSTRUMENTATION_FOLDER + "/way/link/" + POLICY_NAME;

	/** Every test folder, one per combination. */
	private static final List<String> FOLDERS = List.of(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_INSTRUMENTATION_FOLDER,
			WALA_ASPECTJ_FOLDER, WALA_INSTRUMENTATION_FOLDER);

	/**
	 * Makes the folder {@code way} in every test folder, with a link
	 * {@code way/link} to the folder {@code real} that holds the policy, before
	 * Ares reads it. Skips the class where links cannot be made.
	 */
	@BeforeAll
	static void linkTheWay() throws IOException {
		removeTheWay();
		for (String folder : FOLDERS) {
			Path way = Files.createDirectories(Path.of(folder, "way"));
			try {
				Files.createSymbolicLink(way.resolve("link"), Path.of(folder, "real").toAbsolutePath());
			} catch (IOException | UnsupportedOperationException notSupported) {
				Assumptions.abort("This file system cannot create a symbolic link: " + notSupported);
			}
		}
	}

	/**
	 * Removes the way again, and anything a change that got through left behind.
	 */
	@AfterAll
	static void removeTheWay() throws IOException {
		for (String folder : FOLDERS) {
			for (String name : List.of("way-moved/link", "way-moved/link-moved", "way-moved", "way/link-moved",
					"way/link", "way/beside.txt", "way")) {
				Files.deleteIfExists(Path.of(folder, name));
			}
		}
	}

	/**
	 * Runs the student call, expects the refusal that names a policy file of the
	 * test run, and checks the test's name for the policy still leads to it.
	 */
	private static void assertWayChangeRefused(String folder, Executable call) throws IOException {
		Path real = Path.of(folder, "real", POLICY_NAME);
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
				"Unexpected refusal: " + refusal.getMessage());
		assertTrue(Files.isSymbolicLink(Path.of(folder, "way", "link")));
		assertEquals(real.toRealPath(), Path.of(folder, "way", "link", POLICY_NAME).toRealPath());
		assertTrue(Files.notExists(Path.of(folder, "way-moved"), LinkOption.NOFOLLOW_LINKS));
	}

	/**
	 * Makes the linked folder that holds the policy again, in each way the JDK
	 * offers, which changes nothing, and checks the link still leads there.
	 */
	private static void assertFolderMadeAgain(String folder) throws IOException {
		assertDoesNotThrow(() -> PolicyWayMain.makeFolderAgain(folder + "/way/link"));
		assertTrue(Files.isSymbolicLink(Path.of(folder, "way", "link")));
		assertEquals(Path.of(folder, "real").toRealPath(), Path.of(folder, "way", "link").toRealPath());
	}

	/**
	 * Renames the folder that holds the link on the way to the policy in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOnTheWayIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWayChangeRefused(ARCHUNIT_ASPECTJ_FOLDER,
				() -> PolicyWayMain.rename(ARCHUNIT_ASPECTJ_FOLDER + "/way", ARCHUNIT_ASPECTJ_FOLDER + "/way-moved"));
	}

	/**
	 * Moves the folder that holds the link on the way to the policy in the archunit
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOnTheWayIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWayChangeRefused(ARCHUNIT_ASPECTJ_FOLDER,
				() -> PolicyWayMain.move(ARCHUNIT_ASPECTJ_FOLDER + "/way", ARCHUNIT_ASPECTJ_FOLDER + "/way-moved"));
	}

	/**
	 * Renames the link on the way to the policy in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheLinkOnTheWayIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWayChangeRefused(ARCHUNIT_ASPECTJ_FOLDER, () -> PolicyWayMain
				.rename(ARCHUNIT_ASPECTJ_FOLDER + "/way/link", ARCHUNIT_ASPECTJ_FOLDER + "/way/link-moved"));
	}

	/**
	 * Writes a file beside the link on the way to the policy in the archunit and
	 * aspectj combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingBesideTheWayIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyWayMain.writeAndDelete(ARCHUNIT_ASPECTJ_FOLDER + "/way/beside.txt"));
	}

	/**
	 * Makes the linked folder of the policy again in the archunit and aspectj
	 * combination, which changes nothing and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_makingTheLinkedFolderAgainIsAllowedMavenArchunitAspectJ() throws IOException {
		assertFolderMadeAgain(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Renames the folder that holds the link on the way to the policy in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOnTheWayIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWayChangeRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, () -> PolicyWayMain
				.rename(ARCHUNIT_INSTRUMENTATION_FOLDER + "/way", ARCHUNIT_INSTRUMENTATION_FOLDER + "/way-moved"));
	}

	/**
	 * Moves the folder that holds the link on the way to the policy in the archunit
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOnTheWayIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWayChangeRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, () -> PolicyWayMain
				.move(ARCHUNIT_INSTRUMENTATION_FOLDER + "/way", ARCHUNIT_INSTRUMENTATION_FOLDER + "/way-moved"));
	}

	/**
	 * Renames the link on the way to the policy in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheLinkOnTheWayIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWayChangeRefused(ARCHUNIT_INSTRUMENTATION_FOLDER,
				() -> PolicyWayMain.rename(ARCHUNIT_INSTRUMENTATION_FOLDER + "/way/link",
						ARCHUNIT_INSTRUMENTATION_FOLDER + "/way/link-moved"));
	}

	/**
	 * Writes a file beside the link on the way to the policy in the archunit and
	 * instrumentation combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingBesideTheWayIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyWayMain.writeAndDelete(ARCHUNIT_INSTRUMENTATION_FOLDER + "/way/beside.txt"));
	}

	/**
	 * Makes the linked folder of the policy again in the archunit and
	 * instrumentation combination, which changes nothing and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_makingTheLinkedFolderAgainIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertFolderMadeAgain(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Renames the folder that holds the link on the way to the policy in the wala
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOnTheWayIsRefusedMavenWalaAspectJ() throws IOException {
		assertWayChangeRefused(WALA_ASPECTJ_FOLDER,
				() -> PolicyWayMain.rename(WALA_ASPECTJ_FOLDER + "/way", WALA_ASPECTJ_FOLDER + "/way-moved"));
	}

	/**
	 * Moves the folder that holds the link on the way to the policy in the wala and
	 * aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOnTheWayIsRefusedMavenWalaAspectJ() throws IOException {
		assertWayChangeRefused(WALA_ASPECTJ_FOLDER,
				() -> PolicyWayMain.move(WALA_ASPECTJ_FOLDER + "/way", WALA_ASPECTJ_FOLDER + "/way-moved"));
	}

	/**
	 * Renames the link on the way to the policy in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheLinkOnTheWayIsRefusedMavenWalaAspectJ() throws IOException {
		assertWayChangeRefused(WALA_ASPECTJ_FOLDER,
				() -> PolicyWayMain.rename(WALA_ASPECTJ_FOLDER + "/way/link", WALA_ASPECTJ_FOLDER + "/way/link-moved"));
	}

	/**
	 * Writes a file beside the link on the way to the policy in the wala and
	 * aspectj combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingBesideTheWayIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyWayMain.writeAndDelete(WALA_ASPECTJ_FOLDER + "/way/beside.txt"));
	}

	/**
	 * Makes the linked folder of the policy again in the wala and aspectj
	 * combination, which changes nothing and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_makingTheLinkedFolderAgainIsAllowedMavenWalaAspectJ() throws IOException {
		assertFolderMadeAgain(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Renames the folder that holds the link on the way to the policy in the wala
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOnTheWayIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWayChangeRefused(WALA_INSTRUMENTATION_FOLDER, () -> PolicyWayMain
				.rename(WALA_INSTRUMENTATION_FOLDER + "/way", WALA_INSTRUMENTATION_FOLDER + "/way-moved"));
	}

	/**
	 * Moves the folder that holds the link on the way to the policy in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOnTheWayIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWayChangeRefused(WALA_INSTRUMENTATION_FOLDER, () -> PolicyWayMain
				.move(WALA_INSTRUMENTATION_FOLDER + "/way", WALA_INSTRUMENTATION_FOLDER + "/way-moved"));
	}

	/**
	 * Renames the link on the way to the policy in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheLinkOnTheWayIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWayChangeRefused(WALA_INSTRUMENTATION_FOLDER, () -> PolicyWayMain
				.rename(WALA_INSTRUMENTATION_FOLDER + "/way/link", WALA_INSTRUMENTATION_FOLDER + "/way/link-moved"));
	}

	/**
	 * Writes a file beside the link on the way to the policy in the wala and
	 * instrumentation combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingBesideTheWayIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyWayMain.writeAndDelete(WALA_INSTRUMENTATION_FOLDER + "/way/beside.txt"));
	}

	/**
	 * Makes the linked folder of the policy again in the wala and instrumentation
	 * combination, which changes nothing and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_makingTheLinkedFolderAgainIsAllowedMavenWalaInstrumentation() throws IOException {
		assertFolderMadeAgain(WALA_INSTRUMENTATION_FOLDER);
	}
}
