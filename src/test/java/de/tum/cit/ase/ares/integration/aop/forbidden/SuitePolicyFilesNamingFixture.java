package de.tum.cit.ase.ares.integration.aop.forbidden;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;

/**
 * A test class that no policy lists and that only
 * {@link SuitePolicyFilesListenerTest} runs. It names the policy files that
 * {@link SuitePolicyFilesWritingFixture} tries to create, so only the test plan
 * tells Ares about them.
 */
class SuitePolicyFilesNamingFixture {

	/** The folder of the policies, up to the mode. */
	private static final String JAVA_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * The policy file only this class names, in the archunit and aspectj
	 * combination.
	 */
	static final String ARCHUNIT_ASPECTJ_UNLISTED = JAVA_FOLDER
			+ "archunit/aspectj/suitePolicyFiles/UnlistedPolicy.yaml";

	/**
	 * The policy file only this class names, in the archunit and instrumentation
	 * combination.
	 */
	static final String ARCHUNIT_INSTRUMENTATION_UNLISTED = JAVA_FOLDER
			+ "archunit/instrumentation/suitePolicyFiles/UnlistedPolicy.yaml";

	/**
	 * The policy file only this class names, in the wala and aspectj combination.
	 */
	static final String WALA_ASPECTJ_UNLISTED = JAVA_FOLDER + "wala/aspectj/suitePolicyFiles/UnlistedPolicy.yaml";

	/**
	 * The policy file only this class names, in the wala and instrumentation
	 * combination.
	 */
	static final String WALA_INSTRUMENTATION_UNLISTED = JAVA_FOLDER
			+ "wala/instrumentation/suitePolicyFiles/UnlistedPolicy.yaml";

	/** Names the policy file of the archunit and aspectj combination. */
	@Test
	@Policy(ARCHUNIT_ASPECTJ_UNLISTED)
	void namesThePolicyMavenArchunitAspectJ() {
	}

	/** Names the policy file of the archunit and instrumentation combination. */
	@Test
	@Policy(ARCHUNIT_INSTRUMENTATION_UNLISTED)
	void namesThePolicyMavenArchunitInstrumentation() {
	}

	/** Names the policy file of the wala and aspectj combination. */
	@Test
	@Policy(WALA_ASPECTJ_UNLISTED)
	void namesThePolicyMavenWalaAspectJ() {
	}

	/** Names the policy file of the wala and instrumentation combination. */
	@Test
	@Policy(WALA_INSTRUMENTATION_UNLISTED)
	void namesThePolicyMavenWalaInstrumentation() {
	}
}
