package de.tum.cit.ase.ares.testutilities;

import java.io.IOException;
import java.io.InputStream;

/**
 * Loads a second, fresh copy of the classes whose names start with a given
 * prefix, and leaves every other class to the usual class loader. A test uses
 * it to run the start-up code of a class again under conditions it chose,
 * because the first copy has already run its start-up code once.
 */
public final class FreshCopyLoader extends ClassLoader {

	/** The start of the binary names this loader defines itself. */
	private final String prefix;

	/**
	 * Creates a loader that copies the classes named with the given start.
	 *
	 * @param prefix the start of the binary names to copy, for example a class
	 *               name, which also covers its nested classes
	 */
	public FreshCopyLoader(String prefix) {
		super(FreshCopyLoader.class.getClassLoader());
		this.prefix = prefix;
	}

	/**
	 * Gives back the copy of a class named with the prefix, defining it the first
	 * time, and asks the usual class loader for any other class.
	 *
	 * @param name    the binary name of the class
	 * @param resolve whether to link the class
	 * @return the class
	 * @throws ClassNotFoundException if there is no such class
	 */
	@Override
	protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
		if (!name.startsWith(prefix)) {
			return super.loadClass(name, resolve);
		}
		synchronized (getClassLoadingLock(name)) {
			Class<?> loaded = findLoadedClass(name);
			if (loaded == null) {
				loaded = defineCopy(name);
			}
			if (resolve) {
				resolveClass(loaded);
			}
			return loaded;
		}
	}

	/**
	 * Reads the compiled file of a class through the usual class loader and defines
	 * it again in this loader, with a known origin, so a coverage agent records the
	 * copy too.
	 *
	 * @param name the binary name of the class
	 * @return the new copy
	 * @throws ClassNotFoundException if the compiled file cannot be read
	 */
	private Class<?> defineCopy(String name) throws ClassNotFoundException {
		try (InputStream compiled = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
			if (compiled == null) {
				throw new ClassNotFoundException(name);
			}
			byte[] bytes = compiled.readAllBytes();
			return defineClass(name, bytes, 0, bytes.length, FreshCopyLoader.class.getProtectionDomain());
		} catch (IOException unreadable) {
			throw new ClassNotFoundException(name, unreadable);
		}
	}
}
