package de.tum.cit.ase.ares.api.localization;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Checks that Ares answers in the display language, whatever the computer's
 * default language is.
 */
class MessagesLanguageTest {

	/** A message both catalogues hold. */
	private static final String KEY = "test_guard.hidden_test_failed";

	/** The message from the English catalogue. */
	private static final String ENGLISH = "Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.";

	/** The message from the German catalogue. */
	private static final String GERMAN = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u00fchrung): Versteckter Test fehlgeschlagen.";

	/** The default locale before the test changed it. */
	private final Locale previousDefault = Locale.getDefault();

	/** The display locale before the test changed it. */
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);

	/** The format locale before the test changed it. */
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);

	/** The display languages the tests ask for. */
	private static final List<Locale> LANGUAGES = List.of(Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN);

	/** The catalogues Ares had kept for those languages before the test. */
	private final Map<Locale, ResourceBundle> keptBefore = new HashMap<>();

	/**
	 * Reads the catalogues Ares keeps per display language for the whole run.
	 *
	 * @return the kept catalogues
	 * @throws ReflectiveOperationException if the field is missing
	 */
	@SuppressWarnings("unchecked")
	private static Map<Locale, ResourceBundle> keptCatalogues() throws ReflectiveOperationException {
		Field field = Messages.class.getDeclaredField("RESOURCE_BUNDLE_CACHE");
		field.setAccessible(true);
		return (Map<Locale, ResourceBundle>) field.get(null);
	}

	/**
	 * Forgets the kept catalogues of the tested languages, so a catalogue an
	 * earlier test loaded under another default language cannot answer for this
	 * one.
	 *
	 * @throws ReflectiveOperationException if the field is missing
	 */
	@BeforeEach
	void forgetKeptCatalogues() throws ReflectiveOperationException {
		Map<Locale, ResourceBundle> kept = keptCatalogues();
		synchronized (kept) {
			LANGUAGES.stream().filter(kept::containsKey)
					.forEach(language -> keptBefore.put(language, kept.remove(language)));
		}
	}

	/**
	 * Puts back the locales and the kept catalogues the test changed.
	 *
	 * @throws ReflectiveOperationException if the field is missing
	 */
	@AfterEach
	void restoreLocalesAndCatalogues() throws ReflectiveOperationException {
		Locale.setDefault(previousDefault);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		Map<Locale, ResourceBundle> kept = keptCatalogues();
		synchronized (kept) {
			LANGUAGES.forEach(kept::remove);
			kept.putAll(keptBefore);
		}
	}

	/** English as display language gives English on a German computer. */
	@Test
	void englishDisplayOnAGermanComputerIsEnglish() {
		Locale.setDefault(Locale.GERMANY);
		Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
		assertThat(Messages.localized(KEY)).isEqualTo(ENGLISH);
	}

	/**
	 * A display language without its own catalogue gives English, not the
	 * computer's default language.
	 */
	@Test
	void aDisplayLanguageWithoutCatalogueIsEnglish() {
		Locale.setDefault(Locale.GERMANY);
		Locale.setDefault(Locale.Category.DISPLAY, Locale.FRENCH);
		assertThat(Messages.localized(KEY)).isEqualTo(ENGLISH);
	}

	/** German as display language still gives German on an English computer. */
	@Test
	void germanDisplayOnAnEnglishComputerIsGerman() {
		Locale.setDefault(Locale.UK);
		Locale.setDefault(Locale.Category.DISPLAY, Locale.GERMAN);
		assertThat(Messages.localized(KEY)).isEqualTo(GERMAN);
	}
}
