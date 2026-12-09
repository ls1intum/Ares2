package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.PolicyFileProtectionContract;

/** Runs the policy file protection against the instrumentation backend. */
class JavaInstrumentationPolicyFileProtectionTest extends PolicyFileProtectionContract {

	/**
	 * Selects the backend.
	 *
	 * @return {@link AOPMode#INSTRUMENTATION}
	 */
	@Override
	protected AOPMode mode() {
		return AOPMode.INSTRUMENTATION;
	}
}
