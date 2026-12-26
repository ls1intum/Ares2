package de.tum.cit.ase.ares.testutilities;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJAbstractAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;

/**
 * Writes and reads the settings a runtime backend checks against, and calls the
 * backend's hidden helpers. The settings class can exist twice at run time: the
 * instrumentation backend reads the copy of the JVM's own class loader, the
 * AspectJ backend the copy its own class loader finds. Reading the right copy
 * matters, because the backend writes only its own when it uses up a quota.
 */
public final class AdviceSettings {

	/** The binary name of the settings class. */
	private static final String SETTINGS = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";

	/** Prevents creating instances of this helper. */
	private AdviceSettings() {
	}

	/**
	 * Sets one setting in both copies.
	 *
	 * @param mode  the backend under test, passed on to the writer, which writes
	 *              both copies whatever it is
	 * @param name  the setting
	 * @param value its value
	 */
	public static void set(AOPMode mode, String name, Object value) {
		JavaAOPTestCase.setJavaAdviceSettingValue(name, value, "ARCHUNIT", mode.name());
	}

	/**
	 * Reads one setting from the copy the given backend reads.
	 *
	 * @param mode the backend
	 * @param name the setting
	 * @param <T>  the type of the setting
	 * @return its value there
	 */
	@SuppressWarnings("unchecked")
	public static <T> T read(AOPMode mode, String name) {
		try {
			Class<?> copy = mode == AOPMode.INSTRUMENTATION ? Class.forName(SETTINGS, false, null)
					: JavaAOPTestCaseSettings.class;
			Field field = copy.getDeclaredField(name);
			field.setAccessible(true);
			return (T) field.get(null);
		} catch (ReflectiveOperationException unreadable) {
			throw new IllegalStateException(unreadable);
		}
	}

	/**
	 * Resets the copy the instrumentation backend reads. Without the Ares agent
	 * there is no such copy and nothing to reset.
	 */
	public static void resetInstrumentationCopy() {
		try {
			Class.forName(SETTINGS, false, null).getMethod("reset").invoke(null);
		} catch (@SuppressWarnings("unused") ClassNotFoundException noAgent) {
			return;
		} catch (ReflectiveOperationException broken) {
			throw new IllegalStateException(broken);
		}
	}

	/**
	 * Remembers one setting in both copies, for a test that changes a setting no
	 * reset clears. Running the result writes each copy back as it was.
	 *
	 * @param name the setting
	 * @return the action that puts both copies back
	 */
	public static Runnable remember(String name) {
		Object instrumentationCopy = read(AOPMode.INSTRUMENTATION, name);
		Object aspectJCopy = read(AOPMode.ASPECTJ, name);
		return () -> {
			writeCopy(AOPMode.ASPECTJ, name, aspectJCopy);
			writeCopy(AOPMode.INSTRUMENTATION, name, instrumentationCopy);
		};
	}

	/**
	 * Writes one setting into the copy the given backend reads only.
	 *
	 * @param mode  the backend
	 * @param name  the setting
	 * @param value its value
	 */
	private static void writeCopy(AOPMode mode, String name, Object value) {
		try {
			Class<?> copy = mode == AOPMode.INSTRUMENTATION ? Class.forName(SETTINGS, false, null)
					: JavaAOPTestCaseSettings.class;
			Field field = copy.getDeclaredField(name);
			field.setAccessible(true);
			field.set(null, value);
		} catch (ReflectiveOperationException unwritable) {
			throw new IllegalStateException(unwritable);
		}
	}

	/**
	 * Calls a static method below public: in some runs the backend class comes from
	 * the JVM's own class loader, which lets no test in. A runtime exception it
	 * throws is passed on; anything else is wrapped.
	 *
	 * @param owner     the class declaring the method
	 * @param name      the method
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	@SuppressWarnings("unchecked")
	public static <T> T call(Class<?> owner, String name, Class<?>[] types, Object... arguments) {
		try {
			Method method = owner.getDeclaredMethod(name, types);
			method.setAccessible(true);
			return (T) method.invoke(null, arguments);
		} catch (InvocationTargetException thrown) {
			if (thrown.getCause() instanceof RuntimeException unchecked) {
				throw unchecked;
			}
			throw new IllegalStateException(thrown.getCause());
		} catch (ReflectiveOperationException missing) {
			throw new IllegalStateException(missing);
		}
	}

	/**
	 * Keeps the JVM's own copy of the instrumentation checks quiet on this thread
	 * while a test calls the application's copy. An active agent lets the JVM's
	 * copy watch the JDK calls the other one makes for its answer, such as listing
	 * a folder, and refuse them, as it cannot see that a check is running.
	 *
	 * @return the action that lets the JVM's copy check again
	 */
	public static Runnable pauseJvmCopy() {
		Class<?> jvmCopy;
		try {
			jvmCopy = Class.forName(JavaInstrumentationAdviceAbstractToolbox.class.getName(), true, null);
		} catch (ClassNotFoundException missing) {
			throw new IllegalStateException(missing);
		}
		if (jvmCopy == JavaInstrumentationAdviceAbstractToolbox.class) {
			return () -> {
			};
		}
		if (!AdviceSettings.<Boolean>call(jvmCopy, "enterAdvice", new Class<?>[0])) {
			throw new IllegalStateException("a check was already running on this thread");
		}
		return () -> call(jvmCopy, "exitAdvice", new Class<?>[0]);
	}

	/**
	 * Runs an action as if a check of the given backend were already running on
	 * this thread. The backends check only the outermost call, so a check the
	 * action starts is skipped; the mark is removed afterwards, also on failure.
	 *
	 * @param mode   the backend
	 * @param action the action
	 */
	public static void whileACheckRuns(AOPMode mode, Runnable action) {
		Class<?> base = mode == AOPMode.ASPECTJ ? JavaAspectJAbstractAdviceDefinitions.class
				: JavaInstrumentationAdviceAbstractToolbox.class;
		if (!AdviceSettings.<Boolean>call(base, "enterAdvice", new Class<?>[0])) {
			throw new IllegalStateException("a check was already running on this thread");
		}
		try {
			action.run();
		} finally {
			call(base, "exitAdvice", new Class<?>[0]);
		}
	}
}
