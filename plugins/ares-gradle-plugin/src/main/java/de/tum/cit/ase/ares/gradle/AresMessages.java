package de.tum.cit.ase.ares.gradle;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import org.gradle.api.InvalidUserDataException;

/**
 * The plugin's own messages, in English and German, kept apart from the
 * messages of the Ares library so that the library's messages stay the same in
 * every build tool's plugin.
 */
final class AresMessages {

	/** Where the plugin's message files live. */
	private static final String BUNDLE = "de.tum.cit.ase.ares.gradle.messages";

	/** Not to be created. */
	private AresMessages() {
	}

	/**
	 * Returns a message in the language of the build, filled with the given values.
	 *
	 * @param key       the message's name in the message files
	 * @param arguments the values for its placeholders
	 * @return the message, or the key between exclamation marks if it is missing
	 */
	static String localized(String key, Object... arguments) {
		try {
			ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE, Locale.getDefault(Locale.Category.DISPLAY));
			return String.format(bundle.getString(key), arguments);
		} catch (MissingResourceException missing) {
			return '!' + key + '!';
		}
	}

	/**
	 * Builds the error that stops the build with one of the plugin's messages.
	 *
	 * @param key       the message's name in the message files
	 * @param arguments the values for its placeholders
	 * @return the error, for the caller to throw
	 */
	static InvalidUserDataException refusal(String key, Object... arguments) {
		return new InvalidUserDataException(localized(key, arguments));
	}
}
