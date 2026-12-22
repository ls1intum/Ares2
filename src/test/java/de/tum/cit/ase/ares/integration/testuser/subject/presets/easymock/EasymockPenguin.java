package de.tum.cit.ase.ares.integration.testuser.subject.presets.easymock;

import org.easymock.EasyMock;

/** Student code for the EASYMOCK preset. */
public final class EasymockPenguin {

	/** Not instantiable. */
	private EasymockPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		Greeter greeter = EasyMock.mock(Greeter.class);
		EasyMock.expect(greeter.greet()).andReturn("mocked");
		EasyMock.replay(greeter);
		String greeting = greeter.greet();
		EasyMock.verify(greeter);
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
