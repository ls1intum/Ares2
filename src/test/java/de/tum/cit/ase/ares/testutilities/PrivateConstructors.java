package de.tum.cit.ase.ares.testutilities;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;

/**
 * Calls the hidden constructor of a class that only offers static methods, so a
 * test can check that the class refuses to be created and how it says so.
 */
public final class PrivateConstructors {

	/** Not meant to be created; it only offers a static method. */
	private PrivateConstructors() {
	}

	/**
	 * Calls the constructor without parameters of a class and gives back what it
	 * threw.
	 *
	 * @param utility the class whose constructor is called
	 * @return the exception the constructor threw
	 * @throws IllegalStateException if the constructor is missing or throws nothing
	 */
	public static Throwable failureOf(Class<?> utility) {
		try {
			Constructor<?> constructor = utility.getDeclaredConstructor();
			constructor.setAccessible(true);
			constructor.newInstance();
		} catch (InvocationTargetException thrown) {
			return thrown.getCause();
		} catch (ReflectiveOperationException missing) {
			throw new IllegalStateException(missing);
		}
		throw new IllegalStateException(utility.getName() + " was created without a failure");
	}
}
