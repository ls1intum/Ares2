package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.dynamic.loading.ClassInjector;
import net.bytebuddy.dynamic.loading.ClassInjector.UsingUnsafe.Factory;

import de.tum.cit.ase.ares.testutilities.AdviceSettings;

class JavaInstrumentationAgentBootstrapTest {

	/**
	 * Drops the transformation failure a test recorded on purpose, which the agent
	 * otherwise keeps for good and which would fail every later activation.
	 *
	 * @throws ReflectiveOperationException If the field cannot be reached.
	 */
	@AfterEach
	void forgetRecordedFailure() throws ReflectiveOperationException {
		java.lang.reflect.Field permanentFailure = JavaInstrumentationAgent.class.getDeclaredField("PERMANENT_FAILURE");
		permanentFailure.setAccessible(true);
		((java.util.concurrent.atomic.AtomicReference<?>) permanentFailure.get(null)).set(null);
	}

	@Test
	void nullBootstrapInjectorFailsClosed() throws Exception {
		Factory factory = mock(Factory.class);
		when(factory.make(isNull(), isNull())).thenReturn((ClassInjector) null);
		Method method = JavaInstrumentationAgent.class.getDeclaredMethod("putToolboxOnBootClassLoader", Factory.class);
		method.setAccessible(true);
		InvocationTargetException wrapper = assertThrows(InvocationTargetException.class,
				() -> method.invoke(null, factory));
		assertInstanceOf(SecurityException.class, wrapper.getCause());
	}

	@Test
	void reportedTransformationFailureIsConsumedAfterItIsSurfaced() throws Exception {
		java.lang.reflect.Field listenerField = JavaInstrumentationAgent.class
				.getDeclaredField("TRANSFORMATION_FAILURE_LISTENER");
		listenerField.setAccessible(true);
		AgentBuilder.Listener listener = (AgentBuilder.Listener) listenerField.get(null);
		listener.onError("example.Broken", getClass().getClassLoader(), null, false,
				new IllegalStateException("deliberate test failure"));

		assertThrows(SecurityException.class, JavaInstrumentationAgent::throwIfTransformationFailed);
		assertDoesNotThrow(JavaInstrumentationAgent::throwIfTransformationFailed);
	}

	/**
	 * The types of the helper that loads classes into the JVM's own class loader.
	 */
	private static final Class<?>[] INJECTION = new Class<?>[] { ClassInjector.class, Map.class };

	/** A class loader that finds no class at all, not even one of the JDK. */
	private static final class EmptyLoader extends ClassLoader {

		/** Creates the loader without a parent. */
		private EmptyLoader() {
			super(null);
		}

		/**
		 * Finds nothing.
		 *
		 * @param name    the class looked for
		 * @param resolve whether to link it
		 * @return never
		 * @throws ClassNotFoundException always
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			throw new ClassNotFoundException(name);
		}
	}

	/**
	 * A load that keeps failing is tried three times and then refused.
	 *
	 * @throws Exception if the helper cannot be called
	 */
	@Test
	void aFailingLoadIsTriedThreeTimes() throws Exception {
		ClassInjector injector = mock(ClassInjector.class);
		Map<String, byte[]> classes = Map.of("example.Missing", new byte[0]);
		when(injector.injectRaw(classes)).thenThrow(new IllegalStateException("cannot load"));
		SecurityException refused = assertThrows(SecurityException.class, () -> AdviceSettings
				.call(JavaInstrumentationAgent.class, "injectClassesSafely", INJECTION, injector, classes));
		assertInstanceOf(IllegalStateException.class, refused.getCause());
		verify(injector, times(3)).injectRaw(classes);
	}

	/**
	 * A load interrupted while it waits to try again is refused at once, and the
	 * interruption is kept for the caller.
	 *
	 * @throws Exception if the helper cannot be called
	 */
	@Test
	void anInterruptedLoadIsRefusedAtOnce() throws Exception {
		ClassInjector injector = mock(ClassInjector.class);
		Map<String, byte[]> classes = Map.of("example.Missing", new byte[0]);
		when(injector.injectRaw(classes)).thenThrow(new IllegalStateException("cannot load"));
		Thread.currentThread().interrupt();
		try {
			SecurityException refused = assertThrows(SecurityException.class, () -> AdviceSettings
					.call(JavaInstrumentationAgent.class, "injectClassesSafely", INJECTION, injector, classes));
			assertInstanceOf(InterruptedException.class, refused.getCause());
			assertTrue(Thread.currentThread().isInterrupted());
		} finally {
			Thread.interrupted();
		}
		verify(injector, times(1)).injectRaw(classes);
	}

	/**
	 * A load that works is done once, after checking each class can be found.
	 *
	 * @throws Exception if the helper cannot be called
	 */
	@Test
	void aWorkingLoadIsDoneOnce() throws Exception {
		ClassInjector injector = mock(ClassInjector.class);
		Map<String, byte[]> classes = Map.of(String.class.getName(), new byte[0]);
		assertDoesNotThrow(() -> AdviceSettings.call(JavaInstrumentationAgent.class, "injectClassesSafely", INJECTION,
				injector, classes));
		verify(injector, times(1)).injectRaw(classes);
	}

	/**
	 * Asking a record for a method it does not have does nothing, and nobody may
	 * create the agent itself.
	 *
	 * @throws ReflectiveOperationException if the agent has no hidden constructor
	 */
	@Test
	void theAgentIgnoresAMissingRecordMethodAndCannotBeCreated() throws ReflectiveOperationException {
		assertDoesNotThrow(() -> AdviceSettings.call(JavaInstrumentationAgent.class, "callWeaveRecord",
				new Class<?>[] { Object.class, String.class }, new Object(), "noSuchMethod"));
		Constructor<JavaInstrumentationAgent> hidden = JavaInstrumentationAgent.class.getDeclaredConstructor();
		hidden.setAccessible(true);
		InvocationTargetException wrapper = assertThrows(InvocationTargetException.class, hidden::newInstance);
		assertInstanceOf(SecurityException.class, wrapper.getCause());
	}

	/**
	 * The default temporary folder is unknown when the setting naming it is missing
	 * or names a folder that does not exist.
	 */
	@Test
	void aMissingTempFolderIsUnknown() {
		String previous = System.getProperty("java.io.tmpdir");
		try {
			System.clearProperty("java.io.tmpdir");
			assertNull(AdviceSettings.call(JavaInstrumentationAgent.class, "resolveDefaultTempDirectory",
					new Class<?>[0]));
			System.setProperty("java.io.tmpdir", previous + "/no-such-folder-" + System.nanoTime());
			assertNull(AdviceSettings.call(JavaInstrumentationAgent.class, "resolveDefaultTempDirectory",
					new Class<?>[0]));
		} finally {
			System.setProperty("java.io.tmpdir", previous);
		}
	}

	/**
	 * Preparing a class or a setting that a class loader cannot find is skipped
	 * quietly, and a missing or blank package registers nothing.
	 *
	 * @throws ReflectiveOperationException if the package set cannot be read
	 */
	@Test
	void missingClassesAndPackagesAreSkipped() throws ReflectiveOperationException {
		assertDoesNotThrow(() -> AdviceSettings.call(JavaInstrumentationAgent.class, "initialiseIfPresent",
				new Class<?>[] { String.class, ClassLoader.class }, "example.NoSuchClass", null));
		assertDoesNotThrow(() -> AdviceSettings.call(JavaInstrumentationAgent.class, "publishFrozenTempDirectory",
				new Class<?>[] { String.class, ClassLoader.class }, "/tmp", new EmptyLoader()));
		java.lang.reflect.Field packagesField = JavaInstrumentationAgent.class
				.getDeclaredField("INSTRUMENTED_CALL_SITE_PACKAGES");
		packagesField.setAccessible(true);
		Set<?> packages = (Set<?>) packagesField.get(null);
		Set<Object> before = Set.copyOf(packages);
		JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(null);
		JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(" ");
		assertEquals(before, Set.copyOf(packages));
	}
}
