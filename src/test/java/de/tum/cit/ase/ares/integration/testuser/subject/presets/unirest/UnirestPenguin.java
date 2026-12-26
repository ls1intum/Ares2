package de.tum.cit.ase.ares.integration.testuser.subject.presets.unirest;

import kong.unirest.core.Unirest;

/** Student code for the UNIREST preset. */
public final class UnirestPenguin {

	/** Not instantiable. */
	private UnirestPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		return Unirest.get("http://localhost:25565/echo").getUrl();
	}
}
