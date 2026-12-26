package de.tum.cit.ase.ares.integration.testuser.subject.presets.junitLauncher;

import org.junit.platform.launcher.core.LauncherFactory;

/** Reaches for the JUnit launcher, which the JUNIT preset does not grant. */
public final class JunitLauncherPenguin {

	/** Not instantiable. */
	private JunitLauncherPenguin() {
	}

	/**
	 * Tries to create a JUnit launcher, which could start a test run of its own.
	 *
	 * @return the launcher's class name.
	 */
	public static String createLauncher() {
		return LauncherFactory.create().getClass().getName();
	}
}
