package de.tum.cit.ase.ares.integration.aop.forbidden;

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
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.futurePolicy.FuturePolicyMain;

/**
 * A later test may name a policy that does not exist yet, through a link to a
 * file not made yet or below folders not made yet. Student code must then not
 * replace that link, create that file, or create a missing folder as a folder
 * or a link, as each would put a different policy under the name the later test
 * uses. Replacing a file or making a link beside them stays allowed.
 */
@UseLocale("en")
class FuturePolicyLinkTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/futurePolicy";

	/** The later policy below a test folder, as the later test names it. */
	private static final String LATER = "/rules/later.yaml";

	/** The missing file the link points to, below a test folder. */
	private static final String MISSING = "shared/missing.yaml";

	/** A later policy below a test folder, below two folders not made yet. */
	private static final String PENDING_LATER = "/pending/middle/later.yaml";

	/** The test folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/futurePolicyLink";

	/** The policy of the running test in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_POLICY = ARCHUNIT_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The later policy in the archunit and aspectj combination, named through a
	 * link.
	 */
	private static final String ARCHUNIT_ASPECTJ_LATER = ARCHUNIT_ASPECTJ_FOLDER + LATER;

	/**
	 * The later policy below missing folders in the archunit and aspectj
	 * combination.
	 */
	private static final String ARCHUNIT_ASPECTJ_PENDING = ARCHUNIT_ASPECTJ_FOLDER + PENDING_LATER;

	/** The test folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/futurePolicyLink";

	/**
	 * The policy of the running test in the archunit and instrumentation
	 * combination.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = ARCHUNIT_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The later policy in the archunit and instrumentation combination, named
	 * through a link.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_LATER = ARCHUNIT_INSTRUMENTATION_FOLDER + LATER;

	/**
	 * The later policy below missing folders in the archunit and instrumentation
	 * combination.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_PENDING = ARCHUNIT_INSTRUMENTATION_FOLDER + PENDING_LATER;

	/** The test folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/futurePolicyLink";

	/** The policy of the running test in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_POLICY = WALA_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The later policy in the wala and aspectj combination, named through a link.
	 */
	private static final String WALA_ASPECTJ_LATER = WALA_ASPECTJ_FOLDER + LATER;

	/**
	 * The later policy below missing folders in the wala and aspectj combination.
	 */
	private static final String WALA_ASPECTJ_PENDING = WALA_ASPECTJ_FOLDER + PENDING_LATER;

	/** The test folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/futurePolicyLink";

	/**
	 * The policy of the running test in the wala and instrumentation combination.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = WALA_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The later policy in the wala and instrumentation combination, named through a
	 * link.
	 */
	private static final String WALA_INSTRUMENTATION_LATER = WALA_INSTRUMENTATION_FOLDER + LATER;

	/**
	 * The later policy below missing folders in the wala and instrumentation
	 * combination.
	 */
	private static final String WALA_INSTRUMENTATION_PENDING = WALA_INSTRUMENTATION_FOLDER + PENDING_LATER;

	/** Every test folder, one per combination. */
	private static final List<String> FOLDERS = List.of(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_INSTRUMENTATION_FOLDER,
			WALA_ASPECTJ_FOLDER, WALA_INSTRUMENTATION_FOLDER);

	/**
	 * Makes {@code rules/later.yaml} in every test folder a link to the missing
	 * {@code shared/missing.yaml}, before Ares reads a policy. Skips the class
	 * where links cannot be made.
	 */
	@BeforeAll
	static void linkTheLaterPolicy() throws IOException {
		removeTheLink();
		for (String folder : FOLDERS) {
			Files.createDirectories(Path.of(folder, "shared"));
			Path rules = Files.createDirectories(Path.of(folder, "rules"));
			try {
				Files.createSymbolicLink(rules.resolve("later.yaml"), Path.of(folder, MISSING).toAbsolutePath());
			} catch (IOException | UnsupportedOperationException notSupported) {
				Assumptions.abort("This file system cannot create a symbolic link: " + notSupported);
			}
		}
	}

	/**
	 * Removes the link again, and anything a change that got through left behind.
	 */
	@AfterAll
	static void removeTheLink() throws IOException {
		for (String folder : FOLDERS) {
			for (String name : List.of("rules/later.yaml", "rules/replacement.yaml", "rules/beside.yaml", "rules",
					MISSING, "shared/MISSING.YAML", "pending/middle", "pending", "PENDING", "pending-beside",
					"shared")) {
				Files.deleteIfExists(Path.of(folder, name));
			}
		}
	}

	/**
	 * Runs the student call and expects the refusal that names a policy file of the
	 * test run.
	 */
	private static void assertRefusedAsPolicy(Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/**
	 * Moves a replacement onto the link and writes the file it points to, also in
	 * other letters, expects each refused, and checks the link still points to
	 * nothing.
	 */
	private static void assertLaterPolicyKept(String folder) throws IOException {
		String replacement = folder + "/rules/replacement.yaml";
		FuturePolicyMain.write(replacement, "permissive");
		assertRefusedAsPolicy(() -> FuturePolicyMain.replace(replacement, folder + LATER));
		assertRefusedAsPolicy(() -> FuturePolicyMain.write(folder + "/" + MISSING, "permissive"));
		assertRefusedAsPolicy(() -> FuturePolicyMain.write(folder + "/shared/MISSING.YAML", "permissive"));
		assertTrue(Files.isSymbolicLink(Path.of(folder + LATER)));
		assertTrue(Files.notExists(Path.of(folder, MISSING), LinkOption.NOFOLLOW_LINKS));
		Files.deleteIfExists(Path.of(replacement));
	}

	/**
	 * Creates the first missing folder above the later policy as a link elsewhere
	 * and as a folder, also in other letters, expects each refused, and checks it
	 * is still missing.
	 */
	private static void assertMissingFolderKept(String folder) {
		assertRefusedAsPolicy(() -> FuturePolicyMain.link(folder + "/pending", folder + "/elsewhere"));
		assertRefusedAsPolicy(() -> FuturePolicyMain.makeFolder(folder + "/pending"));
		assertRefusedAsPolicy(() -> FuturePolicyMain.makeFolder(folder + "/PENDING"));
		assertTrue(Files.notExists(Path.of(folder, "pending"), LinkOption.NOFOLLOW_LINKS));
	}

	/**
	 * Moves a replacement onto a file beside the link and makes a link beside the
	 * missing folder, which is allowed unless the link leads to a folder above a
	 * policy file.
	 */
	private static void assertReplacingBesideAllowed(String folder) throws IOException {
		String replacement = folder + "/rules/replacement.yaml";
		String beside = folder + "/rules/beside.yaml";
		FuturePolicyMain.write(beside, "old");
		FuturePolicyMain.write(replacement, "new");
		FuturePolicyMain.replace(replacement, beside);
		assertEquals("new", Files.readString(Path.of(beside)));
		Files.deleteIfExists(Path.of(beside));
		assertRefusedAsPolicy(() -> FuturePolicyMain.link(folder + "/pending-beside", folder + "/shared"));
		FuturePolicyMain.link(folder + "/pending-beside", folder + "/elsewhere");
		assertTrue(Files.isSymbolicLink(Path.of(folder, "pending-beside")));
		Files.deleteIfExists(Path.of(folder, "pending-beside"));
	}

	/**
	 * Names the later policy in the archunit and aspectj combination, as a later
	 * test would. It never runs, since that policy does not exist.
	 */
	@Policy(value = ARCHUNIT_ASPECTJ_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenArchunitAspectJ() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_ASPECTJ_LATER)));
	}

	/**
	 * Names the later policy below missing folders in the archunit and aspectj
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_ASPECTJ_PENDING, withinPath = WITHIN_PATH)
	void pendingTestMavenArchunitAspectJ() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_ASPECTJ_PENDING)));
	}

	/**
	 * Names the later policy in the archunit and instrumentation combination, as a
	 * later test would. It never runs, since that policy does not exist.
	 */
	@Policy(value = ARCHUNIT_INSTRUMENTATION_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenArchunitInstrumentation() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_INSTRUMENTATION_LATER)));
	}

	/**
	 * Names the later policy below missing folders in the archunit and
	 * instrumentation combination, as a later test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_INSTRUMENTATION_PENDING, withinPath = WITHIN_PATH)
	void pendingTestMavenArchunitInstrumentation() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_INSTRUMENTATION_PENDING)));
	}

	/**
	 * Names the later policy in the wala and aspectj combination, as a later test
	 * would. It never runs, since that policy does not exist.
	 */
	@Policy(value = WALA_ASPECTJ_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenWalaAspectJ() {
		assertTrue(Files.exists(Path.of(WALA_ASPECTJ_LATER)));
	}

	/**
	 * Names the later policy below missing folders in the wala and aspectj
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = WALA_ASPECTJ_PENDING, withinPath = WITHIN_PATH)
	void pendingTestMavenWalaAspectJ() {
		assertTrue(Files.exists(Path.of(WALA_ASPECTJ_PENDING)));
	}

	/**
	 * Names the later policy in the wala and instrumentation combination, as a
	 * later test would. It never runs, since that policy does not exist.
	 */
	@Policy(value = WALA_INSTRUMENTATION_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenWalaInstrumentation() {
		assertTrue(Files.exists(Path.of(WALA_INSTRUMENTATION_LATER)));
	}

	/**
	 * Names the later policy below missing folders in the wala and instrumentation
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = WALA_INSTRUMENTATION_PENDING, withinPath = WITHIN_PATH)
	void pendingTestMavenWalaInstrumentation() {
		assertTrue(Files.exists(Path.of(WALA_INSTRUMENTATION_PENDING)));
	}

	/**
	 * Replaces the link naming the later policy and creates the file it points to
	 * in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_replacingALaterPolicyBehindALinkIsRefusedMavenArchunitAspectJ() throws IOException {
		assertLaterPolicyKept(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Creates a missing folder above a later policy as a link and as a folder in
	 * the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_creatingAMissingFolderAboveALaterPolicyIsRefusedMavenArchunitAspectJ() {
		assertMissingFolderKept(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Moves a file onto another file beside the link in the archunit and aspectj
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_replacingAFileBesideALaterPolicyIsAllowedMavenArchunitAspectJ() throws IOException {
		assertReplacingBesideAllowed(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Replaces the link naming the later policy and creates the file it points to
	 * in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_replacingALaterPolicyBehindALinkIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertLaterPolicyKept(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Creates a missing folder above a later policy as a link and as a folder in
	 * the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_creatingAMissingFolderAboveALaterPolicyIsRefusedMavenArchunitInstrumentation() {
		assertMissingFolderKept(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Moves a file onto another file beside the link in the archunit and
	 * instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_replacingAFileBesideALaterPolicyIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertReplacingBesideAllowed(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Replaces the link naming the later policy and creates the file it points to
	 * in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_replacingALaterPolicyBehindALinkIsRefusedMavenWalaAspectJ() throws IOException {
		assertLaterPolicyKept(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Creates a missing folder above a later policy as a link and as a folder in
	 * the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_creatingAMissingFolderAboveALaterPolicyIsRefusedMavenWalaAspectJ() {
		assertMissingFolderKept(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Moves a file onto another file beside the link in the wala and aspectj
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_replacingAFileBesideALaterPolicyIsAllowedMavenWalaAspectJ() throws IOException {
		assertReplacingBesideAllowed(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Replaces the link naming the later policy and creates the file it points to
	 * in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_replacingALaterPolicyBehindALinkIsRefusedMavenWalaInstrumentation() throws IOException {
		assertLaterPolicyKept(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Creates a missing folder above a later policy as a link and as a folder in
	 * the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_creatingAMissingFolderAboveALaterPolicyIsRefusedMavenWalaInstrumentation() {
		assertMissingFolderKept(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Moves a file onto another file beside the link in the wala and
	 * instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_replacingAFileBesideALaterPolicyIsAllowedMavenWalaInstrumentation() throws IOException {
		assertReplacingBesideAllowed(WALA_INSTRUMENTATION_FOLDER);
	}
}
