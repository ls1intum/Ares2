package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.function.Supplier;

/**
 * A value the supervised code has computed by {@code supplyAsync}, which the
 * policy allows once.
 */
public final class CountedSupplier implements Supplier<Integer> {

	@Override
	public Integer get() {
		return 42;
	}
}
