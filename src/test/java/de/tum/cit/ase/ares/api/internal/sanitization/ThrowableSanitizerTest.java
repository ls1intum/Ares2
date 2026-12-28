package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.HttpRetryException;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.IllformedLocaleException;
import java.util.List;
import java.util.Map;
import java.util.MissingResourceException;

import org.assertj.core.api.SoftAssertionError;
import org.assertj.core.description.TextDescription;
import org.assertj.core.error.AssertJMultipleFailuresError;
import org.assertj.core.error.MultipleAssertionsError;
import org.junit.experimental.theories.internal.ParameterizedAssertionError;
import org.junit.internal.ArrayComparisonFailure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;
import org.opentest4j.TestAbortedException;

import de.tum.cit.ase.ares.api.internal.PrivilegedException;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.UnexpectedExceptionError;

/**
 * Checks that cleaning a failure before it is reported (sanitizing) gives a
 * fresh copy with the same visible content, for every kind of failure Ares
 * knows by name, and wraps every other kind in an
 * {@link UnexpectedExceptionError}.
 */
class ThrowableSanitizerTest {

	/** A failure type Ares does not know, as student code may throw it. */
	static class UnknownFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/** Creates the failure without a message. */
		UnknownFailure() {
			super();
		}

		/**
		 * Creates the failure with a message and a cause.
		 *
		 * @param message the message
		 * @param cause   the cause
		 */
		UnknownFailure(String message, Throwable cause) {
			super(message, cause);
		}
	}

	/** Nothing to clean gives nothing back. */
	@Test
	void nullStaysNull() {
		assertNull(ThrowableSanitizer.sanitize(null));
	}

	/** A failure that is already Ares' own wrapper comes back unchanged. */
	@Test
	void unexpectedExceptionErrorIsReturnedAsItIs() {
		UnexpectedExceptionError original = UnexpectedExceptionError.wrap(new IllegalStateException("x"));

		assertSame(original, ThrowableSanitizer.sanitize(original));
	}

	/**
	 * An assertion failure with only a message stays one, keeps its message and
	 * gets a cleaned copy of its cause.
	 */
	@Test
	void assertionFailedErrorWithMessageKeepsMessageAndCause() {
		AssertionFailedError original = new AssertionFailedError("values differ", new IllegalStateException("inner"));

		AssertionFailedError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertFalse(result.isExpectedDefined());
		assertFalse(result.isActualDefined());
		assertCleanedCopy(original.getCause(), result.getCause());
		assertEquals(0, result.getSuppressed().length);
	}

	/**
	 * An assertion failure with expected and actual values keeps both as their
	 * text, so no student object reaches the report.
	 */
	@Test
	void assertionFailedErrorWithValuesKeepsTheirText() {
		AssertionFailedError original = new AssertionFailedError("values differ", 42, List.of("a"),
				new IllegalStateException("inner"));

		AssertionFailedError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertTrue(result.isExpectedDefined());
		assertTrue(result.isActualDefined());
		assertEquals("42", result.getExpected().getValue());
		assertEquals("[a]", result.getActual().getValue());
		assertCleanedCopy(original.getCause(), result.getCause());
	}

	/** An initializer failure with a message keeps it. */
	@Test
	void exceptionInInitializerErrorWithMessage() {
		ExceptionInInitializerError original = new ExceptionInInitializerError("static block failed");

		ExceptionInInitializerError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertNull(result.getException());
	}

	/** An initializer failure caused by an exception keeps a cleaned copy of it. */
	@Test
	void exceptionInInitializerErrorWithException() {
		ExceptionInInitializerError original = new ExceptionInInitializerError(new IllegalStateException("inner"));

		ExceptionInInitializerError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertCleanedCopy(original.getException(), result.getException());
	}

	/** An initializer failure without message or exception stays empty. */
	@Test
	void exceptionInInitializerErrorWithoutAnything() {
		ExceptionInInitializerError original = new ExceptionInInitializerError();

		ExceptionInInitializerError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertNull(result.getException());
	}

	/**
	 * An empty new message counts as no message, so the exception is kept as the
	 * cause.
	 */
	@Test
	void exceptionInInitializerErrorWithEmptyNewMessageKeepsTheException() {
		ExceptionInInitializerError original = new ExceptionInInitializerError(new IllegalStateException("inner"));

		Throwable result = ThrowableSanitizer.sanitize(original, info -> "");

		assertInstanceOf(ExceptionInInitializerError.class, result);
		assertCleanedCopy(original.getException(), ((ExceptionInInitializerError) result).getException());
	}

	/**
	 * A new message wins over the exception, which then cannot be the cause any
	 * more and is kept as a suppressed failure instead.
	 */
	@Test
	void exceptionInInitializerErrorWithNewMessageKeepsTheExceptionAsSuppressed() {
		ExceptionInInitializerError original = new ExceptionInInitializerError(new IllegalStateException("inner"));

		Throwable result = ThrowableSanitizer.sanitize(original, info -> "new text");

		assertInstanceOf(ExceptionInInitializerError.class, result);
		assertEquals("new text", result.getMessage());
		assertNull(result.getCause());
		assertEquals(1, result.getSuppressed().length);
		assertCleanedCopy(original.getException(), result.getSuppressed()[0]);
	}

	/** Several soft assertion failures without a description are copied. */
	@Test
	void multipleAssertionsErrorWithoutDescription() {
		MultipleAssertionsError original = new MultipleAssertionsError(List.of(new AssertionError("first")));

		MultipleAssertionsError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals(1, result.getErrors().size());
		assertCleanedCopy(original.getErrors().get(0), result.getErrors().get(0));
	}

	/** Several soft assertion failures keep their description. */
	@Test
	void multipleAssertionsErrorWithDescription() {
		MultipleAssertionsError original = new MultipleAssertionsError(new TextDescription("my check"),
				List.of(new AssertionError("first"), new AssertionError("second")));

		MultipleAssertionsError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertTrue(result.getMessage().startsWith("[my check]"));
		assertEquals(2, result.getErrors().size());
	}

	/**
	 * A failure list changed after the failure was built no longer matches its
	 * message, so the description cannot be found and is left out; the copy still
	 * has every failure of the list. It relies on AssertJ keeping the list it was
	 * given.
	 */
	@Test
	void multipleAssertionsErrorWithChangedListLosesOnlyTheDescription() {
		List<AssertionError> errors = new ArrayList<>(List.of(new AssertionError("first")));
		MultipleAssertionsError original = new MultipleAssertionsError(new TextDescription("my check"), errors);
		errors.add(new AssertionError("added later"));

		Throwable result = ThrowableSanitizer.sanitize(original);

		assertInstanceOf(MultipleAssertionsError.class, result);
		assertFalse(result.getMessage().startsWith("[my check]"));
		assertEquals(2, ((MultipleAssertionsError) result).getErrors().size());
	}

	/**
	 * Several failures keep their message, and the failures come back cleaned as
	 * suppressed failures.
	 */
	@Test
	void multipleFailuresErrorKeepsFailuresAsSuppressed() {
		MultipleFailuresError original = new MultipleFailuresError("heading",
				List.of(new IllegalStateException("first")));

		MultipleFailuresError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertTrue(result.getFailures().isEmpty());
		assertEquals(1, result.getSuppressed().length);
		assertCleanedCopy(original.getFailures().get(0), result.getSuppressed()[0]);
	}

	/**
	 * The AssertJ variant stays an AssertJ failure; its message only loses the
	 * leading line break.
	 */
	@Test
	void assertJMultipleFailuresErrorKeepsItsType() {
		AssertJMultipleFailuresError original = new AssertJMultipleFailuresError("heading",
				List.of(new IllegalStateException("first")));

		Throwable result = ThrowableSanitizer.sanitize(original);

		assertSame(AssertJMultipleFailuresError.class, result.getClass());
		assertEquals(original.getMessage().trim(), result.getMessage());
		assertTrue(((AssertJMultipleFailuresError) result).getFailures().isEmpty());
		assertCleanedCopy(original.getFailures().get(0), result.getSuppressed()[0]);
	}

	/**
	 * Soft assertion texts are copied, so changing the original list later does not
	 * change the copy.
	 */
	@Test
	void softAssertionErrorCopiesItsTexts() {
		List<String> errors = new ArrayList<>(List.of("first", "second"));
		SoftAssertionError original = new SoftAssertionError(errors);

		SoftAssertionError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));
		errors.add("added later");

		assertEquals(List.of("first", "second"), result.getErrors());
	}

	/** A privileged failure is unwrapped, and its content is cleaned. */
	@Test
	void privilegedExceptionGivesItsCleanedContent() {
		IllegalStateException content = new IllegalStateException("privileged text");

		Throwable result = ThrowableSanitizer.sanitize(new PrivilegedException(content));

		assertCleanedCopy(content, result);
	}

	/**
	 * An unknown failure type becomes Ares' own wrapper naming the type and the
	 * message, with a cleaned cause.
	 */
	@Test
	void unknownFailureIsWrappedWithTypeAndMessage() {
		UnknownFailure original = new UnknownFailure("student text", new IllegalStateException("inner"));

		Throwable result = ThrowableSanitizer.sanitize(original);

		UnexpectedExceptionError wrapper = assertInstanceOf(UnexpectedExceptionError.class, result);
		assertSame(UnknownFailure.class, wrapper.getOriginalType());
		assertEquals(UnknownFailure.class.getName() + ": student text", wrapper.getMessage());
		assertArrayEquals(original.getStackTrace(), wrapper.getStackTrace());
		assertCleanedCopy(original.getCause(), wrapper.getCause());
	}

	/** An unknown failure without a message is named by its type alone. */
	@Test
	void unknownFailureWithoutMessageIsNamedByItsType() {
		Throwable result = ThrowableSanitizer.sanitize(new UnknownFailure());

		assertInstanceOf(UnexpectedExceptionError.class, result);
		assertEquals(UnknownFailure.class.getName(), result.getMessage());
	}

	/** A retry failure keeps its response code and location. */
	@Test
	void httpRetryExceptionKeepsCodeAndLocation() {
		HttpRetryException original = new HttpRetryException("retry later", 503, "https://example.org/retry");

		HttpRetryException result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals(503, result.responseCode());
		assertEquals("https://example.org/retry", result.getLocation());
	}

	/** A date parsing failure keeps the parsed text and the error position. */
	@Test
	void dateTimeParseExceptionKeepsTextAndIndex() {
		DateTimeParseException original = new DateTimeParseException("bad date", "2030-13-01", 5);

		DateTimeParseException result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals("2030-13-01", result.getParsedString());
		assertEquals(5, result.getErrorIndex());
	}

	/** A locale failure keeps its message. */
	@Test
	void illformedLocaleExceptionKeepsItsMessage() {
		IllformedLocaleException original = new IllformedLocaleException("bad locale");

		assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));
	}

	/** A missing resource failure keeps the class name and the key. */
	@Test
	void missingResourceExceptionKeepsClassNameAndKey() {
		MissingResourceException original = new MissingResourceException("missing", "my.Bundle", "my.key");

		MissingResourceException result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals("my.Bundle", result.getClassName());
		assertEquals("my.key", result.getKey());
	}

	/** A JUnit 3 comparison failure keeps its message and both values. */
	@Test
	void junit3ComparisonFailureKeepsBothValues() {
		junit.framework.ComparisonFailure original = new junit.framework.ComparisonFailure("note", "expected text",
				"actual text");

		junit.framework.ComparisonFailure result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals("expected text", result.getExpected());
		assertEquals("actual text", result.getActual());
	}

	/** A JUnit 4 comparison failure keeps its message and both values. */
	@Test
	void junit4ComparisonFailureKeepsBothValues() {
		org.junit.ComparisonFailure original = new org.junit.ComparisonFailure("note", "expected text", "actual text");

		org.junit.ComparisonFailure result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertEquals("expected text", result.getExpected());
		assertEquals("actual text", result.getActual());
	}

	/**
	 * A comparison failure whose message is replaced still keeps both values and
	 * its type.
	 */
	@Test
	void comparisonFailureWithNewMessageKeepsBothValues() {
		org.junit.ComparisonFailure original = new org.junit.ComparisonFailure("note", "expected text", "actual text");

		Throwable result = ThrowableSanitizer.sanitize(original, info -> "replaced");

		org.junit.ComparisonFailure copy = assertInstanceOf(org.junit.ComparisonFailure.class, result);
		assertEquals("expected text", copy.getExpected());
		assertEquals("actual text", copy.getActual());
	}

	/** A theory failure keeps its method name, parameter and cleaned cause. */
	@Test
	void parameterizedAssertionErrorKeepsMethodAndParameter() {
		ParameterizedAssertionError original = new ParameterizedAssertionError(new IllegalStateException("inner"),
				"theory", "x");

		ParameterizedAssertionError result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertCleanedCopy(original.getCause(), result.getCause());
	}

	/**
	 * A theory failure whose new message has no parameter list is still copied,
	 * with its cleaned cause.
	 */
	@Test
	void parameterizedAssertionErrorWithoutParameterListIsStillCopied() {
		ParameterizedAssertionError original = new ParameterizedAssertionError(new IllegalStateException("inner"),
				"theory", "x");

		Throwable result = ThrowableSanitizer.sanitize(original, info -> "noParameters");

		assertInstanceOf(ParameterizedAssertionError.class, result);
		assertCleanedCopy(original.getCause(), result.getCause());
	}

	/** A parameter resolution failure without a cause is copied. */
	@Test
	void parameterResolutionExceptionWithoutCause() {
		ParameterResolutionException original = new ParameterResolutionException("cannot resolve");

		ParameterResolutionException result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertNull(result.getCause());
	}

	/** A parameter resolution failure keeps a cleaned copy of its cause. */
	@Test
	void parameterResolutionExceptionWithCause() {
		ParameterResolutionException original = new ParameterResolutionException("cannot resolve",
				new IllegalStateException("inner"));

		ParameterResolutionException result = assertSanitizedCopy(original, ThrowableSanitizer.sanitize(original));

		assertCleanedCopy(original.getCause(), result.getCause());
	}

	/** A plain known failure takes the new message and keeps its stack trace. */
	@Test
	void knownFailureTakesTheNewMessage() {
		IllegalArgumentException original = new IllegalArgumentException("old text");

		Throwable result = ThrowableSanitizer.sanitize(original, info -> "new text");

		assertSame(IllegalArgumentException.class, result.getClass());
		assertEquals("new text", result.getMessage());
		assertArrayEquals(original.getStackTrace(), result.getStackTrace());
	}

	/**
	 * A known type that cannot be copied safely is wrapped like an unknown one.
	 */
	@Test
	void knownTypeThatCannotBeCopiedIsWrapped() {
		ArrayComparisonFailure original = new ArrayComparisonFailure("arrays differ", new AssertionError("inner"), 2);

		Throwable result = ThrowableSanitizer.sanitize(original);

		UnexpectedExceptionError wrapper = assertInstanceOf(UnexpectedExceptionError.class, result);
		assertSame(ArrayComparisonFailure.class, wrapper.getOriginalType());
		assertTrue(wrapper.getMessage().startsWith(ArrayComparisonFailure.class.getName() + ": "));
	}

	/**
	 * When copying a known type fails, the failure is wrapped like an unknown one
	 * instead of breaking the report.
	 */
	@Test
	void failedCopyFallsBackToTheWrapper() {
		var creators = SafeTypeThrowableSanitizer.INSTANCE.cachedThrowableCreators;
		ThrowableCreator previous = creators.get(ArithmeticException.class);
		creators.put(ArithmeticException.class, info -> {
			throw new IllegalStateException("copy failed");
		});
		try {
			Throwable result = ThrowableSanitizer.sanitize(new ArithmeticException("division"));

			UnexpectedExceptionError wrapper = assertInstanceOf(UnexpectedExceptionError.class, result);
			assertSame(ArithmeticException.class, wrapper.getOriginalType());
			assertEquals(ArithmeticException.class.getName() + ": division", wrapper.getMessage());
		} finally {
			restoreCreator(creators, previous);
		}
	}

	/**
	 * The catch-all cleaner accepts every failure, and its one-argument variant
	 * keeps the message unchanged.
	 */
	@Test
	void catchAllSanitizerAcceptsEverythingAndKeepsTheMessage() {
		UnknownFailure original = new UnknownFailure("student text", null);

		Throwable byDefault = ArbitraryThrowableSanitizer.INSTANCE.sanitize(original);
		Throwable explicit = ArbitraryThrowableSanitizer.INSTANCE.sanitize(original, MessageTransformer.IDENTITY);

		assertTrue(ArbitraryThrowableSanitizer.INSTANCE.canSanitize(original));
		assertSame(explicit.getClass(), byDefault.getClass());
		assertEquals(explicit.getMessage(), byDefault.getMessage());
		assertSame(((UnexpectedExceptionError) explicit).getOriginalType(),
				((UnexpectedExceptionError) byDefault).getOriginalType());
		assertArrayEquals(explicit.getStackTrace(), byDefault.getStackTrace());
	}

	/**
	 * A failure whose cause is also its suppressed failure, 25 levels deep, is
	 * copied once per level, so it is ready at once and stays shared.
	 */
	@Test
	void aFailureReachedTwicePerLevelIsCopiedOnce() {
		Throwable original = new IllegalStateException("level 0");
		for (int level = 1; level <= 25; level++) {
			Throwable below = original;
			original = new IllegalStateException("level " + level, below);
			original.addSuppressed(below);
		}
		Throwable top = original;

		Throwable copy = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> ThrowableSanitizer.sanitize(top));

		for (int level = 25; level > 0; level--) {
			assertEquals("level " + level, copy.getMessage());
			assertSame(copy.getCause(), copy.getSuppressed()[0]);
			copy = copy.getCause();
		}
		assertEquals("level 0", copy.getMessage());
	}

	/**
	 * The members of an assertion group and an unknown failure keep a shared
	 * failure shared too, and none of the originals.
	 */
	@Test
	void aSharedFailureStaysOneCopyInEveryKindOfFailure() {
		IllegalStateException shared = new IllegalStateException("shared");
		UnknownFailure unknown = new UnknownFailure("unknown", shared);
		unknown.addSuppressed(shared);
		MultipleFailuresError group = new MultipleFailuresError("group", List.of(shared, unknown));

		Throwable[] members = ThrowableSanitizer.sanitize(group).getSuppressed();

		assertCleanedCopy(shared, members[0]);
		assertSame(members[0], members[1].getCause());
		assertSame(members[0], members[1].getSuppressed()[0]);
	}

	/**
	 * A failure that contains itself ends in a fixed note, not in an endless copy.
	 */
	@Test
	void aFailureContainingItselfEndsInAFixedNote() {
		IllegalStateException inner = new IllegalStateException("inner");
		IllegalStateException outer = new IllegalStateException("outer", inner);
		inner.initCause(outer);

		Throwable copy = ThrowableSanitizer.sanitize(outer);

		assertEquals("outer", copy.getMessage());
		assertEquals("inner", copy.getCause().getMessage());
		Throwable note = copy.getCause().getCause();
		assertEquals(Messages.localized("sanitization.repeated_failure"), note.getMessage());
		assertNull(note.getCause());
		assertEquals(0, note.getStackTrace().length);
	}

	/**
	 * The note is a failed assertion only inside a failed assertion, since Gradle
	 * shows a failed assertion among the causes instead of the failure itself.
	 */
	@Test
	void theNoteIsAFailedAssertionOnlyInsideAFailedAssertion() {
		for (Throwable outer : List.of(new IllegalStateException("outer"), new AssertionError("outer"))) {
			outer.initCause(new IllegalStateException("inner", outer));

			Throwable note = ThrowableSanitizer.sanitize(outer).getCause().getCause();

			assertEquals(Messages.localized("sanitization.repeated_failure"), note.getMessage());
			assertEquals(outer instanceof AssertionError, note instanceof AssertionError);
		}
	}

	/** Two reports of one failure share no copy, so a change to one stays there. */
	@Test
	void twoCallsShareNoCopy() {
		IllegalStateException original = new IllegalStateException("outer", new IllegalStateException("inner"));

		Throwable first = ThrowableSanitizer.sanitize(original);
		Throwable second = ThrowableSanitizer.sanitize(original);

		assertNotSame(first, second);
		assertNotSame(first.getCause(), second.getCause());
	}

	/**
	 * A changed message reaches the content of a privileged failure, but none of
	 * the failures that content carries.
	 */
	@Test
	void aChangedMessageReachesNoCarriedFailure() {
		IllegalStateException content = new IllegalStateException("content", new IllegalStateException("inner"));

		Throwable copy = ThrowableSanitizer.sanitize(new PrivilegedException(content), info -> "changed");

		assertEquals("changed", copy.getMessage());
		assertEquals("inner", copy.getCause().getMessage());
	}

	/** A subclass of JUnit 4's failed assumption, as student code may write it. */
	static class OwnAssumption extends org.junit.AssumptionViolatedException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/** Creates the failure. */
		OwnAssumption() {
			super("own");
		}
	}

	/**
	 * A failed JUnit 4 assumption, which AssertJ throws too, becomes JUnit's own
	 * abort with the same text and stack and a cleaned copy of the cause.
	 */
	@Test
	void aFailedJUnit4AssumptionBecomesAnAbort() {
		IllegalStateException cause = new IllegalStateException("inner");
		for (Throwable original : List.of(new org.junit.AssumptionViolatedException("not yet", cause),
				new org.junit.internal.AssumptionViolatedException("not yet", cause))) {
			Throwable result = ThrowableSanitizer.sanitize(original);

			assertEquals(TestAbortedException.class, result.getClass());
			assertEquals(original.getMessage(), result.getMessage());
			assertArrayEquals(original.getStackTrace(), result.getStackTrace());
			assertCleanedCopy(cause, result.getCause());
		}
	}

	/** A subclass someone else wrote stays an unexpected failure. */
	@Test
	void aSubclassOfAJUnit4AssumptionIsStillWrapped() {
		assertInstanceOf(UnexpectedExceptionError.class, ThrowableSanitizer.sanitize(new OwnAssumption()));
	}

	/**
	 * Puts the creator that was cached before a test back, or removes the test's
	 * entry if there was none.
	 *
	 * @param creators the cache of the sanitizer
	 * @param previous the creator cached before, or {@code null}
	 */
	private static void restoreCreator(Map<Class<? extends Throwable>, ThrowableCreator> creators,
			ThrowableCreator previous) {
		if (previous == null) {
			creators.remove(ArithmeticException.class);
		} else {
			creators.put(ArithmeticException.class, previous);
		}
	}

	/**
	 * Checks that a cleaned failure is a new object of the same type with the same
	 * message and stack trace.
	 *
	 * @param <T>      the type of the original failure
	 * @param original the failure before cleaning
	 * @param result   the cleaned failure
	 * @return the cleaned failure, typed like the original
	 */
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> T assertSanitizedCopy(T original, Throwable result) {
		assertCleanedCopy(original, result);
		assertArrayEquals(original.getStackTrace(), result.getStackTrace());
		return (T) result;
	}

	/**
	 * Checks that a cleaned failure is a new object of the same type with the same
	 * message.
	 *
	 * @param original the failure before cleaning
	 * @param result   the cleaned failure
	 */
	private static void assertCleanedCopy(Throwable original, Throwable result) {
		assertNotSame(original, result);
		assertSame(original.getClass(), result.getClass());
		assertEquals(original.getMessage(), result.getMessage());
	}
}
