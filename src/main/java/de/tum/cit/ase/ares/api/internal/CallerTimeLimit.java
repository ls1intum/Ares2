package de.tum.cit.ase.ares.api.internal;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * Limits code that JUnit runs on its own thread, such as an argument source, so
 * Ares cannot run it on another one. When the time is up, Ares interrupts that
 * thread. If the code goes on, the run is abandoned and the JVM ends, since
 * JUnit cannot go on either.
 */
@API(status = Status.INTERNAL)
public final class CallerTimeLimit {

	/** The shortest wait, since the time worked grows only in steps. */
	private static final long SHORTEST_WAIT_NANOS = TimeUnit.MILLISECONDS.toNanos(1);

	/** Guards the two flags. Code of a test cannot reach it to hold it. */
	private final Object lock = new Object();

	/** The thread that runs the limited code. */
	private final Thread caller = Thread.currentThread();

	/** Lifts the last limit of the JVM. */
	private final Runnable liftTheLimit;

	/** Whether the limited code is over. */
	private boolean ended = false;

	/** Whether the time was up before the code was over. */
	private boolean expired = false;

	/** Waits for the end of the code or of the time. */
	private Thread watcher;

	/**
	 * Creates a limit that does not run yet.
	 *
	 * @param liftTheLimit lifts the last limit of the JVM
	 */
	private CallerTimeLimit(Runnable liftTheLimit) {
		this.liftTheLimit = liftTheLimit;
	}

	/**
	 * Limits what the calling thread does from now on until {@link #end}.
	 *
	 * @param run          what starts the thread that watches
	 * @param timeoutNanos how long the code may take
	 * @param liftTheLimit lifts the last limit of the JVM
	 * @param stop         stops the code, given this limit
	 * @return the running limit
	 */
	static CallerTimeLimit start(AbandonedRun run, long timeoutNanos, Runnable liftTheLimit,
			Consumer<CallerTimeLimit> stop) {
		CallerTimeLimit limit = new CallerTimeLimit(liftTheLimit);
		try {
			limit.watcher = run.runOnOwnThread(() -> limit.watch(run, timeoutNanos, stop), "ares-run-caller-limit"); //$NON-NLS-1$
		} catch (RuntimeException | Error notStarted) {
			liftTheLimit.run();
			throw notStarted;
		}
		return limit;
	}

	/**
	 * Waits until the code is over, at most the given time, and then stops it. A
	 * time in which the whole JVM stood still counts for at most a second.
	 *
	 * @param run          what knows how long this JVM has worked
	 * @param timeoutNanos how long the code may take
	 * @param stop         stops the code
	 */
	private void watch(AbandonedRun run, long timeoutNanos, Consumer<CallerTimeLimit> stop) {
		long deadline = run.workedNanos() + timeoutNanos;
		synchronized (lock) {
			while (!ended && deadline - run.workedNanos() > 0) {
				try {
					TimeUnit.NANOSECONDS.timedWait(lock, Math.max(deadline - run.workedNanos(), SHORTEST_WAIT_NANOS));
				} catch (@SuppressWarnings("unused") InterruptedException nobodyMayStopThis) {
					Thread.onSpinWait();
				}
			}
			if (ended) {
				return;
			}
			expired = true;
		}
		stop.accept(this);
	}

	/** Interrupts the limited code, unless it is over. */
	void interrupt() {
		synchronized (lock) {
			if (!ended) {
				caller.interrupt();
			}
		}
	}

	/**
	 * Tells whether the limited code is over.
	 *
	 * @return whether it is
	 */
	boolean hasEnded() {
		synchronized (lock) {
			return ended;
		}
	}

	/**
	 * Ends the limit once the code is over. If its time was up, this waits until
	 * Ares knows whether the code left a thread, and clears the interruption, which
	 * was meant for that code only.
	 *
	 * @return whether the time was up before
	 */
	public boolean end() {
		boolean wasExpired;
		synchronized (lock) {
			ended = true;
			lock.notifyAll();
			wasExpired = expired;
		}
		while (wasExpired && watcher.isAlive()) {
			LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
			Thread.interrupted();
		}
		if (wasExpired) {
			Thread.interrupted();
		}
		liftTheLimit.run();
		return wasExpired;
	}
}
