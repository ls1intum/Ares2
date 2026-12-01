package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.CommandSystemContract;
import de.tum.cit.ase.ares.testutilities.NameOrderFixture;

/** Runs the shared command rules against this backend. */
class JavaAspectJCommandSystemContractTest extends CommandSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode commandMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * This backend's field lookup counts among the declared fields sorted by name.
	 */
	@Test
	void aFieldIsFoundAtItsPlace() {
		NameOrderFixture.assertLookupCountsInNameOrder(JavaAspectJCommandSystemAdviceDefinitions.class);
	}
}
