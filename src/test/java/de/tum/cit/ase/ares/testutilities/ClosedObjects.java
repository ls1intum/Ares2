package de.tum.cit.ase.ares.testutilities;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Makes objects of JDK classes that plain reflection may not open, so a test
 * can reach the fallback a check uses for such classes. It works through the
 * JDK's unsupported low-level access class, which the test JVM opens.
 */
public final class ClosedObjects {

	/** Prevents creating instances of this helper. */
	private ClosedObjects() {
	}

	/**
	 * Creates an object of a class without running any of its constructors, so
	 * every field holds its default value.
	 *
	 * @param type the class
	 * @return the new object
	 * @throws ReflectiveOperationException if the low-level access is missing
	 */
	public static Object allocate(Class<?> type) throws ReflectiveOperationException {
		Object unsafe = unsafe();
		return unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, type);
	}

	/**
	 * Writes an object into a field of another object, past the access rules.
	 *
	 * @param owner the object holding the field
	 * @param field the field, which must hold objects
	 * @param value the value to write
	 * @throws ReflectiveOperationException if the low-level access is missing
	 */
	public static void put(Object owner, Field field, Object value) throws ReflectiveOperationException {
		Object unsafe = unsafe();
		long offset = (Long) unsafe.getClass().getMethod("objectFieldOffset", Field.class).invoke(unsafe, field);
		unsafe.getClass().getMethod("putObject", Object.class, long.class, Object.class).invoke(unsafe, owner, offset,
				value);
	}

	/**
	 * Creates a virtual thread that is not started. Virtual threads exist from Java
	 * 21 on, so they are reached by reflection while the tests compile for 17.
	 *
	 * @param task the task the thread would run
	 * @return the thread
	 * @throws ReflectiveOperationException if this JDK has no virtual threads
	 */
	public static Thread unstartedVirtualThread(Runnable task) throws ReflectiveOperationException {
		Object builder = Thread.class.getMethod("ofVirtual").invoke(null);
		Method unstarted = Class.forName("java.lang.Thread$Builder").getMethod("unstarted", Runnable.class);
		return (Thread) unstarted.invoke(builder, task);
	}

	/**
	 * Reads the JDK's single low-level access object.
	 *
	 * @return the access object
	 * @throws ReflectiveOperationException if it is missing
	 */
	private static Object unsafe() throws ReflectiveOperationException {
		Field instance = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
		instance.setAccessible(true);
		return instance.get(null);
	}
}
