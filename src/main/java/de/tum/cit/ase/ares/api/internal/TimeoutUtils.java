package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.internal.BlacklistedInvoker.invokeChecked;
import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.function.ThrowingSupplier;

import de.tum.cit.ase.ares.api.*;
import de.tum.cit.ase.ares.api.context.*;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;

@API(status = Status.INTERNAL)
public final class TimeoutUtils {
	/** How long a timed-out worker may take to stop after its interruption. */
	static final Duration DEFAULT_TERMINATION_GRACE_PERIOD = Duration.ofMillis(50);
	/**
	 * How much longer code that JUnit runs itself may take. JUnit loads classes of
	 * its own there, which can take seconds on a busy machine.
	 */
	private static final long WORK_OF_JUNIT_NANOS = TimeUnit.SECONDS.toNanos(5);
	/**
	 * The largest termination grace period the policy may set. A longer period
	 * would overflow the wait's nanosecond deadline, so it is refused before the
	 * worker starts; a day is far beyond what a test needs.
	 */
	private static final Duration MAXIMUM_TERMINATION_GRACE_PERIOD = Duration.ofDays(1);

	private TimeoutUtils() {
	}

	/**
	 * The timeout for a test: the nearer of the nearest {@link StrictTimeout} and
	 * the active policy's {@code regardingTheStrictTimeoutForTheTestCases}, the
	 * test method before its class; at the same level the annotation. Else none.
	 * The annotation is converted only once it has won, so a huge one is refused
	 * only when it is the timeout that applies.
	 *
	 * @param context the test context.
	 * @return the timeout, or empty when the test is not bounded
	 * @throws IllegalArgumentException if the annotation that applies is too long.
	 */
	public static Optional<Duration> findTimeout(TestContext context) {
		Optional<StrictTimeout> annotation = TestContextUtils.findAnnotationIn(context, StrictTimeout.class);
		Optional<Duration> policy = ConfigurationUtils.findPolicyStrictTimeout(context)
				.map(StrictTimeoutConfiguration::timeout);
		boolean policyIsNearer = policy.isPresent()
				&& ConfigurationUtils.policyLevelComparedTo(context, StrictTimeout.class) < 0;
		return annotation.isEmpty() || policyIsNearer ? policy : annotation.map(TimeoutUtils::durationOf);
	}

	/**
	 * The annotation's timeout as a duration. One too long for a duration is
	 * refused, so a huge value never turns into no limit; one too negative becomes
	 * the most negative, which times out at once as any negative timeout does.
	 *
	 * @param strictTimeout the annotation.
	 * @return its timeout.
	 * @throws IllegalArgumentException if the timeout is too long for a duration.
	 */
	private static Duration durationOf(StrictTimeout strictTimeout) {
		try {
			return Duration.of(strictTimeout.value(), strictTimeout.unit().toChronoUnit());
		} catch (ArithmeticException tooLong) {
			if (strictTimeout.value() < 0) {
				return Duration.ofSeconds(Long.MIN_VALUE);
			}
			throw new IllegalArgumentException("@StrictTimeout(" + strictTimeout.value() + " " //$NON-NLS-1$ //$NON-NLS-2$
					+ strictTimeout.unit() + ") is too long", tooLong); //$NON-NLS-1$
		}
	}

	/**
	 * The termination grace period the active policy sets with
	 * {@code theGracePeriodIs}, checked against its bound. Empty when the policy
	 * sets none; the caller's period then applies.
	 *
	 * @param context the test context to read the policy from.
	 * @return the configured period, or empty if none was configured.
	 */
	static Optional<Duration> findTerminationGracePeriod(TestContext context) {
		Optional<StrictTimeoutConfiguration> policy = ConfigurationUtils.findPolicyStrictTimeout(context);
		if (policy.isEmpty()) {
			return Optional.empty();
		}
		Optional<Duration> configured = policy.get().terminationGrace();
		if (configured.isPresent()) {
			terminationGraceNanos(configured.get(), "regardingTheStrictTimeoutForTheTestCases.theGracePeriodIs"); //$NON-NLS-1$
		}
		return configured;
	}

	/**
	 * The period as a nanosecond count, refusing a negative one or one above
	 * {@link #MAXIMUM_TERMINATION_GRACE_PERIOD}. Every period is converted here
	 * before the worker starts, so an overflow never surfaces after a timeout.
	 *
	 * @param period the period to convert; must be non-null, non-negative and at
	 *               most {@link #MAXIMUM_TERMINATION_GRACE_PERIOD}.
	 * @param source what to name in the message if it is unusable.
	 * @return the period in nanoseconds.
	 * @throws IllegalArgumentException if the period is unusable.
	 */
	private static long terminationGraceNanos(Duration period, String source) {
		if (period == null || period.isNegative() || period.compareTo(MAXIMUM_TERMINATION_GRACE_PERIOD) > 0) {
			throw new IllegalArgumentException(
					source + " must be between zero and " + MAXIMUM_TERMINATION_GRACE_PERIOD + ", but was " + period); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return period.toNanos();
	}

	/**
	 * Runs the execution under the test's timeout, if it has one, with the default
	 * grace period of 50 ms when the policy sets none.
	 *
	 * @param <T>       the type the execution returns.
	 * @param execution the execution to bound.
	 * @param context   the test context.
	 * @return whatever the execution returned.
	 * @throws Throwable whatever the execution threw.
	 */
	public static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context) throws Throwable {
		return performTimeoutExecution(execution, context, DEFAULT_TERMINATION_GRACE_PERIOD);
	}

	/**
	 * Runs the execution under the test's timeout, if it has one: the nearest
	 * {@link StrictTimeout}, else the policy's.
	 *
	 * @param <T>                           the type the execution returns.
	 * @param execution                     the execution to bound.
	 * @param context                       the test context.
	 * @param defaultTerminationGracePeriod the time the worker gets to stop after
	 *                                      its interruption when the policy sets no
	 *                                      {@code theGracePeriodIs}.
	 * @return whatever the execution returned.
	 * @throws Throwable whatever the execution threw.
	 */
	public static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context,
			Duration defaultTerminationGracePeriod) throws Throwable {
		return performTimeoutExecution(execution, context, defaultTerminationGracePeriod, LiveThreads.now(),
				AbandonedRun.ofThisJvm());
	}

	/**
	 * Runs the execution under the test's timeout, knowing which threads lived
	 * before the test, so one the test started in a setup method is found too.
	 *
	 * @param <T>       the type the execution returns.
	 * @param execution the execution to bound.
	 * @param context   the test context.
	 * @param before    the threads alive before the test.
	 * @return whatever the execution returned.
	 * @throws Throwable whatever the execution threw.
	 */
	public static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context, LiveThreads before)
			throws Throwable {
		return performTimeoutExecution(execution, context, DEFAULT_TERMINATION_GRACE_PERIOD, before,
				AbandonedRun.ofThisJvm());
	}

	/**
	 * Runs the execution under the test's timeout, unless an earlier test still
	 * runs. The timeout and the grace period are converted and checked before the
	 * worker starts.
	 *
	 * @param <T>                           the type the execution returns.
	 * @param execution                     the execution to bound.
	 * @param context                       the test context.
	 * @param defaultTerminationGracePeriod the grace period when the policy sets
	 *                                      none.
	 * @param before                        the threads alive before the test.
	 * @param run                           what happens to code that cannot be
	 *                                      stopped.
	 * @return whatever the execution returned.
	 * @throws Throwable whatever the execution threw.
	 */
	static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context,
			Duration defaultTerminationGracePeriod, LiveThreads before, AbandonedRun run) throws Throwable {
		run.refuseLaterTests();
		var timeout = findTimeout(context);
		if (timeout.isEmpty()) {
			return execution.get();
		}
		Duration terminationGracePeriod = findTerminationGracePeriod(context).orElse(defaultTerminationGracePeriod);
		long terminationGraceNanos = terminationGraceNanos(terminationGracePeriod, "terminationGracePeriod"); //$NON-NLS-1$
		long timeoutNanos = timeoutNanos(timeout.get());
		boolean privilegedTimeout = ConfigurationUtils.getNonprivilegedFailureMessage(context).isPresent();
		Runnable liftTheLimit = run.limit(Math.max(timeoutNanos, 0), terminationGraceNanos);
		return executeWithTimeout(
				timeoutNanos, () -> rethrowThrowableSafe(execution), liftTheLimit, worker -> run.stop(worker::interrupt,
						() -> !worker.isAlive(), before, terminationGraceNanos, nameOf(context)),
				() -> generateTimeoutFailure(timeout.get(), privilegedTimeout));
	}

	/**
	 * Limits what the calling thread does from now on, for code that JUnit runs
	 * itself. It gets the test's timeout and grace period, as an execution does,
	 * and {@link #WORK_OF_JUNIT_NANOS} on top.
	 *
	 * @param context the test context.
	 * @return the running limit, or empty if the test has no timeout or an earlier
	 *         test still runs.
	 */
	public static Optional<CallerTimeLimit> limitCaller(TestContext context) {
		AbandonedRun run = AbandonedRun.ofThisJvm();
		Optional<Duration> timeout = findTimeout(context);
		if (timeout.isEmpty() || run.isAbandoned()) {
			return Optional.empty();
		}
		long graceNanos = findTerminationGracePeriod(context).orElse(DEFAULT_TERMINATION_GRACE_PERIOD).toNanos();
		long timeoutNanos = Math.min(Math.max(timeoutNanos(timeout.get()), 0), Long.MAX_VALUE - WORK_OF_JUNIT_NANOS)
				+ WORK_OF_JUNIT_NANOS;
		LiveThreads before = LiveThreads.now();
		Optional<String> name = nameOf(context);
		return Optional.of(CallerTimeLimit.start(run, timeoutNanos, run.limit(timeoutNanos, graceNanos),
				limit -> run.stop(limit::interrupt, limit::hasEnded, before, graceNanos, name)));
	}

	/**
	 * Builds the failure of code that ran past the limit {@link #limitCaller} gave
	 * it.
	 *
	 * @param context the test context.
	 * @return the failure.
	 */
	public static RuntimeException callerTimeoutFailure(TestContext context) {
		try {
			return generateTimeoutFailure(findTimeout(context).orElseThrow(),
					ConfigurationUtils.getNonprivilegedFailureMessage(context).isPresent());
		} catch (PrivilegedException privileged) {
			return privileged;
		}
	}

	/**
	 * The name of a test as later tests may see it: its method, or nothing for a
	 * hidden test.
	 *
	 * @param context the test context.
	 * @return the name, or empty.
	 */
	private static Optional<String> nameOf(TestContext context) {
		return context.findTestType().filter(TestType.HIDDEN::equals).isPresent() ? Optional.empty()
				: context.testMethod().map(java.lang.reflect.Method::getName);
	}

	/**
	 * Carries a failure of the test that is neither an exception nor an error,
	 * which a {@link Callable} may not throw, to the waiting thread. It is private,
	 * so it is never mistaken for a failure of the test itself.
	 */
	private static final class PlainThrowableCarrier extends Exception {

		/** The version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/**
		 * Wraps the failure.
		 *
		 * @param failure the failure
		 */
		PlainThrowableCarrier(Throwable failure) {
			super(failure);
		}
	}

	/**
	 * Runs the execution and lets a failure a {@link Callable} may not throw pass
	 * inside a {@link PlainThrowableCarrier}.
	 *
	 * @param <T>       the type the execution returns.
	 * @param execution the execution.
	 * @return whatever the execution returned.
	 * @throws Exception whatever the execution threw, or the carrier.
	 */
	private static <T> T rethrowThrowableSafe(ThrowingSupplier<T> execution) throws Exception { // NOSONAR
		try {
			return execution.get();
		} catch (Exception | Error e) {
			throw e;
		} catch (Throwable t) {
			throw new PlainThrowableCarrier(t);
		}
	}

	/**
	 * The timeout as a nanosecond count, the precision the wait uses, converted
	 * before the worker starts so an overflow never surfaces while student code
	 * runs. One too long for the count, about 292 years, is refused, so a huge
	 * {@link StrictTimeout} never means no limit; one too negative becomes the
	 * smallest count, so it still times out at once. The policy refuses both when
	 * read.
	 *
	 * @param timeout the timeout to convert.
	 * @return the timeout in nanoseconds.
	 * @throws IllegalArgumentException if the timeout is too long for the count.
	 */
	static long timeoutNanos(Duration timeout) {
		try {
			return timeout.toNanos();
		} catch (ArithmeticException tooLong) {
			if (timeout.isNegative()) {
				return Long.MIN_VALUE;
			}
			throw new IllegalArgumentException("@StrictTimeout of " + timeout + " is too long", tooLong); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	/**
	 * Runs the action on a fresh worker thread and waits for it at most the
	 * timeout. A worker that is not done then, or when the waiting thread is
	 * interrupted or cannot go on, is stopped.
	 *
	 * @param <T>          the type the action returns.
	 * @param timeoutNanos the timeout in nanoseconds.
	 * @param action       the action.
	 * @param liftTheLimit called once the worker is done, stopped or could not
	 *                     start. It is not called when stopping fails, so the limit
	 *                     then ends the JVM.
	 * @param stop         stops the worker.
	 * @param late         builds the failure of an action that ran past the
	 *                     timeout.
	 * @return whatever the action returned.
	 * @throws Throwable whatever the action threw, or the failure above.
	 */
	private static <T> T executeWithTimeout(long timeoutNanos, Callable<T> action, Runnable liftTheLimit,
			Consumer<Thread> stop, Supplier<SecurityException> late) throws Throwable { // NOSONAR
		var future = new FutureTask<>(action);
		Thread worker;
		try {
			worker = new WhitelistedThreadFactory().newThread(future);
			worker.start();
		} catch (Throwable notStarted) {
			liftTheLimit.run();
			throw notStarted;
		}
		try {
			T result = invokeChecked(() -> awaitResult(future, timeoutNanos));
			liftTheLimit.run();
			return result;
		} catch (ExecutionException ex) {
			liftTheLimit.run();
			throw ex.getCause() instanceof PlainThrowableCarrier carrier ? carrier.getCause() : ex.getCause();
		} catch (Throwable unfinished) {
			stop.accept(worker);
			liftTheLimit.run();
			throw unfinished instanceof TimeoutException ? late.get() : unfinished;
		}
	}

	/**
	 * Waits for the execution's result at most the timeout, in nanoseconds, so a
	 * timeout below a millisecond is not rounded down to an immediate failure.
	 *
	 * @param <T>          the type the execution returns.
	 * @param future       the running execution.
	 * @param timeoutNanos the longest wait, in nanoseconds.
	 * @return the execution's result.
	 * @throws InterruptedException if the waiting thread is interrupted.
	 * @throws ExecutionException   if the execution threw.
	 * @throws TimeoutException     if the wait ran out.
	 */
	static <T> T awaitResult(Future<T> future, long timeoutNanos)
			throws InterruptedException, ExecutionException, TimeoutException {
		return future.get(timeoutNanos, TimeUnit.NANOSECONDS);
	}

	/**
	 * Builds the failure for a test that ran past its strict timeout. It is a
	 * {@link SecurityException} with the Ares prefix, blaming the student code. The
	 * English text keeps the words "timed out after" because Artemis looks for
	 * them. When the policy turns privileged-only reporting on it is thrown
	 * wrapped, so it keeps its own text rather than the policy's message.
	 *
	 * @param timeout           the timeout that was exceeded
	 * @param privilegedTimeout whether the policy turns privileged-only reporting
	 *                          on for the test
	 * @return the failure to throw
	 */
	private static SecurityException generateTimeoutFailure(Duration timeout, boolean privilegedTimeout) {
		var failure = new SecurityException(localized("timeout.failure_message", formatDuration(timeout))); //$NON-NLS-1$
		if (privilegedTimeout) {
			throw new PrivilegedException(failure);
		}
		return failure;
	}

	/**
	 * Writes a timeout for the failure message, such as "1 s 200 ms", down to the
	 * nanosecond, so a timeout below one millisecond still names its length.
	 *
	 * @param duration the timeout.
	 * @return its text; "0 ms" for a zero duration.
	 */
	public static String formatDuration(Duration duration) {
		List<String> parts = new ArrayList<>();
		long h = duration.toHours();
		int m = duration.toMinutesPart();
		int s = duration.toSecondsPart();
		int ms = duration.toMillisPart();
		if (h != 0) {
			parts.add(h + " h"); //$NON-NLS-1$
		}
		if (m != 0) {
			parts.add(m + " min"); //$NON-NLS-1$
		}
		if (s != 0) {
			parts.add(s + " s"); //$NON-NLS-1$
		}
		if (ms != 0) {
			parts.add(ms + " ms"); //$NON-NLS-1$
		}
		parts.addAll(subMillisecondParts(duration));
		return parts.isEmpty() ? "0 ms" : String.join(" ", parts); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * The microseconds and nanoseconds a timeout holds beyond its whole
	 * milliseconds, each only when not zero.
	 *
	 * @param duration the timeout.
	 * @return the parts, such as "500 \u00b5s".
	 */
	private static List<String> subMillisecondParts(Duration duration) {
		int belowAMillisecond = duration.toNanosPart() % 1_000_000;
		List<String> parts = new ArrayList<>();
		if (belowAMillisecond / 1000 != 0) {
			parts.add(belowAMillisecond / 1000 + " \u00b5s"); //$NON-NLS-1$
		}
		if (belowAMillisecond % 1000 != 0) {
			parts.add(belowAMillisecond % 1000 + " ns"); //$NON-NLS-1$
		}
		return parts;
	}

	/**
	 * Creates the thread a test with a strict timeout runs in. The thread is a
	 * daemon, so a test that never ends cannot keep the Java process alive, and it
	 * asks for normal priority whatever the calling thread uses.
	 */
	private static final class WhitelistedThreadFactory implements ThreadFactory {

		/**
		 * The number given to the next timeout thread, so that each one has its own
		 * name ("ajts-to-" followed by the number).
		 */
		private static final AtomicInteger TIMEOUT_THREAD_ID = new AtomicInteger(1);

		/**
		 * Creates a named daemon thread for the given work and asks for normal
		 * priority.
		 *
		 * @param r the work the thread runs
		 * @return the new thread, not yet started
		 */
		@Override
		public Thread newThread(Runnable r) {
			var thread = new Thread(r, "ajts-to-" + TIMEOUT_THREAD_ID.getAndIncrement()); //$NON-NLS-1$
			thread.setDaemon(true);
			if (thread.getPriority() != Thread.NORM_PRIORITY) {
				thread.setPriority(Thread.NORM_PRIORITY);
			}
			return thread;
		}
	}
}
