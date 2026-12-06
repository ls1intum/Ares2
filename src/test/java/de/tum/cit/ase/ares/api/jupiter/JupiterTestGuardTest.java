package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.MethodContexts;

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
		assertEquals(
				Messages.localized("test_guard.hidden_test_before_deadline_message",
						TestGuardUtils.deadlineInMessages(TestGuardUtils.parseDeadline("2999-01-01 00:00 UTC"))),
				refusal.getMessage());
	}

	/**
	 * A deadline with seconds or a fraction keeps them in the message, so it never
	 * names an earlier time than the guard checks; a whole minute is shown as
	 * before.
	 */
	@Test
	void theDeadlineInAMessageKeepsItsPrecision() {
		assertEquals("2099-01-01 12:00:45.5 UTC", TestGuardUtils.deadlineInMessages(
				java.time.ZonedDateTime.of(2099, 1, 1, 12, 0, 45, 500_000_000, java.time.ZoneId.of("UTC"))));
		assertEquals("2099-01-01 12:00:45 UTC", TestGuardUtils
				.deadlineInMessages(java.time.ZonedDateTime.of(2099, 1, 1, 12, 0, 45, 0, java.time.ZoneId.of("UTC"))));
		assertEquals("2099-01-01 12:00 UTC", TestGuardUtils
				.deadlineInMessages(java.time.ZonedDateTime.of(2099, 1, 1, 12, 0, 0, 0, java.time.ZoneId.of("UTC"))));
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
		return MethodContexts.contextFor(Fixtures.class, methodName);
	}

	/**
	 * Building a test instance runs the constructor call and gives back the
	 * instance it built.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void testClassConstructorGivesBackTheBuiltInstance() throws Throwable {
		Object instance = new Object();

		assertSame(instance, new JupiterTestGuard().interceptTestClassConstructor(() -> instance,
				mock(ReflectiveInvocationContext.class), contextFor("visible")));
	}
}
