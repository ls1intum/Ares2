package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;

class JupiterSecurityExtensionResetTest {

	@Test
	void validResetIsInvoked() {
		Resettable.resetCalled = false;
		assertDoesNotThrow(() -> JupiterSecurityExtension.resetSettingsInClass(Resettable.class));
		if (!Resettable.resetCalled) {
			throw new AssertionError("reset was not invoked");
		}
	}

	@Test
	void missingResetMethodFailsClosed() {
		SecurityException failure = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.resetSettingsInClass(MissingReset.class));
		assertInstanceOf(NoSuchMethodException.class, failure.getCause());
	}

	@Test
	void exceptionFromResetFailsClosed() {
		SecurityException failure = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.resetSettingsInClass(ThrowingReset.class));
		assertInstanceOf(InvocationTargetException.class, failure.getCause());
	}

	@Test
	void inaccessibleResetMethodFailsClosed() throws Exception {
		Method inaccessible = mock(Method.class);
		doThrow(new IllegalAccessException("denied")).when(inaccessible).invoke(null);

		SecurityException failure = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.resetSettingsWithMethod(inaccessible));
		assertInstanceOf(IllegalAccessException.class, failure.getCause());
	}

	/**
	 * Resetting by class runs a reset method that is private, which works only
	 * because the extension makes it accessible first.
	 */
	@Test
	void privateResetMethodIsInvokedByClass() {
		PrivateReset.resetCalled = false;

		JupiterSecurityExtension.resetSettings(PrivateReset.class);

		assertTrue(PrivateReset.resetCalled);
	}

	/** Resetting by class fails closed when there is no reset method. */
	@Test
	void missingResetMethodByClassFailsClosed() {
		SecurityException failure = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.resetSettings(MissingReset.class));
		assertInstanceOf(NoSuchMethodException.class, failure.getCause());
	}

	/** Resetting by class fails closed when the reset method throws. */
	@Test
	void exceptionFromResetByClassFailsClosed() {
		SecurityException failure = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.resetSettings(ThrowingReset.class));
		assertInstanceOf(InvocationTargetException.class, failure.getCause());
	}

	/** Has a private reset method that records that it ran. */
	private static final class PrivateReset {
		/** Whether the reset method ran. */
		private static boolean resetCalled;

		/** Records that it ran. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		private static void reset() {
			resetCalled = true;
		}
	}

	private static final class Resettable {
		private static boolean resetCalled;

		public static void reset() {
			resetCalled = true;
		}
	}

	private static final class MissingReset {
	}

	private static final class ThrowingReset {
		public static void reset() {
			throw new IllegalStateException("reset failed");
		}
	}
}
