package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.FreshCopyLoader;

/**
 * Checks which exception types Ares copies as safe: the ones of the Java
 * runtime and of Ares always, and those of a test library only when that
 * library can be found.
 */
class ThrowableSetsTest {

	/** The binary name of the class under test. */
	private static final String SETS = ThrowableSets.class.getName();

	/** The class whose presence stands for JUnit 4. */
	private static final String JUNIT4 = "junit.framework.AssertionFailedError";

	/** The class whose presence stands for JUnit 5. */
	private static final String JUNIT5 = "org.junit.platform.commons.JUnitException";

	/** The class whose presence stands for AssertJ. */
	private static final String ASSERTJ = "org.assertj.core.api.Assertions";

	/** The class whose presence stands for opentest4j. */
	private static final String OPENTEST4J = "org.opentest4j.AssertionFailedError";

	/**
	 * Hides the test libraries from a class lookup: two of them are simply not
	 * found, and looking for the other two fails with an unexpected error.
	 */
	private static final class HidingLoader extends ClassLoader {

		/**
		 * Creates the loader on top of the given one.
		 *
		 * @param parent the loader that finds every other class
		 */
		private HidingLoader(ClassLoader parent) {
			super(parent);
		}

		/**
		 * Refuses the four library classes and asks the parent for the rest.
		 *
		 * @param name    the binary name of the class
		 * @param resolve whether to link the class
		 * @return the class
		 * @throws ClassNotFoundException for the JUnit 4 and AssertJ classes
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (JUNIT4.equals(name) || ASSERTJ.equals(name)) {
				throw new ClassNotFoundException(name);
			}
			if (JUNIT5.equals(name) || OPENTEST4J.equals(name)) {
				throw new IllegalStateException("the lookup of " + name + " is broken");
			}
			return super.loadClass(name, resolve);
		}
	}

	/**
	 * With every test library on the class path, the exception types of each
	 * library are safe.
	 */
	@Test
	void typesOfLibrariesOnTheClassPathAreSafe() {
		assertThat(ThrowableSets.SAFE_TYPES).containsAll(ThrowableSets.Java.SAFE_TYPES)
				.containsAll(ThrowableSets.Own.SAFE_TYPES).containsAll(ThrowableSets.JUnit4.SAFE_TYPES)
				.containsAll(ThrowableSets.JUnit5.SAFE_TYPES).containsAll(ThrowableSets.AssertJ.SAFE_TYPES)
				.containsAll(ThrowableSets.OpenTest4J.SAFE_TYPES);
	}

	/**
	 * A library that cannot be found, or whose lookup fails with an unexpected
	 * error, adds no safe type: only the types of the Java runtime and of Ares are
	 * left.
	 *
	 * @throws ReflectiveOperationException if the fresh copy cannot be read
	 */
	@Test
	void librariesThatCannotBeFoundAddNoSafeType() throws ReflectiveOperationException {
		Thread thread = Thread.currentThread();
		ClassLoader previous = thread.getContextClassLoader();
		FreshCopyLoader copies = new FreshCopyLoader(SETS);
		thread.setContextClassLoader(new HidingLoader(previous));
		Class<?> copy;
		try {
			copy = Class.forName(SETS, true, copies);
		} finally {
			thread.setContextClassLoader(previous);
		}

		Set<Object> expected = new HashSet<>(safeTypesOf(Class.forName(SETS + "$Java", true, copies)));
		expected.addAll(safeTypesOf(Class.forName(SETS + "$Own", true, copies)));
		assertThat(safeTypesOf(copy)).isEqualTo(expected).doesNotContainAnyElementsOf(ThrowableSets.JUnit5.SAFE_TYPES)
				.doesNotContainAnyElementsOf(ThrowableSets.OpenTest4J.SAFE_TYPES);
	}

	/**
	 * Reads the safe types a copy of a class holds.
	 *
	 * @param holder the class with the field
	 * @return its safe types
	 * @throws ReflectiveOperationException if the field cannot be read
	 */
	private static Set<Object> safeTypesOf(Class<?> holder) throws ReflectiveOperationException {
		Field field = holder.getDeclaredField("SAFE_TYPES");
		field.setAccessible(true);
		return new HashSet<>((Set<?>) field.get(null));
	}
}
