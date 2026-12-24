package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.classLoaderResource;

import java.io.IOException;
import java.io.InputStream;

/**
 * Supervised code that reads a class-path resource through a class loader.
 */
public final class ClassLoaderResourceMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ClassLoaderResourceMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads the first byte of {@code data.txt}, the name a read rule of the policy
	 * lists.
	 *
	 * @param loader the class loader to ask
	 * @return the byte, or -1 if the resource is missing or empty
	 * @throws IOException if reading fails
	 */
	public static int read(ClassLoader loader) throws IOException {
		try (InputStream stream = loader.getResourceAsStream("data.txt")) {
			return stream == null ? -1 : stream.read();
		}
	}
}
