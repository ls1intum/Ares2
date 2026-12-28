package de.tum.cit.ase.ares.testutilities;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A stream like one of student code that reads on by itself while something
 * waits. It lies outside the package of the Ares streams, which treat callers
 * of their own package differently.
 */
public final class CollectingStream extends FilterInputStream {

	/**
	 * Creates a stream that collects what waits.
	 *
	 * @param source the stream to read
	 */
	public CollectingStream(InputStream source) {
		super(source);
	}

	/** Reads as long as something waits and the array has room. */
	@Override
	public int read(byte[] target, int offset, int length) throws IOException {
		int count = 0;
		while (count < length && in.available() > 0) {
			target[offset + count++] = (byte) in.read();
		}
		return count == 0 ? -1 : count;
	}
}
