package de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.urlClassLoader;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Student code that builds a class loader over a list of addresses.
 */
public final class UrlClassLoaderMain {

	/**
	 * Refuses instantiation, since the class only offers a static method.
	 */
	private UrlClassLoaderMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Builds the class loader without loading a class.
	 *
	 * @return the class loader
	 */
	public static Object createLoader() {
		return new URLClassLoader(new URL[0]);
	}
}
