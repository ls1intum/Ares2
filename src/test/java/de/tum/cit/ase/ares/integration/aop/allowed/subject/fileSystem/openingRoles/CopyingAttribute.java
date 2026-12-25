package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;

/**
 * A file attribute the supervised code wrote itself that, when the JDK asks for
 * its value while opening a file, first copies a file or makes a link to it.
 */
public final class CopyingAttribute implements FileAttribute<Object> {

	/**
	 * The attribute the JDK gets in the end.
	 */
	private final FileAttribute<?> plain;

	/**
	 * What to do: {@code copy}, {@code link} or {@code symbolic link}.
	 */
	private final String way;

	/**
	 * The file to copy or to link to.
	 */
	private final Path source;

	/**
	 * Where the copy or the link goes.
	 */
	private final Path target;

	/**
	 * Makes the attribute.
	 *
	 * @param plain  the attribute the JDK gets in the end
	 * @param way    {@code copy}, {@code link} or {@code symbolic link}
	 * @param source the file to copy or to link to
	 * @param target where the copy or the link goes
	 */
	public CopyingAttribute(FileAttribute<?> plain, String way, Path source, Path target) {
		this.plain = plain;
		this.way = way;
		this.source = source;
		this.target = target;
	}

	/**
	 * Returns the attribute's name.
	 *
	 * @return the name
	 */
	@Override
	public String name() {
		return plain.name();
	}

	/**
	 * Copies the file, or makes the link unless it is there, then returns the
	 * value.
	 *
	 * @return the value
	 */
	@Override
	public Object value() {
		try {
			if ("copy".equals(way)) {
				Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
			} else if (Files.notExists(target)) {
				if ("link".equals(way)) {
					Files.createLink(target, source);
				} else {
					Files.createSymbolicLink(target, source.toAbsolutePath());
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return plain.value();
	}
}
