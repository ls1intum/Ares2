package de.tum.cit.ase.ares.integration.testuser.subject.presets.guice;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;

/** Student code for the GUICE preset. */
public final class GuicePenguin {

	/** Not instantiable. */
	private GuicePenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		Injector injector = Guice.createInjector(new AbstractModule() {
			/** Binds {@code Greeter} to a fixed greeting. */
			@Override
			protected void configure() {
				bind(Greeter.class).toInstance(() -> "injected");
			}
		});
		return injector.getInstance(Greeter.class).greet();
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
