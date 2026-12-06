package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.LinkCreationContract;

/**
 * Runs the link creation and grant pinning checks against the AspectJ backend.
 */
class JavaAspectJLinkCreationTest extends LinkCreationContract {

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
