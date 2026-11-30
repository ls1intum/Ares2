package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.FileSystemContract;

/** Runs the shared file rules against the instrumentation backend. */
class JavaInstrumentationFileSystemContractTest extends FileSystemContract {

	/**
	 * Selects the instrumentation backend.
	 *
	 * @return {@link AOPMode#INSTRUMENTATION}
	 */
	@Override
	protected AOPMode fileSystemMode() {
		return AOPMode.INSTRUMENTATION;
	}
}
