package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.Callable;
import java.util.concurrent.RunnableFuture;

/**
 * A pool the student wrote on top of {@link DelegatingPool} whose task wrapping
 * again only passes the task on, so one hand-over runs through two wrappings.
 */
public final class DoublyDelegatingPool extends DelegatingPool {

	/**
	 * Wraps the given task as the pool it extends does.
	 *
	 * @param <T>      the result type
	 * @param callable the task to wrap
	 * @return the wrapped task
	 */
	@Override
	protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
		return super.newTaskFor(callable);
	}
}
