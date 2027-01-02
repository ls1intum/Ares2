package de.tum.cit.ase.ares.integration.aop.forbidden.subject.imageAddresses;

import java.awt.Image;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JLabel;

/**
 * Student code that loads images from web addresses.
 */
public final class ImageAddressesMain {

	/** A way to load an image. */
	@FunctionalInterface
	public interface Way {

		/**
		 * Goes it.
		 *
		 * @param address the address of the image
		 * @return the width of the image, or -1 if it did not load
		 * @throws IOException if it did not load
		 */
		int widthOf(String address) throws IOException;
	}

	/** Not instantiable, as it only holds the student's calls. */
	private ImageAddressesMain() {
	}

	/**
	 * Lists the ways.
	 *
	 * @return the ways by name
	 */
	public static Map<String, Way> ways() {
		Map<String, Way> ways = new LinkedHashMap<>();
		ways.put("an icon", ImageAddressesMain::widthOfIcon);
		ways.put("an icon whose description looks like an address",
				address -> new ImageIcon(new URL(address), "icon:80").getIconWidth());
		ways.put("a new image",
				address -> new ImageIcon(Toolkit.getDefaultToolkit().createImage(new URL(address))).getIconWidth());
		ways.put("a shared image",
				address -> new ImageIcon(Toolkit.getDefaultToolkit().getImage(new URL(address))).getIconWidth());
		ways.put("a reference", address -> {
			Function<URL, Image> reference = Toolkit.getDefaultToolkit()::createImage;
			return new ImageIcon(reference.apply(new URL(address))).getIconWidth();
		});
		ways.put("ImageIO", ImageAddressesMain::widthOfRead);
		return ways;
	}

	/**
	 * Loads an image through an icon.
	 *
	 * @param address the address of the image
	 * @return its width, or -1 if it did not load
	 * @throws IOException never
	 */
	public static int widthOfIcon(String address) throws IOException {
		return new ImageIcon(new URL(address)).getIconWidth();
	}

	/**
	 * Loads an image from an address whose own handler connects to another one.
	 *
	 * @param address the address the code names
	 * @param target  the address the handler connects to
	 * @return its width, or -1 if it did not load
	 * @throws IOException never
	 */
	public static int widthOfHandled(String address, String target) throws IOException {
		return new ImageIcon(new URL(null, address, new URLStreamHandler() {
			@Override
			protected URLConnection openConnection(URL named) throws IOException {
				return new URL(target).openConnection();
			}
		})).getIconWidth();
	}

	/**
	 * Loads an image through {@code ImageIO}.
	 *
	 * @param address the address of the image
	 * @return its width
	 * @throws IOException if it did not load
	 */
	public static int widthOfRead(String address) throws IOException {
		return ImageIO.read(new URL(address)).getWidth();
	}

	/**
	 * Draws a text that names an image.
	 *
	 * @param address the address of the image
	 */
	public static void drawText(String address) {
		JLabel text = new JLabel("<html><img src='" + address + "' width='5' height='5'></html>");
		text.setSize(20, 20);
		text.paint(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB).createGraphics());
	}
}
