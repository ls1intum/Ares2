package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun.NoisyIOManager;

/**
 * Tests how JUnit runs a class that carries the mark a build plugin adds: when
 * Ares starts, that each part of it runs once, and what it leaves alone. The
 * fixtures carry the mark by hand.
 */
class AresInjectedMarkTest {

	/** A policy file that does not exist, so nothing Ares guards may run. */
	private static final String MISSING_POLICY = "does/not/exist/Policy.yaml";

	/** What the fixtures and their extensions noted, in order. */
	private static final List<String> NOTED = new CopyOnWriteArrayList<>();

	/** A folder of the test's own. */
	@TempDir
	Path temporaryFolder;

	/** Notes how many I/O managers Ares had built before this extension ran. */
	static class OrderRecorder implements BeforeEachCallback {
		/**
		 * Notes the number.
		 *
		 * @param context the context of the test
		 */
		@Override
		public void beforeEach(ExtensionContext context) {
			NOTED.add("managers before: " + NoisyIOManager.BUILT.get());
		}
	}

	/** Gives the text {@code other} for every parameter of type Object. */
	static class ObjectResolver implements ParameterResolver {
		/**
		 * Claims the type Object only.
		 *
		 * @param parameterContext the parameter
		 * @param extensionContext the context of the test
		 * @return whether it is an Object
		 */
		@Override
		public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
			return parameterContext.getParameter().getType() == Object.class;
		}

		/**
		 * Gives the text.
		 *
		 * @param parameterContext the parameter
		 * @param extensionContext the context of the test
		 * @return the text
		 */
		@Override
		public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
			return "other";
		}
	}

	/** A marked class with an extension of its own. */
	@ExtendWith(OrderRecorder.class)
	@WithIOManager(NoisyIOManager.class)
	@Policy(activated = false)
	static class OwnExtensionFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A base class without the mark, as one from a JAR, with an extension. */
	@ExtendWith(OrderRecorder.class)
	static class UnmarkedBase {
	}

	/** A marked class that inherits an extension from an unmarked class. */
	@WithIOManager(NoisyIOManager.class)
	@Policy(activated = false)
	static class InheritedExtensionFixture extends UnmarkedBase implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A marked class with a hidden test, which registers Ares itself too. */
	@WithIOManager(NoisyIOManager.class)
	@Policy(activated = false)
	static class HiddenFixture implements AresInjectedTest {
		/** A hidden test past its deadline. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		void hidden() {
		}
	}

	/** A marked class with one plain test and an I/O manager. */
	@WithIOManager(NoisyIOManager.class)
	@Policy(activated = false)
	static class OnlyMarkedFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A marked class that asks for the console part of Ares itself. */
	@ExtendWith(JupiterIOExtension.class)
	@WithIOManager(NoisyIOManager.class)
	@Policy(activated = false)
	static class AskingFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** One test of every Jupiter kind, none carrying an Ares test annotation. */
	@Policy(MISSING_POLICY)
	static class EveryKindFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void plain() {
			NOTED.add("plain");
		}

		/**
		 * A parameterised test.
		 *
		 * @param value the argument
		 */
		@ParameterizedTest
		@ValueSource(ints = 1)
		void parameterised(int value) {
			NOTED.add("parameterised");
		}

		/** A repeated test. */
		@RepeatedTest(1)
		void repeated() {
			NOTED.add("repeated");
		}

		/**
		 * A test factory.
		 *
		 * @return one dynamic test
		 */
		@TestFactory
		Stream<DynamicTest> factory() {
			return Stream.of(DynamicTest.dynamicTest("dynamic", () -> NOTED.add("dynamic")));
		}

		/** A nested class. */
		@Nested
		class Inner {
			/** A plain test in the nested class. */
			@Test
			void nested() {
				NOTED.add("nested");
			}
		}
	}

	/** A class with an Ares annotation around a static nested class. */
	@Public
	static class AnnotatedOuterFixture {
		/** A static nested class, to which JUnit does not apply the annotation. */
		@Policy(MISSING_POLICY)
		static class StaticInner implements AresInjectedTest {
			/** A plain test. */
			@Test
			void test() {
				NOTED.add("static nested");
			}
		}
	}

	/** A marked class whose parameters come from other resolvers and Ares. */
	@ExtendWith(ObjectResolver.class)
	@Policy(activated = false)
	static class ParameterFixture implements AresInjectedTest {
		/**
		 * Creates the test with JUnit's test information.
		 *
		 * @param info the test information
		 */
		ParameterFixture(TestInfo info) {
			assertNotNull(info.getDisplayName());
		}

		/**
		 * A test with a parameter another resolver gives and one Ares gives.
		 *
		 * @param other  the other resolver's value
		 * @param tester the console tester
		 */
		@Test
		void test(Object other, IOTester tester) {
			assertEquals("other", other);
			assertNotNull(tester);
		}
	}

	/** A marked class that keeps the console from before each test. */
	@Policy(activated = false)
	static class EarlyConsoleFixture implements AresInjectedTest {
		/** The console when the test object was built. */
		private final PrintStream kept = System.out;

		/**
		 * Checks that the console tester sees what the kept console prints.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			kept.println("kept line");
			assertEquals(List.of("kept line"), tester.out().getLinesAsString());
		}
	}

	/** A marked class whose method after each test runs past its time limit. */
	@StrictTimeout(1)
	@Policy(activated = false)
	static class SlowAfterEachFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}

		/**
		 * Sleeps past the limit.
		 *
		 * @throws InterruptedException if interrupted
		 */
		@AfterEach
		void tidyUp() throws InterruptedException {
			Thread.sleep(3000);
		}
	}

	/** A marked class whose method after all tests runs past its time limit. */
	@StrictTimeout(1)
	@Policy(activated = false)
	static class SlowAfterAllFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}

		/**
		 * Sleeps past the limit.
		 *
		 * @throws InterruptedException if interrupted
		 */
		@AfterAll
		static void tidyUpAll() throws InterruptedException {
			Thread.sleep(3000);
		}
	}

	/** An Ares extension in a static field whose type does not show it. */
	@Policy(activated = false)
	static class HiddenStaticFieldFixture implements AresInjectedTest {
		/** The doubled extension. */
		@RegisterExtension
		static Extension io = new JupiterIOExtension();

		/** A plain test. */
		@Test
		void test() {
			NOTED.add("ran");
		}
	}

	/** An Ares extension in an instance field whose type does not show it. */
	@Policy(activated = false)
	static class HiddenInstanceFieldFixture implements AresInjectedTest {
		/** The doubled extension. */
		@RegisterExtension
		Extension io = new JupiterIOExtension();

		/** A plain test. */
		@Test
		void test() {
			NOTED.add("ran");
		}
	}

	/** A marked class whose static field holds the console checker. */
	@Policy(activated = false)
	static class StaticConsoleFixture implements AresInjectedTest {
		/** The console checker. */
		@RegisterExtension
		static Extension io = new JupiterIOExtension();

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class whose instance field holds the console checker. */
	@Policy(activated = false)
	static class InstanceConsoleFixture implements AresInjectedTest {
		/** The console checker. */
		@RegisterExtension
		JupiterIOExtension io = new JupiterIOExtension();

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class that replaces its static checker before all tests. */
	@Policy(activated = false)
	static class StaticConsoleReplacedFixture implements AresInjectedTest {
		/** The console checker, replaced below. */
		@RegisterExtension
		static JupiterIOExtension io = new JupiterIOExtension();

		/** Puts another checker into the field, which JUnit never sees. */
		@BeforeAll
		static void replace() {
			io = new JupiterIOExtension();
		}

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class that replaces its instance's checker before each test. */
	@Policy(activated = false)
	static class InstanceConsoleReplacedFixture implements AresInjectedTest {
		/** The console checker, replaced below. */
		@RegisterExtension
		JupiterIOExtension io = new JupiterIOExtension();

		/** Puts another checker into the field, which JUnit never sees. */
		@BeforeEach
		void replace() {
			io = new JupiterIOExtension();
		}

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class with one object for all tests, whose checker it replaces. */
	@Policy(activated = false)
	@TestInstance(TestInstance.Lifecycle.PER_CLASS)
	static class SharedInstanceConsoleReplacedFixture implements AresInjectedTest {
		/** The console checker, replaced below. */
		@RegisterExtension
		JupiterIOExtension io = new JupiterIOExtension();

		/** Puts another checker into the field, which JUnit never sees. */
		@BeforeAll
		void replace() {
			io = new JupiterIOExtension();
		}

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A class without the mark whose field holds the console checker. */
	@Policy(activated = false)
	static class UnmarkedConsoleFixture {
		/** The console checker. */
		@RegisterExtension
		JupiterIOExtension io = new JupiterIOExtension();

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class with a field that names the console checker. */
	@Policy(activated = false)
	static class NamedOnAFieldFixture implements AresInjectedTest {
		/** Names the checker. */
		@ExtendWith(JupiterIOExtension.class)
		Object io;

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class whose test names the checker on its parameter. */
	@Policy(activated = false)
	static class NamedOnTheTestParameterFixture implements AresInjectedTest {

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(@ExtendWith(JupiterIOExtension.class) IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class whose set-up names the checker on its parameter. */
	@Policy(activated = false)
	static class NamedOnASetUpParameterFixture implements AresInjectedTest {
		/**
		 * Needs the checker before the test.
		 *
		 * @param tester the console tester
		 */
		@BeforeEach
		void setUp(@ExtendWith(JupiterIOExtension.class) IOTester tester) {
			assertNotNull(tester);
		}

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A marked class around one that names the checker nowhere itself. */
	static class NamedAroundFixture {
		/** Names the checker for the class inside too. */
		@ExtendWith(JupiterIOExtension.class)
		static Object io;

		/** The class inside. */
		@Nested
		@Policy(activated = false)
		class Inner implements AresInjectedTest {
			/**
			 * A test that needs the checker.
			 *
			 * @param tester the console tester
			 */
			@Test
			void test(IOTester tester) {
				assertNotNull(tester);
			}
		}
	}

	/** A class whose static field holds the checker for the class inside too. */
	static class HeldAroundFixture {
		/** The console checker. */
		@RegisterExtension
		static JupiterIOExtension io = new JupiterIOExtension();

		/** The class inside. */
		@Nested
		@Policy(activated = false)
		class Inner implements AresInjectedTest {
			/**
			 * A test that needs the checker.
			 *
			 * @param tester the console tester
			 */
			@Test
			void test(IOTester tester) {
				assertNotNull(tester);
			}
		}
	}

	/** A marked class whose constructor names the checker on its parameter. */
	@Policy(activated = false)
	static class NamedOnAConstructorParameterFixture implements AresInjectedTest {
		/**
		 * Only registers the checker.
		 *
		 * @param info facts about the test
		 */
		NamedOnAConstructorParameterFixture(@ExtendWith(JupiterIOExtension.class) TestInfo info) {
			assertNotNull(info);
		}

		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A console checker of the exercise's own, built on the one of Ares. */
	static class OwnConsole extends JupiterIOExtension {
	}

	/** A marked class that names its own console checker. */
	@ExtendWith(OwnConsole.class)
	@Policy(activated = false)
	static class OwnConsoleFixture implements AresInjectedTest {
		/**
		 * A test that needs the checker.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertNotNull(tester);
		}
	}

	/** A marked class with a nested test for others to inherit. */
	static class HoldsANestedTestFixture implements AresInjectedTest {
		/** The nested class. */
		@Nested
		@Policy(activated = false)
		class Inner implements AresInjectedTest {
			/**
			 * A test that needs the checker.
			 *
			 * @param tester the console tester
			 */
			@Test
			void test(IOTester tester) {
				assertNotNull(tester);
			}
		}
	}

	/** A class that inherits a nested test and holds the checker for it. */
	static class HeldForAnInheritedTestFixture extends HoldsANestedTestFixture {
		/** The console checker. */
		@RegisterExtension
		static JupiterIOExtension io = new JupiterIOExtension();
	}

	/** A class that inherits a nested test and names the checker for it. */
	@ExtendWith(JupiterIOExtension.class)
	static class NamedForAnInheritedTestFixture extends HoldsANestedTestFixture {
	}

	/** A marked class whose hidden test factory fails while JUnit reads it. */
	@Policy(activated = false)
	static class FailingFactoryFixture implements AresInjectedTest {
		/**
		 * Fails when JUnit reads the stream.
		 *
		 * @return the tests
		 */
		@Hidden
		@Deadline("2200-01-01 16:00")
		@TestFactory
		Stream<DynamicTest> tests() {
			return Stream.of(1).map(number -> {
				throw new IllegalStateException("factory failed");
			});
		}
	}

	/** Forgets what an earlier test noted. */
	@BeforeEach
	void clear() {
		NOTED.clear();
		NoisyIOManager.BUILT.set(0);
	}

	/**
	 * Runs a fixture as a build plugin with Ares switched on does.
	 *
	 * @param fixture the fixture
	 * @return the results
	 */
	private EngineExecutionResults run(Class<?> fixture) {
		return AutoInjectionRun.run(AutoInjectionRun.activeParameters(temporaryFolder.toString()),
				selectClass(fixture));
	}

	/**
	 * Runs a fixture as a build plugin with Ares switched off does.
	 *
	 * @param fixture the fixture
	 * @return the results
	 */
	private EngineExecutionResults runSwitchedOff(Class<?> fixture) {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(temporaryFolder.toString());
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		return AutoInjectionRun.run(parameters, selectClass(fixture));
	}

	/**
	 * Asserts that the fixture's only test ran and passed.
	 *
	 * @param results the results
	 */
	private static void assertPassed(EngineExecutionResults results) {
		results.testEvents().assertStatistics(statistics -> statistics.started(1).succeeded(1));
		results.containerEvents().assertStatistics(statistics -> statistics.failed(0));
	}

	/**
	 * The messages of everything that failed.
	 *
	 * @param results the results
	 * @return the messages
	 */
	private static List<String> failures(EngineExecutionResults results) {
		return results.allEvents().failed().stream()
				.map(failed -> failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow())
				.map(Throwable::getMessage).toList();
	}

	/** Ares starts before an extension the test class names itself. */
	@Test
	void aresStartsBeforeTheClassesOwnExtensions() {
		assertPassed(run(OwnExtensionFixture.class));
		assertEquals(List.of("managers before: 1"), NOTED);
	}

	/**
	 * An extension inherited from a class without the mark starts before Ares, a
	 * limit the documentation names.
	 */
	@Test
	void anExtensionInheritedFromAnUnmarkedClassStartsBeforeAres() {
		assertPassed(run(InheritedExtensionFixture.class));
		assertEquals(List.of("managers before: 0"), NOTED);
	}

	/**
	 * Ares runs once for a test that names it too, by an Ares annotation or an
	 * {@code @ExtendWith}.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { HiddenFixture.class, AskingFixture.class })
	void aresRunsOnceForATestThatNamesItToo(Class<?> fixture) {
		assertPassed(run(fixture));
		assertEquals(1, NoisyIOManager.BUILT.get());
	}

	/** With Ares off, a test that only carries the mark has no console captured. */
	@Test
	void switchedOffCapturesNothingForATestThatOnlyCarriesTheMark() {
		assertPassed(runSwitchedOff(OnlyMarkedFixture.class));
		assertEquals(0, NoisyIOManager.BUILT.get());
	}

	/**
	 * With Ares off, a test that asks for the console part itself keeps it.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { HiddenFixture.class, AskingFixture.class })
	void switchedOffKeepsTheConsoleOfATestThatAsksForIt(Class<?> fixture) {
		assertPassed(runSwitchedOff(fixture));
		assertEquals(1, NoisyIOManager.BUILT.get());
	}

	/**
	 * With Ares off, a test gets its checker wherever it or its class registers it,
	 * and only once, with and without the mark, also if the test later puts another
	 * one into the field.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { StaticConsoleFixture.class, InstanceConsoleFixture.class, UnmarkedConsoleFixture.class,
			HeldAroundFixture.class, NamedOnAFieldFixture.class, NamedOnTheTestParameterFixture.class,
			NamedOnASetUpParameterFixture.class, NamedOnAConstructorParameterFixture.class, NamedAroundFixture.class,
			OwnConsoleFixture.class, HeldForAnInheritedTestFixture.class, NamedForAnInheritedTestFixture.class,
			StaticConsoleReplacedFixture.class, InstanceConsoleReplacedFixture.class,
			SharedInstanceConsoleReplacedFixture.class })
	void switchedOffKeepsACheckerRegisteredAnywhere(Class<?> fixture) {
		assertPassed(runSwitchedOff(fixture));
	}

	/**
	 * With Ares on, a checker named on a field or parameter reaches the test.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { NamedOnAFieldFixture.class, NamedOnTheTestParameterFixture.class,
			NamedOnASetUpParameterFixture.class, NamedOnAConstructorParameterFixture.class, NamedAroundFixture.class })
	void aCheckerNamedOnAFieldOrParameterIsGiven(Class<?> fixture) {
		assertPassed(run(fixture));
	}

	/** With Ares off, a hidden test factory reports its own failure unchanged. */
	@Test
	void switchedOffLeavesTheFailureOfAFactoryAlone() {
		List<String> failures = failures(runSwitchedOff(FailingFactoryFixture.class));
		assertTrue(failures.contains("factory failed"), failures.toString());
	}

	/**
	 * Asserts that something failed, and everything because of the missing policy.
	 *
	 * @param results the results
	 */
	private static void assertRefusedForItsPolicy(EngineExecutionResults results) {
		List<String> failures = failures(results);
		assertFalse(failures.isEmpty());
		String policy = Path.of(MISSING_POLICY).toString();
		assertTrue(failures.stream().allMatch(failure -> failure.contains(policy)), failures.toString());
	}

	/** No kind of test runs its body when its policy cannot be read. */
	@Test
	void everyKindOfTestIsGuarded() {
		EngineExecutionResults results = run(EveryKindFixture.class);
		results.testEvents().assertStatistics(statistics -> statistics.succeeded(0));
		assertRefusedForItsPolicy(results);
		assertEquals(List.of(), NOTED);
	}

	/** With Ares off, every kind of test runs although its policy is missing. */
	@Test
	void switchedOffGuardsNoKindOfTest() {
		runSwitchedOff(EveryKindFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.succeeded(5).failed(0));
		assertEquals(Set.of("plain", "parameterised", "repeated", "dynamic", "nested"), Set.copyOf(NOTED));
	}

	/** A static nested class is guarded by its own mark. */
	@Test
	void aStaticNestedClassIsGuarded() {
		EngineExecutionResults results = run(AnnotatedOuterFixture.StaticInner.class);
		results.testEvents().assertStatistics(statistics -> statistics.started(1).failed(1));
		assertRefusedForItsPolicy(results);
		assertEquals(List.of(), NOTED);
	}

	/**
	 * Ares leaves constructor parameters and the type Object to other resolvers.
	 */
	@Test
	void aresLeavesOtherParametersAlone() {
		assertPassed(run(ParameterFixture.class));
	}

	/** Ares's console is in place before the test object is built. */
	@Test
	void theConsoleIsInPlaceBeforeTheTestObject() {
		assertPassed(run(EarlyConsoleFixture.class));
	}

	/**
	 * The time limit also stops the methods that tidy up.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { SlowAfterEachFixture.class, SlowAfterAllFixture.class })
	void theTimeLimitCoversTidyingUp(Class<?> fixture) {
		assertEquals(List.of(Messages.localized("timeout.failure_message", "1 s")), failures(run(fixture)));
	}

	/**
	 * An Ares extension whose field's declared type hides it is refused once its
	 * value is known, before the test runs.
	 *
	 * @param fixture the fixture
	 */
	@ParameterizedTest
	@ValueSource(classes = { HiddenStaticFieldFixture.class, HiddenInstanceFieldFixture.class })
	void aHiddenDoubledExtensionIsRefusedWhenItRuns(Class<?> fixture) {
		List<String> failures = failures(run(fixture));
		assertTrue(failures.contains(Messages.localized("security.autoinjection.registration.twice",
				fixture.getName() + ".io", JupiterIOExtension.class.getSimpleName())), failures.toString());
		assertEquals(List.of(), NOTED);
	}
}
