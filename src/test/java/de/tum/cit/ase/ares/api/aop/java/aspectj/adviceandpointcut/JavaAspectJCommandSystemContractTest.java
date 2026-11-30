package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.CommandSystemContract;

/** Runs the shared command rules against this backend. */
class JavaAspectJCommandSystemContractTest extends CommandSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode commandMode() {
		return AOPMode.ASPECTJ;
	}
}
