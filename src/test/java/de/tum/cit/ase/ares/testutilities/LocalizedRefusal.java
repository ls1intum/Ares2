package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Asserts that a refusal carries a localised message in English and German,
 * computing the expected text through {@link Messages} as production does.
 */
public final class LocalizedRefusal {

	/** Not instantiable. */
	private LocalizedRefusal() {
	}

	/**
	 * Runs the call under an English and a German display locale and checks that it
	 * throws the given type with the message of the given key each time, and that
	 * both bundles really hold the key.
	 *
	 * @param type      the expected exception type
	 * @param call      the call that must refuse
	 * @param key       the message key
	 * @param arguments the message arguments
	 */
	public static void assertInBothLanguages(Class<? extends Throwable> type, Executable call, String key,
			Object... arguments) {
		Locale original = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
			String english = assertThrows(type, call).getMessage();
			assertEquals(Messages.localized(key, arguments), english);
			Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);
			String german = assertThrows(type, call).getMessage();
			assertEquals(Messages.localized(key, arguments), german);
			assertNotEquals(english, german, "the German bundle must hold its own text for " + key);
			assertFalse(english.startsWith("!"), "the English bundle must hold " + key);
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, original);
		}
	}
}
