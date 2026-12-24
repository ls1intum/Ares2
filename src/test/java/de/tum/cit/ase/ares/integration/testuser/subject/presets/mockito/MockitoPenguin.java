package de.tum.cit.ase.ares.integration.testuser.subject.presets.mockito;

import org.mockito.Mockito;

/** Student code for the MOCKITO preset. */
public final class MockitoPenguin {

	/** Not instantiable. */
	private MockitoPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		Greeter greeter = Mockito.mock(Greeter.class);
		Mockito.when(greeter.greet()).thenReturn("mocked");
		String greeting = greeter.greet();
		Mockito.verify(greeter).greet();
		return greeting;
	}

	/** A small service for the library to mock or inject. */
	public interface Greeter {

		/**
		 * Returns a greeting.
		 *
		 * @return the greeting.
		 */
		String greet();
	}
}
