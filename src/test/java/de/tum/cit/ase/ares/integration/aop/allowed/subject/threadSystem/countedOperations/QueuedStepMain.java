package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Supervised code that has a step waiting in a fork-join pool while Ares
 * refuses something it does to a worker. A test loads it only once its policy
 * is active, since calls such as {@code notifyAll} are watched only in classes
 * loaded later.
 */
public final class QueuedStepMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private QueuedStepMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Lets the only worker of a fork-join pool wait in an allowed step while a
	 * second allowed step is queued, wakes the threads waiting for that worker,
	 * which Ares refuses, and checks that the queued step still runs.
	 *
	 * @throws Exception if nothing was refused or a step did not run
	 */
	public static void notifyAWorker() throws Exception {
		ForkJoinPool pool = new ForkJoinPool(1);
		CompletableFuture<Thread> running = new CompletableFuture<>();
		AtomicBoolean released = new AtomicBoolean();
		CompletableFuture<Void> first = CompletableFuture.completedFuture((Object) 1).thenAcceptAsync(value -> {
			running.complete(Thread.currentThread());
			while (!released.get()) {
				Thread.onSpinWait();
			}
		}, pool);
		CompletableFuture<Void> queued = CompletableFuture.completedFuture((Object) 1)
				.thenAcceptAsync(value -> Math.sqrt(3), pool);
		boolean refused = false;
		try {
			Thread worker = running.get(10, TimeUnit.SECONDS);
			synchronized (worker) {
				worker.notifyAll();
			}
		} catch (SecurityException expected) {
			refused = true;
		} finally {
			released.set(true);
		}
		try {
			first.get(10, TimeUnit.SECONDS);
			queued.get(10, TimeUnit.SECONDS);
		} finally {
			pool.shutdown();
		}
		if (!refused) {
			throw new IllegalStateException("Waking them was not refused");
		}
	}
}
