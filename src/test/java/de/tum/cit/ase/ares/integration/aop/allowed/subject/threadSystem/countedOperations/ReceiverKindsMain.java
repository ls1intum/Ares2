package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Supervised code that starts threads through classes of its own, so a test can
 * check that each thread counts once and by what it runs.
 */
public final class ReceiverKindsMain {

	/** How long to wait for work that runs elsewhere, in seconds. */
	private static final int PATIENCE = 30;

	/**
	 * Hidden constructor of a utility class.
	 */
	private ReceiverKindsMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Starts a thread that keeps a supplier, tasks and another thread, and waits
	 * for it.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void startAThreadWithFields() throws InterruptedException {
		Thread thread = new KeepingThread(null);
		thread.start();
		thread.join();
	}

	/**
	 * Starts such a thread with a task no allowance names.
	 */
	public static void startAThreadWithFieldsAndAnUnlistedTask() {
		new KeepingThread(new UnlistedTask()).start();
	}

	/**
	 * Starts a thread that is given an allowed task and runs another one instead.
	 */
	public static void startAThreadIgnoringItsTask() {
		new DecoyThread().start();
	}

	/**
	 * Hands allowed tasks to a pool that keeps its own threads in a list, and waits
	 * for all of them.
	 *
	 * @param tasks how many tasks to hand over
	 * @return how many tasks ran
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static int executeOnAPoolWithAThreadList(int tasks) throws InterruptedException {
		KeepingPool pool = new KeepingPool();
		try {
			for (int i = 0; i < tasks; i++) {
				pool.execute(new CountedTask());
			}
		} finally {
			pool.finish();
		}
		return pool.finishedTasks();
	}

	/**
	 * Adds the results of two values, one of them computed on another thread.
	 *
	 * @return the sum
	 */
	public static int combineTwoFutures() {
		return CompletableFuture.supplyAsync(new CountedSupplier())
				.thenCombine(CompletableFuture.completedFuture(1), Integer::sum).join();
	}

	/**
	 * Hands allowed tasks to a pool whose threads come from a named factory, and
	 * waits until they ran.
	 *
	 * @param tasks    how many tasks to hand over
	 * @param unlisted whether the factory also starts a task no allowance names
	 * @return whether the pool finished
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static boolean executeWithANamedFactory(int tasks, boolean unlisted) throws InterruptedException {
		ThreadPoolExecutor pool = new ThreadPoolExecutor(3, 3, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(),
				new NamedFactory(unlisted));
		try {
			for (int i = 0; i < tasks; i++) {
				pool.execute(new CountedTask());
			}
		} finally {
			pool.shutdown();
		}
		return pool.awaitTermination(PATIENCE, TimeUnit.SECONDS);
	}

	/**
	 * Asks a named factory for a thread directly, with a task no allowance names.
	 *
	 * @return the thread, not started
	 */
	public static Thread askANamedFactory() {
		ThreadFactory factory = new NamedFactory(false);
		return factory.newThread(new UnlistedTask());
	}

	/**
	 * Starts a thread whose class overrides {@code start}, and waits for it.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void startAnOverridingThread() throws InterruptedException {
		Thread thread = new OverridingThread(null);
		thread.start();
		thread.join();
	}

	/**
	 * Starts a thread whose {@code start} starts a second one with a task.
	 *
	 * @param task the task of the second thread
	 */
	public static void startAnOverridingThreadAnd(Runnable task) {
		new OverridingThread(task).start();
	}

	/**
	 * Starts a thread that gets another task while it starts, and waits for it.
	 *
	 * @param task the task it runs in the end
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void startAThreadSwappingItsTask(Runnable task) throws InterruptedException {
		Thread thread = new SwappingThread(task);
		thread.start();
		thread.join();
	}

	/**
	 * Starts a thread that gets a task of another class while it starts.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void startAThreadGettingAnotherKindOfTask() throws InterruptedException {
		startAThreadSwappingItsTask(new KeepingThread(null));
	}

	/**
	 * Starts a thread that gets a task of another class while it starts, where its
	 * superclass overrides {@code start} as well.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void startAThreadOverridingStartTwice() throws InterruptedException {
		Thread thread = new TwiceOverridingThread();
		thread.start();
		thread.join();
	}

	/**
	 * Builds a task no allowance names.
	 *
	 * @return the task
	 */
	public static Runnable unlistedTask() {
		return new UnlistedTask();
	}

	/**
	 * Publishes items to a consumer and waits until it has them all.
	 *
	 * @param publisher the publisher, closed afterwards
	 * @param items     how many items to publish
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	private static void publish(SubmissionPublisher<Integer> publisher, int items) throws Exception {
		CompletableFuture<Void> consumed;
		try (publisher) {
			consumed = publisher.consume(new CountedConsumer());
			for (int i = 0; i < items; i++) {
				publisher.submit(i);
			}
		}
		consumed.get(PATIENCE, TimeUnit.SECONDS);
	}

	/**
	 * Publishes items on the threads the JDK chooses.
	 *
	 * @param items how many items to publish
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void publish(int items) throws Exception {
		publish(new SubmissionPublisher<>(), items);
	}

	/**
	 * Publishes one item through an executor of its own, which starts a thread for
	 * each task.
	 *
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void publishThroughAnOwnExecutor() throws Exception {
		publish(new SubmissionPublisher<>(new ThreadStartingExecutor(), 8), 1);
	}

	/**
	 * Offers one item to a consumer and waits until it has it.
	 *
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void offerAnItem() throws Exception {
		CompletableFuture<Void> consumed;
		try (SubmissionPublisher<Integer> publisher = new SubmissionPublisher<>()) {
			consumed = publisher.consume(new CountedConsumer());
			publisher.offer(1, null);
		}
		consumed.get(PATIENCE, TimeUnit.SECONDS);
	}

	/**
	 * Publishes items nobody subscribed to.
	 *
	 * @param items how many items to publish
	 */
	public static void publishWithoutSubscribers(int items) {
		try (SubmissionPublisher<Integer> publisher = new SubmissionPublisher<>()) {
			for (int i = 0; i < items; i++) {
				publisher.submit(i);
			}
		}
	}

	/**
	 * Subscribes to a publisher that publishes nothing and runs its subscribers on
	 * a pool of the JDK.
	 *
	 * @param subscribers how many subscribers to add
	 */
	public static void subscribeWithoutPublishing(int subscribers) {
		ExecutorService pool = Executors.newCachedThreadPool();
		try {
			SubmissionPublisher<Integer> publisher = new SubmissionPublisher<>(pool, 8);
			for (int i = 0; i < subscribers; i++) {
				publisher.subscribe(new SilentSubscriber());
			}
		} finally {
			pool.shutdown();
		}
	}

	/** A subscriber that asks for nothing. */
	private static final class SilentSubscriber implements Flow.Subscriber<Integer> {

		/**
		 * Takes the subscription and asks for no item.
		 *
		 * @param subscription the subscription
		 */
		@Override
		public void onSubscribe(Flow.Subscription subscription) {
			Math.sqrt(1);
		}

		/**
		 * Takes an item.
		 *
		 * @param item the item
		 */
		@Override
		public void onNext(Integer item) {
			Math.sqrt(item);
		}

		/**
		 * Takes the failure of the publisher.
		 *
		 * @param failure the failure
		 */
		@Override
		public void onError(Throwable failure) {
			Math.sqrt(2);
		}

		/** Takes the end of the items. */
		@Override
		public void onComplete() {
			Math.sqrt(3);
		}
	}

	/** A thread that runs a task from its field instead of the one it was given. */
	private static final class DecoyThread extends Thread {

		/** The task it runs. */
		private final Runnable real = new UnlistedTask();

		/** Creates the thread with an allowed task. */
		DecoyThread() {
			super(new CountedTask());
		}

		/** Runs the task from the field. */
		@Override
		public void run() {
			real.run();
		}
	}

	/** A thread with fields that say nothing about what it runs. */
	public static final class KeepingThread extends Thread {

		/** Computes a value. */
		private final Supplier<Integer> value = new CountedSupplier();

		/** Tasks the thread runs one after the other. */
		private final List<Runnable> jobs = new ArrayList<>(List.of(new UnlistedTask()));

		/** Another thread, never started. */
		private final Thread other = new OverridingThread(null);

		/**
		 * Creates the thread.
		 *
		 * @param task the task it runs, or {@code null} for its own work
		 */
		KeepingThread(Runnable task) {
			super(task);
		}

		/** Runs the tasks it keeps. */
		@Override
		public void run() {
			jobs.forEach(Runnable::run);
			Math.sqrt(value.get() + other.getPriority());
		}
	}

	/** A pool that keeps its two threads in a list. */
	private static final class KeepingPool implements Executor {

		/** The tasks that wait. */
		private final LinkedBlockingQueue<Runnable> waiting = new LinkedBlockingQueue<>();

		/** The threads that run them. */
		private final List<PoolThread> threads = new ArrayList<>();

		/** Creates the pool and starts its threads. */
		KeepingPool() {
			for (int i = 0; i < 2; i++) {
				PoolThread thread = new PoolThread(waiting);
				threads.add(thread);
				thread.start();
			}
		}

		/**
		 * Lets a thread of the pool run a task.
		 *
		 * @param task the task
		 */
		@Override
		public void execute(Runnable task) {
			waiting.add(task);
		}

		/**
		 * Lets the threads end once no task waits, and waits for them.
		 *
		 * @throws InterruptedException if the wait is interrupted
		 */
		void finish() throws InterruptedException {
			for (PoolThread thread : threads) {
				thread.finishing = true;
			}
			for (PoolThread thread : threads) {
				thread.join();
			}
		}

		/**
		 * Adds up what the threads ran.
		 *
		 * @return how many tasks ran
		 */
		int finishedTasks() {
			return threads.stream().mapToInt(thread -> thread.finished).sum();
		}
	}

	/** A thread of the pool. */
	public static final class PoolThread extends Thread {

		/** The tasks that wait. */
		private final LinkedBlockingQueue<Runnable> waiting;

		/** Whether the thread ends when no task waits. */
		private volatile boolean finishing;

		/** How many tasks this thread ran. */
		private volatile int finished;

		/**
		 * Creates the thread.
		 *
		 * @param waiting the tasks that wait
		 */
		PoolThread(LinkedBlockingQueue<Runnable> waiting) {
			this.waiting = waiting;
		}

		/** Runs waiting tasks until the pool ends. */
		@Override
		public void run() {
			Runnable task = waiting.poll();
			while (task != null || !finishing || !waiting.isEmpty()) {
				if (task != null) {
					task.run();
					finished++;
				}
				task = waiting.poll();
			}
		}
	}

	/** A thread factory with a class of its own. */
	private static final class NamedFactory implements ThreadFactory {

		/** Whether it also starts a task no allowance names. */
		private final boolean unlisted;

		/**
		 * Creates the factory.
		 *
		 * @param unlisted whether it also starts a task no allowance names
		 */
		NamedFactory(boolean unlisted) {
			this.unlisted = unlisted;
		}

		/**
		 * Builds a thread for a pool.
		 *
		 * @param work what the thread runs
		 * @return the thread
		 */
		@Override
		public Thread newThread(Runnable work) {
			if (unlisted) {
				new Thread(new UnlistedTask()).start();
			}
			return new Thread(work, "named");
		}
	}

	/** A thread that does something else before it starts. */
	public static final class OverridingThread extends Thread {

		/** The task of a second thread, or {@code null} for none. */
		private final Runnable second;

		/**
		 * Creates the thread.
		 *
		 * @param second the task of a second thread, or {@code null} for none
		 */
		OverridingThread(Runnable second) {
			this.second = second;
		}

		/** Starts this thread and, if there is a task for it, a second one. */
		@Override
		public synchronized void start() {
			super.start();
			if (second != null) {
				new Thread(second).start();
			}
		}
	}

	/** A thread that prepares itself while it starts. */
	private abstract static class PreparingThread extends Thread {

		/** Creates the thread with an allowed task. */
		PreparingThread() {
			super(new CountedTask());
		}

		/** Prepares the thread. */
		protected abstract void prepare();

		/** Prepares the thread and starts it. */
		@Override
		public synchronized void start() {
			prepare();
			super.start();
		}
	}

	/** A thread that overrides {@code start} like its superclass. */
	private static final class TwiceOverridingThread extends PreparingThread {

		/** The task it runs, set when it starts. */
		private Runnable current;

		/** Sets the task. */
		@Override
		protected void prepare() {
			current = new KeepingThread(null);
		}

		/** Starts as the superclass does. */
		@Override
		public synchronized void start() {
			super.start();
		}

		/** Runs the task from the field. */
		@Override
		public void run() {
			current.run();
		}
	}

	/** A thread that puts another task into its field while it starts. */
	private static final class SwappingThread extends Thread {

		/** The task to run in the end. */
		private final AtomicReference<Runnable> later;

		/** The task it runs, set when it starts. */
		private Runnable current;

		/**
		 * Creates the thread with an allowed task.
		 *
		 * @param later the task to run in the end
		 */
		SwappingThread(Runnable later) {
			super(new CountedTask());
			this.later = new AtomicReference<>(later);
		}

		/** Sets the task and starts. */
		@Override
		public synchronized void start() {
			current = later.get();
			super.start();
		}

		/** Runs the task from the field. */
		@Override
		public void run() {
			current.run();
		}
	}

	/** An executor that starts a thread for each task. */
	private static final class ThreadStartingExecutor implements Executor {

		/**
		 * Starts a thread for a task.
		 *
		 * @param task the task
		 */
		@Override
		public void execute(Runnable task) {
			new Thread(task).start();
		}
	}
}
