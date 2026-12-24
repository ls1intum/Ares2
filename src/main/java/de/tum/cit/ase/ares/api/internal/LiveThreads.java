package de.tum.cit.ase.ares.api.internal;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

	/** The JDK classes whose waiting threads still have a task to run later. */
	private static final Set<String> SCHEDULERS = Set.of("java.util.TimerThread", //$NON-NLS-1$
			"java.util.concurrent.ScheduledThreadPoolExecutor$DelayedWorkQueue", //$NON-NLS-1$
			"java.util.concurrent.DelayQueue", "java.util.concurrent.DelayScheduler"); //$NON-NLS-1$ //$NON-NLS-2$

	/** How far apart two looks at the threads are. */
	private static final long BETWEEN_LOOKS_NANOS = TimeUnit.MILLISECONDS.toNanos(2);

	/** The threads alive at that moment. */
	private final Set<Thread> threads;

	/**
	 * The number of the last thread made before that moment. The JDK gives numbers
	 * to virtual threads and other ones in the order they are made.
	 */
	private final long lastNumber;

	/** The numbers given between two phases, as first and last of each time. */
	private final List<long[]> numbersBetweenPhases = new ArrayList<>();

	/**
	 * Keeps the given threads.
	 *
	 * @param threads the threads alive now
	 */
	private LiveThreads(Set<Thread> threads) {
		this.threads = threads;
		this.lastNumber = nextThreadNumber();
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
		numbersBetweenPhases.add(new long[] { endOfThePhase.lastNumber, nextThreadNumber() });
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
	 * thread to thread. In between it lists the virtual threads.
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
		}) || findsNewVirtualOnes()) {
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
	 * Loads what tells how long a thread worked and what lists the virtual threads,
	 * which takes a while at first.
	 */
	static void prepare() {
		workOf(Thread.currentThread());
		VirtualThreads.numbersOfAllThreads();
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
	 * Looks once, at virtual threads only if there is a sign of them.
	 *
	 * @param own the threads Ares started itself, which do not count
	 * @return whether there is a new thread
	 */
	boolean findsNewOnesBut(Set<Thread> own) {
		return findsNewOnesBut(own, thread -> false)
				|| alive().stream().anyMatch(VirtualThreads::areServedBy) && findsNewVirtualOnes();
	}

	/**
	 * Looks once at all threads but the virtual ones. The common pool counts as
	 * long as it has something to do. Whether that is work of the test cannot be
	 * told, since the pool may have been busy before and its workers are older.
	 *
	 * @param own       the threads Ares started itself, which do not count
	 * @param hasWorked whether a thread that waits now worked before
	 * @return whether there is a new thread
	 */
	private boolean findsNewOnesBut(Set<Thread> own, Predicate<Thread> hasWorked) {
		if (!ForkJoinPool.commonPool().isQuiescent()) {
			return true;
		}
		for (Thread thread : alive()) {
			boolean isNew = !threads.contains(thread) && !own.contains(thread) && !isCommonWorker(thread)
					&& !VirtualThreads.isServiceThread(thread);
			if (isNew && (!isIdle(thread) || hasWorked.test(thread)) && thread.isAlive()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether a virtual thread made since then is alive, by its own number,
	 * whatever thread carries it. If this JVM cannot list them, one that still
	 * carries virtual threads counts, since it may carry one of the test.
	 *
	 * @return whether there is one
	 */
	private boolean findsNewVirtualOnes() {
		if (!VirtualThreads.exist()) {
			return false;
		}
		Set<Thread> others = alive();
		Optional<Set<Long>> numbers = VirtualThreads.numbersOfAllThreads();
		if (numbers.isEmpty()) {
			return others.stream().anyMatch(VirtualThreads::isCarrier);
		}
		Set<Long> left = numbers.get();
		left.removeIf(number -> !isSinceThen(number));
		others.stream().filter(thread -> thread.getClass().getClassLoader() == null).map(LiveThreads::numberOf)
				.forEach(left::remove);
		return !left.isEmpty();
	}

	/**
	 * Tells whether a thread was made since then, and not between two phases.
	 *
	 * @param number the number of the thread
	 * @return whether it was
	 */
	private boolean isSinceThen(long number) {
		return number > lastNumber
				&& numbersBetweenPhases.stream().noneMatch(time -> number > time[0] && number < time[1]);
	}

	/**
	 * Tells the number of a thread.
	 *
	 * @param thread a thread whose class is one of the JDK, since others can answer
	 *               with any number
	 * @return its number
	 */
	@SuppressWarnings("deprecation")
	private static long numberOf(Thread thread) {
		return thread.getId();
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
