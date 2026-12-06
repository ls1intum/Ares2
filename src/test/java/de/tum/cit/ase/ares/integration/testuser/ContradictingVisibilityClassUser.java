package de.tum.cit.ase.ares.integration.testuser;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.localization.UseLocale;

/**
 * A class marked public that its policy lists as hidden. The contradiction is
 * refused once for the class, before either test runs.
 */
@UseLocale("en")
@Public
@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyContradictingVisibilityClassUser.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/helloWorld")
@SuppressWarnings("static-method")
public class ContradictingVisibilityClassUser {

	/** Never runs: the class fails first. */
	@Test
	void first() {
	}

	/** Never runs: the class fails first. */
	@Test
	void second() {
	}
}
