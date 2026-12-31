package de.tum.cit.ase.ares.api.internal.sanitization;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.UnexpectedExceptionError;

@API(status = Status.INTERNAL)
public final class ThrowableSanitizer {

	private ThrowableSanitizer() {
		// static methods only
	}

	static {
		ThrowableSets.init();
	}

	/** Stands in for the copy of a failure that is still being copied. */
	private static final Throwable PENDING = new Throwable();

	/**
	 * The copies made so far, by original, while an outermost call runs on this
	 * thread; nothing between two such calls.
	 */
	private static final ThreadLocal<Map<Throwable, Throwable>> COPIES = new ThreadLocal<>();

	private static final List<SpecificThrowableSanitizer> SANITIZERS = List.of(SafeTypeThrowableSanitizer.INSTANCE,
			AresSecurityViolationSanitizer.INSTANCE, AssertionFailedErrorSanitizer.INSTANCE,
			PrivilegedExceptionSanitizer.INSTANCE, MultipleFailuresErrorSanitizer.INSTANCE,
			MultipleAssertionsErrorSanitizer.INSTANCE, ExceptionInInitializerErrorSanitizer.INSTANCE,
			SoftAssertionErrorSanitizer.INSTANCE, JUnit4AssumptionSanitizer.INSTANCE);

	/**
	 * Whether Ares knows a failure class as one it copies safely, such as JUnit's
	 * comparison failures, so the class's own methods are library code rather than
	 * student code. Compares the class itself, not its name.
	 *
	 * @param type the failure class.
	 * @return true for a known safe class.
	 */
	public static boolean isSafeType(Class<?> type) {
		return ThrowableSets.SAFE_TYPES.contains(type);
	}

	/**
	 * Whether a failure class is one of JUnit 4's own failed assumptions, which
	 * skip a test. Compares the class itself, so no subclass counts.
	 *
	 * @param type the failure class.
	 * @return true for a failed JUnit 4 assumption.
	 */
	public static boolean isJUnit4Assumption(Class<?> type) {
		return ThrowableSets.JUNIT4_ASSUMPTIONS.contains(type);
	}

	public static Throwable sanitize(final Throwable t) {
		return sanitize(t, MessageTransformer.IDENTITY);
	}

	/**
	 * Copies a failure and everything it carries. A failure reached several times
	 * is copied once, also in the nested calls the sanitisers make. A failure that
	 * contains itself gets a fixed note at that place.
	 *
	 * @param t                  the failure; null gives null.
	 * @param messageTransformer what to do with the message of this failure.
	 * @return the copy.
	 */
	public static Throwable sanitize(final Throwable t, MessageTransformer messageTransformer) {
		if (t == null) {
			return null;
		}
		Map<Throwable, Throwable> copies = COPIES.get();
		if (copies != null) {
			return copiedOnce(t, messageTransformer, copies);
		}
		COPIES.set(new IdentityHashMap<>());
		try {
			return copiedOnce(t, messageTransformer, COPIES.get());
		} finally {
			COPIES.remove();
		}
	}

	/**
	 * The copy made earlier in the same outermost call, or a new one. Only copies
	 * with an unchanged message are kept, since a nested call must not show the
	 * message changed for another place. A copy counts as its own copy.
	 *
	 * @param t                  the failure.
	 * @param messageTransformer what to do with its message.
	 * @param copies             the copies so far.
	 * @return the copy, or the fixed note when the failure is still being copied.
	 */
	private static Throwable copiedOnce(Throwable t, MessageTransformer messageTransformer,
			Map<Throwable, Throwable> copies) {
		boolean keepsItsMessage = messageTransformer == MessageTransformer.IDENTITY;
		Throwable known = copies.get(t);
		if (known == PENDING) {
			return containsItself(t);
		}
		if (known != null && keepsItsMessage) {
			return known;
		}
		copies.put(t, PENDING);
		try {
			Throwable copy = copyOf(t, messageTransformer);
			if (keepsItsMessage) {
				copies.put(t, copy);
				copies.put(copy, copy);
			}
			return copy;
		} finally {
			copies.remove(t, PENDING);
		}
	}

	/**
	 * What stands in for a failure inside itself: a fixed text without a stack. It
	 * is an {@link AssertionError} only where the failure is one, which AssertJ's
	 * group of failed assertions needs. Gradle shows an {@link AssertionError}
	 * among the causes instead of the failure that was thrown.
	 *
	 * @param t the failure that contains itself.
	 * @return the note.
	 */
	private static Throwable containsItself(Throwable t) {
		String text = Messages.localized("sanitization.repeated_failure"); //$NON-NLS-1$
		Throwable note = t instanceof AssertionError ? new AssertionError(text) : new RuntimeException(text);
		note.setStackTrace(new StackTraceElement[0]);
		return note;
	}

	/**
	 * Copies one failure with the first sanitiser that handles it.
	 *
	 * @param t                  the failure.
	 * @param messageTransformer what to do with its message.
	 * @return the copy.
	 */
	private static Throwable copyOf(Throwable t, MessageTransformer messageTransformer) {
		return SanitizationUtils.sanitizeWithinScopeOf(t, () -> {
			if (UnexpectedExceptionError.class.equals(t.getClass())) {
				return t;
			}
			var firstPossibleSan = SANITIZERS.stream().filter(s -> s.canSanitize(t)).findFirst();
			return firstPossibleSan.orElse(ArbitraryThrowableSanitizer.INSTANCE).sanitize(t, messageTransformer);
		});
	}
}
