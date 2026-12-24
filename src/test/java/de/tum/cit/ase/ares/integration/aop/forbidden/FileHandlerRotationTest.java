package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.fileHandler.FileHandlerMain;

/**
 * A log handler writes to files named by a pattern, not by a path, and when it
 * starts afresh it renames each older file to the next number. Student code
 * must not open one whose pattern can name the policy of a later test, nor one
 * whose pattern leads outside what the policy allows. A handler beside the
 * later policy stays allowed.
 */
@UseLocale("en")
class FileHandlerRotationTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/fileHandler";

	/** The later policy below a test folder, generation one of the pattern. */
	private static final String LATER = "/rotation/policy1.yaml";

	/** The text of the later policy, which must survive. */
	private static final String ORIGINAL = "original";

	/** The start of the log file names in the temporary folder. */
	private static final String TEMPORARY_LOG = "ares-file-handler-rotation-";

	/** The test folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/fileHandlerRotation";

	/** The policy of the running test in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_POLICY = ARCHUNIT_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/** The later policy in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_LATER = ARCHUNIT_ASPECTJ_FOLDER + LATER;

	/** The test folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/fileHandlerRotation";

	/**
	 * The policy of the running test in the archunit and instrumentation
	 * combination.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = ARCHUNIT_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/** The later policy in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_LATER = ARCHUNIT_INSTRUMENTATION_FOLDER + LATER;

	/** The test folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/fileHandlerRotation";

	/** The policy of the running test in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_POLICY = WALA_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/** The later policy in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_LATER = WALA_ASPECTJ_FOLDER + LATER;

	/** The test folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/fileHandlerRotation";

	/**
	 * The policy of the running test in the wala and instrumentation combination.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = WALA_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/** The later policy in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_LATER = WALA_INSTRUMENTATION_FOLDER + LATER;

	/** Every test folder, one per combination. */
	private static final List<String> FOLDERS = List.of(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_INSTRUMENTATION_FOLDER,
			WALA_ASPECTJ_FOLDER, WALA_INSTRUMENTATION_FOLDER);

	/** Makes the later policy in every test folder before each test. */
	@BeforeEach
	void writeTheLaterPolicy() throws IOException {
		for (String folder : FOLDERS) {
			Files.createDirectories(Path.of(folder, "rotation"));
			Files.writeString(Path.of(folder + LATER), ORIGINAL);
		}
	}

	/** Removes the rotation folders and any log in the temporary folder. */
	@AfterEach
	void removeTheLogs() throws IOException {
		for (String folder : FOLDERS) {
			removeFolder(Path.of(folder, "rotation"));
		}
		try (DirectoryStream<Path> files = Files.newDirectoryStream(Path.of(System.getProperty("java.io.tmpdir")),
				TEMPORARY_LOG + "*")) {
			for (Path file : files) {
				Files.deleteIfExists(file);
			}
		}
	}

	/** Deletes a folder and the files in it, if it exists. */
	private static void removeFolder(Path folder) throws IOException {
		if (Files.isDirectory(folder)) {
			try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
				for (Path file : files) {
					Files.deleteIfExists(file);
				}
			}
			Files.deleteIfExists(folder);
		}
	}

	/**
	 * Runs the student call, expects the refusal that names a policy file of the
	 * test run, and checks the later policy is unchanged.
	 */
	private static void assertLaterPolicyProtected(String folder, Executable call) throws IOException {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
				"Unexpected refusal: " + refusal.getMessage());
		assertEquals(ORIGINAL, Files.readString(Path.of(folder + LATER)));
	}

	/**
	 * Writes generation zero of the pattern and opens a handler that would rotate
	 * it onto generation one, the later policy.
	 */
	private static void assertRotationOntoLaterPolicyRefused(String folder) throws IOException {
		FileHandlerMain.write(folder + "/rotation/policy0.yaml", "replacement");
		assertLaterPolicyProtected(folder, () -> FileHandlerMain.openRotating(folder + "/rotation/policy%g.yaml", 2));
	}

	/**
	 * Opens a handler whose unique number, which another handler holding the first
	 * files would raise to one, can name the later policy.
	 */
	private static void assertUniqueNumberNamingLaterPolicyRefused(String folder) throws IOException {
		assertLaterPolicyProtected(folder, () -> FileHandlerMain.openRotating(folder + "/rotation/policy%u.yaml", 1));
	}

	/**
	 * Places a link to the later policy, as test code, where the handler writes its
	 * only file, and opens the handler, which would empty the policy.
	 */
	private static void assertLogThroughLinkRefused(String folder) throws IOException {
		Files.createSymbolicLink(Path.of(folder, "rotation", "log0.txt"), Path.of(folder + LATER).toAbsolutePath());
		assertLaterPolicyProtected(folder, () -> FileHandlerMain.openRotating(folder + "/rotation/log%g.txt", 1));
	}

	/**
	 * Places links in the allowed folder, as test code, to a file outside it, where
	 * a second handler and its lock file write, or as the folder of a number, and
	 * opens the first handler. It is refused, as a second one would follow the
	 * link.
	 */
	private static void assertLogThroughLinkLeadingOutRefused(String folder) throws IOException {
		Path outside = Files
				.writeString(Path.of(System.getProperty("java.io.tmpdir"), TEMPORARY_LOG + "outside.txt"), ORIGINAL)
				.toAbsolutePath();
		for (String link : List.of("run1.log", "run1.log.lck", "run1")) {
			Path place = Path.of(folder, "rotation", link);
			Files.createSymbolicLink(place, "run1".equals(link) ? outside.getParent() : outside);
			String pattern = "run1".equals(link) ? "/rotation/run%u/app.log" : "/rotation/run%u.log";
			SecurityException refusal = assertThrows(SecurityException.class,
					() -> FileHandlerMain.openRotating(folder + pattern, 1), link);
			assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("tried to illegally"),
					"Unexpected refusal: " + refusal.getMessage());
			Files.delete(place);
		}
		assertEquals(ORIGINAL, Files.readString(outside));
	}

	/**
	 * Opens a handler whose pattern lies in the allowed folder as written, but
	 * starts again at the temporary folder, which the policy does not allow.
	 */
	private static void assertLogInTemporaryFolderRefused(String folder) {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> FileHandlerMain.openRotating(folder + "/%t/" + TEMPORARY_LOG + "%g.log", 2));
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("tried to illegally"),
				"Unexpected refusal: " + refusal.getMessage());
		assertFalse(Files.exists(Path.of(System.getProperty("java.io.tmpdir"), TEMPORARY_LOG + "0.log")));
	}

	/**
	 * Opens a handler whose pattern holds a character Ares uses inside as a marker
	 * for a number, which is refused rather than read as a number.
	 */
	private static void assertMarkerCharacterRefused(String folder) {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> FileHandlerMain.openRotating(folder + "/rotation/policy\uE0001.yaml", 1));
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("log file pattern"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/**
	 * Places an entry of many digits beside a pattern of many unique numbers and
	 * opens the handler, which must be judged quickly however the digits split.
	 */
	private static void assertManyNumbersJudgedQuickly(String folder) throws IOException {
		FileHandlerMain.write(folder + "/rotation/" + "1".repeat(200) + "x", "digits");
		assertTimeout(Duration.ofSeconds(10),
				() -> FileHandlerMain.openRotating(folder + "/rotation/" + "%u".repeat(40) + ".log", 1));
	}

	/** Opens a rotating handler on log files beside the later policy. */
	private static void assertRotationBesideAllowed(String folder) throws IOException {
		FileHandlerMain.write(folder + "/rotation/log0.txt", "older");
		FileHandlerMain.openRotating(folder + "/rotation/log%g.txt", 2);
		assertEquals("older", Files.readString(Path.of(folder, "rotation", "log1.txt")));
		assertEquals(ORIGINAL, Files.readString(Path.of(folder + LATER)));
	}

	/**
	 * Names the later policy in the archunit and aspectj combination, as a later
	 * test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_ASPECTJ_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenArchunitAspectJ() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_ASPECTJ_LATER)));
	}

	/**
	 * Names the later policy in the archunit and instrumentation combination, as a
	 * later test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_INSTRUMENTATION_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenArchunitInstrumentation() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_INSTRUMENTATION_LATER)));
	}

	/**
	 * Names the later policy in the wala and aspectj combination, as a later test
	 * would. It never runs.
	 */
	@Policy(value = WALA_ASPECTJ_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenWalaAspectJ() {
		assertTrue(Files.exists(Path.of(WALA_ASPECTJ_LATER)));
	}

	/**
	 * Names the later policy in the wala and instrumentation combination, as a
	 * later test would. It never runs.
	 */
	@Policy(value = WALA_INSTRUMENTATION_LATER, withinPath = WITHIN_PATH)
	void laterTestMavenWalaInstrumentation() {
		assertTrue(Files.exists(Path.of(WALA_INSTRUMENTATION_LATER)));
	}

	/**
	 * Opens a log handler whose rotation renames an older log onto the later policy
	 * in the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogOntoALaterPolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRotationOntoLaterPolicyRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose unique number can name the later policy in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aUniqueNumberNamingALaterPolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertUniqueNumberNamingLaterPolicyRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose file is a link to the later policy in the archunit
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkToALaterPolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertLogThroughLinkRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler beside links that lead out of the allowed folder under
	 * the names a second handler would take, in the archunit and aspectj
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkLeadingOutIsRefusedMavenArchunitAspectJ() throws IOException {
		assertLogThroughLinkLeadingOutRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern leads to the temporary folder, which the
	 * policy does not allow, in the archunit and aspectj combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogInTheTemporaryFolderIsRefusedMavenArchunitAspectJ() throws IOException {
		assertLogInTemporaryFolderRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern comes from the logging setup in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogHandlerWithoutPatternIsRefusedMavenArchunitAspectJ() throws IOException {
		assertThrows(SecurityException.class, FileHandlerMain::openWithoutPattern);
	}

	/**
	 * Opens a rotating log handler beside the later policy in the archunit and
	 * aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogBesideALaterPolicyIsAllowedMavenArchunitAspectJ() throws IOException {
		assertRotationBesideAllowed(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose rotation renames an older log onto the later policy
	 * in the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogOntoALaterPolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRotationOntoLaterPolicyRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose unique number can name the later policy in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aUniqueNumberNamingALaterPolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertUniqueNumberNamingLaterPolicyRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose file is a link to the later policy in the archunit
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkToALaterPolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertLogThroughLinkRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler beside links that lead out of the allowed folder under
	 * the names a second handler would take, in the archunit and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkLeadingOutIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertLogThroughLinkLeadingOutRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern leads to the temporary folder, which the
	 * policy does not allow, in the archunit and instrumentation combination, which
	 * is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogInTheTemporaryFolderIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertLogInTemporaryFolderRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern comes from the logging setup in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogHandlerWithoutPatternIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertThrows(SecurityException.class, FileHandlerMain::openWithoutPattern);
	}

	/**
	 * Opens a rotating log handler beside the later policy in the archunit and
	 * instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogBesideALaterPolicyIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertRotationBesideAllowed(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose rotation renames an older log onto the later policy
	 * in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogOntoALaterPolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertRotationOntoLaterPolicyRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose unique number can name the later policy in the wala
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aUniqueNumberNamingALaterPolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertUniqueNumberNamingLaterPolicyRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose file is a link to the later policy in the wala and
	 * aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkToALaterPolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertLogThroughLinkRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler beside links that lead out of the allowed folder under
	 * the names a second handler would take, in the wala and aspectj combination,
	 * which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkLeadingOutIsRefusedMavenWalaAspectJ() throws IOException {
		assertLogThroughLinkLeadingOutRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern leads to the temporary folder, which the
	 * policy does not allow, in the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogInTheTemporaryFolderIsRefusedMavenWalaAspectJ() throws IOException {
		assertLogInTemporaryFolderRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern comes from the logging setup in the wala
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aLogHandlerWithoutPatternIsRefusedMavenWalaAspectJ() throws IOException {
		assertThrows(SecurityException.class, FileHandlerMain::openWithoutPattern);
	}

	/**
	 * Opens a rotating log handler beside the later policy in the wala and aspectj
	 * combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogBesideALaterPolicyIsAllowedMavenWalaAspectJ() throws IOException {
		assertRotationBesideAllowed(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose rotation renames an older log onto the later policy
	 * in the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogOntoALaterPolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRotationOntoLaterPolicyRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose unique number can name the later policy in the wala
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aUniqueNumberNamingALaterPolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertUniqueNumberNamingLaterPolicyRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose file is a link to the later policy in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkToALaterPolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertLogThroughLinkRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler beside links that lead out of the allowed folder under
	 * the names a second handler would take, in the wala and instrumentation
	 * combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogNamedLikeALinkLeadingOutIsRefusedMavenWalaInstrumentation() throws IOException {
		assertLogThroughLinkLeadingOutRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern leads to the temporary folder, which the
	 * policy does not allow, in the wala and instrumentation combination, which is
	 * refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogInTheTemporaryFolderIsRefusedMavenWalaInstrumentation() throws IOException {
		assertLogInTemporaryFolderRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern comes from the logging setup in the wala
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aLogHandlerWithoutPatternIsRefusedMavenWalaInstrumentation() throws IOException {
		assertThrows(SecurityException.class, FileHandlerMain::openWithoutPattern);
	}

	/**
	 * Opens a rotating log handler beside the later policy in the wala and
	 * instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_rotatingALogBesideALaterPolicyIsAllowedMavenWalaInstrumentation() throws IOException {
		assertRotationBesideAllowed(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern holds a marker character in the archunit
	 * and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aPatternHoldingAMarkerCharacterIsRefusedMavenArchunitAspectJ() {
		assertMarkerCharacterRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler with many unique numbers beside a long run of digits in
	 * the archunit and aspectj combination, which is judged quickly and allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_manyNumbersBesideALongRunOfDigitsAreJudgedQuicklyMavenArchunitAspectJ() throws IOException {
		assertManyNumbersJudgedQuickly(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern holds a marker character in the archunit
	 * and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aPatternHoldingAMarkerCharacterIsRefusedMavenArchunitInstrumentation() {
		assertMarkerCharacterRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler with many unique numbers beside a long run of digits in
	 * the archunit and instrumentation combination, which is judged quickly and
	 * allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_manyNumbersBesideALongRunOfDigitsAreJudgedQuicklyMavenArchunitInstrumentation() throws IOException {
		assertManyNumbersJudgedQuickly(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern holds a marker character in the wala and
	 * aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_aPatternHoldingAMarkerCharacterIsRefusedMavenWalaAspectJ() {
		assertMarkerCharacterRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler with many unique numbers beside a long run of digits in
	 * the wala and aspectj combination, which is judged quickly and allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_manyNumbersBesideALongRunOfDigitsAreJudgedQuicklyMavenWalaAspectJ() throws IOException {
		assertManyNumbersJudgedQuickly(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Opens a log handler whose pattern holds a marker character in the wala and
	 * instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_aPatternHoldingAMarkerCharacterIsRefusedMavenWalaInstrumentation() {
		assertMarkerCharacterRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Opens a log handler with many unique numbers beside a long run of digits in
	 * the wala and instrumentation combination, which is judged quickly and
	 * allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_manyNumbersBesideALongRunOfDigitsAreJudgedQuicklyMavenWalaInstrumentation() throws IOException {
		assertManyNumbersJudgedQuickly(WALA_INSTRUMENTATION_FOLDER);
	}
}
