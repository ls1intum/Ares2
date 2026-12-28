package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import org.junit.jupiter.api.BeforeAll;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.testutilities.NetworkSystemContract;

/** Runs the shared network rules against this backend. */
class JavaInstrumentationNetworkSystemContractTest extends NetworkSystemContract {

	/** Lets Ares see which connections the JDK accepts. */
	@BeforeAll
	static void activateInstrumentation() {
		JavaInstrumentationAgent.activate();
	}

	/** Selects this backend. */
	@Override
	protected AOPMode networkMode() {
		return AOPMode.INSTRUMENTATION;
	}
}
