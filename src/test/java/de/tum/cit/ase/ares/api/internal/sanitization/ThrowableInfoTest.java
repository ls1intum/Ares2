package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.internal.sanitization.ThrowableInfo.PropertyKey;
import de.tum.cit.ase.ares.api.util.UnexpectedExceptionError;

/**
 * Checks the holder for the details of a failure: what its setters change, when
 * it counts as cleaned, and how typed extra details are read and written.
 */
class ThrowableInfoTest {

	/** A stack trace line that no real failure here has. */
	private static final StackTraceElement[] STACK_TRACE = { new StackTraceElement("Some", "where", "Some.java", 7) };

	/** No suppressed failures. */
	private static final Throwable[] NONE = {};

	/**
	 * Each setter changes its value, and the ones for the cause, the suppressed
	 * failures and the extra details mark it uncleaned.
	 */
	@Test
	void settersChangeTheValueAndResetTheCleanedState() {
		ThrowableInfo info = info(Map.of());
		IllegalStateException cause = new IllegalStateException("cause");
		Throwable[] suppressed = { new IllegalArgumentException("s") };
		StackTraceElement[] otherTrace = { new StackTraceElement("Other", "place", "Other.java", 1) };

		assertSame(IllegalStateException.class, info.getType());
		assertSame(info, info.sanitize());
		assertTrue(info.isSanitized());
		info.setMessage("new message");
		info.setStackTrace(otherTrace);
		assertTrue(info.isSanitized());
		info.setCause(cause);
		assertFalse(info.isSanitized());
		info.sanitize();
		info.setSuppressed(suppressed);
		assertFalse(info.isSanitized());
		info.sanitize();
		info.setAdditionalProperties(new HashMap<>(Map.of("extra", "value")));
		assertFalse(info.isSanitized());

		assertEquals("new message", info.getMessage());
		assertArrayEquals(otherTrace, info.getStackTrace());
		assertEquals(Map.of("extra", "value"), info.getAdditionalProperties());
	}

	/** The suppressed failures are handed out as a copy. */
	@Test
	void suppressedFailuresAreACopy() {
		ThrowableInfo info = ThrowableInfo.of(IllegalStateException.class, "m", null, STACK_TRACE,
				new Throwable[] { new IllegalArgumentException("s") }, Map.of());

		info.getSuppressed()[0] = null;

		assertInstanceOf(IllegalArgumentException.class, info.getSuppressed()[0]);
	}

	/** The extra details cannot be changed through the map handed out. */
	@Test
	void additionalPropertiesCannotBeChangedFromOutside() {
		Map<String, Object> properties = info(Map.of("extra", "value")).getAdditionalProperties();

		assertThrows(UnsupportedOperationException.class, () -> properties.put("other", "value"));
	}

	/**
	 * Cleaning wraps an unknown cause and unknown suppressed failures; with extra
	 * details left it does not count as fully cleaned.
	 */
	@Test
	void sanitizeCleansCauseAndSuppressedButNotExtraDetails() {
		ThrowableInfo info = ThrowableInfo.of(IllegalStateException.class, "m",
				new ThrowableSanitizerTest.UnknownFailure("cause", null), STACK_TRACE,
				new Throwable[] { new ThrowableSanitizerTest.UnknownFailure("suppressed", null) },
				Map.of("extra", "value"));

		assertSame(info, info.sanitize());

		assertInstanceOf(UnexpectedExceptionError.class, info.getCause());
		assertInstanceOf(UnexpectedExceptionError.class, info.getSuppressed()[0]);
		assertFalse(info.isSanitized());
	}

	/**
	 * Cleaning with a function for the extra details replaces each of them and
	 * counts as fully cleaned.
	 */
	@Test
	void sanitizeWithFunctionReplacesExtraDetails() {
		ThrowableInfo info = info(Map.of("extra", "value"));

		assertSame(info, info.sanitize((name, value) -> name + "=" + value));

		assertEquals(Map.of("extra", "extra=value"), info.getAdditionalProperties());
		assertTrue(info.isSanitized());
	}

	/** The property map holds the standard details and the extra ones. */
	@Test
	void propertyMapHoldsStandardAndExtraDetails() {
		IllegalArgumentException cause = new IllegalArgumentException("cause");
		ThrowableInfo info = ThrowableInfo.of(IllegalStateException.class, "m", cause, STACK_TRACE, NONE,
				Map.of("extra", "value"));

		Map<String, Object> properties = info.toPropertyMap();

		assertEquals("m", properties.get(ThrowableUtils.MESSAGE));
		assertSame(cause, properties.get(ThrowableUtils.CAUSE));
		assertArrayEquals(STACK_TRACE, (StackTraceElement[]) properties.get(ThrowableUtils.STACK_TRACE));
		assertArrayEquals(NONE, (Throwable[]) properties.get(ThrowableUtils.SUPPRESSED));
		assertEquals("value", properties.get("extra"));
	}

	/**
	 * Building from a property map takes the standard details out and keeps only
	 * the others as extra details.
	 */
	@Test
	void ofPropertyMapSeparatesStandardFromExtraDetails() {
		Map<String, Object> properties = new HashMap<>();
		properties.put(ThrowableUtils.MESSAGE, "m");
		properties.put(ThrowableUtils.CAUSE, null);
		properties.put(ThrowableUtils.STACK_TRACE, STACK_TRACE);
		properties.put(ThrowableUtils.SUPPRESSED, NONE);
		properties.put("localizedMessage", "m");
		properties.put("extra", "value");

		ThrowableInfo info = ThrowableInfo.of(IllegalStateException.class, properties);

		assertEquals("m", info.getMessage());
		assertNull(info.getCause());
		assertArrayEquals(STACK_TRACE, info.getStackTrace());
		assertEquals(Map.of("extra", "value"), info.getAdditionalProperties());
	}

	/** A key knows its name and type and cleans a value with its function. */
	@Test
	void propertyKeyKnowsNameTypeAndCleaner() {
		PropertyKey<String> cleaning = new PropertyKey<>(String.class, "text", String::trim);
		PropertyKey<Integer> plain = new PropertyKey<>(int.class, "number");

		assertEquals("text", cleaning.name());
		assertSame(String.class, cleaning.type());
		assertEquals("value", cleaning.sanitize("  value  "));
		assertSame(int.class, plain.type());
		assertEquals(7, plain.sanitize(7));
	}

	/**
	 * Values of the number and character types and of a class go in and out.
	 */
	@Test
	void typedPropertiesRoundTrip() {
		assertRoundTrip(byte.class, (byte) 1);
		assertRoundTrip(short.class, (short) 2);
		assertRoundTrip(char.class, 'c');
		assertRoundTrip(int.class, 4);
		assertRoundTrip(long.class, 5L);
		assertRoundTrip(float.class, 6.5f);
		assertRoundTrip(double.class, 7.5);
		assertRoundTrip(String.class, "text");
	}

	/** A missing value cannot be read for a primitive type. */
	@Test
	void missingPrimitivePropertyIsRefused() {
		ThrowableInfo info = info(Map.of());

		assertThrows(NullPointerException.class, () -> info.getProperty(new PropertyKey<>(int.class, "missing")));
	}

	/**
	 * Writes a value under a new key of the given type and checks it reads back
	 * equal.
	 *
	 * @param <T>   the value type
	 * @param type  the type of the key
	 * @param value the value
	 */
	private static <T> void assertRoundTrip(Class<T> type, T value) {
		ThrowableInfo info = info(Map.of());
		PropertyKey<T> key = new PropertyKey<>(type, "key of " + type.getName());

		info.setProperty(key, value);

		assertEquals(value, info.getProperty(key));
	}

	/**
	 * Builds the details of a failure with the given extra details.
	 *
	 * @param additionalProperties the extra details
	 * @return the details, not yet cleaned
	 */
	private static ThrowableInfo info(Map<String, Object> additionalProperties) {
		return ThrowableInfo.of(IllegalStateException.class, "message", null, STACK_TRACE, NONE, additionalProperties);
	}
}
