package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.*;
import static org.junit.platform.commons.support.AnnotationSupport.findAnnotation;

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.slf4j.*;

import de.tum.cit.ase.ares.api.*;
import de.tum.cit.ase.ares.api.context.*;

/**
 * This class handles public/hidden tests and deadline evaluation.
 *
 * @author Christian Femers
 */
@API(status = Status.INTERNAL)
public final class TestGuardUtils {

	private static final Logger LOG = LoggerFactory.getLogger(TestGuardUtils.class);

	/**
	 * According to {@link ZoneId#of(String)}, all ZoneIds have to start like that,
	 * the ones in {@link ZoneId#SHORT_IDS} do as well.
	 */
	private static final String ZONE_ID_START_PATTERN = "[-+A-Za-z].*"; //$NON-NLS-1$
	private static final Pattern DURATION_PATTERN = Pattern
			.compile("(?:(?<d>\\d++)d)?\\s*+(?:\\b(?<h>\\d++)h)?\\s*+(?:\\b(?<m>\\d++)m)?", Pattern.CASE_INSENSITIVE); //$NON-NLS-1$

	/**
	 * How a deadline appears in a message: date, time and the time zone it was
	 * given in, such as {@code 2026-12-24 23:59 Europe/Berlin}.
	 */
	private static final DateTimeFormatter DEADLINE_IN_MESSAGES = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm VV", //$NON-NLS-1$
			Locale.ROOT);

	/**
	 * How a deadline with seconds or a fraction of one appears in a message, such
	 * as {@code 2099-01-01 12:00:45.5 UTC}, so the message never names an earlier
	 * time than the one the guard checks.
	 */
	private static final DateTimeFormatter PRECISE_DEADLINE_IN_MESSAGES = new DateTimeFormatterBuilder()
			.appendPattern("yyyy-MM-dd HH:mm:ss").appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true) //$NON-NLS-1$
			.appendPattern(" VV").toFormatter(Locale.ROOT); //$NON-NLS-1$

	private TestGuardUtils() {
	}

	/**
	 * A deadline as messages show it, such as
	 * {@code 2026-12-24 23:59 Europe/Berlin}, with its seconds and fraction when it
	 * has them.
	 *
	 * @param deadline the deadline.
	 * @return the deadline with its time zone
	 */
	public static String deadlineInMessages(ZonedDateTime deadline) {
		boolean wholeMinute = deadline.getSecond() == 0 && deadline.getNano() == 0;
		return (wholeMinute ? DEADLINE_IN_MESSAGES : PRECISE_DEADLINE_IN_MESSAGES).format(deadline);
	}

	/**
	 * Decides whether a test may run now. A hidden test runs only after its
	 * deadline, with extensions, or before its activation time. Otherwise it throws
	 * a {@link SecurityException} with the Ares prefix naming the deadline, as it
	 * does for a public test that names a deadline.
	 *
	 * @param context the context of the test
	 * @throws SecurityException if the test is set up wrongly or a hidden test may
	 *                           not run yet
	 */
	public static void checkForHidden(TestContext context) {
		if (hasAnnotationType(context, TestType.HIDDEN)) {
			if (hasAnnotationType(context, TestType.PUBLIC)) {
				throw new SecurityException(localized("test_guard.test_cannot_be_public_and_hidden", nameOf(context))); //$NON-NLS-1$
			}
			var now = ZonedDateTime.now();
			var finalDeadline = extractDeadline(context);
			if (now.isAfter(finalDeadline)) {
				return;
			}
			Optional<ZonedDateTime> activationBefore = extractActivationBefore(context);
			if (activationBefore.map(now::isBefore).orElse(false)) {
				return;
			}
			throw new SecurityException(localized("test_guard.hidden_test_before_deadline_message", //$NON-NLS-1$
					deadlineInMessages(finalDeadline)));
		}
		if (resolveDeadlineAnnotations(context).hasAnyDeadlineAnnotation()) {
			throw new SecurityException(localized("test_guard.public_test_cannot_have_deadline", nameOf(context))); //$NON-NLS-1$
		}
	}

	/**
	 * Names a test for a setup error: its display name, or else its method name.
	 *
	 * @param context the context of the test
	 * @return the name of the test, never {@code null}
	 */
	private static String nameOf(TestContext context) {
		return context.displayName().or(() -> context.testMethod().map(Method::getName)).orElse("?"); //$NON-NLS-1$
	}

	public static boolean hasAnnotation(TestContext context, Class<? extends Annotation> type) {
		Optional<Method> element = context.testMethod();
		return findAnnotation(element, type).isPresent();
	}

	public static ResolvedDeadlineAnnotations resolveDeadlineAnnotations(TestContext context) {
		return resolveDeadlineAnnotations(context.testClass(), context.testMethod());
	}

	public static ResolvedDeadlineAnnotations resolveDeadlineAnnotations(Optional<Class<?>> testClass,
			Optional<Method> testMethod) {
		Optional<ZonedDateTime> methodDeadline = getDeadlineOf(testMethod);
		Optional<Duration> methodExtension = getExtensionDurationOf(testMethod);
		Optional<ZonedDateTime> classDeadline = getDeadlineOf(testClass);
		Optional<Duration> classExtension = getExtensionDurationOf(testClass);
		Optional<ZonedDateTime> effectiveDeadline;
		if (methodDeadline.isPresent()) {
			effectiveDeadline = methodDeadline.map(value -> value.plus(methodExtension.orElse(Duration.ZERO)));
		} else {
			effectiveDeadline = classDeadline.map(value -> value.plus(classExtension.orElse(Duration.ZERO)))
					.map(value -> value.plus(methodExtension.orElse(Duration.ZERO)));
		}
		return new ResolvedDeadlineAnnotations(effectiveDeadline, methodDeadline.isPresent(), classDeadline.isPresent(),
				methodExtension.isPresent(), classExtension.isPresent());
	}

	public static boolean hasAnnotationType(TestContext context, TestType type) {
		return context.findTestType().orElse(null) == type;
	}

	/**
	 * Finds the deadline of a hidden test, with its extensions.
	 *
	 * @param context the context of the hidden test
	 * @return the deadline, never {@code null}
	 * @throws SecurityException if the test has no deadline
	 */
	public static ZonedDateTime extractDeadline(TestContext context) {
		var deadline = extractDeadline(context.testClass(), context.testMethod());
		if (deadline.isPresent()) {
			return deadline.get();
		}
		throw new SecurityException(localized("test_guard.hidden_test_missing_deadline", nameOf(context))); //$NON-NLS-1$
	}

	public static Optional<ZonedDateTime> extractDeadline(Optional<Class<?>> testClass, Optional<Method> testMethod) {
		return resolveDeadlineAnnotations(testClass, testMethod).effectiveDeadline();
	}

	public record ResolvedDeadlineAnnotations(Optional<ZonedDateTime> effectiveDeadline, boolean methodDeadline,
			boolean classDeadline, boolean methodExtension, boolean classExtension) {
		public ResolvedDeadlineAnnotations {
			effectiveDeadline = Objects.requireNonNull(effectiveDeadline, "effectiveDeadline must not be null");
		}

		public boolean hasAnyDeadlineAnnotation() {
			return methodDeadline || classDeadline || methodExtension || classExtension;
		}
	}

	public static Optional<ZonedDateTime> extractActivationBefore(TestContext context) {
		var methodLevel = getActivationBeforeOf(context.testMethod());
		return methodLevel.or(() -> getActivationBeforeOf(context.testClass()));
	}

	public static Optional<ZonedDateTime> getDeadlineOf(Optional<? extends AnnotatedElement> element) {
		return findAnnotation(element, Deadline.class).map(Deadline::value).map(TestGuardUtils::parseDeadline);
	}

	public static Optional<Duration> getExtensionDurationOf(Optional<? extends AnnotatedElement> element) {
		return findAnnotation(element, ExtendedDeadline.class).map(ExtendedDeadline::value)
				.map(TestGuardUtils::parseDuration);
	}

	public static Optional<ZonedDateTime> getActivationBeforeOf(Optional<? extends AnnotatedElement> element) {
		return findAnnotation(element, ActivateHiddenBefore.class).map(ActivateHiddenBefore::value)
				.map(TestGuardUtils::parseDeadline);
	}

	/**
	 * @param deadlineString a String of format like described in {@link Deadline}
	 * @return the {@link LocalDateTime}, never <code>null</code>
	 * @throws SecurityException if the given String's format is invalid
	 * @author Christian Femers
	 */
	@API(status = Status.INTERNAL)
	public static ZonedDateTime parseDeadline(String deadlineString) {
		try {
			var parts = splitIntoDateTimeAndZone(deadlineString);
			var dateTimeString = parts[0];
			var zoneString = parts[1];
			var dateTime = LocalDateTime.parse(dateTimeString.replace(' ', 'T'));
			ZoneId zone;
			if (zoneString == null) {
				zone = ZoneId.systemDefault();
				LOG.warn("No time zone found for deadline \"{}\", using system default \"{}\" now. " //$NON-NLS-1$
						+ "Please consider setting a time zone in case the build agents have a different time zone set.", //$NON-NLS-1$
						deadlineString, zone);
			} else {
				zone = ZoneId.of(zoneString, ZoneId.SHORT_IDS);
			}
			return dateTime.atZone(zone);
		} catch (DateTimeParseException e) {
			throw new SecurityException(localized("test_guard.invalid_deadline_format", deadlineString), //$NON-NLS-1$
					e);
		}
	}

	/**
	 * Splits the deadline string into the local time part and the time zone part if
	 * present
	 *
	 * @param deadlineString the deadline string of format ISO-LOCAL-DATE(T|
	 *                       )ISO-LOCAL-TIME( ZONE-ID)?
	 * @return always a string array of length two, the first part is always the
	 *         local date time part and not null, the second is the zone part and
	 *         can be null
	 * @author Christian Femers
	 */
	private static String[] splitIntoDateTimeAndZone(String deadlineString) {
		int firstSpace = deadlineString.indexOf(' ');
		if (firstSpace == -1) {
			return new String[] { deadlineString, null };
		}
		int lastSpace = deadlineString.lastIndexOf(' ');
		var potentialZoneIdString = deadlineString.substring(lastSpace + 1);
		// either it has two spaces and thereby three parts (YYYY-MM-DD hh:mm ZONE) or
		// the last part matches a ZoneId start
		if (firstSpace != lastSpace || potentialZoneIdString.matches(ZONE_ID_START_PATTERN)) {
			return new String[] { deadlineString.substring(0, lastSpace), potentialZoneIdString };
		}
		return new String[] { deadlineString, null };
	}

	/**
	 * @param durationString a String of format like described in
	 *                       {@link ExtendedDeadline}
	 * @return the {@link Duration}, never <code>null</code>
	 * @throws SecurityException if the given String's format is invalid, or the
	 *                           extension is zero or negative
	 * @author Christian Femers
	 */
	@API(status = Status.INTERNAL)
	public static Duration parseDuration(String durationString) {
		var matcher = DURATION_PATTERN.matcher(durationString);
		if (!matcher.matches()) {
			throw new SecurityException(localized("test_guard.invalid_extended_deadline_format", durationString)); //$NON-NLS-1$
		}
		int d = Optional.ofNullable(matcher.group("d")).map(Integer::parseInt).orElse(0); //$NON-NLS-1$
		int h = Optional.ofNullable(matcher.group("h")).map(Integer::parseInt).orElse(0); //$NON-NLS-1$
		int m = Optional.ofNullable(matcher.group("m")).map(Integer::parseInt).orElse(0); //$NON-NLS-1$
		var duration = Duration.ofDays(d).plusHours(h).plusMinutes(m);
		if (duration.isZero() || duration.isNegative()) {
			throw new SecurityException(localized("test_guard.extended_deadline_zero_or_negative", durationString)); //$NON-NLS-1$
		}
		return duration;
	}
}
