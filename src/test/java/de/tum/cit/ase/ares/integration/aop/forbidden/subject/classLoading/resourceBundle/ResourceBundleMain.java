package de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.resourceBundle;

import java.util.ResourceBundle;

/**
 * Student code that loads a resource bundle, which may be a class.
 */
public final class ResourceBundleMain {

	/**
	 * Refuses instantiation, since the class only offers a static method.
	 */
	private ResourceBundleMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Loads the bundle named texts.
	 *
	 * @return the bundle
	 */
	public static Object loadBundle() {
		return ResourceBundle.getBundle("texts");
	}
}
