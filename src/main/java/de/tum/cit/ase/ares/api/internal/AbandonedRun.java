package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * Ends the test JVM when code of a timed-out test keeps running. Java cannot
 * stop such code, so no later test starts, every permission goes, and the JVM
 * ends a few seconds later. That time lets the build tool save the results it
 * already has.
 */
@API(status = Status.INTERNAL)
public final class AbandonedRun {

	/** How long an abandoned JVM may still live, so results can be saved. */
	private static final long LAST_RESULTS_NANOS = TimeUnit.SECONDS.toNanos(10);

	/** The exit code of a JVM that Ares ended because of a timeout. */
	static final int EXIT_CODE = 124;

	/** The longest limit, so a sum of times never overflows. */
	private static final long LONGEST_LIMIT_NANOS = Long.MAX_VALUE / 4;

	/** How long the thread that ran a phase of a test gets to end. */
	private static final long END_OF_A_PHASE_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

	/** How often the watchdog looks at the deadlines. */
	private static final long LOOK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

	/**
	 * How long the JVM lives on after Ares wrote why it ends. Maven Surefire passes
	 * output on only every 100 milliseconds.
	 */
	private static final long LAST_MESSAGE_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

	/**
	 * The most that one look adds to the time worked. A longer gap between two
	 * looks means that the whole JVM stood still, which is no fault of a test.
	 */
	private static final long LONGEST_LOOK_NANOS = TimeUnit.SECONDS.toNanos(1);

	/** The settings of the runtime checks, of which two copies can be loaded. */
	private static final String SETTINGS_CLASS = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings"; //$NON-NLS-1$

	/** The one that watches this JVM. */
	private static final AbandonedRun OF_THIS_JVM = new AbandonedRun(exitCode -> Runtime.getRuntime().halt(exitCode),
			AbandonedRun::silenceAndRemoveEveryPermission, LAST_RESULTS_NANOS);

	/** Guards every change here. Code of a test cannot reach it to hold it. */
	private final Object lock = new Object();

	/** Ends the JVM with the given exit code. */
	private final IntConsumer end;

	/** Takes every permission from the code that keeps running. */
	private final Runnable removePermissions;

	/** How long the JVM still lives once the run is abandoned. */
	private final long lastResultsNanos;

	/** The threads started here, which are no threads of a test. */
	private final Set<Thread> own = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

	/**
	 * The moments at which the JVM ends. The array is replaced, never changed, so
	 * the watchdog reads it without a lock.
	 */
	private volatile Deadline[] deadlines = {};

	/**
	 * How long this JVM has worked since the watchdog started, in nanoseconds. Only
	 * the watchdog changes it.
	 */
	private volatile long worked = 0;

	/** Whether a watchdog runs. */
	private boolean started = false;

	/** What later tests are told, or {@code null} while no run was abandoned. */
	private volatile String refusal = null;

	/** The error stream from before any test, which says why the JVM ends. */
	private volatile PrintStream errors = System.err;

	/** Whether the watchdog is about to end the JVM. */
	private volatile boolean ending = false;

	/**
	 * Creates one that is not started yet.
	 *
	 * @param end               ends the JVM with an exit code
	 * @param removePermissions takes every permission from code still running
	 * @param lastResultsNanos  how long the JVM still lives once the run is
	 *                          abandoned
	 */
	AbandonedRun(IntConsumer end, Runnable removePermissions, long lastResultsNanos) {
		this.end = end;
		this.lastResultsNanos = lastResultsNanos;
		this.removePermissions = removePermissions;
	}

	/**
	 * Returns the one that watches this JVM.
	 *
	 * @return the one of this JVM
	 */
	static AbandonedRun ofThisJvm() {
		return OF_THIS_JVM;
	}

	/** Starts the watchdog of this JVM, unless it runs already. */
	public static void watchThisJvm() {
		OF_THIS_JVM.start();
	}

	/**
	 * Tells whether a timed-out test left code running in this JVM.
	 *
	 * @return whether the run is abandoned
	 */
	public static boolean isThisJvmAbandoned() {
		return OF_THIS_JVM.isAbandoned();
	}

	/**
	 * Refuses to run code of a test once this JVM's run is abandoned.
	 *
	 * @throws SecurityException naming the test that still runs, unless hidden
	 */
	public static void refuseLaterTestsInThisJvm() {
		OF_THIS_JVM.refuseLaterTests();
	}

	/**
	 * Notes the threads alive when a phase of a test in this JVM ended, as
	 * {@link #endOfPhase} does.
	 *
	 * @param before the threads alive before the test
	 * @return the threads, or empty if nothing may be noted
	 */
	public static Optional<LiveThreads> endOfAPhase(LiveThreads before) {
		return OF_THIS_JVM.endOfPhase(before);
	}

	/**
	 * Returns the stream to put back after a test in this JVM: the one from before,
	 * or one that discards everything once the run is abandoned.
	 *
	 * @param previous the stream from before the test
	 * @return the stream to put back
	 */
	public static PrintStream streamAfterATest(PrintStream previous) {
		return OF_THIS_JVM.streamToRestore(previous);
	}

	/**
	 * Notes the threads alive when a phase of a test ended, unless the test left
	 * one that still works. Such a thread could start another one before the next
	 * phase. An abandoned run needs no note and does not wait for one.
	 *
	 * @param before the threads alive before the test
	 * @return the threads, or empty if nothing may be noted
	 */
	Optional<LiveThreads> endOfPhase(LiveThreads before) {
		return !isAbandoned() && endsWithin(END_OF_A_PHASE_NANOS, () -> !before.findsNewOnesBut(own))
				? Optional.of(LiveThreads.now())
				: Optional.empty();
	}

	/**
	 * Starts the watchdog once, before code of a test runs, and gives the end of
	 * the JVM the same time limit, so a shutdown hook cannot hold it open.
	 */
	void start() {
		synchronized (lock) {
			if (started) {
				return;
			}
			errors = System.err;
			Thread reporter = ownThread(this::reportTheEnd, "ares-run-reporter"); //$NON-NLS-1$
			startOwnThread(reporter);
			startOwnThread(ownThread(() -> watch(reporter), "ares-run-watchdog")); //$NON-NLS-1$
			if (this == OF_THIS_JVM) {
				Runtime.getRuntime().addShutdownHook(ownThread(() -> setDeadline(0), "ares-run-end")); //$NON-NLS-1$
			}
			started = true;
		}
	}

	/**
	 * Returns the stream to put back after a test: the one from before, or, once
	 * the run is abandoned, one that discards everything, so code that prints
	 * without end cannot fill the build log.
	 *
	 * @param previous the stream from before the test
	 * @return the stream to put back
	 */
	PrintStream streamToRestore(PrintStream previous) {
		return isAbandoned() ? discarding() : previous;
	}

	/**
	 * Creates a stream that discards everything.
	 *
	 * @return the stream
	 */
	private static PrintStream discarding() {
		return new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8);
	}

	/**
	 * Tells whether a timed-out test left code running, so no other may start.
	 *
	 * @return whether the run is abandoned
	 */
	boolean isAbandoned() {
		return refusal != null;
	}

	/**
	 * Refuses to run code of a test once the run is abandoned.
	 *
	 * @throws SecurityException naming the test that still runs, unless hidden
	 */
	void refuseLaterTests() {
		String reason = refusal;
		if (reason != null) {
			throw new SecurityException(reason);
		}
	}

	/**
	 * Interrupts a timed-out execution and waits for it and every thread the test
	 * started. If one is left after the grace period, the run is abandoned. The
	 * interruption runs on a thread of its own, since it can call code of the test,
	 * and the JVM has a deadline before it starts.
	 *
	 * @param interruption interrupts the execution
	 * @param ended        whether the execution ended
	 * @param before       the threads alive before the test
	 * @param graceNanos   how long to wait
	 * @param test         the name of the test, or empty if it must stay unknown
	 */
	@SuppressWarnings("PMD.AvoidCatchingThrowable")
	void stop(Runnable interruption, BooleanSupplier ended, LiveThreads before, long graceNanos,
			Optional<String> test) {
		try {
			start();
			Deadline provisional = setDeadline(graceNanos);
			Thread interrupter = ownThread(interruption, "ares-run-interrupter"); //$NON-NLS-1$
			startOwnThread(interrupter);
			if (endsWithin(graceNanos,
					() -> !interrupter.isAlive() && ended.getAsBoolean() && !before.hasNewOnesBut(own))) {
				own.remove(interrupter);
				provisional.lifted = true;
				return;
			}
		} catch (Throwable failed) {
			abandon(test);
			return;
		}
		abandon(test);
	}

	/**
	 * Runs work of Ares itself on a thread of its own, which is no thread of a
	 * test.
	 *
	 * @param work what it runs
	 * @param name its name
	 * @return the running thread
	 */
	Thread runOnOwnThread(Runnable work, String name) {
		Thread thread = ownThread(work, name);
		startOwnThread(thread);
		return thread;
	}

	/**
	 * Gives an execution a last limit before it starts, so the JVM ends even if the
	 * waiting thread cannot go on, for example because the memory is full.
	 *
	 * @param timeoutNanos how long the execution may take
	 * @param graceNanos   how long its end may take
	 * @return lifts the limit, to be called only once the execution is over
	 */
	Runnable limit(long timeoutNanos, long graceNanos) {
		start();
		Deadline limit = setDeadline(Math.min(timeoutNanos, LONGEST_LIMIT_NANOS) + graceNanos);
		return () -> limit.lifted = true;
	}

	/**
	 * Tells how long this JVM has worked since the watchdog started. A time in
	 * which the whole JVM stood still counts for at most a second.
	 *
	 * @return the time in nanoseconds
	 */
	long workedNanos() {
		return worked;
	}

	/**
	 * Abandons the run for good: later tests are refused, every permission goes,
	 * and the JVM has a last deadline nothing lifts. If that fails, the JVM ends at
	 * once.
	 *
	 * @param test the name of the test, or empty if it must stay unknown
	 */
	@SuppressWarnings("PMD.AvoidCatchingThrowable")
	private void abandon(Optional<String> test) {
		try {
			setDeadline(0);
			synchronized (lock) {
				if (refusal == null) {
					refusal = test.map(name -> localized("timeout.run.abandoned", name)) //$NON-NLS-1$
							.orElseGet(() -> localized("timeout.run.abandoned.unnamed")); //$NON-NLS-1$
				}
			}
			removePermissions.run();
		} catch (Throwable failed) {
			end.accept(EXIT_CODE);
		}
	}

	/**
	 * Waits until a condition holds, at most the given time, and keeps an
	 * interruption of the waiting thread for later.
	 *
	 * @param nanos     the longest wait
	 * @param condition the condition, checked at least once
	 * @return whether it held in time
	 */
	private static boolean endsWithin(long nanos, BooleanSupplier condition) {
		long deadline = System.nanoTime() + nanos;
		boolean interrupted = false;
		try {
			while (!condition.getAsBoolean()) {
				if (deadline - System.nanoTime() <= 0) {
					return false;
				}
				LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
				interrupted |= Thread.interrupted();
			}
			return true;
		} finally {
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Sets one more moment at which the JVM ends, and forgets the lifted ones.
	 *
	 * @param nanos how long the JVM may still work before its last results
	 * @return the deadline, to lift it
	 */
	private Deadline setDeadline(long nanos) {
		synchronized (lock) {
			long limited = Math.min(Math.max(nanos, 0), LONGEST_LIMIT_NANOS) + lastResultsNanos;
			Deadline deadline = new Deadline(worked + limited);
			Deadline[] standing = Arrays.copyOf(deadlines, deadlines.length + 1);
			int count = 0;
			for (Deadline earlier : deadlines) {
				if (!earlier.lifted) {
					standing[count++] = earlier;
				}
			}
			standing[count] = deadline;
			deadlines = Arrays.copyOf(standing, count + 1);
			return deadline;
		}
	}

	/**
	 * Ends the JVM at the first deadline that passed. It takes no lock and creates
	 * no object, so code that holds a lock or fills the memory cannot stop it.
	 *
	 * @param reporter writes why the JVM ends
	 */
	@SuppressWarnings({ "PMD.AvoidCatchingThrowable", "PMD.EmptyCatchBlock" })
	private void watch(Thread reporter) {
		long lastLook = System.nanoTime();
		while (true) {
			try {
				Thread.interrupted();
				LockSupport.parkNanos(LOOK_NANOS);
				long now = System.nanoTime();
				worked += Math.min(now - lastLook, LONGEST_LOOK_NANOS);
				lastLook = now;
				if (aDeadlinePassed()) {
					ending = true;
					LockSupport.unpark(reporter);
					LockSupport.parkNanos(LAST_MESSAGE_NANOS);
					end.accept(EXIT_CODE);
					return;
				}
			} catch (Throwable ignored) {
				Thread.onSpinWait();
			}
		}
	}

	/**
	 * Tells whether one of the deadlines passed.
	 *
	 * @return whether one did
	 */
	private boolean aDeadlinePassed() {
		Deadline[] current = deadlines;
		for (int i = 0; i < current.length; i++) {
			if (!current[i].lifted && current[i].at - worked <= 0) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Waits for the end and writes why it comes. It has its own thread, since code
	 * of a test may hold the lock of the error stream. It first prepares the looks
	 * at the threads, so no test waits for that.
	 */
	private void reportTheEnd() {
		LiveThreads.prepare();
		while (!ending) {
			LockSupport.park();
			Thread.interrupted();
		}
		String reason = refusal;
		errors.println(reason != null ? reason : localized("timeout.run.ended")); //$NON-NLS-1$
	}

	/**
	 * Creates a daemon thread that inherits no thread-local values, since copying
	 * one can run code of a test.
	 *
	 * @param work what it runs
	 * @param name its name
	 * @return the thread, not yet started
	 */
	private Thread ownThread(Runnable work, String name) {
		Thread thread = new Thread(null, work, name, 0, false);
		thread.setDaemon(true);
		own.removeIf(earlier -> earlier.getState() == Thread.State.TERMINATED);
		own.add(thread);
		return thread;
	}

	/**
	 * Starts one of the threads made here. The runtime checks let a thread start
	 * from this method without an allowance, so nothing else may start one here.
	 *
	 * @param thread the thread
	 */
	private static void startOwnThread(Thread thread) {
		thread.start();
	}

	/**
	 * Discards what code still running prints, and takes every permission from it.
	 */
	private static void silenceAndRemoveEveryPermission() {
		System.setOut(discarding());
		System.setErr(discarding());
		removeEveryPermission();
	}

	/**
	 * Takes every permission in both copies of the runtime checks' settings. The
	 * copy of the boot class loader is there only under instrumentation.
	 */
	private static void removeEveryPermission() {
		try {
			removeEveryPermissionIn(Class.forName(SETTINGS_CLASS, true, AbandonedRun.class.getClassLoader()));
			Class<?> bootCopy;
			try {
				bootCopy = Class.forName(SETTINGS_CLASS, false, null);
			} catch (@SuppressWarnings("unused") ClassNotFoundException noInstrumentation) {
				return;
			}
			removeEveryPermissionIn(bootCopy);
		} catch (ReflectiveOperationException broken) {
			throw new IllegalStateException(broken);
		}
	}

	/**
	 * Takes every permission in one copy of the settings.
	 *
	 * @param settings the copy
	 * @throws NoSuchMethodException     if it lacks the method
	 * @throws IllegalAccessException    if the method cannot be called
	 * @throws InvocationTargetException if the method fails
	 */
	private static void removeEveryPermissionIn(Class<?> settings)
			throws NoSuchMethodException, IllegalAccessException, InvocationTargetException {
		settings.getMethod("abandonSupervision").invoke(null); //$NON-NLS-1$
	}

	/** A moment at which the JVM ends. */
	private static final class Deadline {

		/** The moment, as the time this JVM will have worked by then. */
		private final long at;

		/** Whether it no longer counts. Setting this needs no memory. */
		private volatile boolean lifted = false;

		/**
		 * Creates a deadline.
		 *
		 * @param at the moment
		 */
		private Deadline(long at) {
			this.at = at;
		}
	}
}
