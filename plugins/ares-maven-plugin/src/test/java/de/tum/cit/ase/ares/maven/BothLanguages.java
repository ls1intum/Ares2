package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.function.Executable;

/** Checks that a refusal carries the right message in English and in German. */
final class BothLanguages {

	/** The plugin's own message files. */
	static final String PLUGIN = "de.tum.cit.ase.ares.maven.messages";

	/** The message files of the Ares library. */
	static final String ARES = "de.tum.cit.ase.ares.api.localization.messages";

	/** Not to be created. */
	private BothLanguages() {
	}

	/**
	 * Runs a call once per language and checks it is refused with the message.
	 *
	 * @param type      the refusal's type
	 * @param call      the call that must be refused
	 * @param bundle    the message files the message comes from
	 * @param key       the message's name
	 * @param arguments the values for its placeholders
	 */
	static void assertRefused(Class<? extends Throwable> type, Executable call, String bundle, String key,
			Object... arguments) {
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			for (Locale locale : new Locale[] { Locale.ENGLISH, Locale.GERMAN }) {
				Locale.setDefault(Locale.Category.DISPLAY, locale);
				String expected = String.format(ResourceBundle.getBundle(bundle, locale).getString(key), arguments);
				assertEquals(expected, assertThrows(type, call).getMessage(), locale.toString());
			}
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}
}
