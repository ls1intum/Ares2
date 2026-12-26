package example.resource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.ResourceBundle;

/**
 * Stands for a library on the class path that looks up its own files there.
 */
public final class ResourceLibrary {

	/**
	 * Prevents instantiation of this utility class.
	 */
	private ResourceLibrary() {
	}

	/**
	 * Looks a file up on the class path.
	 *
	 * @param name the name of the file
	 * @return its address, or {@code null} if there is none
	 */
	public static URL find(String name) {
		return ResourceLibrary.class.getClassLoader().getResource(name);
	}

	/**
	 * Looks a file up through a class loader made for one folder.
	 *
	 * @param folder the address of the folder
	 * @param name   the name of the file
	 * @return its address, or {@code null} if there is none
	 */
	public static URL findBelow(URL folder, String name) {
		try (URLClassLoader loader = new URLClassLoader(new URL[] { folder }, null)) {
			return loader.getResource(name);
		} catch (IOException failed) {
			throw new UncheckedIOException(failed);
		}
	}

	/**
	 * Counts the files with this name on the class path.
	 *
	 * @param name the name of the files
	 * @return how many there are
	 */
	public static int count(String name) {
		try {
			return Collections.list(ResourceLibrary.class.getClassLoader().getResources(name)).size();
		} catch (IOException failed) {
			throw new UncheckedIOException(failed);
		}
	}

	/**
	 * Looks a file up on the class path and reads it.
	 *
	 * @param name the name of the file
	 * @return its text
	 */
	public static String read(String name) {
		try (InputStream input = find(name).openStream()) {
			return new String(input.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException failed) {
			throw new UncheckedIOException(failed);
		}
	}

	/**
	 * Reads a word from a resource bundle, which the JDK is not to remember from an
	 * earlier test.
	 *
	 * @param bundle the name of the bundle
	 * @return the word
	 */
	public static String word(String bundle) {
		ResourceBundle.clearCache(ResourceLibrary.class.getClassLoader());
		return ResourceBundle.getBundle(bundle).getString("word");
	}
}
