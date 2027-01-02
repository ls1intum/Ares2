package de.tum.cit.ase.ares.api.securitytest.java;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Runs in a JVM of its own, started by {@link OutputFolderCheckForkedTest} in
 * the folder of a project, and prints whether Ares arms its checks there.
 */
public final class OutputFolderCheckProbe {

	/** Not instantiable: it only offers a main method. */
	private OutputFolderCheckProbe() {
	}

	/**
	 * Prints {@code ARMED}, or {@code REFUSED} and the message. With
	 * {@code tamper}, it first gives the thread a class loader without any folder
	 * and clears the class path property, as test code might.
	 *
	 * @param arguments {@code tamper} or {@code plain}, then the policy file, or
	 *                  nothing more for a run without a policy
	 */
	public static void main(String[] arguments) {
		if ("tamper".equals(arguments[0])) {
			System.setProperty("java.class.path", "");
			Thread.currentThread().setContextClassLoader(new URLClassLoader(new URL[0], null));
		}
		Path policy = arguments.length == 1 ? null : Path.of(arguments[1]);
		try {
			new SecurityPolicyReaderAndDirector(policy, Path.of("")).createTestCases().executeTestCases();
			System.out.println("ARMED");
		} catch (SecurityException refusal) {
			System.out.println("REFUSED " + refusal.getMessage());
		}
	}
}
