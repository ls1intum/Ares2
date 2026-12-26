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
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.WithIOManager;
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
