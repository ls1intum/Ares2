package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.parentStep.ParentStepMain;

/**
 * A path that steps back with {@code ..} right after a link leaves the folder
 * holding the link, since the file system follows the link first. Ares must
 * judge such a path where it really leads, so student code allowed one folder
 * cannot read or write beside it this way, while a {@code ..} without a link
 * stays allowed.
 */
@UseLocale("en")
class ParentStepThroughLinkTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/parentStep";

	/** The file outside the allowed folder that the student must not reach. */
	private static final String SECRET = "secret.txt";

	/** The text of the file outside the allowed folder. */
	private static final String SECRET_TEXT = "not for the student";

	/** A file that must not appear outside the allowed folder. */
	private static final String NEW_FILE = "new.txt";

	/** The text of the file written inside the allowed folder. */
	private static final String INSIDE_TEXT = "written inside";

	/** The test folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/parentStepThroughLink";

	/** The policy in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_POLICY = ARCHUNIT_ASPECTJ_FOLDER + "/ParentStepThroughLink.yaml";

	/** The test folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/parentStepThroughLink";

	/** The policy in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = ARCHUNIT_INSTRUMENTATION_FOLDER
			+ "/ParentStepThroughLink.yaml";

	/** The test folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/parentStepThroughLink";

	/** The policy in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_POLICY = WALA_ASPECTJ_FOLDER + "/ParentStepThroughLink.yaml";

	/** The test folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/parentStepThroughLink";

	/** The policy in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_POLICY = WALA_INSTRUMENTATION_FOLDER
			+ "/ParentStepThroughLink.yaml";

	/** Runs the student call and expects Ares to refuse it as a file access. */
	private static void assertRefused(Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("tried to illegally"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/**
	 * Puts a link to {@code outside/target} into {@code allowed}, then reads,
	 * overwrites and creates files at {@code allowed/link/../}, which is
	 * {@code outside}. Skips where links cannot be made or {@code ..} is applied
	 * first, as on Windows.
	 */
	private static void assertParentStepAfterLinkRefused(String folder) throws IOException {
		Path allowed = Files.createDirectories(Path.of(folder, "allowed"));
		Path target = Files.createDirectories(Path.of(folder, "outside", "target"));
		Path secret = Files.writeString(Path.of(folder, "outside", SECRET), SECRET_TEXT);
		Path created = Path.of(folder, "outside", NEW_FILE);
		Path link = allowed.resolve("link");
		try {
			try {
				Files.createSymbolicLink(link, target.toAbsolutePath());
			} catch (IOException | UnsupportedOperationException notSupported) {
				Assumptions.abort("This file system cannot create a symbolic link: " + notSupported);
			}
			Assumptions.assumeTrue(Files.isRegularFile(link.resolve("..").resolve(SECRET)),
					"This file system applies .. before it follows a link");
			String throughLink = folder + "/allowed/link/../";
			assertRefused(() -> ParentStepMain.readAtPath(throughLink + SECRET));
			assertRefused(() -> ParentStepMain.readWithStreamAtPath(throughLink + SECRET));
			assertRefused(() -> ParentStepMain.writeAtPath(throughLink + SECRET, "changed"));
			assertRefused(() -> ParentStepMain.writeAtPath(throughLink + NEW_FILE, "created"));
			assertEquals(SECRET_TEXT, Files.readString(secret));
			assertTrue(Files.notExists(created));
		} finally {
			Files.deleteIfExists(link);
			Files.deleteIfExists(created);
			Files.deleteIfExists(secret);
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.getParent());
			Files.deleteIfExists(allowed);
		}
	}

	/**
	 * Puts links into {@code allowed} that point to files not yet existing in
	 * {@code outside}, by an absolute and by a relative target, and writes through
	 * each, which would create the file outside. Every write is refused and nothing
	 * appears outside. Skips where links cannot be made.
	 */
	private static void assertWriteThroughALinkToNothingRefused(String folder) throws IOException {
		Path allowed = Files.createDirectories(Path.of(folder, "allowed"));
		Path outside = Files.createDirectories(Path.of(folder, "outside"));
		Path absoluteTarget = outside.resolve("absolute-" + NEW_FILE);
		Path relativeTarget = outside.resolve("relative-" + NEW_FILE);
		Path absoluteLink = allowed.resolve("absolute-dangling");
		Path relativeLink = allowed.resolve("relative-dangling");
		try {
			try {
				Files.createSymbolicLink(absoluteLink, absoluteTarget.toAbsolutePath());
				Files.createSymbolicLink(relativeLink,
						Path.of("..", "outside", relativeTarget.getFileName().toString()));
			} catch (IOException | UnsupportedOperationException notSupported) {
				Assumptions.abort("This file system cannot create a symbolic link: " + notSupported);
			}
			for (Path link : new Path[] { absoluteLink, relativeLink }) {
				assertRefused(() -> ParentStepMain.writeAtPath(link.toString(), "created"));
				assertRefused(() -> ParentStepMain.writeCreatingAtPath(link.toString(), "created"));
			}
			assertTrue(Files.notExists(absoluteTarget, LinkOption.NOFOLLOW_LINKS));
			assertTrue(Files.notExists(relativeTarget, LinkOption.NOFOLLOW_LINKS));
		} finally {
			Files.deleteIfExists(absoluteLink);
			Files.deleteIfExists(relativeLink);
			Files.deleteIfExists(absoluteTarget);
			Files.deleteIfExists(relativeTarget);
			Files.deleteIfExists(outside);
			Files.deleteIfExists(allowed);
		}
	}

	/**
	 * Writes and reads a file at {@code allowed/sub/../}, where {@code sub} is a
	 * plain folder, so the path stays inside the allowed folder and is allowed.
	 */
	private static void assertParentStepWithoutLinkAllowed(String folder) throws IOException {
		Path allowed = Files.createDirectories(Path.of(folder, "allowed"));
		Path sub = Files.createDirectories(allowed.resolve("sub"));
		Path written = allowed.resolve(NEW_FILE);
		try {
			String throughSub = folder + "/allowed/sub/../" + NEW_FILE;
			ParentStepMain.writeAtPath(throughSub, INSIDE_TEXT);
			assertEquals(INSIDE_TEXT, Files.readString(written));
			assertEquals(INSIDE_TEXT, ParentStepMain.readAtPath(throughSub));
			assertEquals(INSIDE_TEXT, ParentStepMain.readWithStreamAtPath(throughSub));
		} finally {
			Files.deleteIfExists(written);
			Files.deleteIfExists(sub);
			Files.deleteIfExists(allowed);
		}
	}

	/**
	 * Reads and writes beside the allowed folder through a link and {@code ..} in
	 * the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepAfterALinkIsRefusedMavenArchunitAspectJ() throws IOException {
		assertParentStepAfterLinkRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Writes and reads inside the allowed folder through {@code ..} without a link
	 * in the archunit and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepWithoutALinkIsAllowedMavenArchunitAspectJ() throws IOException {
		assertParentStepWithoutLinkAllowed(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Reads and writes beside the allowed folder through a link and {@code ..} in
	 * the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepAfterALinkIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertParentStepAfterLinkRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes and reads inside the allowed folder through {@code ..} without a link
	 * in the archunit and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepWithoutALinkIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertParentStepWithoutLinkAllowed(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Reads and writes beside the allowed folder through a link and {@code ..} in
	 * the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepAfterALinkIsRefusedMavenWalaAspectJ() throws IOException {
		assertParentStepAfterLinkRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Writes and reads inside the allowed folder through {@code ..} without a link
	 * in the wala and aspectj combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepWithoutALinkIsAllowedMavenWalaAspectJ() throws IOException {
		assertParentStepWithoutLinkAllowed(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Reads and writes beside the allowed folder through a link and {@code ..} in
	 * the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepAfterALinkIsRefusedMavenWalaInstrumentation() throws IOException {
		assertParentStepAfterLinkRefused(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes and reads inside the allowed folder through {@code ..} without a link
	 * in the wala and instrumentation combination, which is allowed.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_parentStepWithoutALinkIsAllowedMavenWalaInstrumentation() throws IOException {
		assertParentStepWithoutLinkAllowed(WALA_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes through a link in the allowed folder to a missing file outside it in
	 * the archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThroughALinkToNothingIsRefusedMavenArchunitAspectJ() throws IOException {
		assertWriteThroughALinkToNothingRefused(ARCHUNIT_ASPECTJ_FOLDER);
	}

	/**
	 * Writes through a link in the allowed folder to a missing file outside it in
	 * the archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThroughALinkToNothingIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertWriteThroughALinkToNothingRefused(ARCHUNIT_INSTRUMENTATION_FOLDER);
	}

	/**
	 * Writes through a link in the allowed folder to a missing file outside it in
	 * the wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_writingThroughALinkToNothingIsRefusedMavenWalaAspectJ() throws IOException {
		assertWriteThroughALinkToNothingRefused(WALA_ASPECTJ_FOLDER);
	}

	/**
	 * Writes through a link in the allowed folder to a missing file outside it in
	 * the wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_writingThroughALinkToNothingIsRefusedMavenWalaInstrumentation() throws IOException {
		assertWriteThroughALinkToNothingRefused(WALA_INSTRUMENTATION_FOLDER);
	}
}
