package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.*;
import static org.junit.platform.commons.support.AnnotationSupport.findAnnotation;

import java.lang.annotation.*;
import java.lang.reflect.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.slf4j.*;

import de.tum.cit.ase.ares.api.*;
import de.tum.cit.ase.ares.api.context.*;
import de.tum.cit.ase.ares.api.policy.policySubComponents.VisibilityAndScheduleConfiguration;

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
	 * How a deadline appears in a message: date, time to the second the guard
	 * compares, with any fraction, the time zone it was given in and the offset
	 * from UTC it has then, such as
	 * {@code 2026-12-24 23:59:00 Europe/Berlin (UTC+01:00)}.
	 */
	private static final DateTimeFormatter DEADLINE_IN_MESSAGES = new DateTimeFormatterBuilder()
			.append(DateTimeFormatter.ISO_LOCAL_DATE).appendLiteral(' ').append(DateTimeFormatter.ISO_LOCAL_TIME)
			.appendLiteral(' ').appendZoneId().appendLiteral(" (UTC").appendOffset("+HH:MM", "+00:00") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			.appendLiteral(')').toFormatter(Locale.ROOT);

	/**
	 * The clock hidden tests are scheduled by: the system clock, replaced only by
	 * Ares's own tests through {@link #useClock(Clock)}.
	 */
	private static volatile Clock schedulingClock = Clock.systemDefaultZone();

	private TestGuardUtils() {
	}

	/**
	 * The current time as hidden-test scheduling sees it.
	 *
	 * @return the current time
	 */
	public static ZonedDateTime schedulingTime() {
		return ZonedDateTime.now(schedulingClock);
	}

	/**
	 * Replaces the scheduling clock, so Ares's own tests can move time. It is
	 * package-private and not part of the API; like every such member, it relies on
	 * Ares refusing student classes in its own packages.
	 *
	 * @param clock the clock to use from now on.
	 */
	static void useClock(Clock clock) {
		schedulingClock = Objects.requireNonNull(clock);
	}

	/**
	 * A deadline as messages show it, such as
	 * {@code 2026-12-24 23:59:00 Europe/Berlin (UTC+01:00)}.
	 *
	 * @param deadline the deadline.
	 * @return the deadline with its time zone
	 */
	public static String deadlineInMessages(ZonedDateTime deadline) {
		return DEADLINE_IN_MESSAGES.format(deadline);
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
		checkForHidden(context, schedulingTime());
	}

	/**
	 * Decides whether a test may run at the given time, as
	 * {@link #checkForHidden(TestContext)} does for the current one.
	 *
	 * @param context the context of the test
	 * @param now     the time to decide for
	 * @throws SecurityException if the test is set up wrongly or a hidden test may
	 *                           not run at that time
	 */
	public static void checkForHidden(TestContext context, ZonedDateTime now) {
		Optional<VisibilityAndScheduleConfiguration> policy = ConfigurationUtils
				.findPolicyVisibilityAndSchedule(context);
		if (hasAnnotationType(context, TestType.HIDDEN)) {
			if (hasAnnotationType(context, TestType.PUBLIC)) {
				throw new SecurityException(localized("test_guard.test_cannot_be_public_and_hidden", nameOf(context))); //$NON-NLS-1$
			}
			var finalDeadline = extractDeadline(context, policy);
			if (now.isAfter(finalDeadline)) {
				return;
			}
			Optional<ZonedDateTime> activationBefore = extractActivationBefore(context, policy);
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
		return resolveDeadlineAnnotations(testClass, testMethod, Optional.empty());
	}

	/**
	 * Resolves the effective deadline: a method {@code @Deadline} first, then that
	 * of the nearest class around the method, then the policy's, each with the
	 * extensions found on the way to it. The flags report only annotations of the
	 * method and its own class, so neither an outer class nor the policy counts as
	 * a deadline annotation on a public test.
	 *
	 * @param testClass  the test's class.
	 * @param testMethod the test's method.
	 * @param policy     the active policy's hidden-test schedule, if any.
	 * @return the effective deadline and which annotations were found
	 */
	public static ResolvedDeadlineAnnotations resolveDeadlineAnnotations(Optional<Class<?>> testClass,
			Optional<Method> testMethod, Optional<VisibilityAndScheduleConfiguration> policy) {
		Optional<ZonedDateTime> methodDeadline = getDeadlineOf(testMethod);
		Optional<Duration> methodExtension = getExtensionDurationOf(testMethod);
		Optional<ZonedDateTime> classDeadline = getDeadlineOf(testClass);
		Optional<Duration> classExtension = getExtensionDurationOf(testClass);
		Optional<ZonedDateTime> effectiveDeadline;
		if (methodDeadline.isPresent()) {
			effectiveDeadline = methodDeadline.map(value -> value.plus(methodExtension.orElse(Duration.ZERO)));
		} else {
			effectiveDeadline = nearestClassDeadline(testClass)
					.or(() -> policy.map(VisibilityAndScheduleConfiguration::effectiveDeadline)
							.map(value -> value.plus(extensionsOf(classesAround(testClass)))))
					.map(value -> value.plus(methodExtension.orElse(Duration.ZERO)));
		}
		return new ResolvedDeadlineAnnotations(effectiveDeadline, methodDeadline.isPresent(), classDeadline.isPresent(),
				methodExtension.isPresent(), classExtension.isPresent());
	}

	/**
	 * Returns a test's class and the classes around it, innermost first.
	 *
	 * @param testClass the test's class, if any.
	 * @return the classes
	 */
	private static List<Class<?>> classesAround(Optional<Class<?>> testClass) {
		return testClass.stream().flatMap(TestContextUtils::getClassNestingInnermostFirst).toList();
	}

	/**
	 * Finds the deadline of the nearest class that sets one, plus the extensions of
	 * that class and of the classes inside it that contain the test.
	 *
	 * @param testClass the test's class, if any.
	 * @return the deadline, if a class sets one
	 */
	private static Optional<ZonedDateTime> nearestClassDeadline(Optional<Class<?>> testClass) {
		List<Class<?>> classes = classesAround(testClass);
		for (int i = 0; i < classes.size(); i++) {
			Optional<ZonedDateTime> deadline = getDeadlineOf(Optional.of(classes.get(i)));
			if (deadline.isPresent()) {
				Duration extensions = extensionsOf(classes.subList(0, i + 1));
				return deadline.map(value -> value.plus(extensions));
			}
		}
		return Optional.empty();
	}

	/**
	 * Adds up the deadline extensions of some classes.
	 *
	 * @param classes the classes.
	 * @return the sum, zero without an extension
	 */
	private static Duration extensionsOf(List<Class<?>> classes) {
		return classes.stream().flatMap(type -> getExtensionDurationOf(Optional.of(type)).stream())
				.reduce(Duration.ZERO, Duration::plus);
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
		return extractDeadline(context, ConfigurationUtils.findPolicyVisibilityAndSchedule(context));
	}

	/**
	 * The effective deadline of a hidden test, with the policy as the outermost
	 * level.
	 *
	 * @param context the test's context.
	 * @param policy  the active policy's hidden-test schedule, if any.
	 * @return the deadline
	 * @throws SecurityException when no annotation and no policy sets one
	 */
	public static ZonedDateTime extractDeadline(TestContext context,
			Optional<VisibilityAndScheduleConfiguration> policy) {
		var deadline = resolveDeadlineAnnotations(context.testClass(), context.testMethod(), policy)
				.effectiveDeadline();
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
		return extractActivationBefore(context, ConfigurationUtils.findPolicyVisibilityAndSchedule(context));
	}

	/**
	 * The date before which a hidden test always runs: a method
	 * {@code @ActivateHiddenBefore} first, then that of the nearest class around
	 * the method, then the policy's.
	 *
	 * @param context the test's context.
	 * @param policy  the active policy's hidden-test schedule, if any.
	 * @return the date, if any level sets one
	 */
	public static Optional<ZonedDateTime> extractActivationBefore(TestContext context,
			Optional<VisibilityAndScheduleConfiguration> policy) {
		var methodLevel = getActivationBeforeOf(context.testMethod());
		return methodLevel
				.or(() -> classesAround(context.testClass()).stream()
						.flatMap(type -> getActivationBeforeOf(Optional.of(type)).stream()).findFirst())
				.or(() -> policy.flatMap(VisibilityAndScheduleConfiguration::alwaysRunBefore));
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
