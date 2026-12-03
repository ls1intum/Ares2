package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.*;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import de.tum.cit.ase.ares.api.PrivilegedExceptionsOnly;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

class TimeoutUtilsTest {

	/**
	 * The pattern Artemis uses to replace a timeout feedback with its own
	 * explanation, copied from {@code ProgrammingExerciseFeedbackCreationService}.
	 */
	private static final Pattern ARTEMIS_TIMEOUT_PATTERN = Pattern.compile("^.*:(.*timed out after.*)"); //$NON-NLS-1$

	/**
	 * The English prefix a timeout carries: caused by the student code, while it
	 * runs.
	 */
	private static final String ENGLISH_PREFIX = "Ares Security Error (Reason: Student-Code; Stage: Execution): "; //$NON-NLS-1$

	/** The German prefix a timeout carries. */
	private static final String GERMAN_PREFIX = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausführung): "; //$NON-NLS-1$

	/**
	 * Time a timed-out worker gets to stop. It is generous so a slow machine does
	 * not reach the terminator, while a worker that stops ends the wait at once.
	 */
	private static final Duration GRACE_PERIOD = Duration.ofSeconds(5);

	/**
	 * Stands in for ending the process: it throws, so a test fails instead of the
	 * whole test run stopping.
	 */
	private static final IntConsumer REFUSE_FATAL_TERMINATION = exitCode -> {
		throw new FatalTermination();
	};

	@Test
	void timedOutExecutionUsesOneCancellationInterrupt() {
		Future<?> future = mock(Future.class);
		ExecutorService executorService = mock(ExecutorService.class);
		when(executorService.isTerminated()).thenReturn(true);

		TimeoutUtils.terminateTimedOutExecution(future, executorService, null, Duration.ofSeconds(1),
				exitCode -> fail("Interruption-aware execution must not request fatal termination")); //$NON-NLS-1$

		InOrder cancellationOrder = inOrder(executorService, future);
		cancellationOrder.verify(executorService).shutdown();
		cancellationOrder.verify(future).cancel(true);
		verify(executorService, never()).shutdownNow();
	}

	/**
	 * A worker that stops when interrupted has finished before the timeout is
	 * reported.
	 */
	@Test
	void interruptionAwareExecutionFinishesBeforeControlReturns() throws Exception {
		AtomicBoolean workerFinished = new AtomicBoolean();
		TestContext context = contextFor("strictTimeoutTarget"); //$NON-NLS-1$

		assertThrows(SecurityException.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
			try {
				while (!Thread.currentThread().isInterrupted()) {
					Thread.onSpinWait();
				}
			} finally {
				workerFinished.set(true);
			}
			return null;
		}, context, GRACE_PERIOD, REFUSE_FATAL_TERMINATION));

		assertThat(workerFinished).isTrue();
	}

	/**
	 * Code that ignores its interruption is stopped on Java 19 and older, so the
	 * timeout is reported and the JVM lives on. Newer JVMs cannot stop it, so the
	 * fork is terminated.
	 */
	@Test
	void interruptionIgnoringExecutionIsStoppedOrInvalidatesTheFork() throws Exception {
		AtomicBoolean releaseWorker = new AtomicBoolean();
		AtomicInteger requestedExitCode = new AtomicInteger(-1);
		TestContext context = contextFor("strictTimeoutTarget"); //$NON-NLS-1$
		try {
			Throwable outcome = assertThrows(Throwable.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
				while (!releaseWorker.get()) {
					Thread.onSpinWait();
				}
				return null;
			}, context, java.time.Duration.ofMillis(200), exitCode -> {
				requestedExitCode.set(exitCode);
				throw new FatalTermination();
			}));
			if (threadStopWorks()) {
				assertThat(outcome).isInstanceOf(SecurityException.class);
				assertThat(requestedExitCode).hasValue(-1);
			} else {
				assertThat(outcome).isInstanceOf(FatalTermination.class);
				assertThat(requestedExitCode).hasValue(124);
			}
		} finally {
			releaseWorker.set(true);
		}
	}

	/**
	 * Code that survives being stopped, by catching what the stop throws, still
	 * invalidates the fork on every Java version.
	 */
	@Test
	void executionSurvivingTheStopInvalidatesTheFork() throws Exception {
		AtomicBoolean releaseWorker = new AtomicBoolean();
		AtomicInteger requestedExitCode = new AtomicInteger(-1);
		TestContext context = contextFor("strictTimeoutTarget"); //$NON-NLS-1$
		try {
			assertThrows(FatalTermination.class,
					() -> TimeoutUtils.performTimeoutExecution(() -> spinThroughStops(releaseWorker), context,
							java.time.Duration.ofMillis(200), exitCode -> {
								requestedExitCode.set(exitCode);
								throw new FatalTermination();
							}));
		} finally {
			releaseWorker.set(true);
		}
		assertThat(requestedExitCode).hasValue(124);
	}

	/**
	 * Spins until released and keeps spinning after every stop.
	 *
	 * @param releaseWorker set to end the spinning
	 * @return always {@code null}
	 */
	@SuppressWarnings("removal")
	private static Object spinThroughStops(AtomicBoolean releaseWorker) {
		try {
			spinUntilReleased(releaseWorker);
		} catch (ThreadDeath stopped) {
			spinUntilReleased(releaseWorker);
		}
		return null;
	}

	/**
	 * Spins until released, ignoring interruption.
	 *
	 * @param releaseWorker set to end the spinning
	 */
	private static void spinUntilReleased(AtomicBoolean releaseWorker) {
		while (!releaseWorker.get()) {
			Thread.onSpinWait();
		}
	}

	/**
	 * Whether this JVM can still stop a thread, as Java 19 and older can.
	 *
	 * @return {@code true} on such a JVM
	 */
	private static boolean threadStopWorks() {
		return Runtime.version().feature() < 20;
	}

	/**
	 * A timeout is a plain {@link SecurityException} with the English prefix that
	 * blames the student code, and it names the exceeded time.
	 */
	@Test
	void timeoutIsAPrefixedSecurityExceptionBlamingTheStudentCode() throws Exception {
		SecurityException failure = timeoutIn(Locale.ENGLISH, contextFor("strictTimeoutTarget")); //$NON-NLS-1$

		assertThat(failure).hasNoCause();
		assertThat(failure.getClass()).isEqualTo(SecurityException.class);
		assertThat(failure.getMessage()).startsWith(ENGLISH_PREFIX).isEqualTo(AdviceActionWording
				.inLocale(Locale.ENGLISH, () -> Messages.localized("timeout.failure_message", "20 ms"))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * The English timeout still matches the pattern Artemis uses, and the part
	 * Artemis captures holds the words it looks for, after the prefix's colon.
	 */
	@Test
	void englishTimeoutStillMatchesTheArtemisTimeoutPattern() throws Exception {
		String message = timeoutIn(Locale.ENGLISH, contextFor("strictTimeoutTarget")).getMessage(); //$NON-NLS-1$

		Matcher matcher = ARTEMIS_TIMEOUT_PATTERN.matcher(message);
		assertThat(matcher.matches()).isTrue();
		assertThat(matcher.group(1)).contains("timed out after 20 ms").doesNotContain("Reason:"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * The German timeout carries the German prefix with the same Reason and Stage.
	 */
	@Test
	void germanTimeoutCarriesTheGermanPrefix() throws Exception {
		String message = timeoutIn(Locale.GERMAN, contextFor("strictTimeoutTarget")).getMessage(); //$NON-NLS-1$

		assertThat(message).startsWith(GERMAN_PREFIX).contains("20 ms"); //$NON-NLS-1$
	}

	/**
	 * Under privileged-only reporting the timeout is still thrown wrapped as a
	 * privileged exception, as before, so the report shows it instead of the
	 * instructor text. Only the wrapped failure's type and text changed.
	 */
	@Test
	void privilegedOnlyTimeoutIsStillWrappedAsPrivileged() throws Exception {
		TestContext context = contextFor("privilegedStrictTimeoutTarget"); //$NON-NLS-1$

		PrivilegedException privileged = assertThrows(PrivilegedException.class,
				() -> TimeoutUtils.performTimeoutExecution(TimeoutUtilsTest::spinUntilInterrupted, context,
						GRACE_PERIOD, REFUSE_FATAL_TERMINATION));

		assertThat(privileged.getPriviledgedThrowable()).isExactlyInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("timeout.failure_message", "20 ms")); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * In a child JVM running the production terminator, a loop that ignores its
	 * interruption is stopped on Java 19 and older, so the timeout reaches the
	 * caller, and ends the JVM with code 124 on newer Java.
	 */
	@Test
	void productionTerminatorStopsTheLoopOrEndsTheChildJvm() throws Exception {
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString(); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")); //$NON-NLS-1$ //$NON-NLS-2$
		Process process = new ProcessBuilder(javaExecutable, "-cp", classPath, TimeoutUtilsForkProbe.class.getName()) //$NON-NLS-1$
				.redirectErrorStream(true).start();
		try {
			assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
			String output = new String(process.getInputStream().readAllBytes(),
					java.nio.charset.StandardCharsets.UTF_8);
			assertThat(process.exitValue()).isEqualTo(threadStopWorks() ? 1 : 124);
			if (threadStopWorks()) {
				assertThat(output).contains("java.lang.SecurityException").contains("20 ms");
			}
		} finally {
			process.destroyForcibly();
		}
	}

	/** Without a strict timeout the result of the test body comes back directly. */
	@Test
	void withoutStrictTimeoutTheResultIsReturnedDirectly() throws Throwable {
		assertThat(TimeoutUtils.performTimeoutExecution(() -> "result", contextFor("plainTarget"))).isEqualTo("result");
	}

	/**
	 * A failure that is neither an exception nor an error comes out of the worker
	 * as the very same object.
	 */
	@Test
	void plainThrowableIsRethrownAsItIs() throws Exception {
		PlainThrowable failure = new PlainThrowable();

		Throwable thrown = assertThrows(PlainThrowable.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
			throw failure;
		}, contextFor("generousStrictTimeoutTarget"), GRACE_PERIOD, REFUSE_FATAL_TERMINATION));

		assertThat(thrown).isSameAs(failure);
	}

	/**
	 * A terminator that returns instead of ending the process is itself reported as
	 * an error, after it was asked to exit with code 124.
	 */
	@Test
	void terminatorThatReturnsIsAnError() {
		ExecutorService executorService = mock(ExecutorService.class);
		AtomicInteger requestedExitCode = new AtomicInteger(-1);

		assertThrows(AssertionError.class, () -> TimeoutUtils.terminateTimedOutExecution(mock(Future.class),
				executorService, null, Duration.ZERO, requestedExitCode::set));

		assertThat(requestedExitCode).hasValue(124);
	}

	/**
	 * An interruption while waiting for the worker does not end the wait early, and
	 * the waiting thread is interrupted again afterwards.
	 */
	@Test
	void interruptedWaitKeepsTheInterruption() throws InterruptedException {
		ExecutorService executorService = mock(ExecutorService.class);
		when(executorService.isTerminated()).thenReturn(false, true);
		when(executorService.awaitTermination(anyLong(), any())).thenThrow(new InterruptedException());
		try {
			TimeoutUtils.terminateTimedOutExecution(mock(Future.class), executorService, null, GRACE_PERIOD,
					REFUSE_FATAL_TERMINATION);

			verify(executorService).awaitTermination(anyLong(), any());
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
		} finally {
			Thread.interrupted();
		}
	}

	/**
	 * The worker is a daemon thread with normal priority, even when the test runs
	 * in a thread with the lowest priority.
	 */
	@Test
	void workerIsADaemonWithNormalPriority() throws Throwable {
		TestContext context = contextFor("generousStrictTimeoutTarget");
		AtomicReference<Thread> worker = new AtomicReference<>();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread caller = new Thread(() -> {
			try {
				TimeoutUtils.performTimeoutExecution(() -> {
					worker.set(Thread.currentThread());
					return null;
				}, context, GRACE_PERIOD, REFUSE_FATAL_TERMINATION);
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		caller.setDaemon(false);
		caller.setPriority(Thread.MIN_PRIORITY);

		caller.start();
		caller.join(10_000);

		assertThat(caller.isAlive()).isFalse();
		assertThat(failure).hasValue(null);
		assertThat(worker.get().isDaemon()).isTrue();
		assertThat(worker.get().getPriority()).isEqualTo(Thread.NORM_PRIORITY);
	}

	/** A failure that is neither an exception nor an error. */
	private static final class PlainThrowable extends Throwable {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;
	}

	private static final class FatalTermination extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}

	/**
	 * Runs a busy loop past the strict timeout of the given context in the given
	 * locale and returns the timeout.
	 *
	 * @param locale  the locale the message is built in
	 * @param context the context naming the strict timeout
	 * @return the timeout failure
	 */
	private static SecurityException timeoutIn(Locale locale, TestContext context) {
		SecurityException[] failure = new SecurityException[1];
		AdviceActionWording.inLocale(locale, () -> {
			failure[0] = assertThrows(SecurityException.class,
					() -> TimeoutUtils.performTimeoutExecution(TimeoutUtilsTest::spinUntilInterrupted, context,
							GRACE_PERIOD, REFUSE_FATAL_TERMINATION));
			return failure[0].getMessage();
		});
		return failure[0];
	}

	/**
	 * Waits busily until the thread is interrupted, as a test body that runs too
	 * long but still stops when asked.
	 *
	 * @return always {@code null}
	 */
	private static Object spinUntilInterrupted() {
		while (!Thread.currentThread().isInterrupted()) {
			Thread.onSpinWait();
		}
		return null;
	}

	private static TestContext contextFor(String methodName) throws NoSuchMethodException {
		Method method = TimeoutUtilsTest.class.getDeclaredMethod(methodName);
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(TimeoutUtilsTest.class));
		return context;
	}

	/** Has no strict timeout, read through the mocked test context. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	private static void plainTarget() {
	}

	/**
	 * Names a strict timeout long enough that a test body which finishes never
	 * reaches it, read through the mocked test context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 10, unit = TimeUnit.SECONDS)
	private static void generousStrictTimeoutTarget() {
	}

	// Reflective use only, through the mocked test context.
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 20, unit = TimeUnit.MILLISECONDS)
	private static void strictTimeoutTarget() {
		// Provides the annotation consumed through the mocked test context.
	}

	/**
	 * Names a strict timeout and privileged-only reporting, read through the mocked
	 * test context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 20, unit = TimeUnit.MILLISECONDS)
	@PrivilegedExceptionsOnly("instructor text")
	private static void privilegedStrictTimeoutTarget() {
		// Provides the annotations consumed through the mocked test context.
	}
}
