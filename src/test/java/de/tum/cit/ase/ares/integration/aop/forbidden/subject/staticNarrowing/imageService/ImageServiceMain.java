package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.imageService;

import java.io.File;
import java.io.IOException;

import javax.imageio.spi.ImageInputStreamSpi;
import javax.imageio.stream.ImageInputStream;

/**
 * Supervised code that opens a file through an image service.
 */
public final class ImageServiceMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ImageServiceMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads a number from a file the service opens.
	 *
	 * @param service the image service
	 * @return the number read
	 * @throws IOException if reading fails
	 */
	public static int read(ImageInputStreamSpi service) throws IOException {
		try (ImageInputStream input = service.createInputStreamInstance(new File("pom.xml"))) {
			return input.readInt();
		}
	}
}
