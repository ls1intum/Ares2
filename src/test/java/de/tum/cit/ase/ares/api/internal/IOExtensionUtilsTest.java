package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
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

	/** The folder of the policy files these tests read. */
	private static final String FIXTURES = "src/test/resources/de/tum/cit/ase/ares/api/internal/ioManager/"; //$NON-NLS-1$

	/** A test class that uses the manager without a console checker. */
	@WithIOManager(WithIOManager.None.class)
	static class NoneManagerFixture {
	}

	/** A test class that uses the default manager. */
	static class DefaultManagerFixture {
	}

	/** Asks for no manager on the class, and has policies on its methods. */
	@WithIOManager(WithIOManager.None.class)
	private static final class ClassAnnotationMethodPolicy {

		/** Runs under a policy that chooses the IO tester. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy(FIXTURES + "PolicyIOManagerIOTester.yaml")
		private static void test() {
		}

		/** Runs under a policy that sets an output limit but no manager. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy("src/test/resources/de/tum/cit/ase/ares/api/internal/outputMirroring/PolicyOutputMirroringLimitOnly.yaml")
		private static void policyWithoutManager() {
		}
	}

	/** Has a policy choosing no manager on the class, and annotations below it. */
	@Policy(FIXTURES + "PolicyIOManagerNone.yaml")
	private static final class ClassPolicyMethodAnnotation {

		/** Asks for the IO tester on the method. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@WithIOManager(IOTesterManager.class)
		private static void test() {
		}
	}

	/**
	 * Has, on the same method, a policy choosing no manager and an annotation
	 * asking for the IO tester.
	 */
	private static final class SameLevel {

		/** Asks for the IO tester and runs under a policy choosing none. */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		@Policy(FIXTURES + "PolicyIOManagerNone.yaml")
		@WithIOManager(IOTesterManager.class)
		private static void test() {
		}
	}

	/** The default manager gives the console checker and not an unrelated type. */
	@Test
	void defaultManagerProvidesTheTester() {
		IOExtensionUtils utils = new IOExtensionUtils(context(DefaultManagerFixture.class, Optional.of("shown")));

		assertTrue(utils.providesController());
		assertTrue(utils.canProvideControllerFor(IOTester.class));
		assertFalse(utils.canProvideControllerFor(String.class));
	}

	/**
	 * A parameter that accepts any object is left to the resolver that has its
	 * value, such as the one of a parameterised test.
	 */
	@Test
	void aParameterOfTypeObjectIsNotClaimed() {
		IOExtensionUtils utils = new IOExtensionUtils(context(DefaultManagerFixture.class, Optional.of("shown")));

		assertFalse(utils.canProvideControllerFor(Object.class));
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
	 * A policy on the test method beats a {@code @WithIOManager} on its class,
	 * since the nearer setting wins.
	 */
	@Test
	void aMethodPolicyBeatsAClassAnnotation() throws Exception {
		assertTrue(new IOExtensionUtils(contextIn(ClassAnnotationMethodPolicy.class, "test")).providesController()); //$NON-NLS-1$
	}

	/** A {@code @WithIOManager} on the test method beats a policy on its class. */
	@Test
	void aMethodAnnotationBeatsAClassPolicy() throws Exception {
		assertTrue(new IOExtensionUtils(contextIn(ClassPolicyMethodAnnotation.class, "test")).providesController()); //$NON-NLS-1$
	}

	/** At the same level the {@code @WithIOManager} decides. */
	@Test
	void atTheSameLevelTheAnnotationDecides() throws Exception {
		assertTrue(new IOExtensionUtils(contextIn(SameLevel.class, "test")).providesController()); //$NON-NLS-1$
	}

	/**
	 * A nearer policy that names no manager leaves the class's
	 * {@code @WithIOManager} in force.
	 */
	@Test
	void aNearerPolicyWithoutAManagerKeepsTheClassAnnotation() throws Exception {
		assertFalse(new IOExtensionUtils(contextIn(ClassAnnotationMethodPolicy.class, "policyWithoutManager")) //$NON-NLS-1$
				.providesController());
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

	/**
	 * Builds a context for a fixture method declared in the given class.
	 *
	 * @param testClass  the class declaring the fixture
	 * @param methodName the fixture's name
	 * @return the context
	 * @throws NoSuchMethodException if the fixture does not exist
	 */
	private static TestContext contextIn(Class<?> testClass, String methodName) throws NoSuchMethodException {
		Method method = testClass.getDeclaredMethod(methodName);
		TestContext context = mock(TestContext.class);
		when(context.testClass()).thenReturn(Optional.of(testClass));
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.displayName()).thenReturn(Optional.of(methodName));
		return context;
	}
}
