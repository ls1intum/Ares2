package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.function.Executable;

/**
 * Checks a refusal's message in English and in German, against the message
 * files.
 */
final class BothLanguages {

	/** Not to be created. */
	private BothLanguages() {
	}

	/**
	 * Runs the call once per language and checks that it throws the given type with
	 * exactly the message the given file holds for the key.
	 *
	 * @param type      the expected exception type
	 * @param call      the call that must fail
	 * @param bundle    the message file's base name
	 * @param key       the message's key
	 * @param arguments the message's values
	 */
	static void assertRefused(Class<? extends Throwable> type, Executable call, String bundle, String key,
			Object... arguments) {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			for (Locale locale : new Locale[] { Locale.ENGLISH, Locale.GERMAN }) {
				Locale.setDefault(locale);
				String expected = String.format(ResourceBundle.getBundle(bundle, locale).getString(key), arguments);
				assertEquals(expected, assertThrows(type, call).getMessage(), locale.toString());
			}
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}

	/** The plugin's own message file. */
	static final String PLUGIN = "de.tum.cit.ase.ares.gradle.messages";

	/** The message file of the ares artefact. */
	static final String ARES = "de.tum.cit.ase.ares.api.localization.messages";
}
