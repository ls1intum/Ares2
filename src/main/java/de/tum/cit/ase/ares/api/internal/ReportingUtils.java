package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.assertj.core.api.SoftAssertionError;
import org.assertj.core.error.AssertJMultipleFailuresError;
import org.assertj.core.error.MultipleAssertionsError;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;
import org.opentest4j.TestAbortedException;
import org.slf4j.*;

import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.sanitization.*;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;

/**
 * For handling and post processing Exceptions and Errors.
 *
 * @author Christian Femers
 */
@API(status = Status.INTERNAL)
public final class ReportingUtils {

	private static final Logger LOG = LoggerFactory.getLogger(ReportingUtils.class);

	/** The most failures the search for a blocked action reads in one report. */
	private static final int MAX_SCANNED_FAILURES = 256;

	/** The most characters of a caught refusal that its line shows. */
	private static final int MAX_LINE_CHARACTERS = 4_000;

	/** The Unicode categories a line shows as numbers, as they could forge one. */
	private static final Set<Integer> INVISIBLE_CHARACTERS = Set.of((int) Character.CONTROL, (int) Character.FORMAT,
			(int) Character.SURROGATE, (int) Character.LINE_SEPARATOR, (int) Character.PARAGRAPH_SEPARATOR);

	/**
	 * How long the search for a blocked action, and the sanitising of the report,
	 * may each take. Both run on a worker thread, because reading a failure locks
	 * it or calls student code, which may hold that lock or never return.
	 */
	private static final Duration INSPECTION_TIMEOUT = Duration.ofSeconds(2);

	/**
	 * The Java runtime's own lists that keep their members themselves, so reading
	 * them cannot call a list method student code wrote or wraps.
	 */
	private static final Set<Class<?>> SELF_CONTAINED_LISTS = Set.of(ArrayList.class, List.of().getClass(),
			List.of(1).getClass(), Arrays.asList().getClass(), Collections.emptyList().getClass(),
			Collections.singletonList(1).getClass());

	/**
	 * Library failures whose own versions of read methods are trusted, each with
	 * those methods: they only join or format their members' messages, and
	 * redacting them would hide ordinary failed assertions.
	 */
	private static final Map<Class<?>, Set<String>> TRUSTED_LIBRARY_METHODS = Map.of(MultipleFailuresError.class,
			Set.of("getMessage"), AssertJMultipleFailuresError.class, Set.of("getMessage"), //$NON-NLS-1$ //$NON-NLS-2$
			MultipleAssertionsError.class, Set.of("getMessage"), AssertionFailedError.class, Set.of("toString")); //$NON-NLS-1$ //$NON-NLS-2$

	static {
		// Initialize
		ThrowableSanitizer.sanitize(null);
	}

	private ReportingUtils() {
	}

	public static <T> T doProceedAndPostProcess(Invocation<T> invocation, TestContext context) throws Throwable {
		try {
			return invocation.proceed();
		} catch (Throwable t) {
			throw processThrowable(t, context);
		}
	}

	/**
	 * Turns a failure into what the report shows. A hidden test shows only a fixed
	 * failure without cause or stack, aborts and Ares faults included. Otherwise an
	 * Ares fault shows a fixed text asking to contact the instructor, and any other
	 * failure is cleaned, or reported as {@link #privilegedOnlyReport} says under
	 * privileged-only reporting.
	 *
	 * @param t       the failure the test threw
	 * @param context the context of the test
	 * @return the failure to report
	 */
	public static Throwable processThrowable(Throwable t, TestContext context) {
		if (context.findTestType().orElse(null) == TestType.HIDDEN) {
			logHiddenInternalError(t);
			return hiddenFailure();
		}
		boolean aresInternalError = isAresInternalError(t);
		if (aresInternalError) {
			LOG.error("Ares internal error during test execution", t); //$NON-NLS-1$
		}
		if (aresInternalError) {
			return new SecurityException(localized("reporting.ares_internal_error")); //$NON-NLS-1$
		}
		Inspection inspection = inspect(t);
		Optional<String> nonprivilegedFailureMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context);
		if (nonprivilegedFailureMessage.isPresent()) {
			return privilegedOnlyReport(t, inspection, context, nonprivilegedFailureMessage.get());
		}
		return inspectedReport(t, inspection, ConfigurationUtils.getSecurityViolationFeedbackLevel(context),
				ConfigurationUtils.findPolicySource(context));
	}

	/**
	 * Notes in the build log that Ares itself failed during a hidden test. The line
	 * is fixed and carries neither the fault's text nor its stack, because a
	 * student can read the build log and a hidden test must not reveal why it
	 * failed.
	 */
	private static void logHiddenInternalError(Throwable t) {
		if (isAresInternalError(t)) {
			LOG.error("Ares internal error during a hidden test; details are withheld because the test is hidden"); //$NON-NLS-1$
		}
	}

	/**
	 * The report under privileged-only reporting. A blocked action found anywhere
	 * in the failure shows only its kind, as at {@code MEDIUM}, or the {@code LOW}
	 * text at {@code LOW}, and never the text of the failures around it. Without
	 * one, a privileged failure keeps its report, redacted as at {@code MEDIUM}
	 * when the search could not read it completely; JUnit's own abort or failed
	 * JUnit 4 assumption stays an abort, as {@link #abortReport} says; any other
	 * failure is reported as the instructor's text.
	 */
	private static Throwable privilegedOnlyReport(Throwable t, Inspection inspection, TestContext context,
			String nonprivilegedFailureMessage) {
		SecurityViolationFeedback.PolicySource policy = ConfigurationUtils.findPolicySource(context);
		if (inspection.violation() != null) {
			return renderedViolation(t, inspection, levelForABlockedAction(context), policy);
		}
		if (t instanceof PrivilegedException) {
			return inspectedReport(t, inspection, levelForABlockedAction(context), policy);
		}
		if (t.getClass() == TestAbortedException.class || ThrowableSanitizer.isJUnit4Assumption(t.getClass())) {
			return abortReport(t, nonprivilegedFailureMessage);
		}
		return nonprivilegedFailure(nonprivilegedFailureMessage);
	}

	/**
	 * The report of an abort or failed assumption of JUnit's own, never a subclass
	 * student code wrote: a new abort with the instructor's text and the abort's
	 * stack, so neither its own message, which the tested code may have written,
	 * nor any failure it carries is shown. Built within the bound, since reading
	 * the stack locks the abort; when that cannot finish, the abort has no stack.
	 *
	 * @param t    the abort.
	 * @param text the instructor's text.
	 * @return the failure to report.
	 */
	private static Throwable abortReport(Throwable t, String text) {
		return rebuiltOrStackless(withinTheBound(() -> abortWithoutItsOwnText(t, text)), text);
	}

	/**
	 * The abort rebuilt within the bound, or, when copying the stack could not
	 * finish, a new abort with the instructor's text and no stack. Neither shows
	 * anything of the original abort, so the test stays skipped either way.
	 *
	 * @param rebuilt the rebuilt abort; empty when the copy did not finish.
	 * @param text    the instructor's text.
	 * @return the abort to report.
	 */
	static Throwable rebuiltOrStackless(Optional<Throwable> rebuilt, String text) {
		return rebuilt.orElseGet(() -> stacklessAbort(text));
	}

	/**
	 * A new abort with the instructor's text and no stack.
	 *
	 * @param text the instructor's text.
	 * @return the abort.
	 */
	private static Throwable stacklessAbort(String text) {
		TestAbortedException abort = new TestAbortedException(text);
		abort.setStackTrace(new StackTraceElement[0]);
		return abort;
	}

	/**
	 * A new abort with the given text and the given abort's stack, and nothing
	 * else.
	 *
	 * @param t    the abort.
	 * @param text the instructor's text.
	 * @return the new abort.
	 */
	private static Throwable abortWithoutItsOwnText(Throwable t, String text) {
		TestAbortedException rebuilt = new TestAbortedException(text);
		rebuilt.setStackTrace(t.getStackTrace());
		return rebuilt;
	}

	/**
	 * The level a blocked action is shown at: the policy's, but at most
	 * {@code MEDIUM} when the policy reports only privileged failures, so the
	 * target, hint and stack never show then; {@code LOW} stays {@code LOW}.
	 *
	 * @param context the test context.
	 * @return the level.
	 */
	private static SecurityViolationFeedbackLevel levelForABlockedAction(TestContext context) {
		SecurityViolationFeedbackLevel level = ConfigurationUtils.getSecurityViolationFeedbackLevel(context);
		if (hidesTheTarget(level) || ConfigurationUtils.getNonprivilegedFailureMessage(context).isEmpty()) {
			return level;
		}
		return SecurityViolationFeedbackLevel.MEDIUM;
	}

	/**
	 * Builds the lines that tell of refusals which were caught, each at the level a
	 * blocked action is shown at. Refusals that look the same at that level share
	 * one line.
	 *
	 * @param refusals the refusals.
	 * @param context  the context of the test, which must not be hidden.
	 * @return the lines, none of them holding a line break.
	 */
	public static List<String> linesOfCaughtRefusals(List<SecurityViolationFeedback.Violation> refusals,
			TestContext context) {
		SecurityViolationFeedbackLevel level = levelForABlockedAction(context);
		SecurityViolationFeedback.PolicySource policy = ConfigurationUtils.findPolicySource(context);
		String test = context.testClass().map(Class::getSimpleName).orElse("") + "." //$NON-NLS-1$ //$NON-NLS-2$
				+ context.testMethod().map(Method::getName).orElse(""); //$NON-NLS-1$
		return refusals.stream().map(refusal -> SecurityViolationFeedback.render(refusal, level, policy))
				.map(text -> localized("reporting.caught.refusal", test, onOneLine(text))).distinct().toList(); //$NON-NLS-1$
	}

	/**
	 * Writes a text on one line: a line break as {@code \n}, any other invisible
	 * control or format character as its number, and no more than
	 * {@link #MAX_LINE_CHARACTERS} characters of the text.
	 *
	 * @param text the text.
	 * @return the text without line breaks.
	 */
	private static String onOneLine(String text) {
		StringBuilder line = new StringBuilder();
		text.codePoints().limit(MAX_LINE_CHARACTERS).forEach(character -> {
			if (character == '\n') {
				line.append("\\n"); //$NON-NLS-1$
			} else if (INVISIBLE_CHARACTERS.contains(Character.getType(character))) {
				line.append(String.format(Locale.ROOT, "\\u%04x", character)); //$NON-NLS-1$
			} else {
				line.appendCodePoint(character);
			}
		});
		return line.toString();
	}

	/**
	 * The report of a failure whose own report may be shown: a blocked action at
	 * the feedback level, the fixed text when the failure may hide one, and
	 * otherwise the failure sanitised within the bound.
	 */
	private static Throwable inspectedReport(Throwable t, Inspection found, SecurityViolationFeedbackLevel level,
			SecurityViolationFeedback.PolicySource policy) {
		Inspection inspection = found.shownAt(level);
		if (inspection.violation() != null) {
			return renderedViolation(t, inspection, level, policy);
		}
		return inspection.mayHideAViolation(level) ? unreadReport(t, inspection) : sanitizedWithin(t, inspection);
	}

	/**
	 * Applies the policy's feedback level to a blocked action that fails outside
	 * the test invocation, such as in a JUnit callback where Ares checks the
	 * architecture; any other failure is returned unchanged.
	 *
	 * @param t       the failure.
	 * @param context the test context.
	 * @return the failure to report.
	 */
	public static Throwable processBlockedAction(Throwable t, TestContext context) {
		return blockedActionReport(t, inspect(t), context);
	}

	/**
	 * Reports a failure of a test's constructor or lifecycle method like one of the
	 * test: a hidden test's as the hidden text, a blocked action at the feedback
	 * level, and under privileged-only reporting as {@link #privilegedOnlyReport}
	 * says. Otherwise an aborted test without a blocked action keeps its report. An
	 * unreadable policy fails the test, with the setup failure attached.
	 *
	 * @param t       the failure.
	 * @param context the test context.
	 * @return the failure to report.
	 */
	public static Throwable processLifecycleFailure(Throwable t, TestContext context) {
		if (context.findTestType().orElse(null) == TestType.HIDDEN) {
			return redactHiddenLifecycleFailure(t);
		}
		try {
			ConfigurationUtils.findPolicyFailureFeedback(context);
		} catch (RuntimeException unreadablePolicy) {
			return unreadablePolicyReport(unreadablePolicy, t);
		}
		Inspection inspection = inspect(t);
		Optional<String> nonprivilegedFailureMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context);
		if (nonprivilegedFailureMessage.isPresent()) {
			return privilegedOnlyReport(t, inspection, context, nonprivilegedFailureMessage.get());
		}
		if (t instanceof PrivilegedException) {
			return inspectedReport(t, inspection, ConfigurationUtils.getSecurityViolationFeedbackLevel(context),
					ConfigurationUtils.findPolicySource(context));
		}
		return blockedActionReport(t, inspection, context);
	}

	/**
	 * The instructor's replacement text for a failure that is not privileged, as a
	 * plain assertion failure without the Ares prefix, so an ordinary wrong answer
	 * is not labelled a security violation.
	 *
	 * @param text the instructor's text.
	 * @return the failure to report.
	 */
	private static AssertionError nonprivilegedFailure(String text) {
		return new AssertionError(text);
	}

	/**
	 * The report of a setup failure under a policy file that cannot be read: a new
	 * exception with the policy's error as its message and cause, so the cached
	 * error is never changed, and the setup failure attached as suppressed.
	 *
	 * @param unreadablePolicy why the policy could not be read.
	 * @param setupFailure     the failure of the setup method.
	 * @return the report.
	 */
	private static SecurityException unreadablePolicyReport(RuntimeException unreadablePolicy, Throwable setupFailure) {
		SecurityException report = new SecurityException(unreadablePolicy.getMessage(), unreadablePolicy);
		report.addSuppressed(setupFailure);
		return report;
	}

	/**
	 * Applies the feedback level to an inspected failure outside the test
	 * invocation. A failure with no blocked action keeps its report: unchanged at
	 * {@code HIGH} and {@code DEBUG}, at {@code MEDIUM} and {@code LOW} as the copy
	 * made after the search, so nothing attached later shows. A blocked action is
	 * shown at {@link #levelForABlockedAction} as {@link #renderedViolation} says,
	 * so at {@code HIGH} it is sanitised as in a failing test.
	 */
	private static Throwable blockedActionReport(Throwable t, Inspection found, TestContext context) {
		Inspection inspection = found.shownAt(levelForABlockedAction(context));
		if (inspection.violation() == null) {
			SecurityViolationFeedbackLevel level = ConfigurationUtils.getSecurityViolationFeedbackLevel(context);
			if (inspection.mayHideAViolation(level)) {
				return unreadReport(t, inspection);
			}
			return hidesTheTarget(level) ? sanitizedWithin(t, inspection) : t;
		}
		return renderedViolation(t, inspection, levelForABlockedAction(context),
				ConfigurationUtils.findPolicySource(context));
	}

	/**
	 * What the search for a blocked action found: a violation, nothing, or, when it
	 * could not finish, an unknown result.
	 *
	 * @param violation      the blocked action found, or null.
	 * @param complete       whether every carried failure was read.
	 * @param skipped        whether a failure overrides, in student code, a method
	 *                       the report reads, since it may still carry a blocked
	 *                       action the report would later reveal, or run student
	 *                       code when read.
	 * @param violationStack the stack of the blocked action found, empty when none.
	 * @param quoted         whether the blocked action is known only from a text
	 *                       the JVM quotes it in.
	 */
	private record Inspection(SecurityViolationFeedback.Violation violation, boolean complete, boolean skipped,
			List<StackTraceElement> violationStack, boolean quoted) {

		/** Every failure was read and none was a blocked action. */
		static final Inspection NONE = new Inspection(null, true, false, List.of(), false);

		/** The search stopped before reading every failure. */
		static final Inspection INCOMPLETE = new Inspection(null, false, false, List.of(), false);

		/**
		 * What the report at a level is based on. HIGH shows a failure that quotes a
		 * blocked action as it is, since the quote is all the JVM kept.
		 *
		 * @param level the level the report is shown at.
		 * @return this result, without the quoted blocked action at {@code HIGH}.
		 */
		Inspection shownAt(SecurityViolationFeedbackLevel level) {
			return quoted && level == SecurityViolationFeedbackLevel.HIGH
					? new Inspection(null, complete, skipped, List.of(), false)
					: this;
		}

		/**
		 * Whether a failure with no blocked action found may still carry one: the
		 * search did not finish, or, at {@code MEDIUM} or {@code LOW}, which hide the
		 * target, it skipped a getter that the regular report would later call.
		 *
		 * @param level the policy's feedback level.
		 * @return true when the report has to be redacted
		 */
		boolean mayHideAViolation(SecurityViolationFeedbackLevel level) {
			return !complete || skipped && hidesTheTarget(level);
		}
	}

	/**
	 * The fixed failure of a hidden test, for every throwable, aborts included,
	 * since student code can abort a test itself and so turn a failure into a skip.
	 * Its reason is Student-Code whatever the cause, so the reason says nothing
	 * about why the hidden test failed.
	 */
	private static SecurityException hiddenFailure() {
		SecurityException failure = new SecurityException(localized("test_guard.hidden_test_failed")); //$NON-NLS-1$
		failure.setStackTrace(new StackTraceElement[0]);
		return failure;
	}

	/**
	 * Redacts a failure of a hidden test's setup, teardown or Ares callback, or of
	 * class setup shared with one, logging an Ares fault as the same fixed line a
	 * hidden test body logs.
	 *
	 * @param original the failure.
	 * @return the fixed hidden result
	 */
	public static Throwable redactHiddenLifecycleFailure(Throwable original) {
		logHiddenInternalError(original);
		return hiddenFailure();
	}

	/**
	 * Searches a failure for a blocked action within the bound, so a lock student
	 * code holds on the failure cannot stop the report.
	 */
	private static Inspection inspect(Throwable t) {
		return withinTheBound(() -> violationIn(t)).orElse(Inspection.INCOMPLETE);
	}

	/**
	 * Runs one step of a report on its own worker thread and waits at most
	 * {@link #INSPECTION_TIMEOUT}; empty when it fails or runs late. A worker still
	 * running is stopped as a timed-out strict timeout is: if it ignores the
	 * interruption, the run is abandoned, so no later test starts. An interrupt
	 * flag student code set on the caller does not cut the wait short and is set
	 * again afterwards.
	 */
	private static <R> Optional<R> withinTheBound(Callable<R> step) {
		return withTheInterruptKept(
				() -> onAWorker(step, Executors.newSingleThreadExecutor(ReportingUtils::inspectionThread)));
	}

	/**
	 * Clears the caller's interrupt flag while waiting runs, and sets it again
	 * afterwards, also when waiting fails, such as when the worker cannot start.
	 *
	 * @param waiting everything from creating the worker to its result.
	 * @return what waiting returned.
	 */
	static <R> Optional<R> withTheInterruptKept(Supplier<Optional<R>> waiting) {
		boolean interrupted = Thread.interrupted();
		try {
			return waiting.get();
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Starts a step on the given worker, waits for it at most
	 * {@link #INSPECTION_TIMEOUT}, and shuts the worker down afterwards, also when
	 * the step cannot be started.
	 *
	 * @param step   the step.
	 * @param worker the executor to run it on.
	 * @return what the step returned, or empty when it failed or ran late.
	 */
	static <R> Optional<R> onAWorker(Callable<R> step, ExecutorService worker) {
		LiveThreads before = LiveThreads.now();
		Runnable liftTheLimit = AbandonedRun.ofThisJvm().limit(INSPECTION_TIMEOUT.toNanos(),
				TimeoutUtils.DEFAULT_TERMINATION_GRACE_PERIOD.toNanos());
		try {
			return awaitedOrStopped(started(step, worker, liftTheLimit), worker, before, liftTheLimit);
		} finally {
			worker.shutdown();
		}
	}

	/**
	 * Starts a step on the worker, and lifts the limit of the JVM when it cannot be
	 * started.
	 */
	@SuppressWarnings("PMD.AvoidCatchingThrowable")
	private static <R> Future<Optional<R>> started(Callable<R> step, ExecutorService worker, Runnable liftTheLimit) {
		try {
			return worker.submit(() -> attempted(step));
		} catch (Throwable notStarted) {
			liftTheLimit.run();
			throw notStarted;
		}
	}

	/**
	 * Waits for a running step until {@link #INSPECTION_TIMEOUT} has passed; empty
	 * when it fails or runs late, or when the memory is full, in which case the
	 * worker is stopped. If stopping fails too, the limit stays and ends the JVM.
	 */
	@SuppressWarnings("PMD.AvoidCatchingThrowable")
	private static <R> Optional<R> awaitedOrStopped(Future<Optional<R>> running, ExecutorService worker,
			LiveThreads before, Runnable liftTheLimit) {
		try {
			Optional<R> result = awaitedUntil(running, System.nanoTime() + INSPECTION_TIMEOUT.toNanos());
			liftTheLimit.run();
			return result;
		} catch (Throwable unfinished) {
			AbandonedRun.ofThisJvm().stop(worker::shutdownNow, worker::isTerminated, before,
					TimeoutUtils.DEFAULT_TERMINATION_GRACE_PERIOD.toNanos(), Optional.empty());
			liftTheLimit.run();
			return Optional.empty();
		}
	}

	/**
	 * Waits for a step until the deadline, in {@link System#nanoTime()}, and keeps
	 * waiting when interrupted meanwhile, setting the interrupt flag again at the
	 * end. An interruption after the deadline ends the wait, so interruptions
	 * arriving again and again cannot hold it open.
	 *
	 * @param running  the step.
	 * @param deadline when to stop waiting.
	 * @return what the step returned.
	 * @throws TimeoutException   when the step is not done by the deadline.
	 * @throws ExecutionException when the step failed.
	 */
	static <R> Optional<R> awaitedUntil(Future<Optional<R>> running, long deadline)
			throws TimeoutException, ExecutionException {
		boolean interrupted = false;
		try {
			while (true) {
				try {
					return running.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
				} catch (InterruptedException again) {
					interrupted = true;
					if (!running.isDone() && deadline - System.nanoTime() <= 0) {
						throw new TimeoutException();
					}
				}
			}
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Runs a step on the worker and turns its failure into an empty result, so the
	 * waiting thread never builds a message from a failure student code may have
	 * thrown.
	 */
	@SuppressWarnings("PMD.AvoidCatchingThrowable")
	private static <R> Optional<R> attempted(Callable<R> step) {
		try {
			return Optional.ofNullable(step.call());
		} catch (Throwable failed) {
			return Optional.empty();
		}
	}

	/**
	 * Creates the daemon worker thread for one bounded step of a report. It does
	 * not inherit thread-local values, since copying one can run student code
	 * before the bound starts.
	 *
	 * @param step what the worker runs.
	 * @return the worker.
	 */
	private static Thread inspectionThread(Runnable step) {
		Thread worker = new Thread(null, step, "ares-failure-inspection", 0, false); //$NON-NLS-1$
		worker.setDaemon(true);
		return worker;
	}

	/**
	 * Sanitises the failure within the bound, since that reads its message and may
	 * run student code. When that cannot finish, it reports the blocked action the
	 * search found by itself, or else that the failure could not be read.
	 */
	private static Throwable sanitizedWithin(Throwable t, Inspection inspection) {
		return withinTheBound(() -> processThrowableRegularly(t))
				.orElseGet(() -> inspection.violation() == null ? uninspectable() : violationByItself(inspection));
	}

	/**
	 * Reports a failure that carries a blocked action with the blocked action's
	 * text on top, within the bound. When that cannot finish, it reports the
	 * blocked action alone.
	 *
	 * @param t          the failure.
	 * @param inspection what the search found.
	 * @return the failure to report.
	 */
	private static Throwable violationWithinItsFailure(Throwable t, Inspection inspection) {
		return withinTheBound(() -> showingTheViolation(processThrowableRegularly(t), inspection))
				.orElseGet(() -> violationByItself(inspection));
	}

	/**
	 * The failure's own report when its text already holds the blocked action's,
	 * otherwise the blocked action with that report attached, so a student sees
	 * what was blocked first. An abort never stands alone, since it would skip the
	 * test.
	 *
	 * @param report     the copied failure.
	 * @param inspection what the search found.
	 * @return the failure to report.
	 */
	private static Throwable showingTheViolation(Throwable report, Inspection inspection) {
		String text = report.getMessage();
		if (text != null && text.contains(inspection.violation().message())
				&& !(report instanceof TestAbortedException)) {
			return report;
		}
		Throwable violation = violationByItself(inspection);
		violation.addSuppressed(report);
		return violation;
	}

	/**
	 * The blocked action the search found, with its own message and stack, and
	 * nothing of the failures around it.
	 */
	private static Throwable violationByItself(Inspection inspection) {
		SecurityException itself = new SecurityException(inspection.violation().message());
		itself.setStackTrace(inspection.violationStack().toArray(StackTraceElement[]::new));
		return itself;
	}

	/**
	 * The report of a failure whose own text must not be read or shown. A failed
	 * JUnit 4 assumption always builds its text from the tested value, so after a
	 * finished search it still skips its test, with the fixed text.
	 *
	 * @param t          the failure.
	 * @param inspection what the search found.
	 * @return the failure to report.
	 */
	private static Throwable unreadReport(Throwable t, Inspection inspection) {
		if (inspection.complete() && ThrowableSanitizer.isJUnit4Assumption(t.getClass())) {
			return stacklessAbort(localized("reporting.failure.uninspectable")); //$NON-NLS-1$
		}
		return uninspectable();
	}

	/**
	 * The report for a failure Ares could not read completely: a fixed text with no
	 * stack, since it may still carry a blocked action.
	 */
	private static Throwable uninspectable() {
		SecurityException redacted = new SecurityException(localized("reporting.failure.uninspectable")); //$NON-NLS-1$
		redacted.setStackTrace(new StackTraceElement[0]);
		return redacted;
	}

	/**
	 * Finds a blocked action in a failure or in the failures it carries, so
	 * wrapping, suppressing or collecting a violation does not bring its full text
	 * back at a lower feedback level. Reads at most {@link #MAX_SCANNED_FAILURES}
	 * distinct failures, and says so when one is left unread. A blocked action the
	 * JVM only quotes counts when there is no other.
	 */
	private static Inspection violationIn(Throwable t) {
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		Deque<Throwable> pending = new ArrayDeque<>(List.of(t));
		boolean skipped = false;
		Inspection quoted = null;
		while (!pending.isEmpty() && seen.size() < MAX_SCANNED_FAILURES) {
			Throwable current = pending.removeFirst();
			if (seen.add(current)) {
				Optional<SecurityViolationFeedback.Violation> violation = SecurityViolationFeedback
						.violationOf(current);
				if (violation.isPresent()) {
					return foundIn(current, violation.get(),
							allSeen(pending, seen) && allSeen(carriedBy(current), seen),
							skipped || hasSkippedGetter(current));
				}
				quoted = quoted == null ? quotedIn(current) : quoted;
				skipped |= hasSkippedGetter(current);
				pending.addAll(carriedBy(current));
			}
		}
		boolean complete = allSeen(pending, seen);
		if (quoted != null) {
			return new Inspection(quoted.violation(), complete, skipped, quoted.violationStack(), true);
		}
		return complete ? new Inspection(null, true, skipped, List.of(), false) : Inspection.INCOMPLETE;
	}

	/**
	 * The blocked action a failure of the JVM quotes, or null when it quotes none.
	 *
	 * @param current the failure.
	 * @return the result naming it.
	 */
	private static Inspection quotedIn(Throwable current) {
		return SecurityViolationFeedback.quotedViolationOf(current)
				.map(violation -> new Inspection(violation, true, false, List.of(current.getStackTrace()), true))
				.orElse(null);
	}

	/**
	 * Whether every failure in the list was already read, by identity, so a failure
	 * reached twice, such as a violation that is both a cause and a suppressed
	 * failure, does not count as unread. @param failures the failures. @param seen
	 * the failures read so far. @return true when none is unread
	 */
	private static boolean allSeen(Collection<Throwable> failures, Set<Throwable> seen) {
		return failures.stream().allMatch(seen::contains);
	}

	/**
	 * The result of a search that found a blocked action. It counts as complete
	 * only when no failure is left unread, neither one still queued nor one the
	 * blocked action carries, so {@code HIGH} never shows a failure the search did
	 * not read.
	 */
	private static Inspection foundIn(Throwable current, SecurityViolationFeedback.Violation violation,
			boolean nothingUnread, boolean skipped) {
		return new Inspection(violation, nothingUnread, skipped, List.of(current.getStackTrace()), false);
	}

	/**
	 * The failures a failure carries that can be read without running student code:
	 * its cause, when a Java runtime class or a known safe type such as JUnit's
	 * array comparison failure declares {@code getCause}, its suppressed failures,
	 * and what an Ares privileged exception, an opentest4j multiple-failures error
	 * or an AssertJ multiple-assertions error holds.
	 */
	private static List<Throwable> carriedBy(Throwable t) {
		List<Throwable> carried = new ArrayList<>(Arrays.asList(t.getSuppressed()));
		if (declaredByTheRuntimeOrASafeType(t, "getCause")) { //$NON-NLS-1$
			carried.add(t.getCause());
		}
		if (t instanceof PrivilegedException privileged) {
			carried.add(privileged.getPriviledgedThrowable());
		}
		if (t instanceof MultipleFailuresError multiple && declaredBy(t, "getFailures", MultipleFailuresError.class)) { //$NON-NLS-1$
			carried.addAll(multiple.getFailures());
		}
		if (t instanceof MultipleAssertionsError multiple && hasSelfContainedErrors(multiple)) {
			carried.addAll(multiple.getErrors());
		}
		carried.removeIf(Objects::isNull);
		return carried;
	}

	/**
	 * Whether the search left out part of this failure because reading it may run
	 * student code: a class of it overrides a failure method, which the runtime's
	 * own methods may call back, its member list is not one the search can read
	 * safely, or AssertJ would create a member of a student class while formatting.
	 * Such code may add a blocked action when the report reads it.
	 */
	private static boolean hasSkippedGetter(Throwable t) {
		return overridesAFailureMethod(t.getClass())
				|| t instanceof MultipleFailuresError && !declaredBy(t, "getFailures", MultipleFailuresError.class) //$NON-NLS-1$
				|| t instanceof MultipleAssertionsError multiple && !hasSelfContainedErrors(multiple)
				|| t instanceof SoftAssertionError soft
						&& !holdsASelfContainedList(soft, SoftAssertionError.class, soft::getErrors)
				|| t instanceof AssertJMultipleFailuresError assertj && hasAStudentMember(assertj);
	}

	/**
	 * Whether a class outside the Java runtime in a failure's hierarchy overrides a
	 * method its failure superclasses declare, other than a trusted library
	 * failure's own method ({@link #TRUSTED_LIBRARY_METHODS}) or a method of a
	 * failure Ares copies as a known safe type, such as JUnit's comparison failure.
	 */
	private static boolean overridesAFailureMethod(Class<?> type) {
		for (Class<?> current = type; !isRuntimeClass(current); current = current.getSuperclass()) {
			if (ThrowableSanitizer.isSafeType(current)) {
				continue;
			}
			Set<String> trusted = TRUSTED_LIBRARY_METHODS.getOrDefault(current, Set.of());
			Class<?> parent = current.getSuperclass();
			if (Arrays.stream(current.getDeclaredMethods())
					.anyMatch(method -> !trusted.contains(method.getName()) && overrides(method, parent))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a method overrides one a failure class at or above the given class
	 * declares, so code that calls that method would run it instead.
	 */
	private static boolean overrides(Method method, Class<?> from) {
		if (Modifier.isStatic(method.getModifiers()) || Modifier.isPrivate(method.getModifiers())) {
			return false;
		}
		for (Class<?> current = from; current != null
				&& Throwable.class.isAssignableFrom(current); current = current.getSuperclass()) {
			if (declaresOverridable(current, method)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a class declares a method with the same name and parameters that a
	 * subclass can override.
	 */
	private static boolean declaresOverridable(Class<?> type, Method method) {
		try {
			int modifiers = type.getDeclaredMethod(method.getName(), method.getParameterTypes()).getModifiers();
			return !Modifier.isStatic(modifiers) && !Modifier.isPrivate(modifiers);
		} catch (NoSuchMethodException missing) {
			return false;
		}
	}

	/**
	 * Whether an AssertJ multiple-assertions error uses AssertJ's own member list
	 * and that list is one of {@link #SELF_CONTAINED_LISTS}.
	 */
	private static boolean hasSelfContainedErrors(MultipleAssertionsError multiple) {
		return holdsASelfContainedList(multiple, MultipleAssertionsError.class, multiple::getErrors);
	}

	/**
	 * Whether an AssertJ error uses the given AssertJ class's own {@code getErrors}
	 * and that list is one of {@link #SELF_CONTAINED_LISTS}, so copying it cannot
	 * run code a student wrote. Also used for AssertJ's soft-assertion error, whose
	 * list the report copies.
	 */
	private static boolean holdsASelfContainedList(Throwable t, Class<?> owner, Supplier<List<?>> errors) {
		if (!declaredBy(t, "getErrors", owner)) { //$NON-NLS-1$
			return false;
		}
		List<?> list = errors.get();
		return list != null && SELF_CONTAINED_LISTS.contains(list.getClass());
	}

	/**
	 * Whether an AssertJ multiple-failures error carries a member whose class is
	 * neither from the Java runtime nor a trusted library failure: formatting its
	 * message calls such a member's constructor.
	 */
	private static boolean hasAStudentMember(AssertJMultipleFailuresError assertj) {
		return assertj.getFailures().stream()
				.anyMatch(member -> member != null && !isRuntimeClass(member.getClass())
						&& !TRUSTED_LIBRARY_METHODS.containsKey(member.getClass())
						&& !ThrowableSanitizer.isSafeType(member.getClass()));
	}

	/**
	 * Whether a class comes from the Java runtime, so its methods cannot run code a
	 * student wrote.
	 */
	private static boolean isRuntimeClass(Class<?> type) {
		ClassLoader loader = type.getClassLoader();
		return loader == null || loader == ClassLoader.getPlatformClassLoader();
	}

	/**
	 * Whether the Java runtime or a failure class Ares copies as a known safe type
	 * declares the named method a failure's class uses, so calling it runs library
	 * code only.
	 */
	private static boolean declaredByTheRuntimeOrASafeType(Throwable t, String method) {
		Class<?> declaring = declaringClass(t, method);
		return declaring != null && (isRuntimeClass(declaring) || ThrowableSanitizer.isSafeType(declaring));
	}

	/**
	 * Whether the named method a failure's class uses is the one the given class
	 * declares, not an override.
	 */
	private static boolean declaredBy(Throwable t, String method, Class<?> owner) {
		return declaringClass(t, method) == owner;
	}

	/**
	 * The class that declares the public no-argument method a failure's class uses,
	 * or null when there is none.
	 */
	private static Class<?> declaringClass(Throwable t, String method) {
		try {
			return t.getClass().getMethod(method).getDeclaringClass();
		} catch (NoSuchMethodException missing) {
			return null;
		}
	}

	/**
	 * Reports a blocked action at the policy's feedback level. {@code HIGH} reports
	 * it as {@link #violationWithinItsFailure} says, unless the search left a
	 * failure unread or reading it would call a getter student code overrides; then
	 * it reports the blocked action alone. The other levels replace the failure:
	 * {@code DEBUG} keeps the blocked action's own stack, {@code MEDIUM} and
	 * {@code LOW} show none.
	 */
	private static Throwable renderedViolation(Throwable t, Inspection inspection, SecurityViolationFeedbackLevel level,
			SecurityViolationFeedback.PolicySource policy) {
		SecurityViolationFeedback.Violation violation = inspection.violation();
		RefusalSink.markAsFailure(violation);
		if (level == SecurityViolationFeedbackLevel.HIGH && inspection.complete() && !inspection.skipped()) {
			return violationWithinItsFailure(t, inspection);
		}
		if (level == SecurityViolationFeedbackLevel.HIGH) {
			return violationByItself(inspection);
		}
		SecurityException rendered = new SecurityException(SecurityViolationFeedback.render(violation, level, policy));
		rendered.setStackTrace(hidesTheTarget(level) ? new StackTraceElement[0]
				: inspection.violationStack().toArray(new StackTraceElement[0]));
		return rendered;
	}

	/**
	 * Whether a level hides what the blocked action targeted, so the report must
	 * not show the failure's own text or stack.
	 *
	 * @param level the policy's feedback level.
	 * @return true for {@code MEDIUM} and {@code LOW}.
	 */
	private static boolean hidesTheTarget(SecurityViolationFeedbackLevel level) {
		return level == SecurityViolationFeedbackLevel.MEDIUM || level == SecurityViolationFeedbackLevel.LOW;
	}

	/**
	 * Whether a failure is Ares failing to set itself up: a security exception
	 * whose message carries both the Ares-Code reason and the settings class name.
	 * A blocked action Ares's checks report is never one, whatever its target says.
	 * Its message is read only when no class of it overrides a failure method, so
	 * this check runs no student code before the bound starts.
	 */
	private static boolean isAresInternalError(Throwable t) {
		if (!(t instanceof SecurityException) || overridesAFailureMethod(t.getClass())
				|| SecurityViolationFeedback.violationOf(t).isPresent()) {
			return false;
		}
		String message = BlacklistedInvoker.invokeOrElse(t::getMessage, () -> null);
		return message != null && message.contains("Reason: Ares-Code") //$NON-NLS-1$
				&& message.contains("JavaAOPTestCaseSettings"); //$NON-NLS-1$
	}

	private static Throwable processThrowableRegularly(Throwable t) {
		return trySanitizeThrowable(t, ReportingUtils::transformMessage);
	}

	private static Throwable trySanitizeThrowable(Throwable t, MessageTransformer messageTransformer) {
		var name = "unknown"; //$NON-NLS-1$
		try {
			name = t.getClass().getName();
			return ThrowableSanitizer.sanitize(t, messageTransformer);
		} catch (Throwable sanitizationError) { // NOSONAR
			return handleSanitizationFailure(name, sanitizationError);
		}
	}

	private static String transformMessage(ThrowableInfo info) {
		return info.getMessage();
	}

	private static Throwable handleSanitizationFailure(String name, Throwable error) {
		var info = BlacklistedInvoker.invokeOrElse(error::toString, () -> error.getClass().toString());
		LOG.error("Sanitization failed for {} with error {}", name, info); //$NON-NLS-1$
		return new SecurityException(localized("sanitization.sanitization_failure", name, info)); //$NON-NLS-1$
	}
}
