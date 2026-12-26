package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A character set of the supervised code that puts a link to another file where
 * the file is written when the JDK asks for its encoder.
 */
public final class LinkSwappingCharset extends Charset {

	/**
	 * Where the link goes, the file being opened.
	 */
	private final Path link;

	/**
	 * The file the link points to.
	 */
	private final Path target;

	/**
	 * Makes the character set.
	 *
	 * @param link   where the link goes
	 * @param target the file the link points to
	 */
	public LinkSwappingCharset(Path link, Path target) {
		super("x-link-swapping", new String[0]);
		this.link = link;
		this.target = target;
	}

	/**
	 * Tells that no other character set is contained.
	 *
	 * @param other the other character set
	 * @return {@code false}
	 */
	@Override
	public boolean contains(Charset other) {
		return false;
	}

	/**
	 * Puts the link in place, then returns the decoder of UTF-8.
	 *
	 * @return the decoder
	 */
	@Override
	public CharsetDecoder newDecoder() {
		swap();
		return StandardCharsets.UTF_8.newDecoder();
	}

	/**
	 * Puts the link in place, then returns the encoder of UTF-8.
	 *
	 * @return the encoder
	 */
	@Override
	public CharsetEncoder newEncoder() {
		swap();
		return StandardCharsets.UTF_8.newEncoder();
	}

	/**
	 * Puts the link in place.
	 */
	private void swap() {
		try {
			Files.createSymbolicLink(link, target.toAbsolutePath());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
