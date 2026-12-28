package de.tum.cit.ase.ares.integration.testuser;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.preloadedClasses.PreloadedReader;

/**
 * Uses student classes for the first time within a test. Run only in a JVM of
 * its own, since each class is loaded and initialised once.
 */
@UseLocale("en")
public class PreloadedClassesUser {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student classes. */
	private static final String CLASSES = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/preloadedClasses";

	/** The names of the student classes. */
	public static final List<String> STUDENT_CLASSES = List.of(
			"de.tum.cit.ase.ares.integration.testuser.subject.preloadedClasses.PreloadedReader",
			"de.tum.cit.ase.ares.integration.testuser.subject.preloadedClasses.PreloadedMonitor");

	/**
	 * Checks the student classes with ArchUnit and instrumentation.
	 *
	 * @throws IOException if the allowed file cannot be read
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPreloadedClasses.yaml", withinPath = CLASSES)
	void theClassesArePreparedArchunitInstrumentation() throws IOException {
		checkTheFirstUse();
	}

	/**
	 * Checks the student classes with WALA and instrumentation.
	 *
	 * @throws IOException if the allowed file cannot be read
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPreloadedClasses.yaml", withinPath = CLASSES)
	void theClassesArePreparedWalaInstrumentation() throws IOException {
		checkTheFirstUse();
	}

	/**
	 * Uses the student classes. Their initialisers run only now, the allowed file
	 * is readable, and a forbidden file and waking threads are refused.
	 *
	 * @throws IOException if the allowed file cannot be read
	 */
	private static void checkTheFirstUse() throws IOException {
		long start = PreloadedClassesUserStart.AT;
		assertTrue(PreloadedReader.INITIALISED - start >= 0);
		assertFalse(PreloadedReader
				.read("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/trusted.txt").isEmpty());
		SecurityException read = assertThrows(SecurityException.class, () -> PreloadedReader.read("pom.xml"));
		assertTrue(read.getMessage().contains("illegally read"), read.getMessage());
		SecurityException wake = assertThrows(SecurityException.class, PreloadedReader::wake);
		assertTrue(wake.getMessage().contains("thread"), wake.getMessage());
	}
}
