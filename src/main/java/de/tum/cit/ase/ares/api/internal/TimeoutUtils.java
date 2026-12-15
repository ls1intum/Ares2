package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.internal.BlacklistedInvoker.invokeChecked;
import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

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
	 * The largest termination grace period the policy may set. A longer period
	 * would overflow the wait's nanosecond deadline, so it is refused before the
	 * worker starts; a day is far beyond what a test needs.
	 */
	private static final Duration MAXIMUM_TERMINATION_GRACE_PERIOD = Duration.ofDays(1);
	private static final int UNRESPONSIVE_TIMEOUT_EXIT_CODE = 124;

	/** The first Java release whose {@code Thread.stop} always refuses. */
	private static final int THREAD_STOP_REMOVED_IN = 20;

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
	 * before the worker starts, so an overflow can never stop the fatal terminator
	 * after a timeout.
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
		return performTimeoutExecution(execution, context, defaultTerminationGracePeriod,
				TimeoutUtils::terminateTheFork);
	}

	/**
	 * Runs the execution under the test's timeout with a replaceable fatal
	 * terminator. The timeout and the grace period, the caller's default included,
	 * are converted and checked before the worker starts.
	 *
	 * @param <T>                           the type the execution returns.
	 * @param execution                     the execution to bound.
	 * @param context                       the test context.
	 * @param defaultTerminationGracePeriod the grace period when the policy sets
	 *                                      none.
	 * @param fatalProcessTerminator        ends the process with an exit code.
	 * @return whatever the execution returned.
	 * @throws Throwable whatever the execution threw.
	 */
	static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context,
			Duration defaultTerminationGracePeriod, IntConsumer fatalProcessTerminator) throws Throwable {
		var timeout = findTimeout(context);
		if (timeout.isEmpty()) {
			return execution.get();
		}
		Duration terminationGracePeriod = findTerminationGracePeriod(context).orElse(defaultTerminationGracePeriod);
		long terminationGraceNanos = terminationGraceNanos(terminationGracePeriod, "terminationGracePeriod"); //$NON-NLS-1$
		long timeoutNanos = timeoutNanos(timeout.get());
		boolean privilegedTimeout = ConfigurationUtils.getNonprivilegedFailureMessage(context).isPresent();
		return executeWithTimeout(timeout.get(), timeoutNanos, () -> rethrowThrowableSafe(execution),
				terminationGraceNanos, privilegedTimeout, fatalProcessTerminator);
	}

	private static <T> T rethrowThrowableSafe(ThrowingSupplier<T> execution) throws Exception { // NOSONAR
		try {
			return execution.get();
		} catch (Exception | Error e) {
			throw e;
		} catch (Throwable t) {
			/*
			 * Should never happen, as there are no other direct subclasses of Throwable in
			 * use. But students might still do that, so better be prepared.
			 */
			throw new ExecutionException(t);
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
	 * timeout; a timed-out action is stopped and reported as a timeout failure.
	 *
	 * @param <T>                    the type the action returns.
	 * @param timeout                the timeout, for the message.
	 * @param timeoutNanos           the timeout in nanoseconds.
	 * @param action                 the action.
	 * @param terminationGraceNanos  the time the worker gets to stop.
	 * @param privilegedTimeout      whether the failure is wrapped as privileged.
	 * @param fatalProcessTerminator ends the process with an exit code.
	 * @return whatever the action returned.
	 * @throws Throwable whatever the action threw, or the timeout failure.
	 */
	private static <T> T executeWithTimeout(Duration timeout, long timeoutNanos, Callable<T> action,
			long terminationGraceNanos, boolean privilegedTimeout, IntConsumer fatalProcessTerminator)
			throws Throwable { // NOSONAR
		var threadFactory = new WhitelistedThreadFactory();
		var executorService = Executors.newSingleThreadExecutor(threadFactory);
		Future<T> future = executorService.submit(action);
		try {
			return invokeChecked(() -> awaitResult(future, timeoutNanos));
		} catch (ExecutionException ex) {
			// should never happen, but you never know
			if (ex.getCause() instanceof ExecutionException) {
				throw ex.getCause().getCause();
			}
			throw ex.getCause();
		} catch (@SuppressWarnings("unused") TimeoutException ex) {
			terminateTimedOutExecution(future, executorService, threadFactory.lastThread(), terminationGraceNanos,
					fatalProcessTerminator);
			throw generateTimeoutFailure(timeout, privilegedTimeout);
		} finally {
			executorService.shutdownNow();
		}
	}

	/**
	 * Ends the test JVM at once with the given exit code, since a worker that
	 * ignored its interruption leaves it in a state no later test may run in.
	 *
	 * @param exitCode the exit code of the ended run.
	 */
	static void terminateTheFork(int exitCode) {
		Runtime.getRuntime().halt(exitCode);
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
	 * Stops a timed-out execution. One interruption asks it to stop; a second one
	 * could race with code leaving its body. Code that ignores it is stopped where
	 * the JVM still allows that, Java 19 and older. Code still running after that
	 * would outlive its security and IO lifecycle, so the whole test JVM is then
	 * ended with exit code 124 and the build tool reports a crashed fork.
	 *
	 * @param future                 the timed-out execution.
	 * @param executorService        the executor running it.
	 * @param worker                 the thread running it, or {@code null}.
	 * @param terminationGraceNanos  how long to wait after each stop request, in
	 *                               nanoseconds.
	 * @param fatalProcessTerminator ends the process with an exit code.
	 */
	static void terminateTimedOutExecution(Future<?> future, ExecutorService executorService, Thread worker,
			long terminationGraceNanos, IntConsumer fatalProcessTerminator) {
		executorService.shutdown();
		future.cancel(true);
		if (!awaitTermination(executorService, terminationGraceNanos)
				&& !(stopWorker(worker) && awaitTermination(executorService, terminationGraceNanos))) {
			fatalProcessTerminator.accept(UNRESPONSIVE_TIMEOUT_EXIT_CODE);
			throw new AssertionError("Fatal process terminator returned without terminating the test worker"); //$NON-NLS-1$
		}
	}

	/**
	 * Stops a thread that ignored its interruption, on Java 19 and older. Newer
	 * JVMs refuse {@code Thread.stop}, and then nothing is attempted.
	 *
	 * @param worker the thread to stop, or {@code null}
	 * @return {@code true} if the thread was asked to stop
	 */
	@SuppressWarnings({ "deprecation", "removal" })
	static boolean stopWorker(Thread worker) {
		if (worker == null || Runtime.version().feature() >= THREAD_STOP_REMOVED_IN) {
			return false;
		}
		try {
			worker.stop();
			return true;
		} catch (UnsupportedOperationException unsupported) {
			return false;
		}
	}

	/**
	 * Waits up to the given time for the executor to terminate, keeping a pending
	 * interruption of the waiting thread.
	 *
	 * @param executorService the executor.
	 * @param timeoutNanos    the longest wait, in nanoseconds.
	 * @return whether the executor terminated in time.
	 */
	private static boolean awaitTermination(ExecutorService executorService, long timeoutNanos) {
		long deadline = System.nanoTime() + timeoutNanos;
		boolean interrupted = false;
		try {
			while (!executorService.isTerminated()) {
				long remainingNanos = deadline - System.nanoTime();
				if (remainingNanos <= 0) {
					return false;
				}
				try {
					if (executorService.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS)) {
						return true;
					}
				} catch (@SuppressWarnings("unused") InterruptedException ex) {
					interrupted = true;
				}
			}
			return true;
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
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
	static String formatDuration(Duration duration) {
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

		/** The thread this factory created last, so a timed-out one can be stopped. */
		private volatile Thread lastThread;

		/**
		 * Creates a named daemon thread for the given work, asks for normal priority
		 * and remembers it as the last thread.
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
			lastThread = thread;
			return thread;
		}

		/**
		 * Returns the thread this factory created last.
		 *
		 * @return the thread, or {@code null} before the first one
		 */
		Thread lastThread() {
			return lastThread;
		}
	}
}
