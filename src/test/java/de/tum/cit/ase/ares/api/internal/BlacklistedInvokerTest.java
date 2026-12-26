package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Checks the small helper Ares calls code through when that code may belong to
 * the student: every variant runs the given action and hands back its result.
 */
class BlacklistedInvokerTest {

	/** The action without input and result is run. */
	@Test
	void runnableIsRun() {
		AtomicInteger runs = new AtomicInteger();

		BlacklistedInvoker.invoke(() -> {
			runs.incrementAndGet();
		});

		assertEquals(1, runs.get());
	}

	/** The function gets the input and its result is returned. */
	@Test
	void functionGetsTheInputAndGivesItsResult() {
		assertEquals(5, BlacklistedInvoker.invoke("abcde", String::length));
	}

	/** The consumer gets the input. */
	@Test
	void consumerGetsTheInput() {
		List<String> received = new ArrayList<>();

		BlacklistedInvoker.invoke("input", value -> {
			received.add(value);
		});

		assertEquals(List.of("input"), received);
	}

	/** The supplier's result is returned. */
	@Test
	void supplierGivesItsResult() {
		assertEquals("supplied", BlacklistedInvoker.invoke(() -> "supplied"));
	}

	/** The callable's result is returned, and what it throws is passed on. */
	@Test
	void callableGivesItsResultOrItsException() throws Exception {
		Exception failure = new Exception("checked");

		assertEquals("called", BlacklistedInvoker.invokeChecked(() -> "called"));
		assertSame(failure, assertThrows(Exception.class, () -> BlacklistedInvoker.invokeChecked(() -> {
			throw failure;
		})));
	}

	/**
	 * The action's result is returned; on a {@link SecurityException} the
	 * alternative is used instead, while any other exception is passed on.
	 */
	@Test
	void invokeOrElseFallsBackOnlyOnSecurityException() {
		IllegalStateException other = new IllegalStateException("other");

		assertEquals("action", BlacklistedInvoker.invokeOrElse(() -> "action", () -> "alternative"));
		assertEquals("alternative", BlacklistedInvoker.invokeOrElse(() -> {
			throw new SecurityException("denied");
		}, () -> "alternative"));
		assertSame(other, assertThrows(IllegalStateException.class, () -> BlacklistedInvoker.invokeOrElse(() -> {
			throw other;
		}, () -> "alternative")));
	}
}
