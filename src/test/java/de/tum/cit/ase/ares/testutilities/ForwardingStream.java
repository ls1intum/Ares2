package de.tum.cit.ase.ares.testutilities;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A stream like one of student code that passes everything on. It lies outside
 * the package of the Ares streams, which treat callers of their own package
 * differently.
 */
public final class ForwardingStream extends FilterInputStream {

	/**
	 * Creates a stream that passes everything on.
	 *
	 * @param target the stream that answers
	 */
	public ForwardingStream(InputStream target) {
		super(target);
	}

	/** Passes the question on through a method of its own. */
	@Override
	public int available() throws IOException {
		return remainingBytes();
	}

	/** Asks the other stream. */
	private int remainingBytes() throws IOException {
		return in.available();
	}
}
