package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Supervised code that hands allowed tasks to a pool a test chooses, so the
 * test can check that every kind of pool counts them the same.
 */
public final class PoolKindsMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private PoolKindsMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Hands a batch of {@link CountedCall}s to {@code invokeAll}.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks the batch holds
	 * @return how many tasks ran
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static int invokeAll(ExecutorService pool, int tasks) throws InterruptedException {
		try {
			return pool.invokeAll(batch(tasks)).size();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to the {@code invokeAll} for lists that
	 * {@link ExecutingPool} adds.
	 *
	 * @param tasks how many tasks the batch holds
	 * @return how many tasks ran
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static int invokeAllForLists(int tasks) throws InterruptedException {
		ExecutingPool pool = new ExecutingPool();
		try {
			return pool.invokeAll(batch(tasks)).size();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to the {@code invokeAny} for lists that
	 * {@link ExecutingPool} adds.
	 *
	 * @param tasks how many tasks the batch holds
	 * @return the result of one of them
	 * @throws Exception if no task finishes or the wait is interrupted
	 */
	public static int invokeAnyForLists(int tasks) throws Exception {
		ExecutingPool pool = new ExecutingPool();
		try {
			return pool.invokeAny(batch(tasks));
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a batch of {@link CountedCall}s to {@code invokeAny}.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks the batch holds
	 * @return the result of one of them
	 * @throws Exception if no task finishes or the wait is interrupted
	 */
	public static int invokeAny(ExecutorService pool, int tasks) throws Exception {
		try {
			return pool.invokeAny(batch(tasks));
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Builds a batch.
	 *
	 * @param tasks how many tasks it holds
	 * @return the batch, a plain list
	 */
	private static List<CountedCall> batch(int tasks) {
		return new ArrayList<>(Collections.nCopies(tasks, new CountedCall()));
	}

	/**
	 * Submits {@link CountedCall}s one by one and waits for each.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks to submit
	 * @return how many tasks ran
	 * @throws Exception if a task fails or the wait is interrupted
	 */
	public static int submit(ExecutorService pool, int tasks) throws Exception {
		try {
			for (int i = 0; i < tasks; i++) {
				pool.submit(new CountedCall()).get();
			}
			return tasks;
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands {@link CountedTask}s to {@code execute} one by one.
	 *
	 * @param pool  the pool, shut down afterwards
	 * @param tasks how many tasks to hand over
	 * @return how many tasks were handed over
	 */
	public static int execute(ExecutorService pool, int tasks) {
		try {
			for (int i = 0; i < tasks; i++) {
				pool.execute(new CountedTask());
			}
			return tasks;
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Runs a {@link CountedConsumer} with {@code thenAcceptAsync} and waits.
	 *
	 * @throws Exception if the step fails or the wait is interrupted
	 */
	public static void thenAcceptAsync() throws Exception {
		CompletableFuture.completedFuture(1).thenAcceptAsync(new CountedConsumer()).get();
	}

	/**
	 * Runs two {@link CountedTask}s as steps after another future and waits.
	 *
	 * @throws Exception if a step fails or the wait is interrupted
	 */
	public static void runAfterOthers() throws Exception {
		CompletableFuture<Integer> done = CompletableFuture.completedFuture(1);
		done.runAfterBothAsync(done, new CountedTask()).thenRunAsync(new CountedTask()).get();
	}

	/**
	 * Waits for a future that is already done, with a time limit.
	 *
	 * @return its value
	 * @throws Exception if the wait is interrupted
	 */
	public static int waitWithATimeLimit() throws Exception {
		return new CompletableFuture<Integer>().completeOnTimeout(1, 1, TimeUnit.MILLISECONDS).get();
	}

	/**
	 * Adds up the values of a {@code ConcurrentHashMap}.
	 *
	 * @param threshold how many entries are handled on one thread
	 * @return the sum
	 */
	public static long addUpAMap(long threshold) {
		ConcurrentHashMap<Integer, Integer> map = new ConcurrentHashMap<>();
		for (int i = 0; i < 1000; i++) {
			map.put(i, 1);
		}
		return map.reduceValuesToLong(threshold, Integer::longValue, 0, Long::sum);
	}

	/**
	 * Hands one {@link CountedCall} each to a {@code CompletionService} and waits.
	 *
	 * @param pool  the pool behind the service, shut down afterwards
	 * @param tasks how many tasks to hand over
	 * @return the result of the last one
	 * @throws Exception if a task fails or the wait is interrupted
	 */
	public static int submitToACompletionService(ExecutorService pool, int tasks) throws Exception {
		CompletionService<Integer> service = new ExecutorCompletionService<>(pool);
		try {
			int last = 0;
			for (int i = 0; i < tasks; i++) {
				service.submit(new CountedCall());
				last = service.take().get();
			}
			return last;
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Requests a {@link CountedConsumer} step of a future that is not done yet,
	 * completes the future and waits for the step.
	 *
	 * @throws Exception if the step fails or the wait is interrupted
	 */
	public static void completeAfterRequestingAStep() throws Exception {
		CompletableFuture<Object> future = new CompletableFuture<>();
		CompletableFuture<Void> step = future.thenAcceptAsync(new CountedConsumer());
		future.complete(1);
		step.get();
	}

	/**
	 * Lets a parallel operation of a map hand five {@link UnlistedTask}s to a pool
	 * through a method reference.
	 */
	public static void handOverFromAMapOperation() {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		ConcurrentHashMap<Integer, Runnable> tasks = new ConcurrentHashMap<>();
		for (int i = 0; i < 5; i++) {
			tasks.put(i, new UnlistedTask());
		}
		try {
			tasks.forEachValue(Long.MAX_VALUE - 1, pool::execute);
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Lets a step that runs on the calling thread hand an {@link UnlistedTask} to
	 * the {@code execute} of a pool.
	 *
	 * @throws Exception if the step fails
	 */
	public static void executeFromAStep() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		Runnable task = new UnlistedTask();
		try {
			CompletableFuture.completedFuture(task).thenAcceptAsync(pool::execute, Runnable::run).get();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Lets a step that runs on the calling thread hand an {@link UnlistedTask} to
	 * the {@code submit} of a pool.
	 *
	 * @throws Exception if the step fails
	 */
	public static void submitFromAStep() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		Function<Runnable, Object> submit = pool::submit;
		Runnable task = new UnlistedTask();
		try {
			CompletableFuture.completedFuture(task).thenApplyAsync(submit, Runnable::run).get();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Requests a {@link CountedConsumer} step of a future that is never done, with
	 * a method of the JDK as the direct caller.
	 */
	public static void requestAStepThroughTheJdk() {
		CompletableFuture<Object> future = new CompletableFuture<>();
		Consumer<Object> function = new CountedConsumer();
		Optional.of(function).map(future::thenAcceptAsync);
	}

	/**
	 * Requests a step whose function the JDK composed of two
	 * {@link CountedConsumer}s, with a method of the JDK as the direct caller.
	 */
	public static void requestAComposedStepThroughTheJdk() {
		CompletableFuture<Object> future = new CompletableFuture<>();
		Consumer<Object> function = new CountedConsumer();
		Optional.of(function.andThen(new CountedConsumer())).map(future::thenAcceptAsync);
	}

	/**
	 * Requests a {@link CountedConsumer} step whose executor is a method reference
	 * to a pool, and waits for it.
	 *
	 * @throws Exception if the step fails
	 */
	public static void runAStepOnAReferencedPool() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CompletableFuture.completedFuture((Object) 1).thenAcceptAsync(new CountedConsumer(), pool::execute).get();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Requests a {@link CountedConsumer} step whose executor waits a moment before
	 * it uses a method reference to a pool, and waits for the step.
	 *
	 * @throws Exception if the step fails
	 */
	public static void runAStepOnADelayedPool() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CompletableFuture.completedFuture((Object) 1)
					.thenAcceptAsync(new CountedConsumer(),
							CompletableFuture.delayedExecutor(1, TimeUnit.MILLISECONDS, pool::execute))
					.get(10, TimeUnit.SECONDS);
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Requests a {@link CountedConsumer} step whose executor is a pool of its own
	 * behind a wrapper of the JDK, and waits for the step.
	 *
	 * @throws Exception if the step fails
	 */
	public static void runAStepOnAWrappedPool() throws Exception {
		ExecutorService pool = Executors.unconfigurableExecutorService(new ExecutingPool());
		try {
			CompletableFuture.completedFuture((Object) 1).thenAcceptAsync(new CountedConsumer(), pool).get();
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands a fork-join pool a task Ares refuses, then requests a
	 * {@link CountedConsumer} step on that pool and waits for it.
	 *
	 * @throws Exception if the task was not refused or ran, or the step fails
	 */
	public static void runAStepAfterARefusedTask() throws Exception {
		ForkJoinPool pool = new ForkJoinPool(2);
		AtomicBoolean ran = new AtomicBoolean();
		boolean refused = false;
		try {
			pool.invoke(ForkJoinTask.adapt(() -> ran.set(true)));
		} catch (SecurityException expected) {
			refused = true;
		}
		try {
			CompletableFuture.completedFuture((Object) 1).thenAcceptAsync(new CountedConsumer(), pool).get(10,
					TimeUnit.SECONDS);
		} finally {
			pool.shutdown();
		}
		if (!refused || !pool.awaitTermination(10, TimeUnit.SECONDS) || ran.get()) {
			throw new IllegalStateException("The task was not refused, or it ran");
		}
	}
}
