package de.tum.cit.ase.ares.integration.testuser;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyArchive;
import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyField;
import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyInterface;
import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyParameter;
import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyParent;

/**
 * Names student classes where Java loads them with the test class, long before
 * a policy applies. Run only in a JVM of its own, since each class is loaded
 * once.
 */
@Public
@UseLocale("en")
public class EarlyClassesUser {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student classes. */
	private static final String CLASSES = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/earlyClasses";

	/** The simple names of the student classes. */
	public static final List<String> STUDENT_CLASSES = List.of("EarlyField", "EarlyParameter", "EarlyParent",
			"EarlyInterface", "EarlyArchive");

	/** An archive opened before the policy applies. */
	private static EarlyArchive archive;

	/** A student object in a field. */
	private final EarlyField early = new EarlyField();

	/**
	 * A class of the test that extends and implements student code.
	 */
	static final class Heir extends EarlyParent implements EarlyInterface {

		/** Runs the code of the superclass. */
		@Override
		public void wake() {
			super.wake();
		}
	}

	/**
	 * A class of the test that only implements the student interface.
	 */
	static final class Implementer implements EarlyInterface {
	}

	/**
	 * Opens an archive.
	 *
	 * @throws IOException if it cannot be written
	 */
	@BeforeAll
	static void openArchive() throws IOException {
		File file = Files.createTempFile("early", ".zip").toFile();
		file.deleteOnExit();
		try (OutputStream output = Files.newOutputStream(file.toPath());
				ZipOutputStream zip = new ZipOutputStream(output)) {
			zip.putNextEntry(new ZipEntry("entry.txt"));
		}
		archive = new EarlyArchive(file);
	}

	/**
	 * Closes the archive.
	 *
	 * @throws IOException if it cannot be closed
	 */
	@AfterAll
	static void closeArchive() throws IOException {
		archive.close();
	}

	/**
	 * Names a student class as a parameter.
	 *
	 * @param parameter the student object
	 */
	private static void wake(EarlyParameter parameter) {
		parameter.wake();
	}

	/**
	 * Checks the student classes with ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyEarlyClasses.yaml", withinPath = CLASSES)
	void theClassesAreCheckedArchunitInstrumentation() {
		checkEveryClass(early);
	}

	/**
	 * Checks the student classes with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyEarlyClasses.yaml", withinPath = CLASSES)
	void theClassesAreCheckedWalaInstrumentation() {
		checkEveryClass(early);
	}

	/**
	 * Uses every student class and expects Ares to refuse each use.
	 *
	 * @param early the student object of the field
	 */
	private static void checkEveryClass(EarlyField early) {
		assertAll(() -> assertRefused("field", early::wake),
				() -> assertRefused("parameter", () -> wake(new EarlyParameter())),
				() -> assertRefused("superclass", () -> new Heir().wake()),
				() -> assertRefused("default method", () -> new Implementer().wake()),
				() -> assertRefused("static method", EarlyInterface::wakeStatically),
				() -> assertRefused("archive", () -> EarlyArchive.list(archive)));
	}

	/**
	 * Expects Ares to refuse a use of student code.
	 *
	 * @param name how the test class names the student class
	 * @param use  the use
	 */
	private static void assertRefused(String name, Executable use) {
		SecurityException refusal = assertThrows(SecurityException.class, use, name);
		assertTrue(refusal.getMessage().contains("earlyClasses"), refusal.getMessage());
	}
}
