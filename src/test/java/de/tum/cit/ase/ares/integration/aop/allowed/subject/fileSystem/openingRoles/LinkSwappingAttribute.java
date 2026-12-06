package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;

/**
 * A file attribute the supervised code wrote itself that, when the JDK asks for
 * its value while opening a file, first puts a link to another file where the
 * file is about to be opened.
 */
public final class LinkSwappingAttribute implements FileAttribute<Object> {

	/**
	 * The attribute's name, such as {@code posix:permissions}.
	 */
	private final String name;

	/**
	 * The attribute's value.
	 */
	private final Object value;

	/**
	 * Where the link goes, the file being opened.
	 */
	private final Path link;

	/**
	 * The file the link points to.
	 */
	private final Path target;

	/**
	 * Makes the attribute.
	 *
	 * @param name   the attribute's name
	 * @param value  the attribute's value
	 * @param link   where the link goes
	 * @param target the file the link points to
	 */
	public LinkSwappingAttribute(String name, Object value, Path link, Path target) {
		this.name = name;
		this.value = value;
		this.link = link;
		this.target = target;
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
	 * Puts the link in place, once, then returns the value.
	 *
	 * @return the value
	 */
	@Override
	public Object value() {
		try {
			if (!Files.exists(link, LinkOption.NOFOLLOW_LINKS)) {
				Files.createSymbolicLink(link, target.toAbsolutePath());
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return value;
	}
}
