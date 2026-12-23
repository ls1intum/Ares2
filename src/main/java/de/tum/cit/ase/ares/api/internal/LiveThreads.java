package de.tum.cit.ase.ares.api.internal;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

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

	/** The threads alive at that moment. */
	private final Set<Thread> threads;

	/**
	 * Keeps the given threads.
	 *
	 * @param threads the threads alive now
	 */
	private LiveThreads(Set<Thread> threads) {
		this.threads = threads;
	}

	/**
	 * Notes which threads are alive now.
	 *
	 * @return those threads
	 */
	public static LiveThreads now() {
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
		Set<Thread> threads = Collections.newSetFromMap(new IdentityHashMap<>());
		for (int i = 0; i < count; i++) {
			threads.add(found[i]);
		}
		return new LiveThreads(threads);
	}

	/**
	 * Tells whether a thread that was not alive then may still run code of the
	 * test. A worker of an idle pool does not. Virtual threads cannot be listed, so
	 * a thread that carries them always counts.
	 *
	 * @param own the threads Ares started itself, which do not count
	 * @return whether there is such a thread
	 */
	boolean hasNewOnesBut(Set<Thread> own) {
		return now().threads.stream().filter(Thread::isAlive).filter(thread -> !own.contains(thread))
				.anyMatch(thread -> isCarrier(thread) || !threads.contains(thread) && !isIdleWorker(thread));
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
	 * Tells whether a thread belongs to the common pool while that has nothing to
	 * do.
	 *
	 * @param thread the thread
	 * @return whether it is such a worker
	 */
	private static boolean isIdleWorker(Thread thread) {
		return thread instanceof ForkJoinWorkerThread worker && worker.getClass().getClassLoader() == null
				&& worker.getPool() == ForkJoinPool.commonPool() && ForkJoinPool.commonPool().isQuiescent();
	}
}
