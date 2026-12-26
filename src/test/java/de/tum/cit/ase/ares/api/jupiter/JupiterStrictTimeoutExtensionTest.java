package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.testutilities.MethodContexts;

/**
 * Checks the extension behind a strict time limit: a call within its limit, or
 * without one, gives back its own result, a call with a limit runs on a worker
 * thread the limit can stop, and a failure of the call is passed on unchanged.
 */
class JupiterStrictTimeoutExtensionTest {

	/**
	 * Holds the test methods the contexts point at, only read through reflection.
	 */
	static class Fixtures {
		/** A test without a time limit. */
		void unlimited() {
		}

		/** A test with a generous time limit. */
		@StrictTimeout(value = 30, unit = TimeUnit.SECONDS)
		void limited() {
		}
	}

	/** A call without a time limit gives back its result. */
	@Test
	void callWithoutLimitGivesBackItsResult() throws Throwable {
		assertEquals("result", new JupiterStrictTimeoutExtension().interceptGenericInvocation(() -> "result",
				contextFor("unlimited"), Optional.empty()));
	}

	/** A call that ends within its time limit gives back its result. */
	@Test
	void callWithinItsLimitGivesBackItsResult() throws Throwable {
		assertEquals("result", new JupiterStrictTimeoutExtension().interceptGenericInvocation(() -> "result",
				contextFor("limited"), Optional.empty()));
	}

	/**
	 * A call with a time limit runs on a worker thread of its own, which the limit
	 * can stop, never on the thread that asked for it. The result still comes back.
	 *
	 * @throws Throwable if the call fails
	 */
	@Test
	void callWithALimitRunsOnAWorkerThread() throws Throwable {
		Thread caller = Thread.currentThread();
		AtomicReference<Thread> runner = new AtomicReference<>();

		Object result = new JupiterStrictTimeoutExtension().interceptGenericInvocation(() -> {
			runner.set(Thread.currentThread());
			return "result";
		}, contextFor("limited"), Optional.empty());

		assertEquals("result", result);
		assertNotNull(runner.get());
		assertNotSame(caller, runner.get());
	}

	/** A call without a time limit that fails passes its own failure on. */
	@Test
	void failureOfACallWithoutLimitIsPassedOn() throws NoSuchMethodException {
		IllegalStateException failure = new IllegalStateException("test failed");
		ExtensionContext context = contextFor("unlimited");

		IllegalStateException reported = assertThrows(IllegalStateException.class,
				() -> new JupiterStrictTimeoutExtension().interceptGenericInvocation(() -> {
					throw failure;
				}, context, Optional.empty()));

		assertSame(failure, reported);
	}

	/**
	 * Builds a context for a fixture method without an outer context.
	 *
	 * @param methodName the name of the fixture method
	 * @return the context
	 * @throws NoSuchMethodException if there is no such method
	 */
	private static ExtensionContext contextFor(String methodName) throws NoSuchMethodException {
		return MethodContexts.contextFor(Fixtures.class, methodName);
	}
}
