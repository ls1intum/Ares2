package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.PolicyFileProtectionContract;

/** Runs the policy file protection against the AspectJ backend. */
class JavaAspectJPolicyFileProtectionTest extends PolicyFileProtectionContract {

	/**
	 * Selects the backend.
	 *
	 * @return {@link AOPMode#ASPECTJ}
	 */
	@Override
	protected AOPMode mode() {
		return AOPMode.ASPECTJ;
	}
}
