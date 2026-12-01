package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.FileSystemContract;
import de.tum.cit.ase.ares.testutilities.NameOrderFixture;

/** Runs the shared file rules against the AspectJ backend. */
class JavaAspectJFileSystemContractTest extends FileSystemContract {

	/**
	 * Selects the AspectJ backend.
	 *
	 * @return {@link AOPMode#ASPECTJ}
	 */
	@Override
	protected AOPMode fileSystemMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * This backend's field lookup counts among the declared fields sorted by name.
	 */
	@Test
	void aFieldIsFoundAtItsPlace() {
		NameOrderFixture.assertLookupCountsInNameOrder(JavaAspectJFileSystemAdviceDefinitions.class);
	}
}
