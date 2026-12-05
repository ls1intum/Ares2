package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.NetworkSystemContract;

/** Runs the shared network rules against this backend. */
class JavaInstrumentationNetworkSystemContractTest extends NetworkSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode networkMode() {
		return AOPMode.INSTRUMENTATION;
	}
}
