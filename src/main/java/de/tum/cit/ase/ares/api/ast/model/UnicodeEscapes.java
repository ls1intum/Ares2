package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.IOException;
import java.nio.file.Path;

import org.apiguardian.api.API;

import com.github.javaparser.Providers;
import com.github.javaparser.UnicodeEscapeProcessingProvider;

/**
 * Turns the Unicode escapes of a Java source text into the characters they
 * stand for, once the way the Java compiler does and once the way the parser
 * does, so that a check can refuse a file the two would read differently.
 */
@API(status = API.Status.INTERNAL)
final class UnicodeEscapes {

	/**
	 * The number of hex digits after the letters u of an escape.
	 */
	private static final int HEX_DIGITS = 4;

	/**
	 * The base of the hex digits of an escape.
	 */
	private static final int HEX = 16;

	/**
	 * Not instantiable: it only offers static methods.
	 *
	 * @throws SecurityException always
	 */
	private UnicodeEscapes() {
		throw new SecurityException(localized("ast.hide.implicit.constructor"));
	}

	/**
	 * The text with its escapes translated as the Java compiler does. A backslash
	 * that completes a pair starts no escape; an escape needs u and four ASCII hex
	 * digits; a high surrogate reads one character ahead.
	 *
	 * @param file   the file the text comes from, named in a refusal
	 * @param source the text of the file
	 * @return the translated text, with where each character came from
	 * @throws SourceFileRejectedException if an escape has no four ASCII hex digits
	 */
	static Translation asTheCompilerReadsIt(Path file, String source) {
		StringBuilder translated = new StringBuilder(source.length());
		int[] origins = new int[source.length()];
		Read state = new Read('\0', 0, false, false);
		int index = 0;
		while (index < source.length()) {
			state = readCharacter(file, source, index, state);
			origins[translated.length()] = index;
			translated.append(state.character());
			index = state.end();
			if (Character.isHighSurrogate(state.character()) && index < source.length()) {
				Read next = readCharacter(file, source, index, state);
				if (Character.isLowSurrogate(next.character())) {
					origins[translated.length()] = index;
					translated.append(next.character());
					index = next.end();
				}
				state = next;
			}
		}
		return new Translation(translated.toString(), origins);
	}

	/**
	 * Reads one character as the compiler's reader does, decoding an escape and
	 * tracking backslash pairs, a tracking kept even when reading again.
	 *
	 * @param file   the file the text comes from, named in a refusal
	 * @param source the text of the file
	 * @param index  where the character starts
	 * @param before the tracking after the previous character
	 * @return the character, where it ends and the tracking after it
	 * @throws SourceFileRejectedException if an escape is broken
	 */
	private static Read readCharacter(Path file, String source, int index, Read before) {
		char character = source.charAt(index);
		boolean mayEscape = character == '\\' && (!before.wasBackslash() || before.wasUnicodeEscape());
		int end = mayEscape ? escapeEnd(file, source, index) : index;
		if (end == index) {
			return new Read(character, index + 1, character == '\\' && !before.wasBackslash(), false);
		}
		char decoded = (char) Integer.parseInt(source.substring(end - HEX_DIGITS, end), HEX);
		return new Read(decoded, end, decoded == '\\' && !before.wasBackslash(), true);
	}

	/**
	 * Where the escape that starts at a backslash ends, or the backslash's own
	 * index if no letter u follows it, so it is just a backslash.
	 *
	 * @param file      the file the text comes from, named in a refusal
	 * @param source    the text of the file
	 * @param backslash the index of the backslash
	 * @return the index after the escape, or the index of the backslash
	 * @throws SourceFileRejectedException if the letters u are not followed by four
	 *                                     ASCII hex digits
	 */
	private static int escapeEnd(Path file, String source, int backslash) {
		int digits = backslash + 1;
		while (digits < source.length() && source.charAt(digits) == 'u') {
			digits++;
		}
		if (digits == backslash + 1) {
			return backslash;
		}
		if (digits + HEX_DIGITS > source.length() || !isAsciiHex(source.substring(digits, digits + HEX_DIGITS))) {
			throw SourceFileRejectedException.at(file, source, backslash, "ast.source.escape");
		}
		return digits + HEX_DIGITS;
	}

	/**
	 * Whether every character is a hex digit written in ASCII.
	 *
	 * @param text the characters to test
	 * @return true if each is one of 0 to 9, a to f or A to F
	 */
	private static boolean isAsciiHex(String text) {
		return text.chars().allMatch(c -> c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F');
	}

	/**
	 * The text with its escapes translated as the parser translates them when its
	 * escape processing is switched on.
	 *
	 * @param source the text of a Java file
	 * @return the translated text
	 * @throws IOException if the parser fails to read the text
	 */
	static String asTheParserReadsIt(String source) throws IOException {
		StringBuilder translated = new StringBuilder(source.length());
		char[] buffer = new char[source.length() + 1];
		try (UnicodeEscapeProcessingProvider provider = new UnicodeEscapeProcessingProvider(
				Providers.provider(source))) {
			for (int read = provider.read(buffer, 0, buffer.length); read > 0; read = provider.read(buffer, 0,
					buffer.length)) {
				translated.append(buffer, 0, read);
			}
		}
		return translated.toString();
	}

	/**
	 * One character as the compiler's reader produced it.
	 *
	 * @param character        the character, an escape already decoded
	 * @param end              the index in the source after it
	 * @param wasBackslash     whether it is a backslash that a next one would pair
	 *                         with
	 * @param wasUnicodeEscape whether it came from an escape
	 */
	private record Read(char character, int end, boolean wasBackslash, boolean wasUnicodeEscape) {
	}

	/**
	 * A translated text, and for each of its characters the index in the source it
	 * came from, so a place in the translation can be named in the file as written.
	 *
	 * @param text    the translated text
	 * @param origins for each character of the text, its index in the source
	 */
	record Translation(String text, int[] origins) {

		/**
		 * The index in the source of the first character in which this translation and
		 * another one differ, or -1 if they are the same.
		 *
		 * @param other the other translation of the same source
		 * @return the source index where they part, or -1
		 */
		int firstDifferenceFrom(String other) {
			int length = Math.min(text.length(), other.length());
			for (int index = 0; index < length; index++) {
				if (text.charAt(index) != other.charAt(index)) {
					return origins[index];
				}
			}
			if (text.length() == other.length()) {
				return -1;
			}
			return length < text.length() ? origins[length] : origins[Math.max(0, length - 1)];
		}
	}
}
