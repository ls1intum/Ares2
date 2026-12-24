package de.tum.cit.ase.ares.api.internal;

import java.lang.management.ManagementFactory;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * The threads that were alive at one moment, so that Ares can tell later which
 * ones a test started. Threads are told apart by identity, never by name or
 * group, since the code under test can choose both.
 */
@API(status = Status.INTERNAL)
public final class LiveThreads {

	/** The class of the threads that run virtual threads. */
	private static final String CARRIER_THREAD = "jdk.internal.misc.CarrierThread"; //$NON-NLS-1$

	/** The JDK classes whose waiting threads still have a task to run later. */
	private static final Set<String> SCHEDULERS = Set.of("java.util.TimerThread", //$NON-NLS-1$
			"java.util.concurrent.ScheduledThreadPoolExecutor$DelayedWorkQueue", //$NON-NLS-1$
			"java.util.concurrent.DelayQueue", "java.util.concurrent.DelayScheduler"); //$NON-NLS-1$ //$NON-NLS-2$

	/** How far apart two looks at the threads are. */
	private static final long BETWEEN_LOOKS_NANOS = TimeUnit.MILLISECONDS.toNanos(2);

	/** The threads alive at that moment. */
	private final Set<Thread> threads;

	/** Whether the common pool had something to do at that moment. */
	private final boolean poolWasBusy;

	/**
	 * Keeps the given threads.
	 *
	 * @param threads the threads alive now
	 */
	private LiveThreads(Set<Thread> threads) {
		this.threads = threads;
		this.poolWasBusy = !ForkJoinPool.commonPool().isQuiescent();
	}

	/**
	 * Notes which threads are alive now.
	 *
	 * @return those threads
	 */
	public static LiveThreads now() {
		return new LiveThreads(alive());
	}

	/**
	 * Adds the threads that are alive now but were not at the given moment. JUnit
	 * or another extension usually started them between two phases of a test. Ares
	 * cannot tell them from one that a thread of the test started there.
	 *
	 * @param endOfThePhase the moment the last phase of the test ended
	 */
	public void addThoseStartedSince(LiveThreads endOfThePhase) {
		for (Thread thread : alive()) {
			if (!endOfThePhase.threads.contains(thread)) {
				threads.add(thread);
			}
		}
	}

	/**
	 * Lists the threads alive now.
	 *
	 * @return the threads
	 */
	private static Set<Thread> alive() {
		ThreadGroup root = Thread.currentThread().getThreadGroup();
		while (root.getParent() != null) {
			root = root.getParent();
		}
		Thread[] found = new Thread[64];
		int count = root.enumerate(found, true);
		while (count >= found.length) {
			found = new Thread[found.length * 2];
			count = root.enumerate(found, true);
		}
		Set<Thread> alive = Collections.newSetFromMap(new IdentityHashMap<>());
		for (int i = 0; i < count; i++) {
			alive.add(found[i]);
		}
		return alive;
	}

	/**
	 * Tells whether a thread that was not alive then may still run code of the
	 * test. It looks twice and asks whether a thread was made or a waiting one
	 * worked in between, since a task can hide from a single look by moving from
	 * thread to thread.
	 *
	 * @param own the threads Ares started itself, which do not count
	 * @return whether there is such a thread
	 */
	boolean hasNewOnesBut(Set<Thread> own) {
		Map<Thread, Long> work = new IdentityHashMap<>();
		long earlier = nextThreadNumber();
		if (findsNewOnesBut(own, thread -> {
			work.put(thread, workOf(thread));
			return false;
		})) {
			return true;
		}
		long secondLook = System.nanoTime() + BETWEEN_LOOKS_NANOS;
		while (secondLook - System.nanoTime() > 0) {
			LockSupport.parkNanos(BETWEEN_LOOKS_NANOS);
		}
		return findsNewOnesBut(own, thread -> !Long.valueOf(workOf(thread)).equals(work.get(thread)))
				|| nextThreadNumber() != earlier + 1;
	}

	/**
	 * Loads what tells how long a thread worked, which takes a while at first.
	 */
	static void prepare() {
		workOf(Thread.currentThread());
	}

	/**
	 * Tells how long a thread has worked. A number that grew shows that a waiting
	 * thread worked in between.
	 *
	 * @param thread a thread whose class is one of the JDK
	 * @return its processor time in nanoseconds
	 */
	@SuppressWarnings("deprecation")
	private static long workOf(Thread thread) {
		return ManagementFactory.getThreadMXBean().getThreadCpuTime(thread.getId());
	}

	/**
	 * Takes the next number the JDK gives to a thread. It gives them in order, so a
	 * gap between two of them means that another thread was made. The thread
	 * inherits no thread-local values, since copying one can run code of a test.
	 *
	 * @return the number
	 */
	@SuppressWarnings("deprecation")
	private static long nextThreadNumber() {
		return new Thread(null, null, "ares-run-number", 0, false).getId(); //$NON-NLS-1$
	}

	/**
	 * Looks once. A worker of the common pool counts while the pool has something
	 * to do that it did not have then, however old the worker is. Virtual threads
	 * cannot be listed, so a new thread that carries them always counts, and one
	 * alive before counts while it works.
	 *
	 * @param own the threads Ares started itself, which do not count
	 * @return whether there is a new thread
	 */
	boolean findsNewOnesBut(Set<Thread> own) {
		return findsNewOnesBut(own, thread -> false);
	}

	/**
	 * Looks once, as {@link #findsNewOnesBut(Set)} does.
	 *
	 * @param own       the threads Ares started itself, which do not count
	 * @param hasWorked whether a thread that waits now worked before
	 * @return whether there is a new thread
	 */
	private boolean findsNewOnesBut(Set<Thread> own, Predicate<Thread> hasWorked) {
		if (!poolWasBusy && !ForkJoinPool.commonPool().isQuiescent()) {
			return true;
		}
		for (Thread thread : alive()) {
			boolean isNew = !threads.contains(thread) && !own.contains(thread) && !isCommonWorker(thread);
			boolean isNewCarrier = isNew && isCarrier(thread);
			boolean mayWork = isNew || isCarrier(thread);
			boolean counts = isNewCarrier || mayWork && (!isIdle(thread) || hasWorked.test(thread));
			if (counts && thread.isAlive()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether a thread is one the JDK runs virtual threads on.
	 *
	 * @param thread the thread
	 * @return whether it is one
	 */
	private static boolean isCarrier(Thread thread) {
		return CARRIER_THREAD.equals(thread.getClass().getName());
	}

	/**
	 * Tells whether a thread belongs to the common pool.
	 *
	 * @param thread the thread
	 * @return whether it is such a worker
	 */
	private static boolean isCommonWorker(Thread thread) {
		return thread instanceof ForkJoinWorkerThread worker && worker.getClass().getClassLoader() == null
				&& worker.getPool() == ForkJoinPool.commonPool();
	}

	/**
	 * Tells whether a thread of the JDK only waits for work, such as the one that
	 * reaped a process or one of an unused pool. Only code of the JDK may be on its
	 * stack, and no task may be planned for later. The state is read first, since
	 * reading the stack of a running thread can take long.
	 *
	 * @param thread the thread
	 * @return whether it is idle
	 */
	private static boolean isIdle(Thread thread) {
		if (thread.getClass().getClassLoader() != null) {
			return false;
		}
		Thread.State state = thread.getState();
		if (state != Thread.State.WAITING && state != Thread.State.TIMED_WAITING) {
			return false;
		}
		StackTraceElement[] stack = thread.getStackTrace();
		for (StackTraceElement frame : stack) {
			boolean plansATask = state == Thread.State.TIMED_WAITING && SCHEDULERS.contains(frame.getClassName());
			if (plansATask || !isOfTheJdk(frame)) {
				return false;
			}
		}
		return stack.length > 0;
	}

	/**
	 * Tells whether a stack frame is code of the JDK.
	 *
	 * @param frame the frame
	 * @return whether it is
	 */
	private static boolean isOfTheJdk(StackTraceElement frame) {
		String module = frame.getModuleName();
		return module != null && (module.startsWith("java.") || module.startsWith("jdk.")); //$NON-NLS-1$ //$NON-NLS-2$
	}
}
