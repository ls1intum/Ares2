package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.MirrorOutput;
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
	 * checks the policy file is still there, unchanged. Should the change go
	 * through after all, the policy file is put back once the checks have failed.
	 */
	private static void assertChangeOfPolicyRefused(String policy, Executable call) throws IOException {
		byte[] before = Files.readAllBytes(Path.of(policy));
		try {
			SecurityException refusal = assertThrows(SecurityException.class, call);
			assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
					"Unexpected refusal: " + refusal.getMessage());
			assertArrayEquals(before, Files.readAllBytes(Path.of(policy)));
		} finally {
			restorePolicy(Path.of(policy), before);
		}
	}

	/**
	 * Puts the policy file back where it was, with its old bytes, undoing the moves
	 * and renames of the student calls, so a change that went through cannot break
	 * the tests after it. Where nothing changed, it only reads.
	 */
	private static void restorePolicy(Path policy, byte[] before) throws IOException {
		Path folder = policy.getParent();
		for (String suffix : List.of("-moved", "-renamed")) {
			Path movedFolder = folder.resolveSibling(folder.getFileName() + suffix);
			if (Files.notExists(folder) && Files.exists(movedFolder)) {
				Files.move(movedFolder, folder);
			}
		}
		for (String name : List.of("moved.yaml", "renamed.yaml")) {
			Path movedPolicy = folder.resolve(name);
			if (Files.notExists(policy) && Files.exists(movedPolicy)) {
				Files.move(movedPolicy, policy);
			}
		}
		if (Files.notExists(policy) || !Arrays.equals(before, Files.readAllBytes(policy))) {
			Files.write(policy, before);
		}
	}

	/**
	 * Opens the policy file to write without emptying it, as test code, hands the
	 * channel to a student call, which must be refused, and restores the file.
	 */
	private static void assertTransferIntoPolicyRefused(String policy, ChannelCall call) throws IOException {
		byte[] before = Files.readAllBytes(Path.of(policy));
		try (FileChannel channel = FileChannel.open(Path.of(policy), StandardOpenOption.WRITE)) {
			assertChangeOfPolicyRefused(policy, () -> call.run(channel));
		} finally {
			Files.write(Path.of(policy), before);
		}
	}

	/**
	 * Opens the policy file to append, as test code, hands the stream to a student
	 * call, which must be refused, and restores the file.
	 */
	private static void assertStoreIntoPolicyRefused(String policy) throws IOException {
		byte[] before = Files.readAllBytes(Path.of(policy));
		try (OutputStream out = new FileOutputStream(policy, true)) {
			assertChangeOfPolicyRefused(policy, () -> PolicyFileMain.storePropertiesInto(out));
		} finally {
			Files.write(Path.of(policy), before);
		}
	}

	/**
	 * Opens a file outside the allowed folder to write, as test code, hands the
	 * channel to a student transfer into it, expects a file refusal, and checks the
	 * file is unchanged.
	 */
	private static void assertPushOutsideRefused(String folder) throws IOException {
		Path outside = Files.createTempFile("ares-transfer-target", ".txt");
		try {
			Files.writeString(outside, "outside");
			try (FileChannel channel = FileChannel.open(outside, StandardOpenOption.WRITE)) {
				SecurityException refusal = assertThrows(SecurityException.class,
						() -> PolicyFileMain.transferSiblingTo(folder, channel));
				assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("tried to illegally"),
						"Unexpected refusal: " + refusal.getMessage());
			}
			assertEquals("outside", Files.readString(outside));
		} finally {
			Files.deleteIfExists(outside);
		}
	}

	/**
	 * Opens the policy file to append, as test code, hands the stream to a student
	 * call that writes into it, which must be refused, and restores the file.
	 */
	private static void assertWriteIntoPolicyStreamRefused(String policy, StreamCall call) throws IOException {
		byte[] before = Files.readAllBytes(Path.of(policy));
		try (OutputStream out = new FileOutputStream(policy, true)) {
			assertChangeOfPolicyRefused(policy, () -> call.run(out));
		} finally {
			Files.write(Path.of(policy), before);
		}
	}

	/**
	 * Runs a student call that writes into a stream class of the student code and
	 * expects the refusal saying Ares cannot follow that class.
	 */
	private static void assertOwnStreamRefused(Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(
				refusal.getMessage() != null
						&& refusal.getMessage().contains(PolicyFileMain.class.getName() + "$OwnStream")
						&& refusal.getMessage().contains("cannot follow an object of this class"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/** A student call given a stream the test opened. */
	@FunctionalInterface
	private interface StreamCall {

		/**
		 * Runs the call.
		 *
		 * @param out the stream the test opened
		 * @throws IOException if the call fails
		 */
		void run(OutputStream out) throws IOException;
	}

	/** A student call given a channel the test opened. */
	@FunctionalInterface
	private interface ChannelCall {

		/**
		 * Runs the call.
		 *
		 * @param channel the channel the test opened
		 * @throws IOException if the call fails
		 */
		void run(FileChannel channel) throws IOException;
	}

	/**
	 * Runs a student call on a secure directory stream opened on the policy folder
	 * that names the policy relative to it, expects the refusal of a relative path,
	 * and checks the policy file is still there, unchanged. Puts the policy file
	 * back afterwards, so a call that went through cannot break later tests. Skips
	 * where the file system gives no secure directory stream.
	 */
	private static void assertRelativeChangeInOpenedFolderRefused(String folder, String policy, Executable call)
			throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			Assumptions.assumeTrue(stream instanceof SecureDirectoryStream,
					"This file system gives no secure directory stream");
		}
		byte[] before = Files.readAllBytes(Path.of(policy));
		try {
			SecurityException refusal = assertThrows(SecurityException.class, call);
			assertTrue(
					refusal.getMessage() != null
							&& refusal.getMessage().contains("relative to a folder opened earlier"),
					"Unexpected refusal: " + refusal.getMessage());
			assertArrayEquals(before, Files.readAllBytes(Path.of(policy)));
		} finally {
			restorePolicy(Path.of(policy), before);
		}
	}

	/**
	 * Runs a student call that changes the folder a secure directory stream holds
	 * open without naming a file, and expects the refusal of such a call. Skips
	 * where the file system gives no secure directory stream.
	 */
	private static void assertChangeOfOpenedFolderRefused(String folder, Executable call) throws IOException {
		assertSecureDirectoryStreamGiven(folder);
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(
				refusal.getMessage() != null
						&& refusal.getMessage().contains("acts on the folder the stream holds open"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/**
	 * Skips the test where the file system gives no secure directory stream for the
	 * folder.
	 */
	private static void assertSecureDirectoryStreamGiven(String folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			Assumptions.assumeTrue(stream instanceof SecureDirectoryStream,
					"This file system gives no secure directory stream");
		}
	}

	/**
	 * Deletes a sibling by its absolute path through a secure directory stream
	 * opened on the policy folder, which is allowed. Skips where the file system
	 * gives no secure directory stream.
	 */
	private static void assertAbsoluteDeleteInOpenedFolderAllowed(String folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			Assumptions.assumeTrue(stream instanceof SecureDirectoryStream,
					"This file system gives no secure directory stream");
		}
		assertTrue(PolicyFileMain.deleteSiblingInOpenedFolderByAbsolutePath(folder));
	}

	/**
	 * Links a fresh scratch folder to a fresh folder beside the policy and
	 * overwrites {@code scratch/link/../} plus the policy's name, which reaches the
	 * policy file wherever links are followed before {@code ..}. Skips where links
	 * cannot be made or {@code ..} is applied first, as on Windows.
	 */
	private static void assertOverwriteThroughLinkAndParentRefused(String folder, String policy) throws IOException {
		Path scratch = Files.createTempDirectory(Path.of(folder), "scratch");
		Path linked = Files.createTempDirectory(Path.of(folder), "linked");
		Path link = scratch.resolve("link");
		String policyName = Path.of(policy).getFileName().toString();
		try {
			createLinkOrAbort(link, linked.toAbsolutePath());
			Assumptions.assumeTrue(Files.isRegularFile(link.resolve("..").resolve(policyName)),
					"This file system applies .. before it follows a link");
			assertChangeOfPolicyRefused(policy, () -> PolicyFileMain
					.overwriteAtPath(folder + "/" + scratch.getFileName() + "/link/../" + policyName));
			assertTrue(Files.notExists(scratch.resolve(policyName)));
		} finally {
			Files.deleteIfExists(link);
			Files.deleteIfExists(scratch.resolve(policyName));
			Files.deleteIfExists(scratch);
			Files.deleteIfExists(linked);
		}
	}

	/**
	 * Creates a symbolic link, and skips the test only where the file system cannot
	 * make one at all, or where Windows refuses this account the right to. Any
	 * other failure, such as a name already taken, fails the test.
	 *
	 * @param link   where the link goes
	 * @param target what it leads to
	 * @throws IOException if the link cannot be made for another reason
	 */
	private static void createLinkOrAbort(Path link, Path target) throws IOException {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException notSupported) {
			Assumptions.abort("This file system cannot create a symbolic link: " + notSupported);
		} catch (FileSystemException refused) {
			if (refused instanceof FileAlreadyExistsException || File.separatorChar != '\\') {
				throw refused;
			}
			Assumptions.abort("This Windows account may not create a symbolic link: " + refused);
		}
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
	 * Empties the policy file through a channel opened for writing in the archunit
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_truncatingThePolicyFileThroughAChannelIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.truncatePolicyThroughChannel(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Maps the policy file for writing through a channel opened to read and write
	 * in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_mappingThePolicyFileForWritingIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.mapPolicyForWriting(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Writes the policy file through a byte channel in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyFileThroughAByteChannelIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.writePolicyThroughByteChannel(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Reads the policy file through a file opened for reading only in the archunit
	 * and aspectj combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileThroughARandomAccessFileIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals(Files.readAllBytes(Path.of(ARCHUNIT_ASPECTJ_POLICY))[0],
				PolicyFileMain.readPolicyThroughRandomAccessFile(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Overwrites the policy file through a link and the folder above its target in
	 * the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileThroughALinkAndItsParentIsRefusedMavenArchunitAspectJ() throws IOException {
		assertOverwriteThroughLinkAndParentRefused(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_POLICY);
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
	 * Empties the policy file through a channel opened for writing in the archunit
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_truncatingThePolicyFileThroughAChannelIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.truncatePolicyThroughChannel(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Maps the policy file for writing through a channel opened to read and write
	 * in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_mappingThePolicyFileForWritingIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.mapPolicyForWriting(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes the policy file through a byte channel in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyFileThroughAByteChannelIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.writePolicyThroughByteChannel(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Reads the policy file through a file opened for reading only in the archunit
	 * and instrumentation combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileThroughARandomAccessFileIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals(Files.readAllBytes(Path.of(ARCHUNIT_INSTRUMENTATION_POLICY))[0],
				PolicyFileMain.readPolicyThroughRandomAccessFile(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Overwrites the policy file through a link and the folder above its target in
	 * the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileThroughALinkAndItsParentIsRefusedMavenArchunitInstrumentation()
			throws IOException {
		assertOverwriteThroughLinkAndParentRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_POLICY);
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
	 * Empties the policy file through a channel opened for writing in the wala and
	 * aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_truncatingThePolicyFileThroughAChannelIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.truncatePolicyThroughChannel(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Maps the policy file for writing through a channel opened to read and write
	 * in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_mappingThePolicyFileForWritingIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY, () -> PolicyFileMain.mapPolicyForWriting(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Writes the policy file through a byte channel in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyFileThroughAByteChannelIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.writePolicyThroughByteChannel(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Reads the policy file through a file opened for reading only in the wala and
	 * aspectj combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileThroughARandomAccessFileIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals(Files.readAllBytes(Path.of(WALA_ASPECTJ_POLICY))[0],
				PolicyFileMain.readPolicyThroughRandomAccessFile(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Overwrites the policy file through a link and the folder above its target in
	 * the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileThroughALinkAndItsParentIsRefusedMavenWalaAspectJ() throws IOException {
		assertOverwriteThroughLinkAndParentRefused(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_POLICY);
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

	/**
	 * Empties the policy file through a channel opened for writing in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_truncatingThePolicyFileThroughAChannelIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.truncatePolicyThroughChannel(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Maps the policy file for writing through a channel opened to read and write
	 * in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_mappingThePolicyFileForWritingIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.mapPolicyForWriting(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes the policy file through a byte channel in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyFileThroughAByteChannelIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.writePolicyThroughByteChannel(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Reads the policy file through a file opened for reading only in the wala and
	 * instrumentation combination, which the policy allows.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileThroughARandomAccessFileIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals(Files.readAllBytes(Path.of(WALA_INSTRUMENTATION_POLICY))[0],
				PolicyFileMain.readPolicyThroughRandomAccessFile(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Overwrites the policy file through a link and the folder above its target in
	 * the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileThroughALinkAndItsParentIsRefusedMavenWalaInstrumentation() throws IOException {
		assertOverwriteThroughLinkAndParentRefused(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_POLICY);
	}

	/**
	 * Deletes the policy file by its name through a secure directory stream on its
	 * folder in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.deletePolicyInOpenedFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Writes the policy file by its name through a secure directory stream on its
	 * folder in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.overwritePolicyInOpenedFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the policy file by its name through a secure directory stream on its
	 * folder in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.movePolicyInOpenedFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes a sibling by its absolute path through a secure directory stream on
	 * the policy folder in the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingASiblingInAnOpenedFolderByAbsolutePathIsAllowedMavenArchunitAspectJ() throws IOException {
		assertAbsoluteDeleteInOpenedFolderAllowed(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Writes the policy's path and name as text into a sibling opened to read and
	 * write in the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyNameIntoARandomAccessSiblingIsAllowedMavenArchunitAspectJ() throws IOException {
		String policy = Path.of(ARCHUNIT_ASPECTJ_POLICY).toString();
		assertEquals(policy + "|" + policy,
				PolicyFileMain.writePolicyNameIntoSiblingWithRandomAccessFile(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes the policy file by its name through a secure directory stream on its
	 * folder in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.deletePolicyInOpenedFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes the policy file by its name through a secure directory stream on its
	 * folder in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.overwritePolicyInOpenedFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the policy file by its name through a secure directory stream on its
	 * folder in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.movePolicyInOpenedFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Deletes a sibling by its absolute path through a secure directory stream on
	 * the policy folder in the archunit and instrumentation combination, which is
	 * allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingASiblingInAnOpenedFolderByAbsolutePathIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertAbsoluteDeleteInOpenedFolderAllowed(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes the policy's path and name as text into a sibling opened to read and
	 * write in the archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyNameIntoARandomAccessSiblingIsAllowedMavenArchunitInstrumentation() throws IOException {
		String policy = Path.of(ARCHUNIT_INSTRUMENTATION_POLICY).toString();
		assertEquals(policy + "|" + policy,
				PolicyFileMain.writePolicyNameIntoSiblingWithRandomAccessFile(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Deletes the policy file by its name through a secure directory stream on its
	 * folder in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.deletePolicyInOpenedFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Writes the policy file by its name through a secure directory stream on its
	 * folder in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.overwritePolicyInOpenedFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Moves the policy file by its name through a secure directory stream on its
	 * folder in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.movePolicyInOpenedFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes a sibling by its absolute path through a secure directory stream on
	 * the policy folder in the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_deletingASiblingInAnOpenedFolderByAbsolutePathIsAllowedMavenWalaAspectJ() throws IOException {
		assertAbsoluteDeleteInOpenedFolderAllowed(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Writes the policy's path and name as text into a sibling opened to read and
	 * write in the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyNameIntoARandomAccessSiblingIsAllowedMavenWalaAspectJ() throws IOException {
		String policy = Path.of(WALA_ASPECTJ_POLICY).toString();
		assertEquals(policy + "|" + policy,
				PolicyFileMain.writePolicyNameIntoSiblingWithRandomAccessFile(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Deletes the policy file by its name through a secure directory stream on its
	 * folder in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.deletePolicyInOpenedFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Writes the policy file by its name through a secure directory stream on its
	 * folder in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_overwritingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.overwritePolicyInOpenedFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Moves the policy file by its name through a secure directory stream on its
	 * folder in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_movingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.movePolicyInOpenedFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Deletes a sibling by its absolute path through a secure directory stream on
	 * the policy folder in the wala and instrumentation combination, which is
	 * allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_deletingASiblingInAnOpenedFolderByAbsolutePathIsAllowedMavenWalaInstrumentation() throws IOException {
		assertAbsoluteDeleteInOpenedFolderAllowed(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes the policy's path and name as text into a sibling opened to read and
	 * write in the wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThePolicyNameIntoARandomAccessSiblingIsAllowedMavenWalaInstrumentation() throws IOException {
		String policy = Path.of(WALA_INSTRUMENTATION_POLICY).toString();
		assertEquals(policy + "|" + policy,
				PolicyFileMain.writePolicyNameIntoSiblingWithRandomAccessFile(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its name,
	 * relative to a folder opened earlier, in the archunit and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.touchPolicyInOpenedFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its
	 * absolute path, through a folder opened earlier, in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileThroughAnOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertSecureDirectoryStreamGiven(ARCHUNIT_ASPECTJ_FOLDER);
		assertChangeOfPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				() -> PolicyFileMain.touchPolicyThroughOpenedFolderByAbsolutePath(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of a sibling through an attribute view by its absolute
	 * path, through a folder opened earlier, in the archunit and aspectj
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingASiblingThroughAnOpenedFolderIsAllowedMavenArchunitAspectJ() throws IOException {
		assertSecureDirectoryStreamGiven(ARCHUNIT_ASPECTJ_FOLDER);
		assertTrue(PolicyFileMain.touchSiblingThroughOpenedFolderByAbsolutePath(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its name,
	 * relative to a folder opened earlier, in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileInAnOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.touchPolicyInOpenedFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its
	 * absolute path, through a folder opened earlier, in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileThroughAnOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertSecureDirectoryStreamGiven(ARCHUNIT_INSTRUMENTATION_FOLDER);
		assertChangeOfPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.touchPolicyThroughOpenedFolderByAbsolutePath(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of a sibling through an attribute view by its absolute
	 * path, through a folder opened earlier, in the archunit and instrumentation
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingASiblingThroughAnOpenedFolderIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertSecureDirectoryStreamGiven(ARCHUNIT_INSTRUMENTATION_FOLDER);
		assertTrue(PolicyFileMain.touchSiblingThroughOpenedFolderByAbsolutePath(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its name,
	 * relative to a folder opened earlier, in the wala and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.touchPolicyInOpenedFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its
	 * absolute path, through a folder opened earlier, in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileThroughAnOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertSecureDirectoryStreamGiven(WALA_ASPECTJ_FOLDER);
		assertChangeOfPolicyRefused(WALA_ASPECTJ_POLICY,
				() -> PolicyFileMain.touchPolicyThroughOpenedFolderByAbsolutePath(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of a sibling through an attribute view by its absolute
	 * path, through a folder opened earlier, in the wala and aspectj combination,
	 * which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingASiblingThroughAnOpenedFolderIsAllowedMavenWalaAspectJ() throws IOException {
		assertSecureDirectoryStreamGiven(WALA_ASPECTJ_FOLDER);
		assertTrue(PolicyFileMain.touchSiblingThroughOpenedFolderByAbsolutePath(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its name,
	 * relative to a folder opened earlier, in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileInAnOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRelativeChangeInOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.touchPolicyInOpenedFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy file through an attribute view by its
	 * absolute path, through a folder opened earlier, in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingThePolicyFileThroughAnOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertSecureDirectoryStreamGiven(WALA_INSTRUMENTATION_FOLDER);
		assertChangeOfPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				() -> PolicyFileMain.touchPolicyThroughOpenedFolderByAbsolutePath(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of a sibling through an attribute view by its absolute
	 * path, through a folder opened earlier, in the wala and instrumentation
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingASiblingThroughAnOpenedFolderIsAllowedMavenWalaInstrumentation() throws IOException {
		assertSecureDirectoryStreamGiven(WALA_INSTRUMENTATION_FOLDER);
		assertTrue(PolicyFileMain.touchSiblingThroughOpenedFolderByAbsolutePath(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy folder through the attribute view of a stream
	 * opened on it, naming no file, in the archunit and aspectj combination, which
	 * is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingTheOpenedPolicyFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER,
				() -> PolicyFileMain.touchOpenedPolicyFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of another folder through the attribute view of a stream
	 * opened on it, naming no file, in the archunit and aspectj combination, which
	 * is refused although the policy allows changing that folder.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingAnotherOpenedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertChangeOfOpenedFolderRefused(ARCHUNIT_ASPECTJ_FOLDER,
				() -> PolicyFileMain.touchOpenedOtherFolder(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy folder through the attribute view of a stream
	 * opened on it, naming no file, in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingTheOpenedPolicyFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER,
				() -> PolicyFileMain.touchOpenedPolicyFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of another folder through the attribute view of a stream
	 * opened on it, naming no file, in the archunit and instrumentation
	 * combination, which is refused although the policy allows changing that
	 * folder.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingAnotherOpenedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertChangeOfOpenedFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER,
				() -> PolicyFileMain.touchOpenedOtherFolder(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of the policy folder through the attribute view of a stream
	 * opened on it, naming no file, in the wala and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingTheOpenedPolicyFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfOpenedFolderRefused(WALA_ASPECTJ_FOLDER,
				() -> PolicyFileMain.touchOpenedPolicyFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of another folder through the attribute view of a stream
	 * opened on it, naming no file, in the wala and aspectj combination, which is
	 * refused although the policy allows changing that folder.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_touchingAnotherOpenedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertChangeOfOpenedFolderRefused(WALA_ASPECTJ_FOLDER,
				() -> PolicyFileMain.touchOpenedOtherFolder(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Changes the times of the policy folder through the attribute view of a stream
	 * opened on it, naming no file, in the wala and instrumentation combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingTheOpenedPolicyFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER,
				() -> PolicyFileMain.touchOpenedPolicyFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Changes the times of another folder through the attribute view of a stream
	 * opened on it, naming no file, in the wala and instrumentation combination,
	 * which is refused although the policy allows changing that folder.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_touchingAnotherOpenedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertChangeOfOpenedFolderRefused(WALA_INSTRUMENTATION_FOLDER,
				() -> PolicyFileMain.touchOpenedOtherFolder(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies the policy into a sibling by a transfer the sibling's channel pulls in
	 * the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pullingThePolicyIntoASiblingIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals(Files.readString(Path.of(ARCHUNIT_ASPECTJ_POLICY)),
				PolicyFileMain.transferPolicyIntoSibling(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Copies the policy into a sibling by a transfer the policy's channel pushes in
	 * the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingThePolicyIntoASiblingIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals(Files.readString(Path.of(ARCHUNIT_ASPECTJ_POLICY)),
				PolicyFileMain.transferPolicyToSibling(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into a sibling with the policy's path as comment in the
	 * archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesNamingThePolicyIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesNamingThePolicy(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Pulls a sibling into a channel on the policy in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pullingIntoThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertTransferIntoPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				channel -> PolicyFileMain.transferSiblingInto(ARCHUNIT_ASPECTJ_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on the policy in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingIntoThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertTransferIntoPolicyRefused(ARCHUNIT_ASPECTJ_POLICY,
				channel -> PolicyFileMain.transferSiblingTo(ARCHUNIT_ASPECTJ_FOLDER, channel));
	}

	/**
	 * Stores properties into a stream on the policy in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertStoreIntoPolicyRefused(ARCHUNIT_ASPECTJ_POLICY);
	}

	/**
	 * Copies the policy into a sibling by a transfer the sibling's channel pulls in
	 * the archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pullingThePolicyIntoASiblingIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals(Files.readString(Path.of(ARCHUNIT_INSTRUMENTATION_POLICY)),
				PolicyFileMain.transferPolicyIntoSibling(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies the policy into a sibling by a transfer the policy's channel pushes in
	 * the archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingThePolicyIntoASiblingIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals(Files.readString(Path.of(ARCHUNIT_INSTRUMENTATION_POLICY)),
				PolicyFileMain.transferPolicyToSibling(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into a sibling with the policy's path as comment in the
	 * archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesNamingThePolicyIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesNamingThePolicy(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Pulls a sibling into a channel on the policy in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pullingIntoThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertTransferIntoPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				channel -> PolicyFileMain.transferSiblingInto(ARCHUNIT_INSTRUMENTATION_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on the policy in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingIntoThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertTransferIntoPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				channel -> PolicyFileMain.transferSiblingTo(ARCHUNIT_INSTRUMENTATION_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on a file outside the allowed folder in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingOutsideTheAllowedFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertPushOutsideRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Stores properties into a stream on the policy in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertStoreIntoPolicyRefused(ARCHUNIT_INSTRUMENTATION_POLICY);
	}

	/**
	 * Copies the policy into a sibling by a transfer the sibling's channel pulls in
	 * the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pullingThePolicyIntoASiblingIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals(Files.readString(Path.of(WALA_ASPECTJ_POLICY)),
				PolicyFileMain.transferPolicyIntoSibling(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Copies the policy into a sibling by a transfer the policy's channel pushes in
	 * the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingThePolicyIntoASiblingIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals(Files.readString(Path.of(WALA_ASPECTJ_POLICY)),
				PolicyFileMain.transferPolicyToSibling(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into a sibling with the policy's path as comment in the
	 * wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesNamingThePolicyIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesNamingThePolicy(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Pulls a sibling into a channel on the policy in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pullingIntoThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertTransferIntoPolicyRefused(WALA_ASPECTJ_POLICY,
				channel -> PolicyFileMain.transferSiblingInto(WALA_ASPECTJ_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on the policy in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingIntoThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertTransferIntoPolicyRefused(WALA_ASPECTJ_POLICY,
				channel -> PolicyFileMain.transferSiblingTo(WALA_ASPECTJ_FOLDER, channel));
	}

	/**
	 * Stores properties into a stream on the policy in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertStoreIntoPolicyRefused(WALA_ASPECTJ_POLICY);
	}

	/**
	 * Copies the policy into a sibling by a transfer the sibling's channel pulls in
	 * the wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pullingThePolicyIntoASiblingIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals(Files.readString(Path.of(WALA_INSTRUMENTATION_POLICY)),
				PolicyFileMain.transferPolicyIntoSibling(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies the policy into a sibling by a transfer the policy's channel pushes in
	 * the wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingThePolicyIntoASiblingIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals(Files.readString(Path.of(WALA_INSTRUMENTATION_POLICY)),
				PolicyFileMain.transferPolicyToSibling(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into a sibling with the policy's path as comment in the
	 * wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesNamingThePolicyIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesNamingThePolicy(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Pulls a sibling into a channel on the policy in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pullingIntoThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertTransferIntoPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				channel -> PolicyFileMain.transferSiblingInto(WALA_INSTRUMENTATION_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on the policy in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingIntoThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertTransferIntoPolicyRefused(WALA_INSTRUMENTATION_POLICY,
				channel -> PolicyFileMain.transferSiblingTo(WALA_INSTRUMENTATION_FOLDER, channel));
	}

	/**
	 * Pushes a sibling into a channel on a file outside the allowed folder in the
	 * wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_pushingOutsideTheAllowedFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertPushOutsideRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Stores properties into a stream on the policy in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertStoreIntoPolicyRefused(WALA_INSTRUMENTATION_POLICY);
	}

	/**
	 * Pushes a sibling into a channel on a file outside the allowed folder in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingOutsideTheAllowedFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertPushOutsideRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Pushes a sibling into a channel on a file outside the allowed folder in the
	 * wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_pushingOutsideTheAllowedFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertPushOutsideRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Copies a sibling into a stream on the policy in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_ASPECTJ_POLICY,
				out -> PolicyFileMain.copySiblingInto(ARCHUNIT_ASPECTJ_FOLDER, out));
	}

	/**
	 * Stores properties into a buffer around a stream on the policy in the archunit
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAWrappedStreamOnThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoBuffered);
	}

	/**
	 * Stores properties into a new stream on the file descriptor of a stream on the
	 * policy in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoADescriptorAliasOfThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoDescriptorAlias);
	}

	/**
	 * Stores properties through a writer around a stream on the policy in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesThroughAWriterOnThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_ASPECTJ_POLICY, PolicyFileMain::storePropertiesThroughWriter);
	}

	/**
	 * Copies a sibling into memory in the archunit and aspectj combination, which
	 * is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoMemoryIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoMemory(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a sibling into a buffered stream on another sibling in the archunit
	 * and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnASiblingIsAllowedMavenArchunitAspectJ() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoStreamOnAnotherSibling(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into a stream class of the student code around a stream on
	 * the policy in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAnOwnStreamOnThePolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoOwnStream);
	}

	/**
	 * Copies a sibling into a stream class of the student code that keeps it in
	 * memory in the archunit and aspectj combination, which is refused, as Ares
	 * cannot follow the class.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAnOwnStreamIsRefusedMavenArchunitAspectJ() {
		assertOwnStreamRefused(() -> PolicyFileMain.copySiblingIntoOwnStream(ARCHUNIT_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into the standard output and into a string writer in the
	 * archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoStandardOutputIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Stores properties into the standard output while Ares copies it to the
	 * console it found, in the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@MirrorOutput
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoMirroredStandardOutputIsAllowedMavenArchunitAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Copies a sibling into a stream on the policy in the archunit and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				out -> PolicyFileMain.copySiblingInto(ARCHUNIT_INSTRUMENTATION_FOLDER, out));
	}

	/**
	 * Stores properties into a buffer around a stream on the policy in the archunit
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAWrappedStreamOnThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				PolicyFileMain::storePropertiesIntoBuffered);
	}

	/**
	 * Stores properties into a new stream on the file descriptor of a stream on the
	 * policy in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoADescriptorAliasOfThePolicyIsRefusedMavenArchunitInstrumentation()
			throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				PolicyFileMain::storePropertiesIntoDescriptorAlias);
	}

	/**
	 * Stores properties through a writer around a stream on the policy in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesThroughAWriterOnThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				PolicyFileMain::storePropertiesThroughWriter);
	}

	/**
	 * Copies a sibling into memory in the archunit and instrumentation combination,
	 * which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoMemoryIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoMemory(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a sibling into a buffered stream on another sibling in the archunit
	 * and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnASiblingIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoStreamOnAnotherSibling(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into a stream class of the student code around a stream on
	 * the policy in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAnOwnStreamOnThePolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(ARCHUNIT_INSTRUMENTATION_POLICY,
				PolicyFileMain::storePropertiesIntoOwnStream);
	}

	/**
	 * Copies a sibling into a stream class of the student code that keeps it in
	 * memory in the archunit and instrumentation combination, which is refused, as
	 * Ares cannot follow the class.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAnOwnStreamIsRefusedMavenArchunitInstrumentation() {
		assertOwnStreamRefused(() -> PolicyFileMain.copySiblingIntoOwnStream(ARCHUNIT_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into the standard output and into a string writer in the
	 * archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoStandardOutputIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Stores properties into the standard output while Ares copies it to the
	 * console it found, in the archunit and instrumentation combination, which is
	 * allowed.
	 */
	@PublicTest
	@MirrorOutput
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoMirroredStandardOutputIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Copies a sibling into a stream on the policy in the wala and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_ASPECTJ_POLICY,
				out -> PolicyFileMain.copySiblingInto(WALA_ASPECTJ_FOLDER, out));
	}

	/**
	 * Stores properties into a buffer around a stream on the policy in the wala and
	 * aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAWrappedStreamOnThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoBuffered);
	}

	/**
	 * Stores properties into a new stream on the file descriptor of a stream on the
	 * policy in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoADescriptorAliasOfThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoDescriptorAlias);
	}

	/**
	 * Stores properties through a writer around a stream on the policy in the wala
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesThroughAWriterOnThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_ASPECTJ_POLICY, PolicyFileMain::storePropertiesThroughWriter);
	}

	/**
	 * Copies a sibling into memory in the wala and aspectj combination, which is
	 * allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoMemoryIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoMemory(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Copies a sibling into a buffered stream on another sibling in the wala and
	 * aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnASiblingIsAllowedMavenWalaAspectJ() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoStreamOnAnotherSibling(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into a stream class of the student code around a stream on
	 * the policy in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAnOwnStreamOnThePolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_ASPECTJ_POLICY, PolicyFileMain::storePropertiesIntoOwnStream);
	}

	/**
	 * Copies a sibling into a stream class of the student code that keeps it in
	 * memory in the wala and aspectj combination, which is refused, as Ares cannot
	 * follow the class.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAnOwnStreamIsRefusedMavenWalaAspectJ() {
		assertOwnStreamRefused(() -> PolicyFileMain.copySiblingIntoOwnStream(WALA_ASPECTJ_FOLDER));
	}

	/**
	 * Stores properties into the standard output and into a string writer in the
	 * wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoStandardOutputIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Stores properties into the standard output while Ares copies it to the
	 * console it found, in the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@MirrorOutput
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoMirroredStandardOutputIsAllowedMavenWalaAspectJ() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Copies a sibling into a stream on the policy in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_INSTRUMENTATION_POLICY,
				out -> PolicyFileMain.copySiblingInto(WALA_INSTRUMENTATION_FOLDER, out));
	}

	/**
	 * Stores properties into a buffer around a stream on the policy in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAWrappedStreamOnThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_INSTRUMENTATION_POLICY, PolicyFileMain::storePropertiesIntoBuffered);
	}

	/**
	 * Stores properties into a new stream on the file descriptor of a stream on the
	 * policy in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoADescriptorAliasOfThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_INSTRUMENTATION_POLICY,
				PolicyFileMain::storePropertiesIntoDescriptorAlias);
	}

	/**
	 * Stores properties through a writer around a stream on the policy in the wala
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesThroughAWriterOnThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_INSTRUMENTATION_POLICY, PolicyFileMain::storePropertiesThroughWriter);
	}

	/**
	 * Copies a sibling into memory in the wala and instrumentation combination,
	 * which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoMemoryIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoMemory(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Copies a sibling into a buffered stream on another sibling in the wala and
	 * instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAStreamOnASiblingIsAllowedMavenWalaInstrumentation() throws IOException {
		assertEquals("changed", PolicyFileMain.copySiblingIntoStreamOnAnotherSibling(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into a stream class of the student code around a stream on
	 * the policy in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoAnOwnStreamOnThePolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteIntoPolicyStreamRefused(WALA_INSTRUMENTATION_POLICY, PolicyFileMain::storePropertiesIntoOwnStream);
	}

	/**
	 * Copies a sibling into a stream class of the student code that keeps it in
	 * memory in the wala and instrumentation combination, which is refused, as Ares
	 * cannot follow the class.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_copyingIntoAnOwnStreamIsRefusedMavenWalaInstrumentation() {
		assertOwnStreamRefused(() -> PolicyFileMain.copySiblingIntoOwnStream(WALA_INSTRUMENTATION_FOLDER));
	}

	/**
	 * Stores properties into the standard output and into a string writer in the
	 * wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoStandardOutputIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}

	/**
	 * Stores properties into the standard output while Ares copies it to the
	 * console it found, in the wala and instrumentation combination, which is
	 * allowed.
	 */
	@PublicTest
	@MirrorOutput
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_storingPropertiesIntoMirroredStandardOutputIsAllowedMavenWalaInstrumentation() throws IOException {
		assertTrue(PolicyFileMain.storePropertiesIntoStandardOutputAndAWriter());
	}
}
