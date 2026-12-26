package de.tum.cit.ase.ares.integration.testuser.subject.presets.mockitoStatic;

import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Tries to redefine java.lang.System through Mockito, which the MOCKITO preset
 * must not make possible.
 */
public final class MockitoStaticPenguin {

	/** Not instantiable. */
	private MockitoStaticPenguin() {
	}

	/**
	 * Tries to redefine a JDK class with Mockito's static mocking.
	 *
	 * @return the mocked time.
	 */
	public static long mockTheClock() {
		try (MockedStatic<System> clock = Mockito.mockStatic(System.class)) {
			clock.when(System::currentTimeMillis).thenReturn(0L);
			return System.currentTimeMillis();
		}
	}
}
