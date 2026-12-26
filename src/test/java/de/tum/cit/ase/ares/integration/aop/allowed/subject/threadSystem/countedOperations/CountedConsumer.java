package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.function.Consumer;

/**
 * A step of a {@code CompletableFuture} the policy of the test allows once.
 */
public final class CountedConsumer implements Consumer<Object> {

	/**
	 * Does a little arithmetic.
	 *
	 * @param value the value of the step before
	 */
	@Override
	public void accept(Object value) {
		Math.sqrt(3);
	}
}
