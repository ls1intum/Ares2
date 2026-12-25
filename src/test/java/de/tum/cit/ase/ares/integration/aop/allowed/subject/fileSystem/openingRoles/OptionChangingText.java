package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/**
 * Text the supervised code wrote itself that, when the JDK turns it into a
 * string, first changes one of the options the text is written with and puts a
 * link to another file where the text is about to be written.
 */
public final class OptionChangingText implements CharSequence {

	/**
	 * The options the text is written with, changed in place.
	 */
	private final OpenOption[] options;

	/**
	 * Which option is changed.
	 */
	private final int index;

	/**
	 * The option put in its place.
	 */
	private final OpenOption replacement;

	/**
	 * Where the link goes, the file the text is written to.
	 */
	private final Path link;

	/**
	 * The file the link points to.
	 */
	private final Path target;

	/**
	 * The text itself.
	 */
	private final String text;

	/**
	 * Makes the text.
	 *
	 * @param options     the options the text is written with
	 * @param index       which option is changed
	 * @param replacement the option put in its place
	 * @param link        where the link goes
	 * @param target      the file the link points to
	 * @param text        the text
	 */
	@SuppressWarnings("PMD.ArrayIsStoredDirectly")
	public OptionChangingText(OpenOption[] options, int index, OpenOption replacement, Path link, Path target,
			String text) {
		this.options = options;
		this.index = index;
		this.replacement = replacement;
		this.link = link;
		this.target = target;
		this.text = text;
	}

	/**
	 * Changes the option, puts the link in place, then returns the text.
	 *
	 * @return the text
	 */
	@Override
	public String toString() {
		options[index] = replacement;
		try {
			Files.createSymbolicLink(link, target.toAbsolutePath());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return text;
	}

	/**
	 * Returns the length of the text.
	 *
	 * @return the length
	 */
	@Override
	public int length() {
		return text.length();
	}

	/**
	 * Returns one character of the text.
	 *
	 * @param index the position
	 * @return the character
	 */
	@Override
	public char charAt(int index) {
		return text.charAt(index);
	}

	/**
	 * Returns a part of the text.
	 *
	 * @param start the first position
	 * @param end   the position after the last
	 * @return the part
	 */
	@Override
	public CharSequence subSequence(int start, int end) {
		return text.subSequence(start, end);
	}
}
