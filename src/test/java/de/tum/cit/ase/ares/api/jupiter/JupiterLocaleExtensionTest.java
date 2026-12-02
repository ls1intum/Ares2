package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.localization.UseLocale;

/**
 * Checks that a test class can run in another language and that the language in
 * use before is back afterwards.
 */
class JupiterLocaleExtensionTest {

	/** The language a fixture test saw while it ran. */
	private static final AtomicReference<Locale> SEEN = new AtomicReference<>();

	/** Runs its test in German. */
	@UseLocale("de")
	static class GermanFixture {
		/** Records the language in use. */
		@Test
		void record() {
			SEEN.set(Locale.getDefault());
		}
	}

	/** Uses the extension but names no language. */
	@ExtendWith(JupiterLocaleExtension.class)
	static class PlainFixture {
		/** Records the language in use. */
		@Test
		void record() {
			SEEN.set(Locale.getDefault());
		}
	}

	/** A test class with a language runs in it, and the old one is back after. */
	@Test
	void namedLanguageIsUsedAndRestored() {
		assertEquals("de", runFromItalian(GermanFixture.class).getLanguage());
	}

	/** A test class without a language keeps the one in use. */
	@Test
	void withoutLanguageNothingChanges() {
		assertEquals(Locale.ITALIAN, runFromItalian(PlainFixture.class));
	}

	/**
	 * Runs a fixture while Italian is the language in use, checks Italian is still
	 * in use afterwards, and restores the languages of this test run.
	 *
	 * @param fixture the fixture class
	 * @return the language the fixture test saw
	 */
	private static Locale runFromItalian(Class<?> fixture) {
		Locale originalDefault = Locale.getDefault();
		Locale originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		Locale originalFormat = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.ITALIAN);
			SEEN.set(null);

			EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute().testEvents()
					.assertStatistics(statistics -> statistics.started(1).succeeded(1));

			assertEquals(Locale.ITALIAN, Locale.getDefault());
			return SEEN.get();
		} finally {
			Locale.setDefault(originalDefault);
			Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
			Locale.setDefault(Locale.Category.FORMAT, originalFormat);
		}
	}
}
