package de.tum.cit.ase.ares.maven;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The plugin's own messages, in English and German, kept apart from the
 * messages of the Ares library so that the library's messages stay the same in
 * every build tool's plugin.
 */
final class AresMessages {

	/** Where the plugin's message files live. */
	private static final String BUNDLE = "de.tum.cit.ase.ares.maven.messages";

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
	 * Builds the refusal that stops the build with one of the plugin's messages.
	 *
	 * @param key       the message's name in the message files
	 * @param arguments the values for its placeholders
	 * @return the refusal, to be thrown
	 */
	static AresRefusal refusal(String key, Object... arguments) {
		return new AresRefusal(localized(key, arguments));
	}
}
