package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.FileSystemContract;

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
}
