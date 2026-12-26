package de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.serviceLoader;

import java.util.ServiceLoader;

/**
 * Student code that asks the JDK for the implementations of a service.
 */
public final class ServiceLoaderMain {

	/**
	 * Refuses instantiation, since the class only offers a static method.
	 */
	private ServiceLoaderMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Looks for implementations of {@link Runnable}.
	 *
	 * @return the services found
	 */
	public static Object loadServices() {
		return ServiceLoader.load(Runnable.class);
	}
}
