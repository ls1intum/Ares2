package de.tum.cit.ase.ares.integration.testuser.subject.presets.checkerFramework;

import org.checkerframework.checker.nullness.qual.NonNull;

/** Student code for the CHECKER_FRAMEWORK preset. */
public final class CheckerFrameworkPenguin {

	/** Not instantiable. */
	private CheckerFrameworkPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		return greet("checker");
	}

	/**
	 * Greets a name the type annotation says is never null.
	 *
	 * @param name the name.
	 * @return the greeting.
	 */
	private static String greet(@NonNull String name) {
		return "Hello " + name;
	}
}
