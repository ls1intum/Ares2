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

	@TempDir
	Path temporaryFolder;

	/** Records instead of reading a policy, as the auto-injected delegate. */
	static class RecordingSecurityExtension extends JupiterSecurityExtension {
		@Override
		void prepareSecurity(ExtensionContext context) {
			AUTO_PREPARED.add(context.getUniqueId());
		}
	}

	/** Records instead of reading a policy, as a test's own registration. */
	public static class OwnSecurityExtension extends JupiterSecurityExtension {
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
		@Override
		public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
				Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
			invocationContext.ifPresent(context -> TIMEOUT_EVENTS.add("wraps " + context.getExecutable().getName()));
			return super.interceptGenericInvocation(invocation, extensionContext, invocationContext);
		}

		@Override
		public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
			extensionContext.getTestMethod().ifPresent(method -> TIMEOUT_EVENTS.add("asked " + method.getName()));
			return super.evaluateExecutionCondition(extensionContext);
		}

		@Override
		public void beforeClassTemplateInvocation(ExtensionContext extensionContext) {
			TIMEOUT_EVENTS.add("invocation starts");
			super.beforeClassTemplateInvocation(extensionContext);
		}

		@Override
		public void afterClassTemplateInvocation(ExtensionContext extensionContext) {
			TIMEOUT_EVENTS.add("invocation ends");
			super.afterClassTemplateInvocation(extensionContext);
		}
	}

	/** Disables the test named {@code refused}, as the security delegate. */
	static class DisablingSecurityExtension extends RecordingSecurityExtension {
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
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new RecordingSecurityExtension());

		@AfterAll
		static void tidyUpAll() {
		}

		@Test
		void test() {
		}

		@AfterEach
		void tidyUp() {
		}
	}

	/** A template class run twice. */
	@ParameterizedClass
	@ValueSource(ints = { 1, 2 })
	static class ClassTemplateFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new RecordingSecurityExtension());

		@Parameter
		int run;

		@Test
		void test() {
			assertTrue(run > 0);
		}
	}

	/** One test the security delegate disables and one it does not. */
	static class ConditionFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = timeoutRecordingExtension(new DisablingSecurityExtension());

		@Test
		void allowed() {
		}

		@Test
		void refused() {
		}
	}

	/** Builds the extension under test around the recording delegate. */
	static AresAutoInjectionExtension recordingExtension() {
		return new AresAutoInjectionExtension(new JupiterIOExtension(), new JupiterTestGuard(),
				new RecordingSecurityExtension(), new JupiterStrictTimeoutExtension());
	}

	/** One test of every Jupiter kind, none carrying an Ares annotation. */
	static class EveryKindFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		@Test
		void plain() {
		}

		@ParameterizedTest
		@ValueSource(ints = { 1, 2 })
		void parameterised(int value) {
			assertTrue(value > 0);
		}

		@RepeatedTest(2)
		void repeated() {
		}

		@TestFactory
		Stream<DynamicTest> factory() {
			return Stream.of(DynamicTest.dynamicTest("dynamic", () -> {
			}));
		}

		@Nested
		class Inner {
			@Test
			void nestedPlain() {
			}
		}
	}

	/** A test that registers the security extension itself. */
	@ExtendWith(OwnSecurityExtension.class)
	static class OwnRegistrationFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		@Test
		void registered() {
		}
	}

	/** A test that registers the I/O extension itself, in a static field. */
	static class OwnIOFieldFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		@RegisterExtension
		static final JupiterIOExtension IO = new JupiterIOExtension();

		@Test
		void test() {
		}
	}

	/**
	 * A test that registers the I/O extension itself, in an instance field whose
	 * declared type does not show it.
	 */
	static class OwnIOValueFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		@RegisterExtension
		final Extension io = new JupiterIOExtension();

		@Test
		void test() {
		}
	}

	/** A test asking for parameters another resolver provides. */
	@WithIOManager(NoisyIOManager.class)
	static class ParameterFixture {
		@RegisterExtension
		static final AresAutoInjectionExtension EXTENSION = recordingExtension();

		@Test
		void test(TestInfo info, TestReporter reporter) {
			assertTrue(info.getDisplayName() != null && reporter != null);
		}
	}

	@BeforeEach
	void clear() {
		AUTO_PREPARED.clear();
		OWN_PREPARED.clear();
		TIMEOUT_EVENTS.clear();
		NoisyIOManager.BUILT.set(0);
	}

	private Map<String, String> active() {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(temporaryFolder.toString());
		parameters.put(AutoInjectionRun.AUTODETECTION, "false");
		return parameters;
	}

	private static boolean prepared(String fragment) {
		return AUTO_PREPARED.stream().anyMatch(uniqueId -> uniqueId.contains(fragment));
	}

	@Test
	void armsEveryTestKind() {
		AutoInjectionRun.run(active(), selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		for (String kind : List.of("plain()", "parameterised(int)", "repeated()", "dynamic-test", "nestedPlain()")) {
			assertTrue(prepared(kind), kind + " was not prepared: " + AUTO_PREPARED);
		}
	}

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

	@Test
	void inertWithoutActivationParameter() {
		Map<String, String> parameters = active();
		parameters.remove(AresAutoInjectionSettings.ACTIVE);
		AutoInjectionRun.run(parameters, selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		assertTrue(AUTO_PREPARED.isEmpty(), AUTO_PREPARED.toString());
	}

	@Test
	void inertWhenTheExerciseSwitchesAresOff() {
		Map<String, String> parameters = active();
		parameters.put(AresAutoInjectionSettings.ENABLED, "false");
		AutoInjectionRun.run(parameters, selectClass(EveryKindFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(7));
		assertTrue(AUTO_PREPARED.isEmpty(), AUTO_PREPARED.toString());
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
