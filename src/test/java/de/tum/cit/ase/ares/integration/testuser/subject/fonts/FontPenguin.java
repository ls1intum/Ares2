package de.tum.cit.ase.ares.integration.testuser.subject.fonts;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Student code that draws text, and that asks about the folder in which the JDK
 * stores its list of fonts.
 */
public final class FontPenguin {

	/**
	 * Holds only static methods.
	 */
	private FontPenguin() {
	}

	/**
	 * Draws a word into a picture.
	 *
	 * @return whether a pixel changed
	 */
	public static boolean drawText() {
		BufferedImage picture = new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = picture.createGraphics();
		graphics.setFont(new Font("SansSerif", Font.PLAIN, 12));
		graphics.drawString("Hi", 5, 20);
		graphics.dispose();
		for (int x = 0; x < picture.getWidth(); x++) {
			for (int y = 0; y < picture.getHeight(); y++) {
				if ((picture.getRGB(x, y) & 0xffffff) != 0) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Asks whether the JDK has stored a list of fonts.
	 *
	 * @param home the home folder
	 * @return the answer
	 */
	public static boolean asksForTheFontFolder(String home) {
		return new File(home, ".java/fonts/fcinfo.properties").exists();
	}
}
