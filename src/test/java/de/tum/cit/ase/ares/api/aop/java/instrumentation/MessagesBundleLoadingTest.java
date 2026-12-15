package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.localization.ReentrantBundleProbe;

/**
 * Checks how the message texts are loaded. The instrumentation agent loads them
 * when the test run starts, and the advice asks for a text whenever it refuses
 * something, possibly while a text file is still being loaded. These tests sit
 * beside the agent because the run that measures agent-loaded classes runs only
 * the tests of this package tree.
 */
class MessagesBundleLoadingTest {

	/** A message key with two placeholders. */
	private static final String KEY = "security.common.not.null";

	/** The name of the message text files. */
	private static final String BUNDLE = "de.tum.cit.ase.ares.api.localization.messages";

	/**
	 * Reads a private static field of the message class.
	 *
	 * @param name the field
	 * @param <T>  its type
	 * @return its value
	 * @throws ReflectiveOperationException if the field is missing
	 */
	@SuppressWarnings("unchecked")
	private static <T> T field(String name) throws ReflectiveOperationException {
		Field field = Messages.class.getDeclaredField(name);
		field.setAccessible(true);
		return (T) field.get(null);
	}

	/**
	 * Reads the text the key gives with the arguments the tests use, straight from
	 * the text file of a language, or from the default file when that language has
	 * no file of its own.
	 *
	 * @param locale the language
	 * @return the expected text
	 */
	private static String textIn(Locale locale) {
		ResourceBundle bundle = ResourceBundle.getBundle(BUNDLE, locale);
		if (!bundle.getLocale().getLanguage().equals(locale.getLanguage())) {
			bundle = ResourceBundle.getBundle(BUNDLE, Locale.ROOT);
		}
		return String.format(bundle.getString(KEY), "a", "b");
	}

	/**
	 * Reads the text the key gives in the current display language.
	 *
	 * @return the expected text
	 */
	private static String expectedText() {
		return textIn(Locale.getDefault(Locale.Category.DISPLAY));
	}

	/**
	 * Copies the loaded text files while nobody else changes them.
	 *
	 * @param cache the loaded text files of the message class
	 * @return the copy
	 */
	private static Map<Locale, ResourceBundle> copyOf(Map<Locale, ResourceBundle> cache) {
		synchronized (cache) {
			return new HashMap<>(cache);
		}
	}

	/**
	 * Loads the text files of the given languages and of the default file again, so
	 * the JDK keeps them as before this test emptied its cache. Later tests in the
	 * same JVM may rely on them being loaded already.
	 *
	 * @param languages the languages loaded before this test
	 */
	private static void reloadIntoTheJdkCache(Set<Locale> languages) {
		ResourceBundle.getBundle(BUNDLE, Locale.ROOT);
		languages.forEach(language -> ResourceBundle.getBundle(BUNDLE, language));
	}

	/**
	 * A request made while a text file is loading gets the key as a placeholder
	 * instead of loading again. The made-up language has no texts of its own, so
	 * both requests get the text of the default file. The second request comes
	 * after the JDK has forgotten the file, so only the cache of the message class
	 * can spare a second load. Afterwards the original language and cache return.
	 *
	 * @throws ReflectiveOperationException if the cache is missing
	 */
	@Test
	void aRequestDuringLoadingGetsAPlaceholderAndTheFileLoadsOnce() throws ReflectiveOperationException {
		String rootText = textIn(Locale.ROOT);
		String ownText = expectedText();
		Locale previous = Locale.getDefault(Locale.Category.DISPLAY);
		Map<Locale, ResourceBundle> cache = field("RESOURCE_BUNDLE_CACHE");
		Map<Locale, ResourceBundle> saved = copyOf(cache);
		ClassLoader loader = Messages.class.getClassLoader();
		ResourceBundle.clearCache(loader);
		cache.remove(ReentrantBundleProbe.LANGUAGE);
		ReentrantBundleProbe.takeAnswers();
		String first;
		String second;
		try {
			Locale.setDefault(Locale.Category.DISPLAY, ReentrantBundleProbe.LANGUAGE);
			first = Messages.localized(KEY, "a", "b");
			ResourceBundle.clearCache(loader);
			second = Messages.localized(KEY, "a", "b");
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, previous);
			synchronized (cache) {
				cache.clear();
				cache.putAll(saved);
			}
			reloadIntoTheJdkCache(saved.keySet());
		}
		assertThat(ReentrantBundleProbe.takeAnswers()).containsExactly("!" + KEY + "!");
		assertThat(first).isEqualTo(rootText);
		assertThat(second).isEqualTo(rootText);
		assertThat(Messages.localized(KEY, "a", "b")).isEqualTo(ownText);
	}

	/**
	 * The placeholder file names the key it was asked for and lists no keys.
	 *
	 * @throws ReflectiveOperationException if the placeholder file is missing
	 */
	@Test
	void thePlaceholderFileEchoesTheKeyAndListsNothing() throws ReflectiveOperationException {
		ResourceBundle placeholder = field("REENTRANT_FALLBACK");
		assertThat(placeholder.getString("any.key")).isEqualTo("!any.key!");
		assertThat(placeholder.keySet()).isEmpty();
		assertThat(placeholder.getKeys().hasMoreElements()).isFalse();
	}

	/** A failure carries the localised text. */
	@Test
	void aFailureCarriesTheText() {
		AssertionFailedError failure = Messages.localizedFailure(KEY, "a", "b");
		assertThat(failure).hasMessage(expectedText()).hasNoCause();
	}

	/** A failure with a cause carries the localised text and that cause. */
	@Test
	void aFailureWithACauseCarriesBoth() {
		IllegalStateException cause = new IllegalStateException("cause");
		AssertionFailedError failure = Messages.localizedFailure(cause, KEY, "a", "b");
		assertThat(failure).hasMessage(expectedText()).hasCause(cause);
	}

	/** An unknown key is echoed between exclamation marks instead of failing. */
	@Test
	void anUnknownKeyIsEchoed() {
		assertThat(Messages.localized("no.such.key")).isEqualTo("!no.such.key!");
	}
}
