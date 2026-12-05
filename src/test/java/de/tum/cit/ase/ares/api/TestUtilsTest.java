package de.tum.cit.ase.ares.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.internal.PrivilegedException;

/**
 * Checks the helpers a test writer calls from a test: running an action as it
 * is, wrapping what an action throws so it counts as thrown by the test, and
 * finding the outermost thread group.
 */
class TestUtilsTest {

	/** Each way of running an action runs it once and gives back its result. */
	@Test
	void everyWayOfRunningAnActionRunsItAndGivesItsResult() throws Exception {
		AtomicInteger runs = new AtomicInteger();
		Runnable runnable = runs::incrementAndGet;
		AtomicInteger applications = new AtomicInteger();
		Function<String, Integer> length = text -> {
			applications.incrementAndGet();
			return text.length();
		};
		List<String> accepted = new ArrayList<>();
		Consumer<String> consumer = accepted::add;
		AtomicInteger supplies = new AtomicInteger();
		Supplier<String> supplier = () -> "supplied" + supplies.incrementAndGet();
		AtomicInteger calls = new AtomicInteger();
		Callable<String> callable = () -> "called" + calls.incrementAndGet();

		TestUtils.invokeBlacklisted(runnable);

		assertEquals(1, runs.get());
		assertEquals(4, TestUtils.invokeBlacklisted("four", length));
		assertEquals(1, applications.get());
		TestUtils.invokeBlacklisted("given", consumer);
		assertEquals(List.of("given"), accepted);
		assertEquals("supplied1", TestUtils.invokeBlacklisted(supplier));
		assertEquals(1, supplies.get());
		assertEquals("called1", TestUtils.invokeCheckedBlacklisted(callable));
		assertEquals(1, calls.get());
	}

	/** A checked exception of an action is passed on unchanged. */
	@Test
	void aCheckedExceptionIsPassedOnUnchanged() {
		IOException failure = new IOException("failed");
		Callable<String> failing = () -> {
			throw failure;
		};

		assertSame(failure, assertThrows(IOException.class, () -> TestUtils.invokeCheckedBlacklisted(failing)));
	}

	/**
	 * Whatever an action throws, errors included, comes back wrapped, with the
	 * original kept inside.
	 */
	@Test
	void whatAnActionThrowsComesBackWrapped() {
		IllegalStateException problem = new IllegalStateException("problem");
		AssertionError error = new AssertionError("error");
		IOException checked = new IOException("checked");
		Runnable throwingProblem = () -> {
			throw problem;
		};
		Runnable throwingError = () -> {
			throw error;
		};
		Callable<String> throwingChecked = () -> {
			throw checked;
		};

		assertSame(problem, wrappedBy(() -> TestUtils.privilegedThrow(throwingProblem)));
		assertSame(error, wrappedBy(() -> TestUtils.privilegedThrow(throwingError)));
		assertSame(checked, wrappedBy(() -> TestUtils.privilegedThrow(throwingChecked)));
	}

	/** An action that throws nothing runs, and its result is given back. */
	@Test
	void anActionThatThrowsNothingRunsNormally() throws Exception {
		AtomicBoolean ran = new AtomicBoolean();
		Runnable runnable = () -> ran.set(true);
		Callable<String> callable = () -> "result";

		TestUtils.privilegedThrow(runnable);

		assertTrue(ran.get());
		assertEquals("result", TestUtils.privilegedThrow(callable));
	}

	/** A failure raised this way is a wrapped assertion error with the message. */
	@Test
	void aFailureIsAWrappedAssertionError() {
		Throwable inner = wrappedBy(() -> TestUtils.privilegedFail("message"));

		assertInstanceOf(AssertionError.class, inner);
		assertEquals("message", inner.getMessage());
	}

	/**
	 * The outermost thread group has no parent and contains the group of the
	 * running thread.
	 */
	@Test
	void theRootThreadGroupIsTheOutermostOne() {
		ThreadGroup root = TestUtils.getRootThreadGroup();

		assertNotNull(root);
		assertNull(root.getParent());
		assertTrue(root.parentOf(Thread.currentThread().getThreadGroup()));
	}

	/**
	 * Runs a step that must throw the wrapper and returns what it wraps.
	 *
	 * @param step the step
	 * @return the wrapped throwable
	 */
	private static Throwable wrappedBy(Executable step) {
		return assertThrows(PrivilegedException.class, step).getPriviledgedThrowable();
	}
}
