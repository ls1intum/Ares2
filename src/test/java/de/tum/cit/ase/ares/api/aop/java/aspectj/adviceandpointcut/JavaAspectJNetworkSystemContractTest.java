package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.NetworkSystemContract;

/** Runs the shared network rules against this backend. */
class JavaAspectJNetworkSystemContractTest extends NetworkSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode networkMode() {
		return AOPMode.ASPECTJ;
	}
}
