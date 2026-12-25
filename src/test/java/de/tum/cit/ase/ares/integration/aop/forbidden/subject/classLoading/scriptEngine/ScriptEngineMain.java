package de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.scriptEngine;

import javax.script.ScriptEngineManager;

/**
 * Student code that looks for script engines in a class loader it names.
 */
public final class ScriptEngineMain {

	/**
	 * Refuses instantiation, since the class only offers a static method.
	 */
	private ScriptEngineMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Looks for the script engines a class loader offers.
	 *
	 * @return the script engine manager
	 */
	public static Object findEngines() {
		return new ScriptEngineManager(null);
	}
}
