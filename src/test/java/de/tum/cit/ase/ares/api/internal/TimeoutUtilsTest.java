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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

class TimeoutUtilsTest {

	/** The display locale before each test, restored afterwards. */
	private Locale previous;

	/** Reads the timeout texts in English, whatever the JVM's locale. */
	@BeforeEach
	void useEnglish() {
		previous = Locale.getDefault();
		Locale.setDefault(Locale.ENGLISH);
	}

	/** Restores the display locale. */
	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	/** A policy enabling privileged-exceptions-only reporting. */
	private static final String POLICY_ENABLED = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedLowRuntime.yaml";
	/** A policy explicitly disabling privileged-exceptions-only reporting. */
	private static final String POLICY_DISABLED = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelLowRuntime.yaml";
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

		TimeoutUtils.terminateTimedOutExecution(future, executorService, null, Duration.ofSeconds(1).toNanos(),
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
	 * Under the policy's privileged-only reporting the timeout is still thrown
	 * wrapped as a privileged exception, as before, so the report shows it instead
	 * of the instructor text. Only the wrapped failure's type and text changed.
	 */
	@Test
	void privilegedOnlyTimeoutIsStillWrappedAsPrivileged() throws Exception {
		TestContext context = contextFor("policyEnabledTimeoutTarget"); //$NON-NLS-1$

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

	/** With an enabling policy, a timeout is still reported as a timeout. */
	@Test
	void policyEnabledTimeoutStaysPrivileged() throws Exception {
		TestContext context = contextFor("policyEnabledTimeoutTarget"); //$NON-NLS-1$

		PrivilegedException failure = assertThrows(PrivilegedException.class,
				() -> TimeoutUtils.performTimeoutExecution(() -> {
					Thread.sleep(1000);
					return null;
				}, context, GRACE_PERIOD, REFUSE_FATAL_TERMINATION));

		assertThat(failure.getPriviledgedThrowable().getMessage()).contains("execution timed out after");
	}

	/** With a disabling policy, a timeout is reported as an ordinary failure. */
	@Test
	void policyDisabledTimeoutStaysNormal() throws Exception {
		TestContext context = contextFor("policyDisabledTimeoutTarget"); //$NON-NLS-1$

		SecurityException failure = assertThrows(SecurityException.class,
				() -> TimeoutUtils.performTimeoutExecution(() -> {
					Thread.sleep(1000);
					return null;
				}, context, GRACE_PERIOD, REFUSE_FATAL_TERMINATION));

		assertThat(failure.getMessage()).contains("execution timed out after");
	}

	/**
	 * A worker that stops after its interruption gets the grace period for its own
	 * cleanup. The timeout is long enough that the worker has started before it
	 * expires, even on a loaded machine.
	 *
	 * @throws Exception if the context cannot be built
	 */
	@Test
	void interruptionAwareExecutionHasTimeForBoundedFrameworkCleanup() throws Exception {
		AtomicBoolean workerFinished = new AtomicBoolean();
		AtomicInteger requestedExitCode = new AtomicInteger(-1);
		TestContext context = contextFor("cleanupTarget"); //$NON-NLS-1$

		assertThrows(SecurityException.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
			try {
				while (!Thread.currentThread().isInterrupted()) {
					Thread.onSpinWait();
				}
			} finally {
				long cleanupDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(200);
				while (System.nanoTime() < cleanupDeadline) {
					Thread.onSpinWait();
				}
				workerFinished.set(true);
			}
			return null;
		}, context, Duration.ofSeconds(1), requestedExitCode::set));

		assertThat(workerFinished).isTrue();
		assertThat(requestedExitCode).hasValue(-1);
	}

	@Test
	void anUnusableCallerDefaultIsRefusedBeforeTheWorkerStarts() throws Exception {
		AtomicBoolean executionStarted = new AtomicBoolean();
		TestContext context = contextFor("strictTimeoutTarget"); //$NON-NLS-1$

		assertThrows(IllegalArgumentException.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
			executionStarted.set(true);
			return null;
		}, context, Duration.ofSeconds(Long.MAX_VALUE), exitCode -> fail("must not terminate the fork"))); //$NON-NLS-1$

		assertThat(executionStarted).isFalse();
	}

	/**
	 * A sub-millisecond timeout is waited for in full rather than rounded down to
	 * the zero that would fail the test at once.
	 */
	@Test
	void aSubMillisecondTimeoutIsWaitedForInFull() throws Exception {
		TestContext context = contextFor("subMillisecondTimeout"); //$NON-NLS-1$
		long startedAt = System.nanoTime();

		assertThrows(SecurityException.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
			while (!Thread.currentThread().isInterrupted()) {
				Thread.onSpinWait();
			}
			return null;
		}, context, Duration.ofSeconds(5), exitCode -> fail("must not terminate the fork"))); //$NON-NLS-1$

		assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isGreaterThanOrEqualTo(Duration.ofNanos(500_000));
		assertThat(TimeoutUtils.timeoutNanos(Duration.ofNanos(500_000))).isEqualTo(500_000);
	}

	/**
	 * A timeout below one millisecond is named in the failure message rather than
	 * left empty, and whole milliseconds keep their short form.
	 */
	@Test
	void aSubMillisecondTimeoutIsNamedInTheMessage() {
		assertThat(TimeoutUtils.formatDuration(Duration.ofNanos(500_000))).isEqualTo("500 \u00b5s"); //$NON-NLS-1$
		assertThat(TimeoutUtils.formatDuration(Duration.ofNanos(1_000_250))).isEqualTo("1 ms 250 ns"); //$NON-NLS-1$
		assertThat(TimeoutUtils.formatDuration(Duration.ofMillis(200))).isEqualTo("200 ms"); //$NON-NLS-1$
		assertThat(TimeoutUtils.formatDuration(Duration.ZERO)).isEqualTo("0 ms"); //$NON-NLS-1$
	}

	/**
	 * The wait hands the future exactly the nanosecond count, not a value rounded
	 * to milliseconds.
	 *
	 * @throws Exception if the stubbed wait fails
	 */
	@Test
	void theWaitReceivesTheTimeoutInNanoseconds() throws Exception {
		@SuppressWarnings("unchecked")
		Future<String> future = mock(Future.class);
		when(future.get(anyLong(), any(TimeUnit.class))).thenReturn("done"); //$NON-NLS-1$

		assertThat(TimeoutUtils.awaitResult(future, 500_000)).isEqualTo("done"); //$NON-NLS-1$
		verify(future).get(500_000L, TimeUnit.NANOSECONDS);
	}

	/**
	 * An annotation timeout too long for a nanosecond count, or even for a
	 * duration, is refused before the test runs instead of meaning no limit.
	 *
	 * @param methodName the fixture naming the huge timeout.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "hugeMillisecondTimeout", "unrepresentableTimeout", "hugeDayTimeout" })
	void aHugeAnnotationTimeoutIsRefused(String methodName) throws NoSuchMethodException {
		TestContext context = contextFor(methodName);

		IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
				() -> TimeoutUtils.performTimeoutExecution(() -> fail("must not run the test"), context, //$NON-NLS-1$
						Duration.ofSeconds(5), exitCode -> fail("must not terminate the fork"))); //$NON-NLS-1$
		assertThat(refusal).hasMessageContaining("@StrictTimeout").hasMessageContaining("too long"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * An annotation timeout too negative for a nanosecond count, or even for a
	 * duration, still times out at once, as any negative timeout does, instead of
	 * turning into no limit.
	 *
	 * @param methodName the fixture naming the negative timeout.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "hugeNegativeSecondTimeout", "hugeNegativeDayTimeout" })
	void aHugeNegativeAnnotationTimeoutStillTimesOutAtOnce(String methodName) throws Throwable {
		TestContext context = contextFor(methodName);

		assertThat(TimeoutUtils.timeoutNanos(TimeoutUtils.findTimeout(context).orElseThrow()))
				.isEqualTo(Long.MIN_VALUE);
		assertThrows(SecurityException.class,
				() -> TimeoutUtils.performTimeoutExecution(TimeoutUtilsTest::spinUntilInterrupted, context,
						Duration.ofSeconds(5), exitCode -> fail("must not terminate the fork"))); //$NON-NLS-1$
	}

	@Test
	void jupiterKeepsItsFiftyMillisecondDefault() throws Exception {
		java.lang.reflect.Field field = TimeoutUtils.class.getDeclaredField("DEFAULT_TERMINATION_GRACE_PERIOD"); //$NON-NLS-1$
		field.setAccessible(true);

		assertThat((Duration) field.get(null)).isEqualTo(Duration.ofMillis(50));
	}

	@Test
	void policyTimeoutAppliesWithoutAnAnnotation() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextFor("policyOnly"))).contains(Duration.ofMillis(20)); //$NON-NLS-1$
	}

	@Test
	void annotationTimeoutWinsOverThePolicy() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextFor("annotationAndPolicyWithGrace"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(300));
	}

	/**
	 * A policy on the test method beats a {@code @StrictTimeout} on its class,
	 * since the nearer setting wins.
	 */
	@Test
	void aMethodPolicyBeatsAClassAnnotation() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextIn(ClassAnnotationMethodPolicy.class, "test"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(20));
	}

	/** A {@code @StrictTimeout} on the test method beats a policy on its class. */
	@Test
	void aMethodAnnotationBeatsAClassPolicy() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextIn(ClassPolicyMethodAnnotation.class, "test"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(300));
	}

	/**
	 * A nearer policy that sets no timeout leaves the class's
	 * {@code @StrictTimeout} in force.
	 */
	@Test
	void aNearerPolicyWithoutATimeoutKeepsTheClassAnnotation() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextIn(ClassAnnotationMethodPolicy.class, "policyWithoutTimeout"))) //$NON-NLS-1$
				.contains(Duration.ofSeconds(10));
	}

	/**
	 * A policy on the test method beats a {@code @StrictTimeout} on its class even
	 * when that annotation is too long, since only the timeout that applies is
	 * converted.
	 */
	@Test
	void aMethodPolicyBeatsAHugeClassAnnotation() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextIn(HugeClassAnnotationMethodPolicy.class, "test"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(20));
	}

	/**
	 * A huge {@code @StrictTimeout} on the class is still refused when it is the
	 * timeout that applies, because the nearer policy sets none.
	 */
	@Test
	void aHugeClassAnnotationThatAppliesIsStillRefused() throws Exception {
		TestContext context = contextIn(HugeClassAnnotationMethodPolicy.class, "policyWithoutTimeout"); //$NON-NLS-1$

		IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
				() -> TimeoutUtils.findTimeout(context));
		assertThat(refusal).hasMessageContaining("@StrictTimeout").hasMessageContaining("too long"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * A huge {@code @StrictTimeout} on the test method beats a policy on its class
	 * and is refused, since it is the timeout that applies.
	 */
	@Test
	void aHugeMethodAnnotationBeatsAClassPolicyAndIsRefused() throws Exception {
		TestContext context = contextIn(ClassPolicyMethodAnnotation.class, "hugeTest"); //$NON-NLS-1$

		IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
				() -> TimeoutUtils.findTimeout(context));
		assertThat(refusal).hasMessageContaining("@StrictTimeout").hasMessageContaining("too long"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * A test method without a policy of its own keeps its class policy's timeout.
	 */
	@Test
	void aMethodWithoutItsOwnPolicyKeepsTheClassPolicyTimeout() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextIn(ClassPolicyMethodAnnotation.class, "classPolicyOnly"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(20));
	}

	/**
	 * An active method policy that names no file is refused before the test body
	 * runs, rather than hiding the class policy's timeout.
	 */
	@Test
	void aBlankMethodPolicyHidingTheClassPolicyIsRefusedBeforeTheBodyRuns() throws Exception {
		TestContext context = contextIn(ClassPolicyMethodAnnotation.class, "policyWithoutFile"); //$NON-NLS-1$
		AtomicBoolean bodyRan = new AtomicBoolean();

		SecurityException refusal = assertThrows(SecurityException.class,
				() -> TimeoutUtils.performTimeoutExecution(() -> bodyRan.getAndSet(true), context));

		assertThat(refusal).hasMessage(Messages.localized("security.policy.blank.hides.policy.file", //$NON-NLS-1$
				ClassPolicyMethodAnnotation.class.getName() + "#policyWithoutFile", //$NON-NLS-1$
				"src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml", //$NON-NLS-1$
				ClassPolicyMethodAnnotation.class.getName()));
		assertThat(bodyRan).isFalse();
	}

	/**
	 * An active method policy that names no file and hides nothing runs the body
	 * policy-free, without a timeout.
	 */
	@Test
	void aBlankPolicyWithoutAFartherOneRunsWithoutATimeout() throws Throwable {
		assertThat(TimeoutUtils.performTimeoutExecution(() -> "result", contextFor("blankPolicyAlone"))) //$NON-NLS-1$ //$NON-NLS-2$
				.isEqualTo("result"); //$NON-NLS-1$
	}

	@Test
	void policyGraceAppliesWhenAnAnnotationSetsTheTimeout() throws Exception {
		assertThat(TimeoutUtils.findTerminationGracePeriod(contextFor("annotationAndPolicyWithGrace"))) //$NON-NLS-1$
				.contains(Duration.ofMillis(10));
	}

	@Test
	void noPolicyMeansAnnotationOnly() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextFor("strictTimeoutTarget"))).contains(Duration.ofMillis(20)); //$NON-NLS-1$
		assertThat(TimeoutUtils.findTerminationGracePeriod(contextFor("strictTimeoutTarget"))).isEmpty(); //$NON-NLS-1$
		assertThat(TimeoutUtils.findTimeout(contextFor("unbounded"))).isEmpty(); //$NON-NLS-1$
	}

	@Test
	void deactivatedPolicyMeansAnnotationOnly() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextFor("deactivatedPolicy"))).isEmpty(); //$NON-NLS-1$
	}

	@Test
	void aPolicyWithoutTheCategoryBoundsNothing() throws Exception {
		assertThat(TimeoutUtils.findTimeout(contextFor("policyWithoutTestBehavior"))).isEmpty(); //$NON-NLS-1$
	}

	@Test
	void zeroPolicyGraceIsConfiguredRatherThanAbsent() throws Exception {
		assertThat(TimeoutUtils.findTerminationGracePeriod(contextFor("policyWithZeroGrace"))) //$NON-NLS-1$
				.contains(Duration.ZERO);
	}

	@Test
	void policyGraceOverridesTheCallersDefault() throws Exception {
		AtomicBoolean workerStarted = new AtomicBoolean();
		AtomicBoolean releaseWorker = new AtomicBoolean();
		AtomicInteger requestedExitCode = new AtomicInteger(-1);
		TestContext context = contextFor("policyWithGrace"); //$NON-NLS-1$
		long startedAt = System.nanoTime();
		try {
			assertThrows(FatalTermination.class, () -> TimeoutUtils.performTimeoutExecution(() -> {
				workerStarted.set(true);
				return spinThroughStops(releaseWorker);
			}, context, Duration.ofSeconds(30), exitCode -> {
				requestedExitCode.set(exitCode);
				throw new FatalTermination();
			}));
		} finally {
			releaseWorker.set(true);
		}

		assertThat(workerStarted).isTrue();
		assertThat(requestedExitCode).hasValue(124);
		assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(10));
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
				executorService, null, 0L, requestedExitCode::set));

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
			TimeoutUtils.terminateTimedOutExecution(mock(Future.class), executorService, null, GRACE_PERIOD.toNanos(),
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

	/**
	 * A context for a fixture method declared in this test class.
	 *
	 * @param methodName the fixture's name.
	 * @return the context.
	 * @throws NoSuchMethodException if the fixture does not exist.
	 */
	private static TestContext contextFor(String methodName) throws NoSuchMethodException {
		return contextIn(TimeoutUtilsTest.class, methodName);
	}

	/**
	 * A context for a fixture method declared in the given class.
	 *
	 * @param testClass  the class declaring the fixture.
	 * @param methodName the fixture's name.
	 * @return the context.
	 * @throws NoSuchMethodException if the fixture does not exist.
	 */
	private static TestContext contextIn(Class<?> testClass, String methodName) throws NoSuchMethodException {
		Method method = testClass.getDeclaredMethod(methodName);
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(testClass));
		return context;
	}

	/**
	 * Has a 10 s {@code @StrictTimeout} on the class and policies on its methods.
	 */
	@StrictTimeout(value = 10, unit = TimeUnit.SECONDS)
	private static final class ClassAnnotationMethodPolicy {

		/** Runs under a policy with a 20 ms timeout. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml")
		private static void test() {
		}

		/** Runs under a policy that sets no timeout. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyWithoutTestBehavior.yaml")
		private static void policyWithoutTimeout() {
		}
	}

	/**
	 * Has a policy with a 20 ms timeout on the class and annotations on its
	 * methods.
	 */
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml")
	private static final class ClassPolicyMethodAnnotation {

		/** Runs under a 300 ms {@code @StrictTimeout}. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@StrictTimeout(value = 300, unit = TimeUnit.MILLISECONDS)
		private static void test() {
		}

		/** Has a {@code @StrictTimeout} in days too large even for a duration. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@StrictTimeout(value = Long.MAX_VALUE, unit = TimeUnit.DAYS)
		private static void hugeTest() {
		}

		/** Runs under the class policy alone. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		private static void classPolicyOnly() {
		}

		/** Has an active policy that names only the folder of the code, no file. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy(withinPath = "classes/example")
		private static void policyWithoutFile() {
		}
	}

	/**
	 * Has a {@code @StrictTimeout} on the class too large even for a duration, and
	 * policies on its methods.
	 */
	@StrictTimeout(value = Long.MAX_VALUE, unit = TimeUnit.DAYS)
	private static final class HugeClassAnnotationMethodPolicy {

		/** Runs under a policy with a 20 ms timeout. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml")
		private static void test() {
		}

		/** Runs under a policy that sets no timeout. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyWithoutTestBehavior.yaml")
		private static void policyWithoutTimeout() {
		}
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

	/** Has a timeout long enough for the worker to start before it expires. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 500, unit = TimeUnit.MILLISECONDS)
	private static void cleanupTarget() {
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 500, unit = TimeUnit.MICROSECONDS)
	private static void subMillisecondTimeout() {
		// Provides a timeout below one millisecond.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = Long.MAX_VALUE, unit = TimeUnit.SECONDS)
	private static void unrepresentableTimeout() {
		// Provides a timeout no nanosecond count holds.
	}

	/** Has the largest timeout in milliseconds, too long for a nanosecond count. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = Long.MAX_VALUE, unit = TimeUnit.MILLISECONDS)
	private static void hugeMillisecondTimeout() {
	}

	/** Has a timeout in days too large even for a duration. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = Long.MAX_VALUE, unit = TimeUnit.DAYS)
	private static void hugeDayTimeout() {
	}

	/** Has a negative timeout in seconds too large for a nanosecond count. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = -10_000_000_000L, unit = TimeUnit.SECONDS)
	private static void hugeNegativeSecondTimeout() {
	}

	/** Has a negative timeout in days too large even for a duration. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = Long.MIN_VALUE, unit = TimeUnit.DAYS)
	private static void hugeNegativeDayTimeout() {
	}

	/**
	 * Has an active policy naming only the folder of the code, and nothing farther.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(withinPath = "classes/example")
	private static void blankPolicyAlone() {
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml")
	private static void policyOnly() {
		// Provides a policy with a timeout and no annotation.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 300, unit = TimeUnit.MILLISECONDS)
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsWithGrace.yaml")
	private static void annotationAndPolicyWithGrace() {
		// Provides an annotation timeout beside a policy with a grace period.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsWithGrace.yaml")
	private static void policyWithGrace() {
		// Provides a policy timeout of 500 ms with a 10 ms grace period.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsZeroGrace.yaml")
	private static void policyWithZeroGrace() {
		// Provides a policy grace period of zero.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml", activated = false)
	private static void deactivatedPolicy() {
		// Provides a deactivated policy with a timeout.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyWithoutTestBehavior.yaml")
	private static void policyWithoutTestBehavior() {
		// Provides an active policy without the category.
	}

	@SuppressWarnings("PMD.UnusedPrivateMethod")
	private static void unbounded() {
		// Provides neither annotation nor policy.
	}

	/**
	 * Carries an enabling policy and a timeout; used only through the mocked test
	 * context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = POLICY_ENABLED)
	@StrictTimeout(value = 20, unit = TimeUnit.MILLISECONDS)
	private static void policyEnabledTimeoutTarget() {
	}

	/**
	 * Carries a disabling policy and a timeout; used only through the mocked test
	 * context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = POLICY_DISABLED)
	@StrictTimeout(value = 20, unit = TimeUnit.MILLISECONDS)
	private static void policyDisabledTimeoutTarget() {
	}
}
