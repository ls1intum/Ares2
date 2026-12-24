package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.classResource;

import java.io.IOException;
import java.io.InputStream;

/**
 * Supervised code that reads a class-path resource through its own class.
 */
public final class ClassResourceMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ClassResourceMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads the first byte of {@code data.txt} beside this class, the name a read
	 * rule of the policy lists.
	 *
	 * @return the byte, or -1 if the resource is missing or empty
	 * @throws IOException if reading fails
	 */
	public static int read() throws IOException {
		try (InputStream stream = ClassResourceMain.class.getResourceAsStream("data.txt")) {
			return stream == null ? -1 : stream.read();
		}
	}
}
