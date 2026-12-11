package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.testutilities.ConsoleStreams;

/**
 * Checks the default console manager, which installs a console checker for each
 * test with the limits of the test, and the context it reads them from.
 */
class IOTesterManagerTest {

	/** A test class that turns mirroring off and allows five characters. */
	@MirrorOutput(value = MirrorOutputPolicy.DISABLED, maxCharCount = 5)
	static class FiveCharactersFixture {
	}

	/** A test class that asks for mirroring with the default limit. */
	@MirrorOutput
	static class MirroredFixture {
	}

	/** A test class without any output setting. */
	static class PlainFixture {
	}

	/**
	 * Builds a context that knows only the test class.
	 *
	 * @param testClass the test class
	 * @return the context
	 */
	private static TestContext contextOf(Class<?> testClass) {
		TestContext context = mock(TestContext.class);
		when(context.testClass()).thenReturn(Optional.of(testClass));
		when(context.testMethod()).thenReturn(Optional.empty());
		return context;
	}

	/**
	 * The context reads mirroring and the limit from the annotation of the test
	 * class, and falls back to no mirroring and the default limit.
	 */
	@Test
	void theContextReadsTheOutputSettingsOfTheTest() {
		TestContext fiveContext = contextOf(FiveCharactersFixture.class);
		AresIOContext five = AresIOContext.from(fiveContext);
		AresIOContext mirrored = AresIOContext.from(contextOf(MirroredFixture.class));
		AresIOContext plain = AresIOContext.from(contextOf(PlainFixture.class));

		assertSame(fiveContext, five.testContext());
		assertFalse(five.mirrorOutput());
		assertEquals(5L, five.maxStdOut());
		assertTrue(mirrored.mirrorOutput());
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, mirrored.maxStdOut());
		assertFalse(plain.mirrorOutput());
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, plain.maxStdOut());
	}

	/**
	 * Before a test the manager installs a checker with exactly the limit of the
	 * test and hands it out, and after the test it takes it away again.
	 */
	@Test
	void theManagerInstallsACheckerForTheDurationOfATest() {
		IOTesterManager manager = new IOTesterManager();
		AresIOContext context = AresIOContext.from(contextOf(FiveCharactersFixture.class));
		try (ConsoleStreams ignored = ConsoleStreams.remember()) {
			assertEquals(IOTester.class, manager.getControllerClass());
			assertNull(manager.getControllerInstance(context));

			manager.beforeTestExecution(context);

			assertTrue(IOTester.isInstalled());
			IOTester tester = manager.getControllerInstance(context);
			System.out.print("abcde");
			System.out.flush();
			assertEquals("abcde", tester.out().getOutputAsString());
			SecurityException refused = assertThrows(SecurityException.class, () -> System.out.write('f'));
			assertEquals(localized("output_tester.output_maxExceeded", 6L), refused.getMessage());

			manager.afterTestExecution(context);

			assertFalse(IOTester.isInstalled());
			assertNull(manager.getControllerInstance(context));
			assertTrue(PermanentConsoleStreams.isPermanent(System.out));
			System.out.flush();
			assertEquals("abcde", tester.out().getOutputAsString());
		}
	}
}
