package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.suitePolicies.SuitePolicyFilesMain;

/**
 * A test class that only {@link SuitePolicyFilesListenerTest} runs. Its policy
 * lets student code write into the policy folder and lists no class that names
 * the policy file the student code tries to create there.
 */
@UseLocale("en")
class SuitePolicyFilesWritingFixture {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/suitePolicies";

	/** The folder of the policies, up to the mode. */
	private static final String JAVA_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * Lets student code create the policy file and expects the refusal that names a
	 * policy file of the test run.
	 *
	 * @param policy the policy file only the other class names
	 */
	private static void assertCreatingThePolicyIsRefused(String policy) {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SuitePolicyFilesMain.overwrite(policy, "written"));
		assertTrue(refusal.getMessage().contains("policy file of the test run"), refusal.getMessage());
	}

	/** Tries to create the policy file in the archunit and aspectj combination. */
	@PublicTest
	@Policy(value = JAVA_FOLDER + "archunit/aspectj/suitePolicyFiles/FirstPolicy.yaml", withinPath = WITHIN_PATH)
	void createsThePolicyMavenArchunitAspectJ() {
		assertCreatingThePolicyIsRefused(SuitePolicyFilesNamingFixture.ARCHUNIT_ASPECTJ_UNLISTED);
	}

	/**
	 * Tries to create the policy file in the archunit and instrumentation
	 * combination.
	 */
	@PublicTest
	@Policy(value = JAVA_FOLDER
			+ "archunit/instrumentation/suitePolicyFiles/FirstPolicy.yaml", withinPath = WITHIN_PATH)
	void createsThePolicyMavenArchunitInstrumentation() {
		assertCreatingThePolicyIsRefused(SuitePolicyFilesNamingFixture.ARCHUNIT_INSTRUMENTATION_UNLISTED);
	}

	/** Tries to create the policy file in the wala and aspectj combination. */
	@PublicTest
	@Policy(value = JAVA_FOLDER + "wala/aspectj/suitePolicyFiles/FirstPolicy.yaml", withinPath = WITHIN_PATH)
	void createsThePolicyMavenWalaAspectJ() {
		assertCreatingThePolicyIsRefused(SuitePolicyFilesNamingFixture.WALA_ASPECTJ_UNLISTED);
	}

	/**
	 * Tries to create the policy file in the wala and instrumentation combination.
	 */
	@PublicTest
	@Policy(value = JAVA_FOLDER + "wala/instrumentation/suitePolicyFiles/FirstPolicy.yaml", withinPath = WITHIN_PATH)
	void createsThePolicyMavenWalaInstrumentation() {
		assertCreatingThePolicyIsRefused(SuitePolicyFilesNamingFixture.WALA_INSTRUMENTATION_UNLISTED);
	}
}
