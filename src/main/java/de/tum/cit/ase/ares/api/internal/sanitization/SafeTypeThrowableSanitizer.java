package de.tum.cit.ase.ares.api.internal.sanitization;

import static org.assertj.core.api.Assertions.entry;

import java.net.HttpRetryException;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Supplier;

import org.junit.experimental.theories.internal.ParameterizedAssertionError;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.slf4j.*;

import junit.framework.*;

import de.tum.cit.ase.ares.api.internal.sanitization.ThrowableInfo.PropertyKey;
import de.tum.cit.ase.ares.api.util.LruCache;

enum SafeTypeThrowableSanitizer implements SpecificThrowableSanitizer {
	INSTANCE;

	private static final Logger LOG = LoggerFactory.getLogger(SafeTypeThrowableSanitizer.class);

	static final Set<String> NON_DUPLICATABLE_SAFE_TYPES = Set.of( //
			"java.io.OptionalDataException", //$NON-NLS-1$
			"java.util.IllegalFormatException", //$NON-NLS-1$
			"org.junit.Test$None", //$NON-NLS-1$
			"org.junit.internal.ArrayComparisonFailure", //$NON-NLS-1$
			"org.junit.runner.FilterFactory$FilterNotCreatedException" //$NON-NLS-1$
	);

	static final Map<String, ThrowableCreator> SPECIFIC_CREATORS = Map.ofEntries( //
			entry("java.net.HttpRetryException", new HttpRetryExceptionCreator()), //$NON-NLS-1$
			entry("java.time.format.DateTimeParseException", new DateTimeParseExceptionCreator()), //$NON-NLS-1$
			entry("java.util.IllformedLocaleException", new IllformedLocaleExceptionCreator()), //$NON-NLS-1$
			entry("java.util.MissingResourceException", new MissingResourceExceptionCreator()), //$NON-NLS-1$
			entry("junit.framework.ComparisonFailure", new ThrowableCreatorWrapper(ComparisonFailureCreator::new)), //$NON-NLS-1$
			entry("org.junit.ComparisonFailure", new ThrowableCreatorWrapper(ComparisonFailureCreator::new)), //$NON-NLS-1$
			entry("org.junit.experimental.theories.internal.ParameterizedAssertionError", //$NON-NLS-1$
					new ThrowableCreatorWrapper(ParameterizedAssertionErrorCreator::new)), //
			entry("org.junit.jupiter.api.extension.ParameterResolutionException", //$NON-NLS-1$
					new ParameterResolutionExceptionCreator()) //
	);

	final Map<Class<? extends Throwable>, ThrowableCreator> cachedThrowableCreators = Collections
			.synchronizedMap(new LruCache<>(1000));

	@Override
	public boolean canSanitize(Throwable t) {
		Class<? extends Throwable> type = t.getClass();
		boolean isSafe = ThrowableSets.SAFE_TYPES.contains(type);
		boolean isDuplicatable = !NON_DUPLICATABLE_SAFE_TYPES.contains(type.getName());
		return isSafe && isDuplicatable;
	}

	@Override
	public Throwable sanitize(Throwable t, MessageTransformer messageTransformer) {
		Class<? extends Throwable> type = t.getClass();
		// this is OK because we are only dealing with safe types here
		var info = ThrowableInfo.of(type, ThrowableUtils.retrievePropertyValues(t,
				ThrowableUtils.getRelevantPropertiesWithMethods(type, ThrowableUtils.IGNORE_PROPERTIES)));
		info.sanitize(ThrowableUtils.PROPERTY_SANITIZER);
		info.setMessage(messageTransformer.apply(info));
		var throwableCreator = cachedThrowableCreators.computeIfAbsent(type, this::findThrowableCreator);
		try {
			var newInstance = throwableCreator.create(info);
			SanitizationUtils.copyThrowableInfoSafe(info, newInstance);
			return newInstance;
		} catch (RuntimeException e) {
			LOG.warn("Failed to sanitize an exception of type {}.", type, e); //$NON-NLS-1$
			return ArbitraryThrowableSanitizer.INSTANCE.sanitize(t, messageTransformer);
		}
	}

	private ThrowableCreator findThrowableCreator(Class<? extends Throwable> type) {
		var throwableCreator = SPECIFIC_CREATORS.get(type.getName());
		if (throwableCreator == null) {
			throwableCreator = ThrowableUtils.getThrowableCreatorFor(type);
		}
		return throwableCreator;
	}

	private static final class ThrowableCreatorWrapper implements ThrowableCreator {
		private final Supplier<ThrowableCreator> throwableCreatorSupplier;
		private ThrowableCreator throwableCreator;

		private ThrowableCreatorWrapper(Supplier<ThrowableCreator> throwableCreatorSupplier) {
			this.throwableCreatorSupplier = throwableCreatorSupplier;
		}

		@Override
		public Throwable create(ThrowableInfo throwableInfo) {
			if (throwableCreator == null) {
				throwableCreator = throwableCreatorSupplier.get();
			}
			return throwableCreator.create(throwableInfo);
		}
	}

	/**
	 * Rebuilds a {@link HttpRetryException}. It needs its own creator because the
	 * response code and the redirect location can only be passed to the
	 * constructor.
	 */
	private static final class HttpRetryExceptionCreator implements ThrowableCreator {

		/** The key under which the original's HTTP response code is read. */
		private static final PropertyKey<Integer> RESPONSE_CODE = new PropertyKey<>(int.class, "responseCode"); //$NON-NLS-1$
		/** The key under which the original's redirect location is read. */
		private static final PropertyKey<String> LOCATION = new PropertyKey<>(String.class, "location"); //$NON-NLS-1$

		/**
		 * Creates a copy with the original's message, response code and location.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var detail = info.getMessage();
			var code = info.getProperty(RESPONSE_CODE);
			var location = info.getProperty(LOCATION);
			return new HttpRetryException(detail, code, location);
		}
	}

	/**
	 * Rebuilds a {@link DateTimeParseException}. It needs its own creator because
	 * the text that failed to parse and the position of the error can only be
	 * passed to the constructor.
	 */
	private static final class DateTimeParseExceptionCreator implements ThrowableCreator {

		/** The key under which the text the original failed to parse is read. */
		private static final PropertyKey<String> PARSED_STRING = new PropertyKey<>(String.class, "parsedString"); //$NON-NLS-1$
		/** The key under which the position where parsing failed is read. */
		private static final PropertyKey<Integer> ERROR_INDEX = new PropertyKey<>(int.class, "errorIndex"); //$NON-NLS-1$

		/**
		 * Creates a copy with the original's message, parsed text and error position.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var message = info.getMessage();
			var parsedData = info.getProperty(PARSED_STRING);
			var errorIndex = info.getProperty(ERROR_INDEX);
			return new DateTimeParseException(message, parsedData, errorIndex);
		}
	}

	/**
	 * Rebuilds an {@link IllformedLocaleException} from its message alone.
	 */
	private static final class IllformedLocaleExceptionCreator implements ThrowableCreator {

		/**
		 * Creates a copy with the original's message.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			return new IllformedLocaleException(info.getMessage());
		}
	}

	/**
	 * Rebuilds a {@link MissingResourceException}. It needs its own creator because
	 * the class name and the key of the missing resource can only be passed to the
	 * constructor.
	 */
	private static final class MissingResourceExceptionCreator implements ThrowableCreator {

		/** The key under which the original's resource bundle class name is read. */
		private static final PropertyKey<String> CLASS_NAME = new PropertyKey<>(String.class, "className"); //$NON-NLS-1$
		/** The key under which the key of the missing resource is read. */
		private static final PropertyKey<String> KEY = new PropertyKey<>(String.class, "key"); //$NON-NLS-1$

		/**
		 * Creates a copy with the original's message, class name and key.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var message = info.getMessage();
			var className = info.getProperty(CLASS_NAME);
			var key = info.getProperty(KEY);
			return new MissingResourceException(message, className, key);
		}
	}

	/**
	 * Rebuilds a JUnit 3 or JUnit 4 {@code ComparisonFailure}, whichever the
	 * original was. Those classes add the compared values to the message
	 * themselves, so this creator removes that part before passing the message on,
	 * or the copy would show it twice.
	 */
	private static final class ComparisonFailureCreator implements ThrowableCreator {

		/**
		 * How many characters around the first difference JUnit shows, the value JUnit
		 * itself uses. It must match, or the part to remove is not found.
		 */
		private static final int MAX_CONTEXT_LENGTH = 20;

		/** The key under which the expected value of the comparison is read. */
		private static final PropertyKey<String> EXPECTED = new PropertyKey<>(String.class, "expected"); //$NON-NLS-1$
		/** The key under which the actual value of the comparison is read. */
		private static final PropertyKey<String> ACTUAL = new PropertyKey<>(String.class, "actual"); //$NON-NLS-1$

		/**
		 * Creates a copy of the same JUnit version with the expected and actual values.
		 * If the message does not end with the part JUnit added, an empty detail
		 * message is passed to the constructor.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var message = info.getMessage();
			var expected = info.getProperty(EXPECTED);
			var actual = info.getProperty(ACTUAL);
			String withoutMessage = new ComparisonCompactor(MAX_CONTEXT_LENGTH, expected, actual).compact(""); //$NON-NLS-1$
			var start = SanitizationUtils.removeSuffixMatching(message, withoutMessage);
			if (start == null) {
				message = ""; //$NON-NLS-1$
			} else {
				message = start.trim();
			}
			if (ComparisonFailure.class.isAssignableFrom(info.getType())) {
				return new ComparisonFailure(message, expected, actual);
			}
			return new org.junit.ComparisonFailure(message, expected, actual);
		}
	}

	/**
	 * Rebuilds a JUnit 4 theories {@link ParameterizedAssertionError}. Its
	 * constructor wants the method name and the parameters, which only survive
	 * inside the message, so this creator reads them back from there.
	 */
	private static final class ParameterizedAssertionErrorCreator implements ThrowableCreator {

		/**
		 * Creates a copy with the original's cause. The message, without its last
		 * character, is split at the first opening bracket into the method name and the
		 * comma-separated parameters. If that fails, the copy has no parameters.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var targetException = info.getCause();
			var message = info.getMessage();
			var methodName = message;
			var params = new Object[0];
			try {
				var parts = message.substring(0, message.length() - 1).split("\\(", 2); //$NON-NLS-1$
				methodName = parts[0];
				params = parts[1].split(","); //$NON-NLS-1$
			} catch (@SuppressWarnings("unused") RuntimeException ignored) {
			}
			return new ParameterizedAssertionError(targetException, methodName, params);
		}
	}

	/**
	 * Rebuilds a JUnit Jupiter {@link ParameterResolutionException}. Since JUnit
	 * 6.1 the constructor taking a cause rejects a {@code null} cause, and the
	 * default copying always uses that constructor, so an original without a cause
	 * could not be copied without this creator.
	 */
	private static final class ParameterResolutionExceptionCreator implements ThrowableCreator {

		/**
		 * Creates a copy with the original's message, and with its cause if it had one,
		 * choosing the constructor that accepts what is available. Both constructors
		 * reject a {@code null} message.
		 *
		 * @param info what was read from the original exception
		 * @return the new copy
		 */
		@Override
		public Throwable create(ThrowableInfo info) {
			var message = info.getMessage();
			var cause = info.getCause();
			if (cause == null) {
				return new ParameterResolutionException(message);
			}
			return new ParameterResolutionException(message, cause);
		}
	}
}
