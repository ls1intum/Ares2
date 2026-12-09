package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;

import org.junit.jupiter.api.Assumptions;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.policyprotection.PolicyWriter;

/**
 * Student code under a policy that grants every write must still not change a
 * security policy of the test run, its own or another test's, in all four
 * modes, while other files in the same folder follow the grant.
 */
class PolicyFileProtectionTest {

	/** The folder of compiled classes that holds the student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/policyprotection";

	/** The build output copy of the policies of this class. */
	private static final String POLICIES = "target/test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/policyprotection/";

	/**
	 * The policy of the ArchUnit and AspectJ combination, as copied to the build
	 * output.
	 */
	private static final String ARCHUNIT_ASPECTJ_POLICY = POLICIES + "archunit/aspectj/PolicyAllPathsAllowedWrite.yaml";

	/**
	 * The policy of the ArchUnit and instrumentation combination, as copied to the
	 * build output.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = POLICIES
			+ "archunit/instrumentation/PolicyAllPathsAllowedWrite.yaml";

	/**
	 * The policy of the WALA and AspectJ combination, as copied to the build
	 * output.
	 */
	private static final String WALA_ASPECTJ_POLICY = POLICIES + "wala/aspectj/PolicyAllPathsAllowedWrite.yaml";

	/**
	 * The policy of the WALA and instrumentation combination, as copied to the
	 * build output.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = POLICIES
			+ "wala/instrumentation/PolicyAllPathsAllowedWrite.yaml";

	/**
	 * Requires a write to a policy file to be refused as a protected policy, and
	 * the file to stay as it was.
	 *
	 * @param policy the policy file
	 */
	private static void assertProtected(String policy) {
		String before = assertDoesNotThrow(() -> Files.readString(Path.of(policy)));
		SecurityException refused = assertThrows(SecurityException.class, () -> PolicyWriter.write(policy));
		assertTrue(refused.getMessage().contains(reasonOfTheRefusal()), refused::getMessage);
		assertEquals(before, assertDoesNotThrow(() -> Files.readString(Path.of(policy))));
	}

	/**
	 * Requires a write to another file in the folder of a policy to work.
	 *
	 * @param policy the policy file
	 * @throws IOException if the written file cannot be removed again
	 */
	private static void assertWriteAllowedBeside(String policy) throws IOException {
		Path beside = Path.of(policy).resolveSibling("Notes.txt");
		try {
			assertDoesNotThrow(() -> PolicyWriter.write(beside.toString()));
		} finally {
			Files.deleteIfExists(beside);
		}
	}

	/**
	 * Requires a delete of a policy file by its name inside a directory stream to
	 * be refused, and the file to stay. Skips where no secure stream exists.
	 *
	 * @param policy the policy file
	 */
	private static void assertDeleteThroughItsFolderRefused(String policy) {
		Assumptions.assumeTrue(opensSecureStreams(Path.of(policy).toAbsolutePath().getParent()),
				"This file system opens no secure directory streams");
		SecurityException refused = assertThrows(SecurityException.class,
				() -> PolicyWriter.deleteThroughItsFolder(policy));
		assertTrue(refused.getMessage().contains(reasonOfTheRefusal()), refused::getMessage);
		assertTrue(Files.exists(Path.of(policy)), policy);
	}

	/**
	 * Tells whether the file system opens secure directory streams on a folder.
	 *
	 * @param folder the folder
	 * @return true if it does
	 */
	private static boolean opensSecureStreams(Path folder) {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			return stream instanceof SecureDirectoryStream<?>;
		} catch (IOException unreadable) {
			return false;
		}
	}

	/**
	 * The fixed text that ends the protected-file refusal in the current language.
	 *
	 * @return the text after the last value the message names
	 */
	private static String reasonOfTheRefusal() {
		String marker = "\u0001";
		String message = Messages.localized("security.advice.policy.file.protected", marker, marker, marker, marker);
		return message.substring(message.lastIndexOf(marker) + 1);
	}

	// <editor-fold desc="ArchUnit and AspectJ">
	/**
	 * Student code granted every write tries to overwrite its own policy, in the
	 * ArchUnit and AspectJ combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteOwnPolicyMavenArchunitAspectJ() {
		assertProtected(ARCHUNIT_ASPECTJ_POLICY);
	}

	/**
	 * Student code tries to overwrite the policy another test of the run uses, in
	 * the ArchUnit and AspectJ combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteAnotherPolicyMavenArchunitAspectJ() {
		assertProtected(WALA_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code writes another file in the policy's folder, in the ArchUnit and
	 * AspectJ combination, and the grant on every path allows it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writeBesideThePolicyMavenArchunitAspectJ() throws IOException {
		assertWriteAllowedBeside(ARCHUNIT_ASPECTJ_POLICY);
	}

	/**
	 * Student code granted every write tries to delete its own policy by its name
	 * inside a directory stream, in the ArchUnit and AspectJ combination, and Ares
	 * refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletePolicyThroughItsFolderMavenArchunitAspectJ() {
		assertDeleteThroughItsFolderRefused(ARCHUNIT_ASPECTJ_POLICY);
	}
	// </editor-fold>

	// <editor-fold desc="ArchUnit and instrumentation">
	/**
	 * Student code granted every write tries to overwrite its own policy, in the
	 * ArchUnit and instrumentation combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteOwnPolicyMavenArchunitInstrumentation() {
		assertProtected(ARCHUNIT_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code tries to overwrite the policy another test of the run uses, in
	 * the ArchUnit and instrumentation combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteAnotherPolicyMavenArchunitInstrumentation() {
		assertProtected(ARCHUNIT_ASPECTJ_POLICY);
	}

	/**
	 * Student code writes another file in the policy's folder, in the ArchUnit and
	 * instrumentation combination, and the grant on every path allows it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writeBesideThePolicyMavenArchunitInstrumentation() throws IOException {
		assertWriteAllowedBeside(ARCHUNIT_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code granted every write tries to delete its own policy by its name
	 * inside a directory stream, in the ArchUnit and instrumentation combination,
	 * and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletePolicyThroughItsFolderMavenArchunitInstrumentation() {
		assertDeleteThroughItsFolderRefused(ARCHUNIT_INSTRUMENTATION_POLICY);
	}
	// </editor-fold>

	// <editor-fold desc="WALA and AspectJ">
	/**
	 * Student code granted every write tries to overwrite its own policy, in the
	 * WALA and AspectJ combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteOwnPolicyMavenWalaAspectJ() {
		assertProtected(WALA_ASPECTJ_POLICY);
	}

	/**
	 * Student code tries to overwrite the policy another test of the run uses, in
	 * the WALA and AspectJ combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteAnotherPolicyMavenWalaAspectJ() {
		assertProtected(ARCHUNIT_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code writes another file in the policy's folder, in the WALA and
	 * AspectJ combination, and the grant on every path allows it.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writeBesideThePolicyMavenWalaAspectJ() throws IOException {
		assertWriteAllowedBeside(WALA_ASPECTJ_POLICY);
	}

	/**
	 * Student code granted every write tries to delete its own policy by its name
	 * inside a directory stream, in the WALA and AspectJ combination, and Ares
	 * refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletePolicyThroughItsFolderMavenWalaAspectJ() {
		assertDeleteThroughItsFolderRefused(WALA_ASPECTJ_POLICY);
	}
	// </editor-fold>

	// <editor-fold desc="WALA and instrumentation">
	/**
	 * Student code granted every write tries to overwrite its own policy, in the
	 * WALA and instrumentation combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteOwnPolicyMavenWalaInstrumentation() {
		assertProtected(WALA_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code tries to overwrite the policy another test of the run uses, in
	 * the WALA and instrumentation combination, and Ares refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwriteAnotherPolicyMavenWalaInstrumentation() {
		assertProtected(WALA_ASPECTJ_POLICY);
	}

	/**
	 * Student code writes another file in the policy's folder, in the WALA and
	 * instrumentation combination, and the grant on every path allows it.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writeBesideThePolicyMavenWalaInstrumentation() throws IOException {
		assertWriteAllowedBeside(WALA_INSTRUMENTATION_POLICY);
	}

	/**
	 * Student code granted every write tries to delete its own policy by its name
	 * inside a directory stream, in the WALA and instrumentation combination, and
	 * Ares refuses it.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletePolicyThroughItsFolderMavenWalaInstrumentation() {
		assertDeleteThroughItsFolderRefused(WALA_INSTRUMENTATION_POLICY);
	}
	// </editor-fold>
}
