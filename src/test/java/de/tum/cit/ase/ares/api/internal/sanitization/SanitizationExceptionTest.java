package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Locale;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks the error Ares raises when reading the details of a failure crashed.
 */
class SanitizationExceptionTest {

	/**
	 * The error keeps the class whose failure was read and the crash, and its
	 * message and text name both.
	 */
	@Test
	void keepsOriginAndCauseAndNamesBoth() {
		IllegalStateException crash = new IllegalStateException("crash");

		SanitizationException failure = new SanitizationException(Integer.class, crash);
		String message = AdviceActionWording.inLocale(Locale.ENGLISH,
				() -> new SanitizationException(Integer.class, crash).getMessage());
		String expected = AdviceActionWording.inLocale(Locale.ENGLISH, () -> Messages
				.localized("sanitization.sanitization_exception_message", Integer.class.toString(), crash.toString()));

		assertSame(Integer.class, failure.getOriginClass());
		assertSame(crash, failure.getUnsafeCause());
		assertEquals(expected, message);
		assertEquals(failure.getMessage(), failure.toString());
	}
}
