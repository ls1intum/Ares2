package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks the guard around a test method call: a hidden test does not run before
 * its deadline, and a public test runs and gives back its result.
 */
class JupiterTestGuardTest {

	/**
	 * Holds the test methods the contexts point at, only read through reflection.
	 */
	static class Fixtures {
		/** A hidden test whose deadline lies far in the future. */
		@HiddenTest
		@Deadline("2999-01-01 00:00 UTC")
		void hiddenBeforeDeadline() {
		}

		/** A public test without deadline. */
		@PublicTest
		void visible() {
		}
	}

	/** A hidden test before its deadline is refused and does not run. */
	@Test
	void hiddenTestBeforeItsDeadlineDoesNotRun() throws NoSuchMethodException {
		AtomicBoolean ran = new AtomicBoolean();

		SecurityException refusal = assertThrows(SecurityException.class,
				() -> new JupiterTestGuard().interceptGenericInvocation(() -> {
					ran.set(true);
					return null;
				}, contextFor("hiddenBeforeDeadline"), Optional.empty()));

		assertFalse(ran.get());
		assertEquals(Messages.localized("test_guard.hidden_test_before_deadline_message"), refusal.getMessage());
	}

	/** A public test runs and gives back its result. */
	@Test
	void publicTestRunsAndGivesItsResult() throws Throwable {
		assertEquals("result", new JupiterTestGuard().interceptGenericInvocation(() -> "result", contextFor("visible"),
				Optional.empty()));
	}

	/**
	 * Builds a context for a fixture method without an outer context.
	 *
	 * @param methodName the name of the fixture method
	 * @return the context
	 * @throws NoSuchMethodException if there is no such method
	 */
	private static ExtensionContext contextFor(String methodName) throws NoSuchMethodException {
		Method method = Fixtures.class.getDeclaredMethod(methodName);
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getTestMethod()).thenReturn(Optional.of(method));
		when(context.getTestClass()).thenReturn(Optional.of(Fixtures.class));
		when(context.getParent()).thenReturn(Optional.empty());
		when(context.getDisplayName()).thenReturn(methodName);
		return context;
	}
}
