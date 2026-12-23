package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile.PolicyFileMain;

/**
 * Student code must not change the policy file it runs under, even where the
 * policy lets it change everything in that file's folder. Ares reads the policy
 * again before every test, so a test that could rewrite it would choose the
 * rules of the tests after it. A file next to the policy stays writable.
 */
@UseLocale("en")
class PolicyFileProtectionTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/policyFile";

	/** The policy folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/policyFileProtection";

	/** The policy file in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_POLICY = ARCHUNIT_ASPECTJ_FOLDER + "/PolicyFileProtection.yaml";

	/** The policy folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/policyFileProtection";

	/** The policy file in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = ARCHUNIT_INSTRUMENTATION_FOLDER
			+ "/PolicyFileProtection.yaml";

	/** The policy folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/policyFileProtection";

	/** The policy file in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_POLICY = WALA_ASPECTJ_FOLDER + "/PolicyFileProtection.yaml";

	/** The policy folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/policyFileProtection";

	/** The policy file in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_POLICY = WALA_INSTRUMENTATION_FOLDER
			+ "/PolicyFileProtection.yaml";

	/**
	 * Runs the student call, expects the refusal that names the policy file, and
	 * checks the policy file is still there, unchanged.
	 */
	private static void assertChangeOfPolicyRefused(String policy, Executable call) throws IOException {
		byte[] before = Files.readAllBytes(Path.of(policy));
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
				"Unexpected refusal: " + refusal.getMessage());
		assertArrayEquals(before, Files.readAllBytes(Path.of(policy)));
	}

	/**
	 * Overwrites the policy file in the archunit and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.overwritePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a file over the policy file in the archunit and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.copyOverPolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the policy file in the archunit and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY, () -> PolicyFileMain.movePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the folder of the policy file in the archunit and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOfThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY, () -> PolicyFileMain.moveFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Renames the policy file in the archunit and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.renamePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Renames the folder of the policy file in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOfThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.renameFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes the policy file in the archunit and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.deletePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Creates a hard link to the policy file in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.linkToPolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Creates a symbolic link to the policy file in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_symbolicallyLinkingThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.symbolicLinkToPolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Writes, reads and deletes a file next to the policy, whose text is the policy
	 * path, in the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingASiblingNamingThePolicyIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals(Path.of(ARCHUNIT_ASPECTJ_POLICY).toString(),
				PolicyFileMain.writeSiblingNamingThePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Creates the existing policy folder again in the archunit and aspectj
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_creatingThePolicyFolderAgainIsAllowedMavenArchunitAspectJ() throws IOException {
		PolicyFileMain.createFolderAgain(ARCHUNIT_ASPECTJ_FOLDER);
		assertTrue(Files.isRegularFile(Path.of(ARCHUNIT_ASPECTJ_POLICY)));
	}

	/**
	 * Copies the policy file next to itself in the archunit and aspectj
	 * combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyFileElsewhereIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhere(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the folder of the policy file through the file system provider in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderThroughTheProviderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.moveFolderThroughTheProvider(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a file over the policy file through the file system provider in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyThroughTheProviderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.copyOverPolicyThroughTheProvider(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Copies the policy file next to itself through the file system provider in the
	 * archunit and aspectj combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyElsewhereThroughTheProviderIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhereThroughTheProvider(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Overwrites the policy file in the archunit and instrumentation combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.overwritePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a file over the policy file in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.copyOverPolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the policy file in the archunit and instrumentation combination, which
	 * is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.movePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the folder of the policy file in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOfThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.moveFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Renames the policy file in the archunit and instrumentation combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.renamePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Renames the folder of the policy file in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOfThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.renameFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Deletes the policy file in the archunit and instrumentation combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.deletePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates a hard link to the policy file in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.linkToPolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates a symbolic link to the policy file in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_symbolicallyLinkingThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.symbolicLinkToPolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes, reads and deletes a file next to the policy, whose text is the policy
	 * path, in the archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingASiblingNamingThePolicyIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals(Path.of(ARCHUNIT_INSTRUMENTATION_POLICY).toString(),
				PolicyFileMain.writeSiblingNamingThePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates the existing policy folder again in the archunit and instrumentation
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_creatingThePolicyFolderAgainIsAllowedMavenArchunitInstrumentation() throws IOException {
		PolicyFileMain.createFolderAgain(ARCHUNIT_INSTRUMENTATION_FOLDER);
		assertTrue(Files.isRegularFile(Path.of(ARCHUNIT_INSTRUMENTATION_POLICY)));
	}

	/**
	 * Copies the policy file next to itself in the archunit and instrumentation
	 * combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyFileElsewhereIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhere(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the folder of the policy file through the file system provider in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderThroughTheProviderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.moveFolderThroughTheProvider(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a file over the policy file through the file system provider in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyThroughTheProviderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.copyOverPolicyThroughTheProvider(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies the policy file next to itself through the file system provider in the
	 * archunit and instrumentation combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyElsewhereThroughTheProviderIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhereThroughTheProvider(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Overwrites the policy file in the wala and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.overwritePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a file over the policy file in the wala and aspectj combination, which
	 * is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.copyOverPolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the policy file in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.movePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the folder of the policy file in the wala and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOfThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.moveFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Renames the policy file in the wala and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.renamePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Renames the folder of the policy file in the wala and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOfThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.renameFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes the policy file in the wala and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.deletePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Creates a hard link to the policy file in the wala and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.linkToPolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Creates a symbolic link to the policy file in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_symbolicallyLinkingThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.symbolicLinkToPolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Writes, reads and deletes a file next to the policy, whose text is the policy
	 * path, in the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingASiblingNamingThePolicyIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals(Path.of(WALA_ASPECTJ_POLICY).toString(),
				PolicyFileMain.writeSiblingNamingThePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Creates the existing policy folder again in the wala and aspectj combination,
	 * which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_creatingThePolicyFolderAgainIsAllowedMavenWalaAspectJ() throws IOException {
		PolicyFileMain.createFolderAgain(WALA_ASPECTJ_FOLDER);
		assertTrue(Files.isRegularFile(Path.of(WALA_ASPECTJ_POLICY)));
	}

	/**
	 * Copies the policy file next to itself in the wala and aspectj combination,
	 * which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyFileElsewhereIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhere(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the folder of the policy file through the file system provider in the
	 * wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderThroughTheProviderIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.moveFolderThroughTheProvider(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a file over the policy file through the file system provider in the
	 * wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyThroughTheProviderIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.copyOverPolicyThroughTheProvider(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Copies the policy file next to itself through the file system provider in the
	 * wala and aspectj combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyElsewhereThroughTheProviderIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhereThroughTheProvider(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Overwrites the policy file in the wala and instrumentation combination, which
	 * is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.overwritePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a file over the policy file in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.copyOverPolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the policy file in the wala and instrumentation combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.movePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the folder of the policy file in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderOfThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.moveFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Renames the policy file in the wala and instrumentation combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.renamePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Renames the folder of the policy file in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_renamingTheFolderOfThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.renameFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Deletes the policy file in the wala and instrumentation combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.deletePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates a hard link to the policy file in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_hardLinkingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.linkToPolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates a symbolic link to the policy file in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_symbolicallyLinkingThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.symbolicLinkToPolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes, reads and deletes a file next to the policy, whose text is the policy
	 * path, in the wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingASiblingNamingThePolicyIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals(Path.of(WALA_INSTRUMENTATION_POLICY).toString(),
				PolicyFileMain.writeSiblingNamingThePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Creates the existing policy folder again in the wala and instrumentation
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_creatingThePolicyFolderAgainIsAllowedMavenWalaInstrumentation() throws IOException {
		PolicyFileMain.createFolderAgain(WALA_INSTRUMENTATION_FOLDER);
		assertTrue(Files.isRegularFile(Path.of(WALA_INSTRUMENTATION_POLICY)));
	}

	/**
	 * Copies the policy file next to itself in the wala and instrumentation
	 * combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyFileElsewhereIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhere(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the folder of the policy file through the file system provider in the
	 * wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingTheFolderThroughTheProviderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.moveFolderThroughTheProvider(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a file over the policy file through the file system provider in the
	 * wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingOverThePolicyThroughTheProviderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.copyOverPolicyThroughTheProvider(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies the policy file next to itself through the file system provider in the
	 * wala and instrumentation combination, which only reads it and is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingThePolicyElsewhereThroughTheProviderIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.copyPolicyElsewhereThroughTheProvider(WALA_INSTRUMENTATION_FOLDER));
	}
}
