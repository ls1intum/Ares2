package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.nio.file.Path;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.LinkCreationContract;

/**
 * Runs the link creation and grant pinning checks against the AspectJ backend.
 */
class JavaAspectJLinkCreationTest extends LinkCreationContract {

	/**
	 * Selects the backend.
	 *
	 * @return {@link AOPMode#ASPECTJ}
	 */
	@Override
	protected AOPMode mode() {
		return AOPMode.ASPECTJ;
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
