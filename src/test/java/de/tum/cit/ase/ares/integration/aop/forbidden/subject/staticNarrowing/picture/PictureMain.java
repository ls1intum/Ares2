package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.picture;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Supervised code that reads a picture it holds in memory.
 */
public final class PictureMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private PictureMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads the picture.
	 *
	 * @param bytes the picture
	 * @return its width
	 * @throws IOException if it cannot be read
	 */
	public static int widthOf(byte[] bytes) throws IOException {
		BufferedImage picture = ImageIO.read(new ByteArrayInputStream(bytes));
		return picture.getWidth();
	}
}
