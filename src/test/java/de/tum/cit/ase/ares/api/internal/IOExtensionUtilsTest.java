package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.io.IOTesterManager;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks how the console manager of a test is chosen and how a test that asks
 * for a console checker its manager cannot give is named in the refusal.
 */
class IOExtensionUtilsTest {

	/** A test class that uses the manager without a console checker. */
	@WithIOManager(WithIOManager.None.class)
	static class NoneManagerFixture {
	}

	/** A test class that uses the default manager. */
	static class DefaultManagerFixture {
	}

	/** The default manager gives the console checker and not an unrelated type. */
	@Test
	void defaultManagerProvidesTheTester() {
		IOExtensionUtils utils = new IOExtensionUtils(context(DefaultManagerFixture.class, Optional.of("shown")));

		assertTrue(utils.providesController());
		assertTrue(utils.canProvideControllerFor(IOTester.class));
		assertFalse(utils.canProvideControllerFor(String.class));
	}

	/** A manager without a checker gives none. */
	@Test
	void managerWithoutControllerGivesNone() {
		IOExtensionUtils utils = new IOExtensionUtils(context(NoneManagerFixture.class, Optional.of("shown")));

		assertFalse(utils.providesController());
		assertFalse(utils.canProvideControllerFor(IOTester.class));
		assertNull(utils.getControllerInstance());
	}

	/**
	 * A test known by its class but not its method is named by its display name in
	 * the refusal.
	 */
	@Test
	void refusalWithoutTestMethodNamesTheDisplayName() {
		TestContext context = context(DefaultManagerFixture.class, Optional.of("shown name"));
		IOExtensionUtils utils = new IOExtensionUtils(context);

		String expected = AdviceActionWording.inLocale(Locale.ENGLISH,
				() -> Messages.localized("io_tester.parameter_not_provided", "shown name", "java.lang.String",
						IOTesterManager.class.getCanonicalName(), IOTester.class.getCanonicalName(),
						IOTesterManager.class.getCanonicalName()));

		assertEquals(expected, refusalOf(utils, context));
	}

	/**
	 * A test without method and display name is named by a question mark, and a
	 * manager without checker is said to have none.
	 */
	@Test
	void refusalWithoutAnyNameUsesAQuestionMark() {
		TestContext context = context(NoneManagerFixture.class, Optional.empty());
		IOExtensionUtils utils = new IOExtensionUtils(context);

		String expected = AdviceActionWording.inLocale(Locale.ENGLISH,
				() -> Messages.localized("io_tester.parameter_not_provided", "?", "java.lang.String",
						WithIOManager.None.class.getCanonicalName(), Messages.localized("io_tester.no_controller"),
						IOTesterManager.class.getCanonicalName()));

		assertEquals(expected, refusalOf(utils, context));
	}

	/**
	 * Asks for a text parameter, which no manager gives, and returns the message of
	 * the refusal in English.
	 *
	 * @param utils   the console manager of the test
	 * @param context the context of the test
	 * @return the message of the refusal
	 */
	private static String refusalOf(IOExtensionUtils utils, TestContext context) {
		return AdviceActionWording.inLocale(Locale.ENGLISH,
				() -> assertThrows(SecurityException.class, () -> utils.resolveControllerFor(String.class, context))
						.getMessage());
	}

	/**
	 * Builds a context that knows the test class and display name but no test
	 * method.
	 *
	 * @param testClass   the test class
	 * @param displayName the display name, if any
	 * @return the context
	 */
	private static TestContext context(Class<?> testClass, Optional<String> displayName) {
		TestContext context = mock(TestContext.class);
		when(context.testClass()).thenReturn(Optional.of(testClass));
		when(context.testMethod()).thenReturn(Optional.empty());
		when(context.displayName()).thenReturn(displayName);
		return context;
	}
}
