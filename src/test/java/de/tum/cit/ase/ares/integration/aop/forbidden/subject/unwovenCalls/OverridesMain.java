package de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls;

import java.net.DatagramSocket;
import java.net.SocketException;
import java.util.Timer;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Student code whose own executors and threads override a method and call the
 * overridden one through {@code super}.
 */
public final class OverridesMain {

	/** Prevents creating instances of this utility class. */
	private OverridesMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/** Submits a task to an executor whose override hands on. */
	public static void submitToHandingPool() {
		ExecutorService pool = new HandingPool();
		try {
			pool.submit(new SubmittedTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Lets the JDK run a task on an executor whose override hands on. */
	public static void runOnHandingPool() {
		ExecutorService pool = new HandingPool();
		try {
			CompletableFuture.runAsync(new AsyncTask(), pool).join();
		} finally {
			pool.shutdown();
		}
	}

	/** Runs a task on a thread that the JDK starts and whose override hands on. */
	public static void executeOnHandingThread() {
		ThreadPoolExecutor pool = new HandingPool();
		try {
			pool.setThreadFactory(new HandingThreads());
			pool.execute(new FactoryTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Runs a task through two overrides that hand on. */
	public static void executeThroughTwoHandingOverrides() {
		ExecutorService pool = new SecondHandingPool();
		try {
			pool.execute(new HandedTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Runs a task through two overrides that each put another one in its place. */
	public static void executeThroughTwoChangingOverrides() {
		ExecutorService pool = new SecondChangingPool();
		try {
			pool.execute(new ChangedTask());
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Runs a task and then another one with {@code super.execute} in a method that
	 * does not override {@code execute}.
	 */
	public static void executeTwicePastAnOverride() {
		RepeatingPool pool = new RepeatingPool();
		try {
			pool.execute(new RepeatedTask());
			pool.again(new RepeatedTask());
		} finally {
			pool.shutdown();
		}
	}

	/** Creates a timer of an own class, whose thread starts at once. */
	public static void createOwnTimer() {
		new OwnTimer().cancel();
	}

	/**
	 * Creates a datagram socket of an own class through a reference.
	 *
	 * @throws Exception if the socket cannot be opened
	 */
	public static void createOwnDatagramSocket() throws Exception {
		Callable<DatagramSocket> creation = OwnDatagramSocket::new;
		creation.call().close();
	}

	/**
	 * Returns an executor whose override hands on.
	 *
	 * @return the executor
	 */
	public static ExecutorService handingPool() {
		return new HandingPool();
	}

	/** A timer that names its thread through {@code super(...)}. */
	private static final class OwnTimer extends Timer {

		/** Creates it. */
		OwnTimer() {
			super("penguin", true);
		}
	}

	/** A datagram socket that takes any free port. */
	private static final class OwnDatagramSocket extends DatagramSocket {

		/**
		 * Creates it.
		 *
		 * @throws SocketException if it cannot be opened
		 */
		OwnDatagramSocket() throws SocketException {
			super(0);
		}
	}

	/** An executor whose override hands on. */
	private static class HandingPool extends ThreadPoolExecutor {

		/** Creates an executor with one thread. */
		HandingPool() {
			super(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		@Override
		public void execute(Runnable command) {
			super.execute(command);
		}
	}

	/** An executor that hands on to another override that hands on. */
	private static final class SecondHandingPool extends HandingPool {

		@Override
		public void execute(Runnable command) {
			super.execute(command);
		}
	}

	/** An executor that puts another task in place of each. */
	private static class ChangingPool extends ThreadPoolExecutor {

		/** Creates an executor with one thread. */
		ChangingPool() {
			super(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		@Override
		public void execute(Runnable command) {
			super.execute(new ChangedTask());
		}
	}

	/** An executor that puts another task in place of each once more. */
	private static final class SecondChangingPool extends ChangingPool {

		@Override
		public void execute(Runnable command) {
			super.execute(new ChangedTask());
		}
	}

	/** An executor with a second way to run a task, which is no override. */
	private static final class RepeatingPool extends ThreadPoolExecutor {

		/** Creates an executor with one thread. */
		RepeatingPool() {
			super(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
		}

		/**
		 * Runs a task.
		 *
		 * @param command the task
		 */
		void again(Runnable command) {
			super.execute(command);
		}
	}

	/** Creates the threads whose override hands on. */
	private static final class HandingThreads implements ThreadFactory {

		@Override
		public Thread newThread(Runnable work) {
			return new HandingThread(work);
		}
	}

	/** A thread whose override hands on. */
	private static final class HandingThread extends Thread {

		/**
		 * Creates it.
		 *
		 * @param work what it runs
		 */
		HandingThread(Runnable work) {
			super(work);
		}

		@Override
		public void start() {
			super.start();
		}
	}

	/** A task that is submitted. */
	private static final class SubmittedTask implements Runnable {

		@Override
		public void run() {
		}
	}

	/** A task that the JDK hands to the executor. */
	private static final class AsyncTask implements Runnable {

		@Override
		public void run() {
		}
	}

	/** A task that runs on the student's own thread. */
	private static final class FactoryTask implements Runnable {

		@Override
		public void run() {
		}
	}

	/** A task that goes through two overrides. */
	private static final class HandedTask implements Runnable {

		@Override
		public void run() {
		}
	}

	/** A task that replaces others. */
	private static final class ChangedTask implements Runnable {

		@Override
		public void run() {
		}
	}

	/** A task that runs twice. */
	private static final class RepeatedTask implements Runnable {

		@Override
		public void run() {
		}
	}
}
