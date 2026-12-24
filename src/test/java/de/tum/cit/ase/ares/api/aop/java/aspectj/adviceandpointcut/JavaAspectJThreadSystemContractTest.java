package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.ThreadSystemContract;

/** Runs the shared thread rules against this backend. */
class JavaAspectJThreadSystemContractTest extends ThreadSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode threadMode() {
		return AOPMode.ASPECTJ;
	}
}
