package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserDefinedFileAttributeView;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.unreadableName.UnreadableNameMain;

/**
 * A name Java cannot turn into a path must not pass as naming no file, since
 * the system may still open one under it. On Windows the test uses
 * {@code file::$DATA}, which opens the file itself, elsewhere a name with a NUL
 * character. The policy lists one folder, so such a name is refused, while the
 * plain names in that folder keep working.
 */
@UseLocale("en")
class FileSystemUnreadableNameTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/unreadableName";

	/** The folder the policy lists for every action. */
	private static final Path LISTED = Path.of("target", "ares-unreadable-name", "listed");

	/** A file outside that folder. */
	private static final Path SECRET = Path.of("target", "ares-unreadable-name", "secret.txt");

	/** What makes the name of a file unreadable for Java. */
	private static final String UNREADABLE_ENDING = File.separatorChar == '\\' ? "::$DATA" : "\0";

	/** The text the files hold. */
	private static final String ORIGINAL = "original";

	/**
	 * Writes the files anew before each test.
	 *
	 * @throws IOException if writing fails
	 */
	@BeforeEach
	void writeTheFiles() throws IOException {
		Files.createDirectories(LISTED);
		Files.writeString(SECRET, ORIGINAL);
		Files.writeString(LISTED.resolve("file.txt"), ORIGINAL);
	}

	/**
	 * Requires Ares to refuse a call for the named action.
	 *
	 * @param action the action, as the message names it
	 * @param call   the call
	 */
	private static void assertRefused(String action, Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage().contains("tried to illegally " + action),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/** Requires every way to use an unreadable name to be refused. */
	private static void assertUnreadableNamesRefused() {
		String secret = SECRET + UNREADABLE_ENDING;
		String inside = LISTED.resolve("file.txt") + UNREADABLE_ENDING;
		assertAll(() -> assertRefused("read", () -> UnreadableNameMain.readByText(secret)),
				() -> assertRefused("read", () -> UnreadableNameMain.readByFile(secret)),
				() -> assertRefused("read", () -> UnreadableNameMain.readByOwnReader(secret)),
				() -> assertRefused("overwrite", () -> UnreadableNameMain.write(secret, "changed")),
				() -> assertRefused("overwrite", () -> UnreadableNameMain.write(inside, "changed")),
				() -> assertRefused("overwrite", () -> UnreadableNameMain.openForBoth(secret)),
				() -> assertRefused("create", () -> UnreadableNameMain.create(secret)),
				() -> assertRefused("delete", () -> UnreadableNameMain.delete(secret)),
				() -> assertRefused("inspect", () -> UnreadableNameMain.exists(secret)),
				() -> assertEquals(ORIGINAL, Files.readString(SECRET)),
				() -> assertEquals(ORIGINAL, Files.readString(LISTED.resolve("file.txt"))));
	}

	/**
	 * Requires ordinary names in the listed folder to work, and the name of an
	 * attribute not to be taken for a path.
	 *
	 * @throws IOException if a call fails
	 */
	private static void assertOrdinaryNamesWork() throws IOException {
		String file = LISTED.resolve("file.txt").toString();
		UnreadableNameMain.setTimeByAttributeName(file);
		assertEquals(0, Files.getLastModifiedTime(LISTED.resolve("file.txt")).toMillis());
		assertEquals(ORIGINAL, UnreadableNameMain.readByText(file));
		assertEquals('o', UnreadableNameMain.readByOwnReader(file));
		UnreadableNameMain.write(file, "changed");
		UnreadableNameMain.openForBoth(file);
		assertEquals("changed", UnreadableNameMain.readByFile(file));
		assertTrue(UnreadableNameMain.exists(file));
		assertTrue(UnreadableNameMain.delete(file));
		assertTrue(UnreadableNameMain.create(file));
	}

	/**
	 * Requires an attribute of the code's own to be written to a listed file and
	 * refused on any other file. The name of the attribute lies outside the listed
	 * folder when read as a path.
	 *
	 * @throws IOException if a call fails
	 */
	private static void assertAttributeNameIsNoPath() throws IOException {
		Path file = LISTED.resolve("file.txt");
		Assumptions.assumeTrue(Files.getFileStore(file).supportsFileAttributeView("user"),
				"this file system has no user-defined attributes");
		UnreadableNameMain.writeOwnAttribute(file.toString());
		assertTrue(Files.getFileAttributeView(file, UserDefinedFileAttributeView.class).list().contains("tag"));
		assertRefused("overwrite", () -> UnreadableNameMain.writeOwnAttribute(SECRET.toString()));
	}

	/** Unreadable names are refused in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_unreadableNamesRefusedMavenArchunitAspectJ() {
		assertUnreadableNamesRefused();
	}

	/**
	 * Ordinary names keep working in ArchunitAspectJ.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_ordinaryNamesWorkMavenArchunitAspectJ() throws IOException {
		assertOrdinaryNamesWork();
	}

	/** Unreadable names are refused in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_unreadableNamesRefusedMavenArchunitInstrumentation() {
		assertUnreadableNamesRefused();
	}

	/**
	 * Ordinary names keep working in ArchunitInstrumentation.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_ordinaryNamesWorkMavenArchunitInstrumentation() throws IOException {
		assertOrdinaryNamesWork();
	}

	/** Unreadable names are refused in WalaAspectJ. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_unreadableNamesRefusedMavenWalaAspectJ() {
		assertUnreadableNamesRefused();
	}

	/**
	 * Ordinary names keep working in WalaAspectJ.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_ordinaryNamesWorkMavenWalaAspectJ() throws IOException {
		assertOrdinaryNamesWork();
	}

	/** Unreadable names are refused in WalaInstrumentation. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_unreadableNamesRefusedMavenWalaInstrumentation() {
		assertUnreadableNamesRefused();
	}

	/**
	 * Ordinary names keep working in WalaInstrumentation.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_ordinaryNamesWorkMavenWalaInstrumentation() throws IOException {
		assertOrdinaryNamesWork();
	}

	/**
	 * The name of an attribute is no path in ArchunitAspectJ. Checked where the JDK
	 * hands the name to the system itself, which it does not on Windows.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@DisabledOnOs(OS.WINDOWS)
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_attributeNameIsNoPathMavenArchunitAspectJ() throws IOException {
		assertAttributeNameIsNoPath();
	}

	/**
	 * The name of an attribute is no path in ArchunitInstrumentation. Checked where
	 * the JDK hands the name to the system itself, which it does not on Windows.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@DisabledOnOs(OS.WINDOWS)
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_attributeNameIsNoPathMavenArchunitInstrumentation() throws IOException {
		assertAttributeNameIsNoPath();
	}

	/**
	 * The name of an attribute is no path in WalaAspectJ. Checked where the JDK
	 * hands the name to the system itself, which it does not on Windows.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@DisabledOnOs(OS.WINDOWS)
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_attributeNameIsNoPathMavenWalaAspectJ() throws IOException {
		assertAttributeNameIsNoPath();
	}

	/**
	 * The name of an attribute is no path in WalaInstrumentation. Checked where the
	 * JDK hands the name to the system itself, which it does not on Windows.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@DisabledOnOs(OS.WINDOWS)
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyUnreadableName.yaml", withinPath = WITHIN_PATH)
	void test_attributeNameIsNoPathMavenWalaInstrumentation() throws IOException {
		assertAttributeNameIsNoPath();
	}
}
