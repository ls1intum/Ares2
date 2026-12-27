package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestInstanceFactoryContext;
import org.junit.jupiter.api.extension.TestInstancePostProcessor;
import org.junit.jupiter.api.extension.TestInstancePreConstructCallback;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.WithIOManager;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun.NoisyIOManager;

class AresAutoInjectionExtensionTest {

	/** Unique ids of the tests the auto-injected security delegate prepared. */
	private static final List<String> AUTO_PREPARED = new CopyOnWriteArrayList<>();
	/** Unique ids of the tests a test's own security extension prepared. */
	private static final List<String> OWN_PREPARED = new CopyOnWriteArrayList<>();

	/** What the auto-injected time-limit delegate was handed, in order. */
	private static final List<String> TIMEOUT_EVENTS = new CopyOnWriteArrayList<>();

	/** A folder of the test's own. */
	@TempDir
	Path temporaryFolder;

	/** Records instead of reading a policy, as the auto-injected delegate. */
	static class RecordingSecurityExtension extends JupiterSecurityExtension {
		/**
		 * Records the test instead of preparing it.
		 *
		 * @param context the context of the test
		 */
		@Override
		void prepareSecurity(ExtensionContext context) {
			AUTO_PREPARED.add(context.getUniqueId());
		}
	}

	/** Records instead of reading a policy, as a test's own registration. */
	public static class OwnSecurityExtension extends JupiterSecurityExtension {
		/**
		 * Records the test instead of preparing it.
		 *
		 * @param context the context of the test
		 */
		@Override
		void prepareSecurity(ExtensionContext context) {
			OWN_PREPARED.add(context.getUniqueId());
		}
	}

	/**
	 * Records what it wraps, which conditions it is asked and the invocations of a
	 * template class, as the auto-injected time-limit delegate.
	 */
	static class RecordingTimeoutExtension extends JupiterStrictTimeoutExtension {
		/**
		 * Records the method it wraps, then wraps it.
		 *
		 * @param invocation        the invocation
		 * @param extensionContext  the context
		 * @param invocationContext the method being run, if any
		 * @return what the invocation returned
		 * @throws Throwable what the invocation threw
		 */
		@Override
		public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
				Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
			invocationContext.ifPresent(context -> TIMEOUT_EVENTS.add("wraps " + context.getExecutable().getName()));
			return super.interceptGenericInvocation(invocation, extensionContext, invocationContext);
		}

		/**
		 * Records the method it is asked about, then answers.
		 *
		 * @param extensionContext the context
		 * @return the answer
		 */
		@Override
		public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
			extensionContext.getTestMethod().ifPresent(method -> TIMEOUT_EVENTS.add("asked " + method.getName()));
			return super.evaluateExecutionCondition(extensionContext);
		}

		/**
		 * Records that a template invocation starts.
		 *
		 * @param extensionContext the context
		 */
		@Override
		public void beforeClassTemplateInvocation(ExtensionContext extensionContext) {
			TIMEOUT_EVENTS.add("invocation starts");
			super.beforeClassTemplateInvocation(extensionContext);
		}

		/**
		 * Records that a template invocation ends.
		 *
		 * @param extensionContext the context
		 */
		@Override
		public void afterClassTemplateInvocation(ExtensionContext extensionContext) {
			TIMEOUT_EVENTS.add("invocation ends");
			super.afterClassTemplateInvocation(extensionContext);
		}
	}

	/** Disables the test named {@code refused}, as the security delegate. */
	static class DisablingSecurityExtension extends RecordingSecurityExtension {
		/**
		 * Disables the test named {@code refused}.
		 *
		 * @param extensionContext the context
		 * @return the answer
		 */
		@Override
		public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
			if (extensionContext.getTestMethod().map(Method::getName).filter("refused"::equals).isPresent()) {
				return ConditionEvaluationResult.disabled("refused by the security delegate");
			}
			return super.evaluateExecutionCondition(extensionContext);
		}
	}

	/**
	 * Builds the extension under test around a security delegate and the recording
	 * time-limit delegate.
	 *
	 * @param security the security delegate
	 * @return the extension
	 */
	static AresAutoInjectionExtension timeoutRecordingExtension(JupiterSecurityExtension security) {
		return new AresAutoInjectionExtension(new JupiterIOExtension(), new JupiterTestGuard(), security,
				new RecordingTimeoutExtension());
	}

	/** A test with after-each and after-all methods. */
	static class TidyUpFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new RecordingSecurityExtension());

		/** An after-all method. */
		@AfterAll
		static void tidyUpAll() {
		}

		/** A plain test. */
		@Test
		void test() {
		}

		/** An after-each method. */
		@AfterEach
		void tidyUp() {
		}
	}

	/** A template class run twice. */
	@ParameterizedClass
	@ValueSource(ints = { 1, 2 })
	static class ClassTemplateFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new RecordingSecurityExtension());

		/** The run the template is in. */
		@Parameter
		int run;

		/** A plain test of the template. */
		@Test
		void test() {
			assertTrue(run > 0);
		}
	}

	/** One test the security delegate disables and one it does not. */
	static class ConditionFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new DisablingSecurityExtension());

		/** A test the delegate allows. */
		@Test
		void allowed() {
		}

		/** A test the delegate disables. */
		@Test
		void refused() {
		}
	}

	/**
	 * Builds the extension under test, counting how often it makes its console
	 * delegate.
	 *
	 * @return the extension
	 */
	static AresAutoInjectionExtension countingExtension() {
		return new AresAutoInjectionExtension(() -> {
			IO_MADE.incrementAndGet();
			return new JupiterIOExtension();
		}, new JupiterTestGuard(), new RecordingSecurityExtension(), new JupiterStrictTimeoutExtension());
	}

	/** Builds the extension under test around the recording delegate. */
	static AresAutoInjectionExtension recordingExtension() {
		return new AresAutoInjectionExtension(new JupiterIOExtension(), new JupiterTestGuard(),
				new RecordingSecurityExtension(), new JupiterStrictTimeoutExtension());
	}

	/** One test of every Jupiter kind, none carrying an Ares annotation. */
	static class EveryKindFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** A plain test. */
		@Test
		void plain() {
		}

		/**
		 * A parameterised test.
		 *
		 * @param value the argument
		 */
		@ParameterizedTest
		@ValueSource(ints = { 1, 2 })
		void parameterised(int value) {
			assertTrue(value > 0);
		}

		/** A repeated test. */
		@RepeatedTest(2)
		void repeated() {
		}

		/**
		 * A test factory.
		 *
		 * @return one dynamic test
		 */
		@TestFactory
		Stream<DynamicTest> factory() {
			return Stream.of(DynamicTest.dynamicTest("dynamic", () -> {
			}));
		}

		/** A nested class. */
		@Nested
		class Inner {
			/** A plain test in the nested class. */
			@Test
			void nestedPlain() {
			}
		}
	}

	/** A test that registers the security extension itself. */
	@ExtendWith(OwnSecurityExtension.class)
	static class OwnRegistrationFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** A test under its own registration. */
		@Test
		void registered() {
		}
	}

	/** A test that registers the I/O extension itself, in a static field. */
	static class OwnIOFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** The test's own I/O extension. */
		@RegisterExtension
		static final JupiterIOExtension IO = new JupiterIOExtension();

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/**
	 * A test that registers the I/O extension itself, in an instance field whose
	 * declared type does not show it.
	 */
	static class OwnIOValueFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** The test's own I/O extension. */
		@RegisterExtension
		final Extension io = new JupiterIOExtension();

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/**
	 * A test that registers its own security extension in an instance field, which
	 * JUnit registers only after building the test object.
	 */
	static class OwnSecurityInstanceFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/**
		 * Records whether the test's own security extension counts as registered before
		 * the test object exists and before each test.
		 */
		@RegisterExtension
		static final RegistrationRecorder RECORDER = new RegistrationRecorder();

		/** The test's own security extension. */
		@RegisterExtension
		final OwnSecurityExtension own = new OwnSecurityExtension();

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/**
	 * Whether the test's own security extension counted as registered, by phase.
	 */
	private static final List<String> REGISTRATION_PHASES = new CopyOnWriteArrayList<>();

	/**
	 * Records, before the test object exists and before each test, whether the
	 * test's own security extension counts as registered.
	 */
	static class RegistrationRecorder implements TestInstancePreConstructCallback, BeforeEachCallback {
		/**
		 * Records the phase before the test object exists.
		 *
		 * @param factoryContext the factory context
		 * @param context        the context
		 */
		@Override
		public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext context) {
			record("before construction", context);
		}

		/**
		 * Records the phase before each test.
		 *
		 * @param context the context
		 */
		@Override
		public void beforeEach(ExtensionContext context) {
			record("before each", context);
		}

		/** Records whether the own extension counts in the given phase. */
		private static void record(String phase, ExtensionContext context) {
			REGISTRATION_PHASES.add(phase + ": " + AresAutoInjectionExtension.registeredAresExtensions(context)
					.contains(OwnSecurityExtension.class));
		}
	}

	/**
	 * A test whose extension field first holds an unrelated extension, which JUnit
	 * registers, and is then given an I/O extension that JUnit never registers.
	 */
	static class ReplacedFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** The field, holding an extension that does nothing when JUnit reads it. */
		@RegisterExtension
		Extension field = (BeforeEachCallback) context -> {
		};

		/** Puts an I/O extension into the field after JUnit registered the first. */
		@BeforeEach
		void replace() {
			field = new JupiterIOExtension();
		}

		/**
		 * A test that needs the console tester only the auto-injected I/O part
		 * provides.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null);
		}
	}

	/** How often the console delegate of {@link LazyIOFixture} was made. */
	private static final AtomicInteger IO_MADE = new AtomicInteger();

	/**
	 * A plain test whose extension counts how often it makes its console delegate.
	 */
	static class LazyIOFixture {
		/** The extension under test, making its console delegate through a counter. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = countingExtension();

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/**
	 * A plain test that notes how often the console delegate was made when its test
	 * object was built.
	 */
	static class EarlyIOFixture {
		/** The extension under test, making its console delegate through a counter. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = countingExtension();

		/** How often the console delegate was made when this object was built. */
		final int madeAtConstruction = IO_MADE.get();

		/** Checks the console delegate existed before the test object. */
		@Test
		void test() {
			assertEquals(1, madeAtConstruction);
		}
	}

	/**
	 * A test whose extension field a post-processor registered after Ares fills
	 * with an I/O extension, which JUnit then registers.
	 */
	static class LateFilledFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** Puts an I/O extension into the field after Ares saw the test object. */
		@RegisterExtension
		static final TestInstancePostProcessor FILLER = (instance,
				context) -> ((LateFilledFieldFixture) instance).field = new JupiterIOExtension();

		/** The field, holding an extension that does nothing until filled. */
		@RegisterExtension
		Extension field = (BeforeEachCallback) context -> {
		};

		/**
		 * A test that gets the console tester from the test's own I/O extension only.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null);
		}
	}

	/**
	 * A test whose static extension field first holds an unrelated extension, which
	 * JUnit registers, and is then given an I/O extension that JUnit never
	 * registers.
	 */
	static class ReplacedStaticFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** The field, holding an extension that does nothing when JUnit reads it. */
		@RegisterExtension
		static Extension field = doingNothing();

		/** Puts an I/O extension into the field after JUnit registered the first. */
		@BeforeEach
		void replace() {
			field = new JupiterIOExtension();
		}

		/** Puts the first extension back for a later run. */
		@AfterAll
		static void restore() {
			field = doingNothing();
		}

		/**
		 * An extension that does nothing.
		 *
		 * @return the extension
		 */
		private static Extension doingNothing() {
			return (BeforeEachCallback) context -> {
			};
		}

		/**
		 * A test that needs the console tester only the auto-injected I/O part
		 * provides.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null);
		}
	}

	/**
	 * A class carrying an Ares annotation, which JUnit does not apply to its static
	 * nested class.
	 */
	@Public
	static class AnnotatedOuterFixture {
		/** A plain test in a static nested class of the annotated class. */
		static class StaticInner {
			/** The extension under test, counting its console delegate. */
			@RegisterExtension
			static final AresAutoInjectionExtension EXTENSION = countingExtension();

			/** A plain test. */
			@Test
			void plainInStaticInner() {
			}
		}
	}

	/** A test asking for parameters another resolver provides. */
	@WithIOManager(NoisyIOManager.class)
	static class ParameterFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/**
		 * A test asking for two parameters.
		 *
		 * @param info     the test's information
		 * @param reporter the test's reporter
		 */
		@Test
		void test(TestInfo info, TestReporter reporter) {
			assertTrue(info.getDisplayName() != null && reporter != null);
		}
	}

	/** Forgets what an earlier test recorded. */
	@BeforeEach
	void clear() {
		AUTO_PREPARED.clear();
		OWN_PREPARED.clear();
		REGISTRATION_PHASES.clear();
		TIMEOUT_EVENTS.clear();
		NoisyIOManager.BUILT.set(0);
	}

	/**
	 * The settings of an active build plugin.
	 *
	 * @return the settings
	 */
	private Map<String, String> active() {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(temporaryFolder.toString());
		parameters.put(AutoInjectionRun.AUTODETECTION, "false");
		return parameters;
	}

	/**
	 * Whether the delegate prepared a test whose identifier holds the fragment.
	 *
	 * @param fragment the fragment
	 * @return whether it did
	 */
	private static boolean prepared(String fragment) {
		return AUTO_PREPARED.stream().anyMatch(uniqueId -> uniqueId.contains(fragment));
	}

	/** Arms every test kind. */
	@Test
	void armsEveryTestKind() {
		AutoInjectionRun.run(active(), selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		for (String kind : List.of("plain()", "parameterised(int)", "repeated()", "dynamic-test", "nestedPlain()")) {
			assertTrue(prepared(kind), kind + " was not prepared: " + AUTO_PREPARED);
		}
	}

	/** Stands down where the test registers the security extension itself. */
	@Test
	void standsDownWhereTheTestRegistersTheSecurityExtensionItself() {
		AutoInjectionRun.run(active(), selectClass(OwnRegistrationFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertTrue(AUTO_PREPARED.isEmpty(), AUTO_PREPARED.toString());
		assertFalse(OWN_PREPARED.isEmpty());
	}

	/**
	 * A test that registers the I/O extension in a field keeps that one
	 * registration, so the console checker is not installed twice.
	 */
	@Test
	void standsDownWhereTheTestRegistersTheIOExtensionInAField() {
		AutoInjectionRun.run(active(), selectClass(OwnIOFieldFixture.class), selectClass(OwnIOValueFixture.class))
				.testEvents().assertStatistics(statistics -> statistics.failed(0).succeeded(2));
	}

	/**
	 * A security extension in an instance field supervises only what follows the
	 * test object's creation, so the auto-injected one still guards the
	 * constructor, and the test's own one takes over afterwards.
	 */
	@Test
	void anInstanceFieldDoesNotStandDownTheGuardOfTheConstructor() {
		AutoInjectionRun.run(active(), selectClass(OwnSecurityInstanceFieldFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertEquals(List.of("before construction: false", "before each: true"), REGISTRATION_PHASES);
		assertFalse(AUTO_PREPARED.isEmpty(), "the constructor ran unguarded");
		assertFalse(OWN_PREPARED.isEmpty(), "the test's own extension never ran");
	}

	/**
	 * What JUnit registered from a field counts, not a value put into the field
	 * later, so the auto-injected I/O part still provides the console tester.
	 */
	@Test
	void aFieldValueChangedLaterDoesNotCount() {
		AutoInjectionRun.run(active(), selectClass(ReplacedFieldFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/**
	 * An extension value a post-processor registered after Ares puts into a field
	 * counts, since JUnit registers instance fields only after every
	 * post-processor, so the console tester is not provided twice.
	 */
	@Test
	void aFieldValueFilledByALaterPostProcessorCounts() {
		AutoInjectionRun.run(active(), selectClass(LateFilledFieldFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/**
	 * What JUnit registered from a static field counts, not a value put into it
	 * later, so the auto-injected I/O part still provides the console tester.
	 */
	@Test
	void aStaticFieldValueChangedLaterDoesNotCount() {
		AutoInjectionRun.run(active(), selectClass(ReplacedStaticFieldFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/**
	 * An I/O extension a field registers through {@code @ExtendWith}, static or
	 * not, counts as the test's own, so only it provides the console tester.
	 *
	 * @param fixture the fixture with such a field
	 */
	@ParameterizedTest
	@ValueSource(classes = { InstanceExtendWithFieldFixture.class, StaticExtendWithFieldFixture.class })
	void anExtendWithFieldCountsAsTheTestsOwn(Class<?> fixture) {
		AutoInjectionRun.run(active(), selectClass(fixture)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/**
	 * A test whose instance field registers the I/O extension through
	 * {@code @ExtendWith}.
	 */
	static class InstanceExtendWithFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** A field that registers the I/O extension. */
		@ExtendWith(JupiterIOExtension.class)
		Object io;

		/**
		 * A test that gets the console tester from the field's I/O extension only.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null);
		}
	}

	/**
	 * A test whose static field registers the I/O extension through
	 * {@code @ExtendWith}.
	 */
	static class StaticExtendWithFieldFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** A field that registers the I/O extension. */
		@ExtendWith(JupiterIOExtension.class)
		static Object io;

		/**
		 * A test that gets the console tester from the field's I/O extension only.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null);
		}
	}

	/**
	 * A test class that registers the console tester itself and asks for another
	 * resolver's parameter in its constructor runs, with Ares on and off, since the
	 * console tester claims no parameter before a test has set it up.
	 *
	 * @param on whether Ares supervises the run
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aConstructorParameterLeavesTheConsoleTesterAlone(boolean on) {
		Map<String, String> settings = active();
		if (!on) {
			settings.remove(AresAutoInjectionSettings.ACTIVE);
		}
		AutoInjectionRun.run(settings, selectClass(ConstructorParameterFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/**
	 * A test class registering the console tester whose constructor asks for the
	 * test information, which JUnit resolves before any test is set up.
	 */
	@ExtendWith(JupiterIOExtension.class)
	static class ConstructorParameterFixture {
		/** The extension under test. */
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		/** The display name the constructor received. */
		private final String name;

		/**
		 * Creates the test with the test information of another resolver.
		 *
		 * @param info the test information
		 */
		ConstructorParameterFixture(TestInfo info) {
			name = info.getDisplayName();
		}

		/**
		 * A test that gets the console tester as a parameter.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(IOTester tester) {
			assertTrue(tester != null && name != null);
		}
	}

	/**
	 * The console delegate is made before the first test object is built, so a
	 * stream the object keeps from its constructor is Ares's.
	 */
	@Test
	void makesTheConsoleDelegateBeforeTheTestObject() {
		IO_MADE.set(0);
		AutoInjectionRun.run(active(), selectClass(EarlyIOFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/** Inert without activation parameter. */
	@Test
	void inertWithoutActivationParameter() {
		Map<String, String> parameters = active();
		parameters.remove(AresAutoInjectionSettings.ACTIVE);
		AutoInjectionRun.run(parameters, selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		assertTrue(AUTO_PREPARED.isEmpty(), AUTO_PREPARED.toString());
	}

	/** Inert when the exercise switches Ares off. */
	@Test
	void inertWhenTheExerciseSwitchesAresOff() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.run(parameters, selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		assertTrue(AUTO_PREPARED.isEmpty(), AUTO_PREPARED.toString());
	}

	/**
	 * The console delegate, which puts Ares's streams in front of the console, is
	 * made only once Ares supervises a test, never in a run without Ares.
	 */
	@Test
	void makesTheConsoleDelegateOnlyOnceAresSupervises() {
		IO_MADE.set(0);
		Map<String, String> inactive = active();
		inactive.remove(AresAutoInjectionSettings.ACTIVE);
		AutoInjectionRun.run(inactive, selectClass(LazyIOFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertEquals(0, IO_MADE.get());
		AutoInjectionRun.run(active(), selectClass(LazyIOFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertEquals(1, IO_MADE.get());
	}

	/**
	 * A static nested class is supervised even when its enclosing class carries an
	 * Ares annotation, since JUnit applies that annotation's extensions only to
	 * inner classes.
	 */
	@Test
	void supervisesAStaticNestedClassOfAnAnnotatedClass() {
		IO_MADE.set(0);
		AutoInjectionRun.run(active(), selectClass(AnnotatedOuterFixture.StaticInner.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertEquals(1, IO_MADE.get());
	}

	/**
	 * Asking whether it resolves a parameter builds no I/O manager besides the one
	 * the test is set up with, which is torn down again.
	 */
	@Test
	void checkingParametersBuildsNoExtraManager() {
		AutoInjectionRun.run(active(), selectClass(ParameterFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertEquals(1, NoisyIOManager.BUILT.get());
	}

	/**
	 * The after-each and after-all methods run inside the auto-injected time limit,
	 * as every other phase does.
	 */
	@Test
	void wrapsTheTidyUpMethods() {
		AutoInjectionRun.run(active(), selectClass(TidyUpFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
		assertTrue(TIMEOUT_EVENTS.containsAll(List.of("wraps tidyUp", "wraps tidyUpAll")), TIMEOUT_EVENTS.toString());
	}

	/**
	 * Each invocation of a template class reaches the auto-injected time limit at
	 * its start and its end.
	 */
	@Test
	void forwardsEveryInvocationOfATemplateClass() {
		AutoInjectionRun.run(active(), selectClass(ClassTemplateFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(2));
		assertEquals(2, TIMEOUT_EVENTS.stream().filter("invocation starts"::equals).count(), TIMEOUT_EVENTS.toString());
		assertEquals(2, TIMEOUT_EVENTS.stream().filter("invocation ends"::equals).count(), TIMEOUT_EVENTS.toString());
	}

	/**
	 * A test the security delegate disables stays disabled: the time-limit delegate
	 * is not asked and cannot enable it again.
	 */
	@Test
	void aTestTheSecurityDelegateDisablesStaysDisabled() {
		AutoInjectionRun.run(active(), selectClass(ConditionFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.skipped(1).failed(0).succeeded(1));
		assertTrue(TIMEOUT_EVENTS.contains("asked allowed"), TIMEOUT_EVENTS.toString());
		assertFalse(TIMEOUT_EVENTS.contains("asked refused"), TIMEOUT_EVENTS.toString());
	}
}
