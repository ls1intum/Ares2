package de.tum.cit.ase.ares.integration.testuser.subject.presets.apacheCommons;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

/** Student code for the APACHE_COMMONS preset. */
public final class ApacheCommonsPenguin {

	/** Not instantiable. */
	private ApacheCommonsPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		return StringUtils.reverse("commons") + ArrayUtils.toString(new int[] { 1, 2 });
	}
}
