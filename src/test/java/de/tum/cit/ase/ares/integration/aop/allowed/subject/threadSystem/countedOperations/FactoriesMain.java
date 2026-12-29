package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.lang.ref.Cleaner;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Supervised code that gives pools a thread factory of its own, and that makes
 * pools start threads without handing them a task.
 */
public final class FactoriesMain {

	/** Hidden constructor of a utility class. */
	private FactoriesMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** A thread that runs its own code and has no task. */
	public static final class Busy extends Thread {

		/** Ends at once. */
		@Override
		public void run() {
			setName("busy");
		}
	}

	/** A thread that only runs what it is given. */
	public static final class Named extends Thread {

		/**
		 * Creates the thread.
		 *
		 * @param work what it runs
		 */
		public Named(Runnable work) {
			super(work, "named");
		}
	}

	/** A worker of a fork-join pool with a class of its own. */
	public static final class OwnWorker extends ForkJoinWorkerThread {

		/**
		 * Creates the worker.
		 *
		 * @param pool the pool it works for
		 */
		public OwnWorker(ForkJoinPool pool) {
			super(pool);
		}
	}

	/** A factory whose threads run a task no allowance names. */
	public static final class Substituting implements ThreadFactory {

		/**
		 * Makes a thread that does not do the pool's work.
		 *
		 * @param work the pool's work
		 * @return a thread with another task
		 */
		@Override
		public Thread newThread(Runnable work) {
			return new Thread(new UnlistedTask());
		}
	}

	/** A pool that gives its own factory to the class above it. */
	public static final class PoolWithFactory extends ThreadPoolExecutor {

		/**
		 * Creates the pool.
		 *
		 * @param factory makes its threads
		 */
		public PoolWithFactory(ThreadFactory factory) {
			super(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory);
		}
	}

	/** A pool that chooses its factory after it was built. */
	public static final class ChoosingPool extends ThreadPoolExecutor {

		/** The factory the pool was given last. */
		private ThreadFactory last;

		/** Creates the pool. */
		public ChoosingPool() {
			super(3, 3, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		/**
		 * Keeps the factory and hands it on.
		 *
		 * @param factory makes the threads
		 */
		@Override
		public void setThreadFactory(ThreadFactory factory) {
			last = factory;
			super.setThreadFactory(factory);
		}

		/**
		 * Starts one thread through the class above.
		 *
		 * @return whether one was started
		 */
		@Override
		public boolean prestartCoreThread() {
			return super.prestartCoreThread();
		}

		/**
		 * Starts all threads, and does more than hand on.
		 *
		 * @return how many were started
		 */
		@Override
		public int prestartAllCoreThreads() {
			int started = super.prestartAllCoreThreads();
			last = null;
			return started;
		}
	}

	/** A pool that tells the JDK another factory than it was given. */
	public static final class AnsweringPool extends ThreadPoolExecutor {

		/** Creates the pool. */
		public AnsweringPool() {
			super(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		/**
		 * Answers with a factory of its own.
		 *
		 * @return the factory
		 */
		@Override
		public ThreadFactory getThreadFactory() {
			return new Substituting();
		}
	}

	/** Names the factory of a pool, though it is no pool to the caller. */
	@FunctionalInterface
	public interface FactorySource {

		/**
		 * Names the factory.
		 *
		 * @return the factory
		 */
		ThreadFactory getThreadFactory();
	}

	/** A pool of five threads that shows its factory under another type. */
	public static final class SharingPool extends ThreadPoolExecutor implements FactorySource {

		/** Creates the pool. */
		public SharingPool() {
			super(5, 5, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}
	}

	/** Creates a pool with six values, for a constructor reference. */
	@FunctionalInterface
	public interface PoolMaker {

		/**
		 * Creates the pool.
		 *
		 * @param core    the threads it keeps
		 * @param most    the threads it can have
		 * @param idle    how long a further thread waits
		 * @param unit    the unit of that time
		 * @param queue   holds the tasks
		 * @param factory makes the threads
		 * @return the pool
		 */
		ThreadPoolExecutor make(int core, int most, long idle, TimeUnit unit, LinkedBlockingQueue<Runnable> queue,
				ThreadFactory factory);
	}

	/**
	 * Lists every way to give a pool a factory with a plain call.
	 *
	 * @return the ways
	 */
	public static List<Function<ThreadFactory, Executor>> poolsByCall() {
		List<Function<ThreadFactory, Executor>> ways = new ArrayList<>();
		ways.add(factory -> new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory));
		ways.add(factory -> new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory,
				new ThreadPoolExecutor.AbortPolicy()));
		ways.add(factory -> new ScheduledThreadPoolExecutor(1, factory));
		ways.add(factory -> new ScheduledThreadPoolExecutor(1, factory, new ThreadPoolExecutor.AbortPolicy()));
		ways.add(factory -> Executors.newCachedThreadPool(factory));
		ways.add(factory -> Executors.newFixedThreadPool(1, factory));
		ways.add(factory -> Executors.newSingleThreadExecutor(factory));
		ways.add(factory -> Executors.newSingleThreadScheduledExecutor(factory));
		ways.add(factory -> Executors.newScheduledThreadPool(1, factory));
		ways.add(factory -> {
			ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
			pool.setThreadFactory(factory);
			return pool;
		});
		return ways;
	}

	/**
	 * Lists the ways AspectJ sees no call for: references, own pool classes and
	 * calls through {@code super}.
	 *
	 * @return the ways
	 */
	public static List<Function<ThreadFactory, Executor>> poolsWithoutCall() {
		List<Function<ThreadFactory, Executor>> ways = new ArrayList<>();
		ways.add(Executors::newCachedThreadPool);
		ways.add(Executors::newSingleThreadExecutor);
		ways.add(factory -> {
			PoolMaker maker = ThreadPoolExecutor::new;
			return maker.make(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory);
		});
		ways.add(factory -> {
			ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
			Consumer<ThreadFactory> setter = pool::setThreadFactory;
			setter.accept(factory);
			return pool;
		});
		ways.add(PoolWithFactory::new);
		ways.add(factory -> {
			ChoosingPool pool = new ChoosingPool();
			pool.setThreadFactory(factory);
			return pool;
		});
		ways.add(factory -> new AnsweringPool());
		return ways;
	}

	/**
	 * Hands one listed task to a pool whose factory gives each thread another task.
	 *
	 * @param way how the pool gets the factory
	 */
	public static void substitute(Function<ThreadFactory, Executor> way) {
		way.apply(new Substituting()).execute(new CountedTask());
	}

	/** Lets a cleaner run on a thread that has another task. */
	public static void cleanWithASubstitute() {
		Cleaner.create(new Substituting());
	}

	/** Hands a listed task to a pool whose threads run their own code. */
	public static void executeOnABusyThread() {
		ThreadPoolExecutor pool = new PoolWithFactory(work -> new Busy());
		pool.execute(new CountedTask());
		pool.shutdownNow();
	}

	/** Hands a listed task to a fork-join pool with workers of an own class. */
	public static void executeOnAnOwnWorker() {
		new ForkJoinPool(1, OwnWorker::new, null, false).execute((Runnable) new CountedTask());
	}

	/**
	 * Runs a listed task on pools whose threads only do the pool's work.
	 *
	 * @throws InterruptedException if waiting is interrupted
	 */
	public static void executeWithHarmlessFactories() throws InterruptedException {
		List<ThreadFactory> factories = List.of(Thread::new, Named::new, Executors.defaultThreadFactory());
		for (ThreadFactory factory : factories) {
			ThreadPoolExecutor pool = new PoolWithFactory(factory);
			pool.execute(new CountedTask());
			pool.shutdown();
			if (!pool.awaitTermination(5, TimeUnit.SECONDS) || pool.getCompletedTaskCount() != 1) {
				throw new IllegalStateException("The task did not run");
			}
		}
	}

	/**
	 * Whether a pool answers with the very factory it was given.
	 *
	 * @return whether it does, asked by a call and by a reference
	 */
	public static boolean showsTheGivenFactory() {
		ThreadFactory factory = new Substituting();
		ChoosingPool pool = new ChoosingPool();
		pool.setThreadFactory(factory);
		Supplier<ThreadFactory> getter = pool::getThreadFactory;
		ForkJoinPool.ForkJoinWorkerThreadFactory workers = OwnWorker::new;
		return pool.last == factory && pool.getThreadFactory() == factory && getter.get() == factory
				&& new ForkJoinPool(1, workers, null, false).getFactory() == workers;
	}

	/**
	 * Creates a pool of three threads without a factory of its own.
	 *
	 * @return the pool
	 */
	public static ThreadPoolExecutor threeThreads() {
		return new ThreadPoolExecutor(3, 3, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
	}

	/**
	 * Starts the threads of a pool one after the other.
	 *
	 * @param pool the pool
	 * @return whether the last one was started
	 */
	public static boolean prestartEach(ThreadPoolExecutor pool) {
		try {
			pool.prestartCoreThread();
			pool.prestartCoreThread();
			return pool.prestartCoreThread();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Starts all threads of a pool at once.
	 *
	 * @param pool the pool
	 * @return how many were started
	 */
	public static int prestartAll(ThreadPoolExecutor pool) {
		try {
			return pool.prestartAllCoreThreads();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Starts all threads of a new pool through references.
	 *
	 * @return how many were started
	 */
	public static int prestartByReference() {
		ThreadPoolExecutor pool = threeThreads();
		BooleanSupplier one = pool::prestartCoreThread;
		IntSupplier all = pool::prestartAllCoreThreads;
		try {
			return (one.getAsBoolean() ? 1 : 0) + all.getAsInt();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Lets a pool with one busy thread grow to three while tasks wait.
	 *
	 * @param byReference whether to use a method reference
	 * @return the number of threads
	 */
	public static int growWithWaitingTasks(boolean byReference) {
		CountDownLatch over = new CountDownLatch(1);
		ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 3, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		try {
			for (int i = 0; i < 4; i++) {
				pool.execute(new Waiting(over));
			}
			IntConsumer setter = pool::setCorePoolSize;
			if (byReference) {
				setter.accept(3);
			} else {
				pool.setCorePoolSize(3);
			}
			return pool.getPoolSize();
		} finally {
			over.countDown();
			pool.shutdown();
		}
	}

	/** A task that waits until it is told to end. */
	private record Waiting(CountDownLatch over) implements Runnable {

		/** Waits. */
		@Override
		public void run() {
			try {
				over.await();
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * Asks a pool for threads its factory never makes.
	 *
	 * @param failing whether the factory throws instead of answering nothing
	 */
	public static void prestartInVain(boolean failing) {
		for (int i = 0; i < 5; i++) {
			try {
				new PoolWithFactory(work -> {
					if (failing) {
						throw new IllegalStateException("No thread");
					}
					return null;
				}).prestartCoreThread();
			} catch (IllegalStateException expected) {
				continue;
			}
		}
	}

	/** Prestarts a pool whose factory also works for a pool that has ended. */
	public static void shareAFactory() {
		SharingPool ended = new SharingPool();
		ended.shutdown();
		SharingPool pool = new SharingPool();
		pool.setThreadFactory(work -> {
			ended.prestartCoreThread();
			return new Thread(work);
		});
		FactorySource source = pool;
		ended.setThreadFactory(source.getThreadFactory());
		prestartAll(pool);
	}

	/**
	 * Creates a pool of three threads that writes down each thread made for it.
	 *
	 * @param made takes the threads
	 * @return the pool
	 */
	public static ThreadPoolExecutor poolThatKeeps(List<Thread> made) {
		ThreadPoolExecutor pool = threeThreads();
		pool.setThreadFactory(work -> {
			Thread thread = new Thread(work);
			made.add(thread);
			return thread;
		});
		return pool;
	}

	/** Changes the factory while the pool starts its threads. */
	public static void changeTheFactoryMeanwhile() {
		ThreadPoolExecutor pool = new ThreadPoolExecutor(5, 5, 1, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		pool.setThreadFactory(work -> {
			pool.setThreadFactory(Executors.defaultThreadFactory());
			return new Thread(work);
		});
		prestartAll(pool);
	}
}
