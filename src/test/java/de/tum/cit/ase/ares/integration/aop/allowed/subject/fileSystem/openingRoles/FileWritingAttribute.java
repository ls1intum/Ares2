package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;

/**
 * A file attribute the supervised code wrote itself that, when the JDK asks for
 * its value while opening a file, first makes that file itself with some text.
 */
public final class FileWritingAttribute implements FileAttribute<Object> {

	/**
	 * The attribute's name, such as {@code posix:permissions}.
	 */
	private final String name;

	/**
	 * The attribute's value.
	 */
	private final Object value;

	/**
	 * The file being opened, which the attribute makes.
	 */
	private final Path file;

	/**
	 * The text the attribute writes into the file.
	 */
	private final String text;

	/**
	 * Makes the attribute.
	 *
	 * @param name  the attribute's name
	 * @param value the attribute's value
	 * @param file  the file being opened
	 * @param text  the text written into it
	 */
	public FileWritingAttribute(String name, Object value, Path file, String text) {
		this.name = name;
		this.value = value;
		this.file = file;
		this.text = text;
	}

	/**
	 * Returns the attribute's name.
	 *
	 * @return the name
	 */
	@Override
	public String name() {
		return name;
	}

	/**
	 * Makes the file with the text, once, then returns the value.
	 *
	 * @return the value
	 */
	@Override
	public Object value() {
		try {
			if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
				Files.writeString(file, text, StandardCharsets.UTF_8);
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return value;
	}
}
