package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.util.Locale;

/** Student code that changes the language of the whole JVM. */
public final class LanguageChanger {

	/** Prevents instances of this utility class. */
	private LanguageChanger() {
	}

	/** Makes Italian the default for everything. */
	public static void chooseItalian() {
		Locale.setDefault(Locale.ITALY);
	}
}
