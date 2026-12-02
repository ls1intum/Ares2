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

@API(status = Status.INTERNAL)
public final class TimeoutUtils {
	private static final Duration DEFAULT_TERMINATION_GRACE_PERIOD = Duration.ofMillis(50);
	private static final int UNRESPONSIVE_TIMEOUT_EXIT_CODE = 124;

	/** The first Java release whose {@code Thread.stop} always refuses. */
	private static final int THREAD_STOP_REMOVED_IN = 20;

	private TimeoutUtils() {
	}

	public static Optional<Duration> findTimeout(TestContext context) {
		var strictTimeout = TestContextUtils.findAnnotationIn(context, StrictTimeout.class);
		return strictTimeout.map(st -> Duration.of(st.value(), st.unit().toChronoUnit()));
	}

	public static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context) throws Throwable {
		return performTimeoutExecution(execution, context, DEFAULT_TERMINATION_GRACE_PERIOD);
	}

	public static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context,
			Duration terminationGracePeriod) throws Throwable {
		return performTimeoutExecution(execution, context, terminationGracePeriod,
				exitCode -> Runtime.getRuntime().halt(exitCode));
	}

	static <T> T performTimeoutExecution(ThrowingSupplier<T> execution, TestContext context,
			Duration terminationGracePeriod, IntConsumer fatalProcessTerminator) throws Throwable {
		var timeout = findTimeout(context);
		if (timeout.isEmpty()) {
			return execution.get();
		}
		return executeWithTimeout(timeout.get(), () -> rethrowThrowableSafe(execution), context, terminationGracePeriod,
				fatalProcessTerminator);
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
	 * Runs an action on a fresh thread and fails it with the timeout failure once
	 * it runs longer than the timeout, after stopping it as
	 * {@link #terminateTimedOutExecution} describes.
	 *
	 * @param timeout                the time the action may take
	 * @param action                 the action
	 * @param context                the test the action belongs to
	 * @param terminationGracePeriod how long to wait after each stop request
	 * @param fatalProcessTerminator ends the JVM with the given exit code
	 * @return what the action returned
	 * @throws Throwable what the action threw, or the timeout failure
	 */
	private static <T> T executeWithTimeout(Duration timeout, Callable<T> action, TestContext context,
			Duration terminationGracePeriod, IntConsumer fatalProcessTerminator) throws Throwable { // NOSONAR
		var threadFactory = new WhitelistedThreadFactory();
		var executorService = Executors.newSingleThreadExecutor(threadFactory);
		Future<T> future = executorService.submit(action);
		try {
			return invokeChecked(() -> future.get(timeout.toMillis(), TimeUnit.MILLISECONDS));
		} catch (ExecutionException ex) {
			// should never happen, but you never know
			if (ex.getCause() instanceof ExecutionException) {
				throw ex.getCause().getCause();
			}
			throw ex.getCause();
		} catch (@SuppressWarnings("unused") TimeoutException ex) {
			terminateTimedOutExecution(future, executorService, threadFactory.lastThread(), terminationGracePeriod,
					fatalProcessTerminator);
			throw generateTimeoutFailure(timeout, context);
		} finally {
			executorService.shutdownNow();
		}
	}

	/**
	 * Stops a timed-out execution. One interruption asks it to stop; a second one
	 * could race with code leaving its body. Code that ignores it is stopped where
	 * the JVM still allows that, Java 19 and older. Code still running after that
	 * would outlive its security and IO lifecycle, so the whole test JVM is then
	 * terminated and the build tool reports a crashed fork.
	 *
	 * @param future                 the timed-out execution
	 * @param executorService        the executor running it
	 * @param worker                 the thread running it, or {@code null}
	 * @param terminationGracePeriod how long to wait after each request
	 * @param fatalProcessTerminator ends the JVM with the given exit code
	 */
	static void terminateTimedOutExecution(Future<?> future, ExecutorService executorService, Thread worker,
			Duration terminationGracePeriod, IntConsumer fatalProcessTerminator) {
		executorService.shutdown();
		future.cancel(true);
		long gracePeriodMillis = terminationGracePeriod.toMillis();
		if (!awaitTermination(executorService, gracePeriodMillis)
				&& !(stopWorker(worker) && awaitTermination(executorService, gracePeriodMillis))) {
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

	private static boolean awaitTermination(ExecutorService executorService, long timeoutMillis) {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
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
	 * them. Under privileged-only reporting it is thrown wrapped, so it is still
	 * shown.
	 *
	 * @param timeout the timeout that was exceeded
	 * @param context the context of the timed-out test
	 * @return the failure to throw
	 */
	private static SecurityException generateTimeoutFailure(Duration timeout, TestContext context) {
		var failure = new SecurityException(localized("timeout.failure_message", formatDuration(timeout))); //$NON-NLS-1$
		if (TestContextUtils.findAnnotationIn(context, PrivilegedExceptionsOnly.class).isPresent()) {
			throw new PrivilegedException(failure);
		}
		return failure;
	}

	private static String formatDuration(Duration duration) {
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
		return String.join(" ", parts); //$NON-NLS-1$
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
