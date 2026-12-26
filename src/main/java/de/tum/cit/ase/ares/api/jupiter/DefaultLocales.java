package de.tum.cit.ase.ares.api.jupiter;

import java.util.Locale;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * The three default locales of the JVM, remembered so that a change student
 * code makes ends with the test it was made in.
 *
 * @param general the default locale
 * @param display the default locale for texts
 * @param format  the default locale for numbers and dates
 */
@API(status = Status.INTERNAL)
record DefaultLocales(Locale general, Locale display, Locale format) {

	/**
	 * Remembers the defaults as they are now.
	 *
	 * @return the current defaults
	 */
	static DefaultLocales now() {
		return new DefaultLocales(Locale.getDefault(), Locale.getDefault(Locale.Category.DISPLAY),
				Locale.getDefault(Locale.Category.FORMAT));
	}

	/** Sets the remembered defaults again. */
	void restore() {
		Locale.setDefault(general);
		Locale.setDefault(Locale.Category.DISPLAY, display);
		Locale.setDefault(Locale.Category.FORMAT, format);
	}
}
