package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle.LanguageChanger;

/**
 * Student code can change the language before a test starts: when JUnit builds
 * the test instance, or when a factory makes its next dynamic test. The change
 * must still end with that test.
 */
class LanguageBeforeTheTestTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** How many instances the running fixture has built. */
	private static int instances;

	/**
	 * Builds an instance's field as student code does whose class changes the
	 * language when it is first used.
	 *
	 * @return the number of the instance, from one on
	 */
	private static int changesTheLanguageOnce() {
		instances++;
		if (instances == 1) {
			LanguageChanger.chooseItalian();
		}
		return instances;
	}

	/**
	 * Checks the three default locales.
	 *
	 * @param expected what each of them must be
	 */
	private static void assertLanguage(Locale expected) {
		assertEquals(List.of(expected, expected, expected), List.of(Locale.getDefault(),
				Locale.getDefault(Locale.Category.DISPLAY), Locale.getDefault(Locale.Category.FORMAT)));
	}

	/**
	 * Only the test whose instance changed the language runs in it. All later ones,
	 * and what follows the class, have the former language. A language the
	 * instructor sets for a test is kept for that test.
	 *
	 * @param fixture    the simple name of the fixture
	 * @param successful how many of its tests pass
	 * @param failed     how many of its tests fail
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@ParameterizedTest
	@CsvSource({ "ArchunitAspectJ,2,0", "ArchunitInstrumentation,2,0", "WalaAspectJ,2,0", "WalaInstrumentation,2,0",
			"AnnotatedMethods,2,0", "Outer,2,0", "Repeated,3,0", "ParameterisedClass,2,0", "SharedInstance,2,0",
			"FailingConstructor,1,1", "Dynamic,4,0", "FactorySetsTheLanguage,2,0", "SetBeforeTheFactory,2,0",
			"ConstructorSetsTheLanguage,2,0" })
	void aChangeBeforeTheTestEndsWithIt(String fixture, int successful, int failed) throws ClassNotFoundException {
		Locale general = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		instances = 0;
		try {
			Locale.setDefault(Locale.UK);
			Events tests = EngineTestKit.engine("junit-jupiter")
					.selectors(selectClass(Class.forName(LanguageBeforeTheTestTest.class.getName() + "$" + fixture)))
					.execute().testEvents();
			List<String> failures = tests.failed().stream().map(event -> event.getTestDescriptor().getDisplayName()
					+ ": " + event.getRequiredPayload(TestExecutionResult.class).getThrowable().orElse(null)).toList();
			assertEquals(failed, failures.size(), failures.toString());
			assertEquals(successful, tests.succeeded().count());
			assertLanguage(Locale.UK);
		} finally {
			Locale.setDefault(general);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}

	/** Its first instance changes the language. */
	@Public
	@UseLocale("de")
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	abstract static class TwoTests {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** Runs in the language its own instance chose. */
		@Test
		@Order(1)
		void keepsItsOwnLanguage() {
			assertEquals(1, instance);
			assertLanguage(Locale.ITALY);
		}

		/** Starts in the language of the class. */
		@Test
		@Order(2)
		void startsInTheLanguageOfTheClass() {
			assertEquals(2, instance);
			assertLanguage(Locale.GERMAN);
		}
	}

	/** The instance case under ArchUnit and AspectJ. */
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ArchunitAspectJ extends TwoTests {
	}

	/** The instance case under ArchUnit and instrumentation. */
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class ArchunitInstrumentation extends TwoTests {
	}

	/** The instance case under WALA and AspectJ. */
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class WalaAspectJ extends TwoTests {
	}

	/** The instance case under WALA and instrumentation. */
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class WalaInstrumentation extends TwoTests {
	}

	/** Only its methods have an Ares annotation. */
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class AnnotatedMethods {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** Runs in the language its own instance chose. */
		@PublicTest
		@Order(1)
		void keepsItsOwnLanguage() {
			assertEquals(1, instance);
			assertLanguage(Locale.ITALY);
		}

		/** Starts in the language from before the class. */
		@PublicTest
		@Order(2)
		void startsInTheFormerLanguage() {
			assertEquals(2, instance);
			assertLanguage(Locale.UK);
		}
	}

	/** The instance around the nested one changes the language. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class Outer {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** Its tests need an instance of both classes. */
		@Nested
		@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
		class Inner {

			/** Runs in the language its own instance chose. */
			@Test
			@Order(1)
			void keepsItsOwnLanguage() {
				assertEquals(1, instance);
				assertLanguage(Locale.ITALY);
			}

			/** Starts in the language of the outer class. */
			@Test
			@Order(2)
			void startsInTheLanguageOfTheClass() {
				assertLanguage(Locale.GERMAN);
			}
		}
	}

	/** Each repetition has an instance of its own. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class Repeated {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** Only the first repetition runs in another language. */
		@RepeatedTest(3)
		void test() {
			assertLanguage(instance == 1 ? Locale.ITALY : Locale.GERMAN);
		}
	}

	/** Each invocation of the class builds an instance. */
	@Public
	@UseLocale("de")
	@ParameterizedClass
	@ValueSource(ints = { 1, 2 })
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ParameterisedClass {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** The argument of the class. */
		@Parameter
		int argument;

		/** Only the first invocation runs in another language. */
		@Test
		void test() {
			assertEquals(argument, instance);
			assertLanguage(instance == 1 ? Locale.ITALY : Locale.GERMAN);
		}
	}

	/**
	 * JUnit builds its one instance before it applies the language of the class.
	 */
	@Public
	@UseLocale("de")
	@TestInstance(TestInstance.Lifecycle.PER_CLASS)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class SharedInstance {

		/** Holds student code. */
		private final int instance = changesTheLanguageOnce();

		/** Runs in the language of the class. */
		@Test
		void first() {
			assertEquals(1, instance);
			assertLanguage(Locale.GERMAN);
		}

		/** Runs in the language of the class. */
		@Test
		void second() {
			assertEquals(1, instance);
			assertLanguage(Locale.GERMAN);
		}
	}

	/** Its first instance changes the language and cannot be built. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class FailingConstructor {

		/** Fails for the first instance. */
		FailingConstructor() {
			if (changesTheLanguageOnce() == 1) {
				throw new IllegalStateException("no first instance");
			}
		}

		/** Starts in the language of the class, unless it has no instance. */
		@RepeatedTest(2)
		void test() {
			assertLanguage(Locale.GERMAN);
		}
	}

	/** Its factory makes each test only when JUnit asks for it. */
	@Public
	@UseLocale("de")
	@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class Dynamic {

		/**
		 * Making the second test changes the language.
		 *
		 * @return three tests
		 */
		@TestFactory
		@Order(1)
		Stream<DynamicTest> eachStartsInTheLanguageOfTheFactory() {
			return Stream.of(1, 2, 3).map(number -> {
				if (number == 2) {
					LanguageChanger.chooseItalian();
				}
				return DynamicTest.dynamicTest("test " + number, () -> assertLanguage(Locale.GERMAN));
			});
		}

		/** Starts in the language of the class. */
		@Test
		@Order(2)
		void startsInTheLanguageOfTheClass() {
			assertLanguage(Locale.GERMAN);
		}
	}

	/** The instructor's factory sets a language itself. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class FactorySetsTheLanguage {

		/**
		 * Sets the language of its tests.
		 *
		 * @return two tests, of which the first changes the language
		 */
		@TestFactory
		Stream<DynamicTest> bothStartInTheLanguageTheFactorySet() {
			Locale.setDefault(Locale.FRANCE);
			return Stream.of(1, 2).map(number -> DynamicTest.dynamicTest("test " + number, () -> {
				assertLanguage(Locale.FRANCE);
				LanguageChanger.chooseItalian();
			}));
		}
	}

	/** The instructor sets a language before the factory runs. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class SetBeforeTheFactory {

		/** Sets the language of the test. */
		@BeforeEach
		void chooseFrench() {
			Locale.setDefault(Locale.FRANCE);
		}

		/**
		 * Runs in that language, as its tests do.
		 *
		 * @return two tests
		 */
		@TestFactory
		Stream<DynamicTest> allStartInThatLanguage() {
			assertLanguage(Locale.FRANCE);
			return Stream.of(1, 2)
					.map(number -> DynamicTest.dynamicTest("test " + number, () -> assertLanguage(Locale.FRANCE)));
		}
	}

	/** The instructor's constructor sets a language. */
	@Public
	@UseLocale("de")
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class ConstructorSetsTheLanguage {

		/** Sets the language of the test. */
		ConstructorSetsTheLanguage() {
			Locale.setDefault(Locale.FRANCE);
		}

		/**
		 * Runs in that language each time.
		 *
		 * @param argument the argument
		 */
		@ParameterizedTest
		@ValueSource(ints = { 1, 2 })
		void test(int argument) {
			assertLanguage(Locale.FRANCE);
		}
	}
}
