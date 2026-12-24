package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.dataFile;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Supervised code that opens a file and reads a number from it.
 */
public final class DataFileMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private DataFileMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads a number from a file through a data stream.
	 *
	 * @return the number read
	 * @throws IOException if reading fails
	 */
	public static int read() throws IOException {
		try (DataInputStream input = new DataInputStream(new FileInputStream("pom.xml"))) {
			return input.readInt();
		}
	}
}
