package de.tum.cit.ase.ares.api.internal;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox;

/**
 * The threads that were alive at one moment, so that Ares can tell later which
 * ones a test started. Threads are told apart by identity, never by name or
 * group, since the code under test can choose both. {@code AbandonedRunSources}
 * derives the class for Precompile from this file.
 */
@API(status = Status.INTERNAL)
public final class LiveThreads {

	/** The class of the threads that run virtual threads. */
	private static final String CARRIER_THREAD = "jdk.internal.misc.CarrierThread"; //$NON-NLS-1$

	/** The class on the stack of such a thread while it runs a virtual one. */
	private static final String RUNNING_VIRTUAL_THREAD = "jdk.internal.vm.Continuation"; //$NON-NLS-1$

	/** The class of the threads the JDK makes for itself. */
	private static final String THREAD_OF_THE_JDK = "jdk.internal.misc.InnocuousThread"; //$NON-NLS-1$

	/** The class of the threads that start the planned tasks of a pool. */
	private static final String POOL_SCHEDULER = "java.util.concurrent.DelayScheduler"; //$NON-NLS-1$

	/**
	 * The code that runs the action of a {@code Cleaner}, which can be anyone's.
	 */
	private static final String CLEANER = "jdk.internal.ref."; //$NON-NLS-1$

	/** Where the JDK keeps the endless loops it runs for itself. */
	private static final Set<String> OWN_CODE_OF_THE_JDK = Set.of("java.lang.", "jdk.internal.", "sun.nio.ch."); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

	/** The JDK classes whose waiting threads still have a task to run later. */
	private static final Set<String> SCHEDULERS = Set.of("java.util.TimerThread", //$NON-NLS-1$
			"java.util.concurrent.ScheduledThreadPoolExecutor$DelayedWorkQueue", //$NON-NLS-1$
			"java.util.concurrent.DelayQueue", POOL_SCHEDULER); //$NON-NLS-1$

	/** The class of virtual threads. */
	private static final String VIRTUAL_THREAD = "java.lang.VirtualThread"; //$NON-NLS-1$

	/** Lists the virtual threads, or {@code null} without the agent. */
	private static final Method VIRTUAL_THREADS = findTheListOfVirtualThreads();

	/** How far apart two looks at the threads are. */
	private static final long BETWEEN_LOOKS_NANOS = TimeUnit.MILLISECONDS.toNanos(2);

	/** The threads alive at that moment. */
	private final Set<Thread> threads;

	/** Those of them the JDK shares between tests that had a task then. */
	private final Set<Thread> busyShared;

	/**
	 * Keeps the given threads.
	 *
	 * @param threads the threads alive now
	 */
	private LiveThreads(Set<Thread> threads) {
		this.threads = threads;
		this.busyShared = Collections.newSetFromMap(new IdentityHashMap<>());
		threads.stream().filter(thread -> isShared(thread) && hasATask(thread)).forEach(busyShared::add);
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
	 * Finds the method that lists the virtual threads. Only the copy of its class
	 * that the agent gave to the JVM itself may read them, in every mode.
	 *
	 * @return the method, or {@code null} without the agent
	 */
	private static Method findTheListOfVirtualThreads() {
		try {
			Method list = Class.forName(JavaInstrumentationAdviceThreadSystemToolbox.class.getName(), true, null)
					.getDeclaredMethod("virtualThreads"); //$NON-NLS-1$
			list.setAccessible(true);
			return list;
		} catch (ReflectiveOperationException withoutTheAgent) {
			return null;
		}
	}

	/**
	 * Lists the virtual threads alive now.
	 *
	 * @return the threads, none if this JVM cannot list them
	 */
	@SuppressWarnings("unchecked")
	private static List<Thread> virtualOnes() {
		try {
			return VIRTUAL_THREADS == null ? List.of() : (List<Thread>) VIRTUAL_THREADS.invoke(null);
		} catch (ReflectiveOperationException notKept) {
			return List.of();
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
		alive.addAll(virtualOnes());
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
		waitForTheSecondLook();
		return findsNewOnesBut(own, thread -> !Long.valueOf(workOf(thread)).equals(work.get(thread)))
				|| nextThreadNumber() != earlier + 1;
	}

	/**
	 * Waits the time between two looks.
	 */
	private static void waitForTheSecondLook() {
		long secondLook = System.nanoTime() + BETWEEN_LOOKS_NANOS;
		while (secondLook - System.nanoTime() > 0) {
			LockSupport.parkNanos(BETWEEN_LOOKS_NANOS);
		}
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
	 * Looks once. The common pool counts as long as it has something to do, since
	 * Ares cannot tell whose task that is and its workers are older than the test.
	 * A new virtual thread counts as any other thread. Without the agent, none can
	 * be listed. So a thread that carries them counts while it works, however old
	 * it is, and one that wakes them while it has a task it did not have then. That
	 * one learns of a sleeping virtual thread a moment later, so where the JVM has
	 * carriers, Ares looks a second time.
	 *
	 * @param own the threads Ares started itself, which do not count
	 * @return whether there is a new thread
	 */
	boolean findsNewOnesBut(Set<Thread> own) {
		if (findsNewOnesBut(own, thread -> false)) {
			return true;
		}
		if (alive().stream().noneMatch(LiveThreads::isCarrier)) {
			return false;
		}
		waitForTheSecondLook();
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
		if (!ForkJoinPool.commonPool().isQuiescent()) {
			return true;
		}
		for (Thread thread : alive()) {
			boolean isNew = !threads.contains(thread) && !own.contains(thread) && !isCommonWorker(thread);
			boolean mayWork = isNew || isCarrier(thread) || isShared(thread) && !busyShared.contains(thread);
			if (mayWork && !isServiceOfTheJdk(thread) && (!isIdle(thread) || hasWorked.test(thread))
					&& thread.isAlive()) {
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
	 * Tells whether a thread is one the JDK starts once and then uses for every
	 * test: one it made for itself, such as the one that wakes virtual threads, or
	 * the scheduler of a pool.
	 *
	 * @param thread the thread
	 * @return whether it is one
	 */
	private static boolean isShared(Thread thread) {
		String type = thread.getClass().getName();
		return THREAD_OF_THE_JDK.equals(type) || POOL_SCHEDULER.equals(type);
	}

	/**
	 * Tells whether a shared thread has a task. It also works for a moment after
	 * its last one. If that counted, Ares would miss a task of the next test, so it
	 * looks again for a short time.
	 *
	 * @param thread the shared thread
	 * @return whether it has a task
	 */
	private static boolean hasATask(Thread thread) {
		long end = System.nanoTime() + BETWEEN_LOOKS_NANOS;
		while (!isIdle(thread) && !isServiceOfTheJdk(thread)) {
			if (end - System.nanoTime() <= 0) {
				return true;
			}
			LockSupport.parkNanos(BETWEEN_LOOKS_NANOS / 20);
		}
		return false;
	}

	/**
	 * Tells whether a thread runs an endless loop of the JDK for itself, such as
	 * the one that waits for sockets of virtual threads. It never ends and always
	 * seems to work. The JDK made the thread, and all code on its stack is the
	 * JDK's own, so neither a task nor an action given to a {@code Cleaner} is.
	 *
	 * @param thread the thread
	 * @return whether it runs such a loop
	 */
	private static boolean isServiceOfTheJdk(Thread thread) {
		if (!THREAD_OF_THE_JDK.equals(thread.getClass().getName())) {
			return false;
		}
		StackTraceElement[] stack = thread.getStackTrace();
		for (StackTraceElement frame : stack) {
			String type = frame.getClassName();
			if (!isOfTheJdk(frame) || type.startsWith(CLEANER)
					|| OWN_CODE_OF_THE_JDK.stream().noneMatch(type::startsWith)) {
				return false;
			}
		}
		return stack.length > 0;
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
	 * stack, no virtual thread and no task planned for later. The state is read
	 * first, since reading the stack of a running thread can take long.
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
			boolean plansATask = state == Thread.State.TIMED_WAITING && SCHEDULERS.contains(frame.getClassName())
					&& !JavaInstrumentationAdviceThreadSystemToolbox.hasNoPlannedTask(thread);
			boolean carriesOne = RUNNING_VIRTUAL_THREAD.equals(frame.getClassName())
					&& !VIRTUAL_THREAD.equals(thread.getClass().getName());
			if (plansATask || carriesOne || !isOfTheJdk(frame)) {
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
