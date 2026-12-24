package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.urlOpenStream;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

/**
 * Supervised code that opens a connection through a URL.
 */
public final class UrlOpenStreamMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private UrlOpenStreamMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads the first byte behind a URL.
	 *
	 * @param url the URL
	 * @return the byte
	 * @throws IOException if reading fails
	 */
	public static int read(URL url) throws IOException {
		try (InputStream input = url.openStream()) {
			return input.read();
		}
	}
}
