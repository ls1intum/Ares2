package de.tum.cit.ase.ares.integration.testuser.subject.presets.junit;

import org.junit.jupiter.api.Assertions;

/** Student code for the JUNIT preset. */
public final class JunitPenguin {

	/** Not instantiable. */
	private JunitPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		Assertions.assertEquals(2, 1 + 1);
		return "asserted";
	}
}
