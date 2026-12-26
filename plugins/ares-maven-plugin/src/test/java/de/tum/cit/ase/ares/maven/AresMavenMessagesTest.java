package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Tests that the plugin's messages exist in both languages. */
class AresMavenMessagesTest {

	/** A message name quoted in the plugin's code. */
	private static final Pattern USED_KEY = Pattern.compile("\"(ares\\.maven\\.[a-z.]+)\"");

	/**
	 * Lists the message names in one language.
	 *
	 * @param locale the language
	 * @return the names
	 */
	private static Set<String> keys(Locale locale) {
		return new TreeSet<>(ResourceBundle.getBundle(BothLanguages.PLUGIN, locale).keySet());
	}

	/** English and German name the same messages, and none is empty. */
	@Test
	void bothLanguagesHaveTheSameMessages() {
		assertEquals(keys(Locale.ROOT), keys(Locale.GERMAN));
		for (Locale locale : new Locale[] { Locale.ROOT, Locale.GERMAN }) {
			ResourceBundle bundle = ResourceBundle.getBundle(BothLanguages.PLUGIN, locale);
			keys(locale).forEach(key -> assertFalse(bundle.getString(key).isBlank(), key));
		}
	}

	/** Every message the code names exists, and every message is used. */
	@Test
	void everyMessageIsUsedAndExists() throws IOException {
		Set<String> used = new TreeSet<>();
		try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
			for (Path file : files.filter(Files::isRegularFile).toList()) {
				Matcher matcher = USED_KEY.matcher(Files.readString(file));
				while (matcher.find()) {
					used.add(matcher.group(1));
				}
			}
		}
		assertTrue(keys(Locale.ROOT).containsAll(used), "missing: " + used);
		assertEquals(keys(Locale.ROOT), used);
	}
}
