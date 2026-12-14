package de.tum.cit.ase.ares.api.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Checks the error that stands in for an exception of a type Ares does not
 * trust, so feedback can show it without running the student's code again.
 */
class UnexpectedExceptionErrorTest {

	/** Nothing to wrap gives nothing back. */
	@Test
	void wrapsNothingIntoNothing() {
		assertNull(UnexpectedExceptionError.wrap(null));
	}

	/**
	 * The wrapper keeps the type, the text, the stack trace, the cause and every
	 * suppressed exception of the original, and wraps the cause and the suppressed
	 * exceptions too where their type is unknown as well.
	 */
	@Test
	void keepsWhatTheOriginalSays() {
		UnknownFailure original = new UnknownFailure("unknown", new UnknownFailure("cause", null));
		original.addSuppressed(new UnknownFailure("first", null));
		original.addSuppressed(new UnknownFailure("second", null));

		UnexpectedExceptionError wrapped = UnexpectedExceptionError.wrap(original);

		assertEquals(UnknownFailure.class, wrapped.getOriginalType());
		assertEquals(original.toString(), wrapped.getMessage());
		assertArrayEquals(original.getStackTrace(), wrapped.getStackTrace());
		assertWrapped("cause", wrapped.getCause());
		assertEquals(2, wrapped.getSuppressed().length);
		assertWrapped("first", wrapped.getSuppressed()[0]);
		assertWrapped("second", wrapped.getSuppressed()[1]);
	}

	/**
	 * Checks that an exception of the unknown type was replaced by a wrapper that
	 * still names its type and its message.
	 *
	 * @param message the message of the original
	 * @param actual  what took its place
	 */
	private static void assertWrapped(String message, Throwable actual) {
		UnexpectedExceptionError wrapper = assertInstanceOf(UnexpectedExceptionError.class, actual);
		assertEquals(UnknownFailure.class, wrapper.getOriginalType());
		assertEquals(UnknownFailure.class.getName() + ": " + message, wrapper.getMessage());
	}

	/**
	 * Creating the error directly requires the type, the stack trace and the
	 * suppressed list.
	 */
	@Test
	void createRequiresTheTypeTheStackTraceAndTheSuppressedList() {
		StackTraceElement[] trace = new StackTraceElement[0];
		Throwable[] suppressed = new Throwable[0];

		assertThrows(NullPointerException.class,
				() -> UnexpectedExceptionError.create(null, "message", null, trace, suppressed));
		assertThrows(NullPointerException.class,
				() -> UnexpectedExceptionError.create(UnknownFailure.class, "message", null, null, suppressed));
		assertThrows(NullPointerException.class,
				() -> UnexpectedExceptionError.create(UnknownFailure.class, "message", null, trace, null));
		assertEquals(UnknownFailure.class, UnexpectedExceptionError
				.create(UnknownFailure.class, "message", null, trace, suppressed).getOriginalType());
	}

	/** An exception type Ares knows nothing about. */
	private static final class UnknownFailure extends Exception {

		/** The version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the exception.
		 *
		 * @param message the message
		 * @param cause   the cause
		 */
		UnknownFailure(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
