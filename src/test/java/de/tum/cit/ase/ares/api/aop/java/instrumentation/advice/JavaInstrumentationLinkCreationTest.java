package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.LinkCreationContract;

/**
 * Runs the link creation and grant pinning checks against the instrumentation
 * backend.
 */
class JavaInstrumentationLinkCreationTest extends LinkCreationContract {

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
