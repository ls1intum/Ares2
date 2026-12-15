package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.nio.file.Path;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.LinkCreationContract;

/**
 * Runs the link creation and grant pinning checks against the instrumentation
 * backend.
 */
class JavaInstrumentationLinkCreationTest extends LinkCreationContract {

	/**
	 * Selects the backend.
	 *
	 * @return {@link AOPMode#INSTRUMENTATION}
	 */
	@Override
	protected AOPMode mode() {
		return AOPMode.INSTRUMENTATION;
	}

	/**
	 * Wraps a path in this backend's file target.
	 *
	 * @param path the path
	 * @return the file target
	 */
	@Override
	protected Object fileTarget(Path path) {
		return new FileTarget(path, false);
	}
}
