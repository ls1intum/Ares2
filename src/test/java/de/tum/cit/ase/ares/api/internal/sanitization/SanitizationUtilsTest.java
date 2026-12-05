package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.util.UnexpectedExceptionError;

/**
 * Checks the helpers that copy the cleaned details of a failure onto a new
 * failure and that turn a crash while cleaning into one known error.
 */
class SanitizationUtilsTest {

	/** A stack trace line that no real failure here has. */
	private static final StackTraceElement[] STACK_TRACE = { new StackTraceElement("Some", "where", "Some.java", 7) };

	/** No suppressed failures. */
	private static final Throwable[] NONE = {};

	/**
	 * Details that were not cleaned yet are cleaned before they are copied, so an
	 * unknown cause arrives wrapped.
	 */
	@Test
	void uncleanedDetailsAreCleanedBeforeCopying() {
		ThrowableInfo info = info(new ThrowableSanitizerTest.UnknownFailure("inner", null), NONE);
		RuntimeException target = new RuntimeException("target");

		SanitizationUtils.copyThrowableInfoSafe(info, target);

		assertTrue(info.isSanitized());
		assertInstanceOf(UnexpectedExceptionError.class, target.getCause());
		assertArrayEquals(STACK_TRACE, target.getStackTrace());
	}

	/** A target whose cause is still free gets the cause. */
	@Test
	void freeCauseIsSet() {
		IllegalStateException cause = new IllegalStateException("inner");
		RuntimeException target = new RuntimeException("target");

		SanitizationUtils.copyThrowableInfoSafe(info(cause, NONE).sanitize(), target);

		assertSame(IllegalStateException.class, target.getCause().getClass());
		assertEquals(0, target.getSuppressed().length);
	}

	/**
	 * A target whose cause was fixed to nothing cannot take the cause, so it is
	 * kept as a suppressed failure.
	 */
	@Test
	void fixedEmptyCauseKeepsTheCauseAsSuppressed() {
		RuntimeException target = new RuntimeException("target", null);

		SanitizationUtils.copyThrowableInfoSafe(info(new IllegalStateException("inner"), NONE).sanitize(), target);

		assertNull(target.getCause());
		assertEquals(1, target.getSuppressed().length);
		assertEquals("inner", target.getSuppressed()[0].getMessage());
	}

	/** A target that already has a cause keeps it. */
	@Test
	void existingCauseIsKept() {
		IllegalArgumentException existing = new IllegalArgumentException("existing");
		RuntimeException target = new RuntimeException("target", existing);

		SanitizationUtils.copyThrowableInfoSafe(info(new IllegalStateException("inner"), NONE).sanitize(), target);

		assertSame(existing, target.getCause());
		assertEquals(0, target.getSuppressed().length);
	}

	/** Suppressed failures are added to a target that has none. */
	@Test
	void suppressedFailuresAreAddedToATargetWithoutAny() {
		RuntimeException target = new RuntimeException("target");

		SanitizationUtils.copyThrowableInfoSafe(info(null, new Throwable[] { new IllegalStateException("s") }), target);

		assertEquals(1, target.getSuppressed().length);
		assertEquals("s", target.getSuppressed()[0].getMessage());
	}

	/** A target that already has suppressed failures keeps only its own. */
	@Test
	void targetWithSuppressedFailuresKeepsOnlyItsOwn() {
		IllegalArgumentException own = new IllegalArgumentException("own");
		RuntimeException target = new RuntimeException("target");
		target.addSuppressed(own);

		SanitizationUtils.copyThrowableInfoSafe(info(null, new Throwable[] { new IllegalStateException("s") }), target);

		assertArrayEquals(new Throwable[] { own }, target.getSuppressed());
	}

	/** Copying from a failure copies its stack trace. */
	@Test
	void copyingFromAFailureCopiesItsStackTrace() {
		IllegalStateException source = new IllegalStateException("source");
		source.setStackTrace(STACK_TRACE);
		RuntimeException target = new RuntimeException("target");

		SanitizationUtils.copyThrowableInfoSafe(source, target);

		assertArrayEquals(STACK_TRACE, target.getStackTrace());
	}

	/** Only a suffix at the very end is removed. */
	@Test
	void removeSuffixMatchingOnlyRemovesASuffixAtTheEnd() {
		assertEquals("abc", SanitizationUtils.removeSuffixMatching("abcdef", "def"));
		assertNull(SanitizationUtils.removeSuffixMatching("abcdef", "xyz"));
		assertNull(SanitizationUtils.removeSuffixMatching("abcdefg", "def"));
	}

	/** A cleaning error is passed on as it is. */
	@Test
	void sanitizationExceptionIsPassedOnUnchanged() {
		SanitizationException failure = new SanitizationException(String.class, new IllegalStateException("x"));

		SanitizationException thrown = assertThrows(SanitizationException.class,
				() -> SanitizationUtils.sanitizeWithinScopeOf(Integer.class, () -> {
					throw failure;
				}));

		assertSame(failure, thrown);
	}

	/**
	 * Any other crash while cleaning becomes a cleaning error naming the class of
	 * the object that was cleaned.
	 */
	@Test
	void otherCrashBecomesASanitizationExceptionForTheScope() {
		IllegalStateException crash = new IllegalStateException("crash");

		SanitizationException thrown = assertThrows(SanitizationException.class,
				() -> SanitizationUtils.sanitizeWithinScopeOf("scope object", () -> {
					throw crash;
				}));

		assertSame(String.class, thrown.getOriginClass());
		assertSame(crash, thrown.getUnsafeCause());
	}

	/**
	 * Builds the details of a failure with the given cause and suppressed failures,
	 * not yet cleaned.
	 *
	 * @param cause      the cause, or {@code null}
	 * @param suppressed the suppressed failures
	 * @return the details
	 */
	private static ThrowableInfo info(Throwable cause, Throwable[] suppressed) {
		return ThrowableInfo.of(RuntimeException.class, "message", cause, STACK_TRACE, suppressed, Map.of());
	}
}
