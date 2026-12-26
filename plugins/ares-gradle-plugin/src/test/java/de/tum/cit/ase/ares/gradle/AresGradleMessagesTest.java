package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

/**
 * Checks the plugin's message bundles against each other and against the code.
 */
class AresGradleMessagesTest {

	/**
	 * The keys of the plugin's message bundle in one language.
	 *
	 * @param locale the language
	 * @return the keys
	 */
	private static Set<String> keys(Locale locale) {
		ResourceBundle bundle = ResourceBundle.getBundle(BothLanguages.PLUGIN, locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
		return new TreeSet<>(bundle.keySet());
	}

	/** English and German define the same messages. */
	@Test
	void bothLanguagesHaveTheSameKeys() {
		assertEquals(keys(Locale.ROOT), keys(Locale.GERMAN));
	}

	/**
	 * Every message key the plugin's code names exists in the bundle.
	 *
	 * @throws IOException if the sources cannot be read
	 */
	@Test
	void everyKeyTheCodeUsesExists() throws IOException {
		Pattern used = Pattern.compile("\"(ares\\.gradle\\.[a-z.]+)\"");
		Set<String> missing = new TreeSet<>();
		try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
			for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
				Matcher matcher = used.matcher(Files.readString(source));
				while (matcher.find()) {
					if (!keys(Locale.ROOT).contains(matcher.group(1))) {
						missing.add(matcher.group(1));
					}
				}
			}
		}
		assertTrue(missing.isEmpty(), missing.toString());
	}
}
