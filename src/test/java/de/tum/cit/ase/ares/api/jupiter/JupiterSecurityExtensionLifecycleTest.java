package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.testkit.engine.EventConditions.container;
import static org.junit.platform.testkit.engine.EventConditions.event;
import static org.junit.platform.testkit.engine.EventConditions.finishedWithFailure;
import static org.junit.platform.testkit.engine.EventConditions.test;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.instanceOf;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.message;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
import org.junit.jupiter.api.extension.TestInstanceFactory;
import org.junit.jupiter.api.extension.TestInstanceFactoryContext;
import org.junit.jupiter.api.extension.TestInstancePreConstructCallback;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.modifier.Ownership;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.MethodCall;
import net.bytebuddy.implementation.StubMethod;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;

class JupiterSecurityExtensionLifecycleTest {
	/** What each built context keeps, since no JUnit closes such a context. */
	private final List<Map<Object, Object>> storesToClose = new ArrayList<>();

	/**
	 * Closes what the built contexts still keep, as JUnit does when a context ends,
	 * so this thread stops collecting refusals for them. The newest goes first.
	 *
	 * @throws Exception if an entry cannot be closed
	 */
	@AfterEach
	void closeWhatTheContextsKeep() throws Exception {
		Collections.reverse(storesToClose);
		for (Map<Object, Object> values : storesToClose) {
			for (Object value : List.copyOf(values.values())) {
				if (value instanceof AutoCloseable closeable) {
					closeable.close();
				}
			}
		}
	}

	/** The binary name of the settings class. */
	private static final String SETTINGS = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";

	private static final AtomicInteger ENGINE_PREPARATIONS = new AtomicInteger();

	public static class CountingSecurityExtension extends JupiterSecurityExtension {
		@Override
		void prepareSecurity(ExtensionContext context) {
			if (context.getTestMethod().isPresent()) {
				ENGINE_PREPARATIONS.incrementAndGet();
			}
		}
	}

	@ExtendWith(CountingSecurityExtension.class)
	static class EngineFixture {
		@Test
		void ordinary() {
		}

		@org.junit.jupiter.api.RepeatedTest(3)
		void repeated() {
		}

		@ParameterizedTest
		@ValueSource(ints = { 1, 2, 3 })
		void parameterised(int value) {
			assertEquals(value, value);
		}
	}

	@Test
	void callbackAndInterceptorPrepareExactlyOncePerInvocation() throws Throwable {
		AtomicInteger preparations = new AtomicInteger();
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			@Override
			void prepareSecurity(ExtensionContext context) {
				preparations.incrementAndGet();
			}
		};
		ExtensionContext first = contextWithStore();
		extension.beforeTestExecution(first);
		Invocation<Void> invocation = () -> null;
		extension.interceptGenericInvocation(invocation, first, Optional.empty());
		extension.afterTestExecution(first);
		assertEquals(1, preparations.get());

		ExtensionContext repeatedInvocation = contextWithStore();
		extension.beforeTestExecution(repeatedInvocation);
		extension.interceptGenericInvocation(invocation, repeatedInvocation, Optional.empty());
		assertEquals(2, preparations.get());
	}

	/**
	 * Every invocation of an ordinary, a repeated and a parameterised test prepares
	 * once for its constructor and once for its test, and the container of each of
	 * the two template tests once before its arguments are built and again each
	 * time the constructor or the test of one of its invocations has ended.
	 */
	@Test
	void engineTestKitPreparesOrdinaryRepeatedAndParameterisedInvocationsExactlyOnce() {
		ENGINE_PREPARATIONS.set(0);
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(EngineFixture.class)).execute().testEvents()
				.assertStatistics(statistics -> statistics.started(7).succeeded(7).failed(0));
		assertEquals(28, ENGINE_PREPARATIONS.get(),
				"each of the 7 invocations prepares once for its constructor and once for its test, each of the"
						+ " 2 template containers once for its arguments, and again after each of the 12 closes of"
						+ " its 6 invocations");
	}

	@Test
	void failedPreparationLeavesPartiallyPublishedSecuritySettingsUnarmed() throws ReflectiveOperationException {
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			@Override
			void prepareSecurity(ExtensionContext context) {
				setRestrictedPackage("stale.package");
				throw new IllegalStateException("deliberate preparation failure");
			}
		};

		assertThrows(IllegalStateException.class, () -> extension.beforeTestExecution(contextWithStore()));
		assertFalse(isGuardArmed());
	}

	/** JUnit setting that lets tests run in several threads at once. */
	private static final String PARALLEL_EXECUTION_ENABLED = "junit.jupiter.execution.parallel.enabled";

	/** Marker standing for the policy another test left armed. */
	private static final String OTHER_TEST_POLICY = "armed by another test";

	/** The setting that holds the paths a test may read. */
	private static final String ALLOWED_READS = "pathsAllowedToBeRead";

	/** The setting that holds the thread which ended the last test. */
	private static final String ENDED_ON_THREAD = "supervisionEndedOnThread";

	/** Whether the guard was armed, recorded by each phase of a fixture. */
	private static final List<String> OBSERVATIONS = new CopyOnWriteArrayList<>();

	/** Arms a marker setting on prepare, so a fixture can see the guard. */
	public static class ArmingSecurityExtension extends JupiterSecurityExtension {
		@Override
		void prepareSecurity(ExtensionContext context) {
			if (context.getTestMethod().isPresent()) {
				ENGINE_PREPARATIONS.incrementAndGet();
			}
			setRestrictedPackage("armed");
		}
	}

	/** Records whether the guard is armed during the named phase. */
	private static void observe(String phase) {
		try {
			OBSERVATIONS.add(phase + "=" + isGuardArmed());
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * Cannot arm the guard for a test method, as when the policy analysis fails.
	 */
	public static class FailingPreparationExtension extends JupiterSecurityExtension {
		@Override
		void prepareSecurity(ExtensionContext context) {
			if (context.getTestMethod().isPresent()) {
				throw new SecurityException("deliberate preparation failure");
			}
		}
	}

	/** Has a disabled test, which JUnit checks only once it has an instance. */
	@ExtendWith(FailingPreparationExtension.class)
	static class DisabledTestFixture {
		/** Must fail, because its instance cannot be built under its policy. */
		@Disabled
		@Test
		void test() {
			observe("test");
		}
	}

	/** Skips what it is on, after the conditions registered before it. */
	public static class SkippingCondition implements ExecutionCondition {
		/** Always skips. */
		@Override
		public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
			return ConditionEvaluationResult.disabled("skipped by the fixture");
		}
	}

	/** Is skipped, so its broken initialiser must fail nothing. */
	@Policy("unused.yaml")
	@ExtendWith({ ArmingSecurityExtension.class, SkippingCondition.class })
	static class SkippedInitialiserFixture {
		/** Cannot be initialised. */
		static final int BROKEN = Integer.parseInt("broken");

		/** Is never reached. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Is not skipped, so its broken initialiser fails the class. */
	@Policy("unused.yaml")
	@ExtendWith(ArmingSecurityExtension.class)
	static class BrokenInitialiserFixture {
		/** Cannot be initialised. */
		static final int BROKEN = Integer.parseInt("broken");

		/** Is never reached. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Cannot arm any policy. */
	public static class NeverArmingExtension extends JupiterSecurityExtension {
		@Override
		void prepareSecurity(ExtensionContext context) {
			throw new SecurityException("deliberate preparation failure");
		}
	}

	/** Has a skipped template test whose policy cannot be applied. */
	static class SkippedTemplateFixture {
		/** Is never reached. */
		@ExtendWith({ NeverArmingExtension.class, SkippingCondition.class })
		@ParameterizedTest
		@ValueSource(ints = 1)
		void test(int value) {
			observe("test" + value);
		}
	}

	/** Has a template test that runs and whose policy cannot be applied. */
	static class BrokenTemplateFixture {
		/** Is never reached. */
		@ExtendWith(NeverArmingExtension.class)
		@ParameterizedTest
		@ValueSource(ints = 1)
		void test(int value) {
			observe("test" + value);
		}
	}

	/** Is a skipped template class whose policy cannot be applied. */
	@Policy("unused.yaml")
	@ExtendWith({ NeverArmingExtension.class, SkippingCondition.class })
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class SkippedTemplateClassFixture {
		/** The argument. */
		@Parameter
		int value;

		/** Is never reached. */
		@Test
		void test() {
			observe("test" + value);
		}
	}

	/** Has a test that is skipped once its instance is built. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class SkippedAfterItsConstructorFixture {
		/** Is never reached. */
		@ExtendWith(SkippingCondition.class)
		@Test
		void test() {
			observe("test");
		}
	}

	/** Has an enabled test, whose start must report the failing preparation. */
	@ExtendWith(FailingPreparationExtension.class)
	static class EnabledTestFixture {
		/** Must fail, because its guard cannot be armed. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Observes the guard in every phase of one test per method. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class SetupPhasesFixture {
		/** Observes the constructor phase. */
		SetupPhasesFixture() {
			observe("constructor");
		}

		/** Observes the guard in the other phases. */
		@BeforeAll
		static void beforeAll() {
			observe("beforeAll");
		}

		@BeforeEach
		void beforeEach() {
			observe("beforeEach");
		}

		@Test
		void test() {
			observe("test");
		}

		@AfterEach
		void afterEach() {
			observe("afterEach");
		}

		@AfterAll
		static void afterAll() {
			observe("afterAll");
		}
	}

	/** Observes the constructor, the setup method and the test of one test. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class ConstructorSetupAndTestFixture {
		/** Observes the constructor phase. */
		ConstructorSetupAndTestFixture() {
			observe("constructor");
		}

		/** Observes the setup method. */
		@BeforeEach
		void beforeEach() {
			observe("beforeEach");
		}

		/** Observes the test. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Builds test instances itself, so JUnit never calls their constructor. */
	public static class ObservingInstanceFactory implements TestInstanceFactory {
		/** Records that it ran, then builds the instance. */
		@Override
		public Object createTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext extensionContext) {
			observe("factory");
			return new FactoryBuiltFixture();
		}
	}

	/** Has its instance built by a factory instead of by its constructor. */
	@ExtendWith({ ArmingSecurityExtension.class, ObservingInstanceFactory.class })
	static class FactoryBuiltFixture {
		/** Observes the test. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Observes the guard when one instance serves two tests. */
	@ExtendWith(ArmingSecurityExtension.class)
	@TestInstance(TestInstance.Lifecycle.PER_CLASS)
	static class PerClassFixture {
		PerClassFixture() {
			observe("constructor");
		}

		@BeforeAll
		void beforeAll() {
			observe("beforeAll");
		}

		@BeforeEach
		void beforeEach() {
			observe("beforeEach");
		}

		@Test
		void first() {
			observe("first");
		}

		@Test
		void second() {
			observe("second");
		}
	}

	/** Throws from the setup method to see whether the guard is closed. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class FailingSetupFixture {
		@BeforeEach
		void beforeEach() {
			observe("beforeEach");
			throw new IllegalStateException("deliberate setup failure");
		}

		@Test
		void test() {
			observe("test");
		}
	}

	/** Aborts from the setup method to see whether the guard is closed. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class AbortedSetupFixture {
		@BeforeEach
		void beforeEach() {
			Assumptions.assumeTrue(false);
		}

		@Test
		void test() {
			observe("test");
		}
	}

	/**
	 * Wraps the setup methods of a fixture from outside and fails them once they
	 * have run.
	 */
	public static class FailingOuterInterceptor implements InvocationInterceptor {
		@Override
		public void interceptBeforeEachMethod(Invocation<Void> invocation,
				ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext)
				throws Throwable {
			invocation.proceed();
			throw new IllegalStateException("deliberate failure after the setup method returned");
		}
	}

	/**
	 * Fails the setup method from an interceptor that sits outside Ares, after Ares
	 * has returned.
	 */
	@ExtendWith({ FailingOuterInterceptor.class, ArmingSecurityExtension.class })
	static class OuterInterceptorFailureFixture {
		/** Observes the setup method. */
		@BeforeEach
		void beforeEach() {
			observe("beforeEach");
		}

		/** Must not run, because the setup method failed. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Declares a setup method that a subclass inherits. */
	static class InheritedSetup {
		/** Observes the inherited setup method. */
		@BeforeEach
		void inheritedSetup() {
			observe("inheritedSetup");
		}
	}

	/** Has an inherited and an own setup method. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class MultipleSetupFixture extends InheritedSetup {
		/** Observes the own setup method. */
		@BeforeEach
		void ownSetup() {
			observe("ownSetup");
		}

		/** Observes the test. */
		@Test
		void test() {
			observe("test");
		}
	}

	/** Has a nested class with its own setup method and test. */
	@ExtendWith(ArmingSecurityExtension.class)
	static class NestedFixture {
		/** The nested class whose phases are observed. */
		@Nested
		class Inner {
			/** Observes the setup method of the nested class. */
			@BeforeEach
			void innerBeforeEach() {
				observe("innerBeforeEach");
			}

			/** Observes the test of the nested class. */
			@Test
			void innerTest() {
				observe("innerTest");
			}
		}
	}

	/** Records whether the checks are lifted before a test instance is built. */
	public static class SuspensionProbe implements TestInstancePreConstructCallback {
		/** Records it. */
		@Override
		public void preConstructTestInstance(TestInstanceFactoryContext factoryContext, ExtensionContext context) {
			OBSERVATIONS.add("before the instance=" + JavaAOPTestCaseSettings.isSupervisionSuspended());
		}
	}

	/** Has a set-up under a deactivated policy. */
	@Policy(activated = false)
	@ExtendWith({ JupiterSecurityExtension.class, SuspensionProbe.class })
	static class DeactivatedSetUpFixture {
		/** Records whether the checks are lifted. */
		@BeforeAll
		static void setUp() {
			OBSERVATIONS.add("set-up=" + JavaAOPTestCaseSettings.isSupervisionSuspended());
		}

		/** Records whether the checks are lifted. */
		@Test
		void test() {
			OBSERVATIONS.add("test=" + JavaAOPTestCaseSettings.isSupervisionSuspended());
		}
	}

	/** Runs one fixture alone with a closed guard and empty records. */
	private static EngineExecutionResults runFixture(Class<?> fixture) throws ReflectiveOperationException {
		return runFixture(fixture, Map.of(), null);
	}

	/**
	 * Runs one fixture alone as {@link #runFixture(Class)} does, with JUnit
	 * settings and the given setting left armed beforehand.
	 */
	private static EngineExecutionResults runFixture(Class<?> fixture, Map<String, String> configurationParameters,
			String armedBefore) throws ReflectiveOperationException {
		OBSERVATIONS.clear();
		ENGINE_PREPARATIONS.set(0);
		restrictedPackageField().set(null, armedBefore);
		return EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture))
				.configurationParameters(configurationParameters).execute();
	}

	/**
	 * Every phase sees an armed guard, and it is closed at the end. The test method
	 * is prepared three times: for the constructor, for the setup method, and again
	 * for the teardown method, as the guard closes after the test.
	 */
	@Test
	void setupAndTeardownMethodsRunWithTheGuardArmed() throws ReflectiveOperationException {
		runFixture(SetupPhasesFixture.class);

		assertEquals(3, ENGINE_PREPARATIONS.get());

		assertEquals(List.of("beforeAll=true", "constructor=true", "beforeEach=true", "test=true", "afterEach=true",
				"afterAll=true"), OBSERVATIONS);
		assertFalse(isGuardArmed(), "the guard must be closed once the class has finished");
	}

	/** A shared instance must not leave later tests unguarded. */
	@Test
	void everyTestOfAPerClassInstanceStillRunsWithTheGuardArmed() throws ReflectiveOperationException {
		runFixture(PerClassFixture.class);

		assertTrue(OBSERVATIONS.contains("constructor=true"), OBSERVATIONS.toString());
		assertTrue(OBSERVATIONS.contains("beforeAll=true"), OBSERVATIONS.toString());
		assertEquals(2, OBSERVATIONS.stream().filter("beforeEach=true"::equals).count(), OBSERVATIONS.toString());
		assertTrue(OBSERVATIONS.contains("first=true"), OBSERVATIONS.toString());
		assertTrue(OBSERVATIONS.contains("second=true"), OBSERVATIONS.toString());
		assertFalse(isGuardArmed());
	}

	/** A failing setup method must close the guard. */
	@Test
	void setupMethodThatThrowsDoesNotLeaveTheGuardArmed() throws ReflectiveOperationException {
		runFixture(FailingSetupFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.started(1).failed(1));

		assertEquals(List.of("beforeEach=true"), OBSERVATIONS);
		assertFalse(isGuardArmed(), "a failed setup method must still close the guard");
	}

	/** An aborted setup method must close the guard. */
	@Test
	void setupMethodThatAbortsDoesNotLeaveTheGuardArmed() throws ReflectiveOperationException {
		runFixture(AbortedSetupFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.started(1).aborted(1));

		assertEquals(List.of(), OBSERVATIONS);
		assertEquals(2, ENGINE_PREPARATIONS.get(), "the constructor and the setup method must both have been armed");
		assertFalse(isGuardArmed(), "an aborted setup method must still close the guard");
	}

	/** The test method reuses the preparation done for its setup method. */
	@Test
	void armingBeforeEachDoesNotPrepareAgainWhenTheTestMethodStarts() throws ReflectiveOperationException {
		runFixture(PerClassFixture.class);

		assertEquals(2, ENGINE_PREPARATIONS.get(), "exactly one preparation per test method, shared with beforeEach");
	}

	/**
	 * A test that JUnit would skip fails instead when its policy cannot be applied
	 * while its instance is built, because the instance is not built unguarded.
	 */
	@Test
	void disabledTestFailsWhenItsPreparationFails() throws ReflectiveOperationException {
		runFixture(DisabledTestFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.skipped(0).failed(1));

		assertEquals(List.of(), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/**
	 * What a later condition skips fails nothing, neither by its static initialiser
	 * nor by a policy that cannot be applied.
	 *
	 * @param fixture the skipped class, or the class with the skipped test
	 */
	@ParameterizedTest
	@ValueSource(classes = { SkippedInitialiserFixture.class, SkippedTemplateFixture.class,
			SkippedTemplateClassFixture.class })
	void whatALaterConditionSkipsFailsNothing(Class<?> fixture) throws ReflectiveOperationException {
		EngineExecutionResults results = runFixture(fixture);

		assertEquals(0, results.allEvents().failed().count());
		assertEquals(1, results.allEvents().skipped().count());
		assertEquals(List.of(), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/**
	 * Without the skipping condition, the same initialiser fails its class and the
	 * same policy its template test.
	 *
	 * @param fixture the class
	 */
	@ParameterizedTest
	@ValueSource(classes = { BrokenInitialiserFixture.class, BrokenTemplateFixture.class })
	void whatIsNotSkippedReportsTheFailure(Class<?> fixture) throws ReflectiveOperationException {
		assertEquals(1, runFixture(fixture).containerEvents().failed().count());
		assertEquals(List.of(), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/** A deactivated policy lifts the checks only while its set-up or test runs. */
	@Test
	void aDeactivatedPolicyLiftsTheChecksOnlyInItsPhases() throws ReflectiveOperationException {
		runFixture(DeactivatedSetUpFixture.class);

		assertEquals(List.of("set-up=true", "before the instance=false", "test=true"), OBSERVATIONS);
		assertFalse(JavaAOPTestCaseSettings.isSupervisionSuspended());
	}

	/** A test skipped after its constructor leaves no allowance behind. */
	@Test
	void aTestSkippedAfterItsConstructorLeavesNoAllowance() throws ReflectiveOperationException {
		Field allowedReads = Class.forName(SETTINGS).getDeclaredField(ALLOWED_READS);
		allowedReads.setAccessible(true);
		allowedReads.set(null, new String[] { "allowed.txt" });

		runFixture(SkippedAfterItsConstructorFixture.class);

		assertNull(allowedReads.get(null));
		assertFalse(isGuardArmed());
	}

	/**
	 * The failing preparation still fails a test that runs, and the test body does
	 * not run.
	 */
	@Test
	void failingPreparationStillFailsATestThatRuns() throws ReflectiveOperationException {
		runFixture(EnabledTestFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.started(1).failed(1));

		assertEquals(List.of(), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/**
	 * An interceptor outside this extension that fails a setup method must not
	 * leave the guard armed.
	 */
	@Test
	void outerInterceptorFailingTheSetupMethodDoesNotLeaveTheGuardArmed() throws ReflectiveOperationException {
		runFixture(OuterInterceptorFailureFixture.class).testEvents()
				.assertStatistics(statistics -> statistics.started(1).failed(1));

		assertEquals(List.of("beforeEach=true"), OBSERVATIONS);
		assertFalse(isGuardArmed(), "the guard must be closed after the test has failed");
	}

	/**
	 * Several setup methods, inherited ones included, all run armed and share one
	 * preparation.
	 */
	@Test
	void inheritedAndOwnSetupMethodsRunArmedWithOnePreparation() throws ReflectiveOperationException {
		runFixture(MultipleSetupFixture.class);

		assertEquals(List.of("inheritedSetup=true", "ownSetup=true", "test=true"), OBSERVATIONS);
		assertEquals(2, ENGINE_PREPARATIONS.get(),
				"one for the constructor, one shared by the setup methods and the test");
		assertFalse(isGuardArmed());
	}

	/**
	 * A nested class runs its setup method and test armed, and closes the guard.
	 */
	@Test
	void nestedClassRunsArmedAndClosesTheGuard() throws ReflectiveOperationException {
		runFixture(NestedFixture.class).testEvents().assertStatistics(statistics -> statistics.succeeded(1));

		assertEquals(List.of("innerBeforeEach=true", "innerTest=true"), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/**
	 * Enabled parallel execution, spelled in any case JUnit accepts, fails the test
	 * before its constructor, setup method or body runs.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "true", "TRUE" })
	void enabledParallelExecutionIsRefusedBeforeTheConstructorRuns(String enabled) throws ReflectiveOperationException {
		assertRefusedBeforeAnyPhaseRuns(ConstructorSetupAndTestFixture.class, enabled);
	}

	/**
	 * Enabled parallel execution fails the test before a test instance factory
	 * builds its instance.
	 */
	@Test
	void enabledParallelExecutionIsRefusedBeforeATestInstanceFactoryRuns() throws ReflectiveOperationException {
		assertRefusedBeforeAnyPhaseRuns(FactoryBuiltFixture.class, "true");
	}

	/**
	 * Runs the fixture with parallel execution set as given, while another test's
	 * setting is armed, and checks that its one test failed with the refusal, that
	 * no phase ran and that nothing was reset or armed.
	 */
	private static void assertRefusedBeforeAnyPhaseRuns(Class<?> fixture, String enabled)
			throws ReflectiveOperationException {
		try {
			runFixture(fixture, Map.of(PARALLEL_EXECUTION_ENABLED, enabled), OTHER_TEST_POLICY).testEvents()
					.assertThatEvents()
					.haveExactly(1, event(test(), finishedWithFailure(instanceOf(SecurityException.class),
							message(text -> text.contains(PARALLEL_EXECUTION_ENABLED)))));

			assertEquals(List.of(), OBSERVATIONS);
			assertEquals(0, ENGINE_PREPARATIONS.get(), "the guard must never have been armed");
			assertEquals(OTHER_TEST_POLICY, restrictedPackageField().get(null),
					"the setting of another test must be neither reset nor replaced");
		} finally {
			restrictedPackageField().set(null, null);
		}
	}

	/**
	 * Enabled parallel execution fails the class before its class setup and
	 * teardown methods run.
	 */
	@Test
	void enabledParallelExecutionIsRefusedBeforeTheClassSetupMethodRuns() throws ReflectiveOperationException {
		try {
			runFixture(SetupPhasesFixture.class, Map.of(PARALLEL_EXECUTION_ENABLED, "true"), OTHER_TEST_POLICY)
					.containerEvents().assertThatEvents().haveExactly(1, event(container(SetupPhasesFixture.class),
							finishedWithFailure(instanceOf(SecurityException.class))));

			assertEquals(List.of(), OBSERVATIONS);
			assertEquals(0, ENGINE_PREPARATIONS.get(), "the guard must never have been armed");
			assertEquals(OTHER_TEST_POLICY, restrictedPackageField().get(null),
					"the setting of another test must be neither reset nor replaced");
		} finally {
			restrictedPackageField().set(null, null);
		}
	}

	/**
	 * Parallel execution set to false, or to a value JUnit reads as false, leaves
	 * every phase armed as when the setting is absent.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "false", "yes" })
	void disabledParallelExecutionLeavesEveryPhaseArmed(String enabled) throws ReflectiveOperationException {
		runFixture(SetupPhasesFixture.class, Map.of(PARALLEL_EXECUTION_ENABLED, enabled), null).testEvents()
				.assertStatistics(statistics -> statistics.started(1).succeeded(1));

		assertEquals(List.of("beforeAll=true", "constructor=true", "beforeEach=true", "test=true", "afterEach=true",
				"afterAll=true"), OBSERVATIONS);
		assertFalse(isGuardArmed());
	}

	/**
	 * A failed class transformation that is still unreported is reported when the
	 * guard closes after the test, with the recorded failure as its cause.
	 */
	@Test
	void pendingTransformationFailureIsReportedAfterTheTest() throws Throwable {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		IllegalStateException cause = new IllegalStateException("transformation failed");
		extension.beforeTestExecution(context);

		withPendingTransformationFailure(cause, () -> {
			SecurityException reported = assertThrows(SecurityException.class,
					() -> extension.afterTestExecution(context));
			assertSame(cause, reported.getCause());
		});
	}

	/**
	 * After a call that finished, a failed class transformation is reported as the
	 * failure of the call.
	 */
	@Test
	void pendingTransformationFailureFailsAFinishedCall() throws Throwable {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		IllegalStateException cause = new IllegalStateException("transformation failed");

		withPendingTransformationFailure(cause, () -> {
			SecurityException reported = assertThrows(SecurityException.class,
					() -> extension.interceptGenericInvocation(() -> "result", context, Optional.empty()));
			assertSame(cause, reported.getCause());
		});
	}

	/**
	 * After a call that failed, its own failure is reported, with the failed class
	 * transformation attached as a suppressed failure.
	 */
	@Test
	void pendingTransformationFailureIsAttachedToAFailedCall() throws Throwable {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		IllegalStateException cause = new IllegalStateException("transformation failed");
		IllegalArgumentException failure = new IllegalArgumentException("test failed");

		withPendingTransformationFailure(cause, () -> {
			IllegalArgumentException reported = assertThrows(IllegalArgumentException.class,
					() -> extension.interceptGenericInvocation(() -> {
						throw failure;
					}, context, Optional.empty()));
			assertSame(failure, reported);
			assertEquals(1, reported.getSuppressed().length);
			assertSame(cause, reported.getSuppressed()[0].getCause());
		});
	}

	/**
	 * A failing setup method closes the guard, and a failed class transformation
	 * found while closing is attached to the setup failure.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void pendingTransformationFailureIsAttachedToAFailedSetupMethod() throws Throwable {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		IllegalStateException cause = new IllegalStateException("transformation failed");
		IllegalArgumentException failure = new IllegalArgumentException("setup failed");

		withPendingTransformationFailure(cause, () -> {
			IllegalArgumentException reported = assertThrows(IllegalArgumentException.class,
					() -> extension.interceptBeforeEachMethod(() -> {
						throw failure;
					}, mock(ReflectiveInvocationContext.class), context));
			assertSame(failure, reported);
			assertEquals(1, reported.getSuppressed().length);
			assertSame(cause, reported.getSuppressed()[0].getCause());
		});
	}

	/**
	 * A preparation that asks for preparation again for the same context does not
	 * start a second one.
	 */
	@Test
	void reentrantPreparationPreparesOnce() throws Exception {
		AtomicInteger preparations = new AtomicInteger();
		ExtensionContext context = contextWithStore();
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			/** Counts the preparation and asks for it again from inside. */
			@Override
			void prepareSecurity(ExtensionContext extensionContext) {
				preparations.incrementAndGet();
				try {
					beforeTestExecution(extensionContext);
				} catch (Exception exception) {
					throw new IllegalStateException(exception);
				}
			}
		};

		extension.beforeTestExecution(context);

		assertEquals(1, preparations.get());
	}

	/**
	 * Builds an extension whose preparation does nothing, so the tests can watch
	 * opening and closing the guard alone.
	 *
	 * @return the extension
	 */
	private static JupiterSecurityExtension nonArmingExtension() {
		return new JupiterSecurityExtension() {
			/** Does nothing. */
			@Override
			void prepareSecurity(ExtensionContext context) {
			}
		};
	}

	/**
	 * Runs a step while the instrumentation agent holds an unreported failed class
	 * transformation with the given cause, and puts back what it held before.
	 *
	 * @param cause the cause of the failed transformation
	 * @param step  the step
	 * @throws Throwable what the step throws
	 */
	private static void withPendingTransformationFailure(Throwable cause, Executable step) throws Throwable {
		AtomicReference<Object> pending = pendingTransformationFailure();
		Object saved = pending.get();
		Class<?> failureType = Class.forName(JavaInstrumentationAgent.class.getName() + "$TransformationFailure");
		Constructor<?> constructor = failureType.getDeclaredConstructor(String.class, Throwable.class);
		constructor.setAccessible(true);
		pending.set(constructor.newInstance("example.Transformed", cause));
		try {
			step.execute();
		} finally {
			pending.set(saved);
		}
	}

	/**
	 * Gives the holder in which the instrumentation agent keeps an unreported
	 * failed class transformation.
	 *
	 * @return the holder
	 * @throws ReflectiveOperationException if the holder cannot be read
	 */
	@SuppressWarnings("unchecked")
	private static AtomicReference<Object> pendingTransformationFailure() throws ReflectiveOperationException {
		Field field = JavaInstrumentationAgent.class.getDeclaredField("TRANSFORMATION_FAILURE");
		field.setAccessible(true);
		return (AtomicReference<Object>) field.get(null);
	}

	/** Arms the marker setting as a prepared test would, ending no test. */
	private static void setRestrictedPackage(String value) {
		try {
			restrictedPackageField().set(null, value);
			settingsField("supervisionSuspended").set(null, false);
			settingsField("supervisionEndedOnThread").set(null, null);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * Whether the guard is armed: a package is set, no test has ended since, and
	 * the checks are not suspended.
	 */
	private static boolean isGuardArmed() throws ReflectiveOperationException {
		return restrictedPackageField().get(null) != null && settingsField("supervisionEndedOnThread").get(null) == null
				&& !Boolean.TRUE.equals(settingsField("supervisionSuspended").get(null));
	}

	private static Field restrictedPackageField() throws ReflectiveOperationException {
		return settingsField("restrictedPackage");
	}

	/** One field of the settings that the guard arms, made accessible. */
	private static Field settingsField(String name) throws ReflectiveOperationException {
		Class<?> settings = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings");
		Field field = settings.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	/**
	 * Builds a context with a store of its own and no parent store.
	 *
	 * @return the context
	 */
	private ExtensionContext contextWithStore() {
		return contextWithStore(null);
	}

	/**
	 * Builds a context with a store of its own that, like JUnit's, also reads the
	 * entries of the given parent store.
	 *
	 * @param parent the store of the parent context, or {@code null} for none
	 * @return the context
	 */
	private ExtensionContext contextWithStore(ExtensionContext.Store parent) {
		ExtensionContext context = mock(ExtensionContext.class);
		Map<Object, Object> values = new HashMap<>();
		storesToClose.add(values);
		ExtensionContext.Store store = new ExtensionContext.Store() {
			/** Reads an own entry, or else the parent's entry for the key. */
			@Override
			public Object get(Object key) {
				return values.containsKey(key) || parent == null ? values.get(key) : parent.get(key);
			}

			/** Reads the entry as {@link #get(Object)} does, cast to the given type. */
			@Override
			public <V> V get(Object key, Class<V> requiredType) {
				return requiredType.cast(get(key));
			}

			@Override
			public <K, V> Object getOrComputeIfAbsent(K key, Function<? super K, ? extends V> creator) {
				return values.computeIfAbsent(key, ignored -> creator.apply(key));
			}

			@Override
			public <K, V> Object computeIfAbsent(K key, Function<? super K, ? extends V> creator) {
				return getOrComputeIfAbsent(key, creator);
			}

			@Override
			public <K, V> V getOrComputeIfAbsent(K key, Function<? super K, ? extends V> creator,
					Class<V> requiredType) {
				return requiredType.cast(getOrComputeIfAbsent(key, creator));
			}

			@Override
			public <K, V> V computeIfAbsent(K key, Function<? super K, ? extends V> creator, Class<V> requiredType) {
				return getOrComputeIfAbsent(key, creator, requiredType);
			}

			@Override
			public void put(Object key, Object value) {
				values.put(key, value);
			}

			@Override
			public Object remove(Object key) {
				return values.remove(key);
			}

			@Override
			public <V> V remove(Object key, Class<V> requiredType) {
				return requiredType.cast(values.remove(key));
			}
		};
		when(context.getRoot()).thenReturn(context);
		when(context.getStore(org.mockito.ArgumentMatchers.any())).thenReturn(store);
		return context;
	}

	/**
	 * Arming first ends a test that was never closed, in both copies of the
	 * settings class: the one of the usual class loader and the one of the JVM's
	 * own class loader. Its allowances are gone, and this thread goes unchecked.
	 *
	 * @throws Exception if the settings cannot be read or written
	 */
	@Test
	void preparationEndsTheEarlierTestInBothSettingsCopiesBeforeArming() throws Exception {
		List<Object> seen = new ArrayList<>();
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			/** Records both copies of the settings when the policy would be applied. */
			@Override
			void prepareSecurity(ExtensionContext context) {
				seen.add(readSetting(appSettingsField(ALLOWED_READS)));
				seen.add(readSetting(bootSettingsField(ALLOWED_READS)));
				seen.add(readSetting(appSettingsField(ENDED_ON_THREAD)));
				seen.add(readSetting(bootSettingsField(ENDED_ON_THREAD)));
			}
		};
		List<Object> before = bothCopies();
		try {
			writeSetting(appSettingsField(ALLOWED_READS), new String[] { OTHER_TEST_POLICY });
			writeSetting(bootSettingsField(ALLOWED_READS), new String[] { OTHER_TEST_POLICY });
			writeSetting(appSettingsField(ENDED_ON_THREAD), null);
			writeSetting(bootSettingsField(ENDED_ON_THREAD), null);

			extension.beforeTestExecution(contextWithStore());

			assertEquals(Arrays.asList(null, null, Thread.currentThread(), Thread.currentThread()), seen);
		} finally {
			restoreBothCopies(before);
		}
	}

	/**
	 * A failed preparation also ends what it had already armed in the copy of the
	 * JVM's own class loader: its allowances are gone.
	 *
	 * @throws Exception if the settings cannot be read or written
	 */
	@Test
	void failedPreparationEndsTheTestInTheCopyOfTheJvmsOwnClassLoader() throws Exception {
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			/** Writes an allowance into the JVM's own copy, then fails. */
			@Override
			void prepareSecurity(ExtensionContext context) {
				writeSetting(bootSettingsField(ALLOWED_READS), new String[] { "stale" });
				throw new IllegalStateException("deliberate preparation failure");
			}
		};
		List<Object> before = bothCopies();
		try {
			assertThrows(IllegalStateException.class, () -> extension.beforeTestExecution(contextWithStore()));

			assertNull(readSetting(bootSettingsField(ALLOWED_READS)));
			assertSame(Thread.currentThread(), readSetting(bootSettingsField(ENDED_ON_THREAD)));
		} finally {
			restoreBothCopies(before);
		}
	}

	/**
	 * Closing the guard after the test ends it in both copies of the settings
	 * class: the allowances are gone, and this thread goes unchecked.
	 *
	 * @throws Exception if the settings cannot be read or written
	 */
	@Test
	void closingEndsTheTestInBothSettingsCopies() throws Exception {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		extension.beforeTestExecution(context);
		List<Object> before = bothCopies();
		try {
			writeSetting(appSettingsField(ALLOWED_READS), new String[] { "armed" });
			writeSetting(bootSettingsField(ALLOWED_READS), new String[] { "armed" });

			extension.afterTestExecution(context);

			assertNull(readSetting(appSettingsField(ALLOWED_READS)));
			assertNull(readSetting(bootSettingsField(ALLOWED_READS)));
			assertSame(Thread.currentThread(), readSetting(appSettingsField(ENDED_ON_THREAD)));
			assertSame(Thread.currentThread(), readSetting(bootSettingsField(ENDED_ON_THREAD)));
		} finally {
			restoreBothCopies(before);
		}
	}

	/**
	 * A test method is armed even while the guard of its class is armed, because a
	 * method must never take the state of its class as its own.
	 *
	 * @throws Throwable if a step fails
	 */
	@Test
	void aTestMethodDoesNotTakeTheGuardStateOfItsClass() throws Throwable {
		AtomicInteger preparations = new AtomicInteger();
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			/** Counts the preparation. */
			@Override
			void prepareSecurity(ExtensionContext context) {
				preparations.incrementAndGet();
			}
		};
		ExtensionContext classContext = contextWithStore();
		ExtensionContext methodContext = contextWithStore(classContext.getStore(ExtensionContext.Namespace.GLOBAL));
		when(methodContext.getTestMethod()).thenReturn(Optional.of(EngineFixture.class.getDeclaredMethod("ordinary")));

		extension.interceptGenericInvocation(() -> {
			extension.beforeTestExecution(methodContext);
			return null;
		}, classContext, Optional.empty());

		assertEquals(2, preparations.get());
	}

	/**
	 * When ending the test after a failed preparation fails as well, the
	 * preparation's failure is reported with that failure attached to it.
	 */
	@Test
	void aResetFailingAfterAFailedPreparationIsAttachedToTheFailure() {
		writeSetting(appSettingsField(ENDED_ON_THREAD), null);
		AtomicInteger resets = new AtomicInteger();
		ClassLoader standIn = loaderWithStandInSettings(() -> {
			if (resets.incrementAndGet() > 1) {
				throw new IllegalStateException("deliberate reset failure");
			}
		});
		IllegalStateException failure = new IllegalStateException("deliberate preparation failure");
		JupiterSecurityExtension extension = new JupiterSecurityExtension() {
			/** Fails. */
			@Override
			void prepareSecurity(ExtensionContext context) {
				throw failure;
			}
		};
		Thread thread = Thread.currentThread();
		ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(standIn);
		IllegalStateException reported;
		try {
			reported = assertThrows(IllegalStateException.class,
					() -> extension.beforeTestExecution(contextWithStore()));
		} finally {
			thread.setContextClassLoader(previous);
		}

		assertSame(failure, reported);
		assertEquals(1, reported.getSuppressed().length);
		assertInstanceOf(SecurityException.class, reported.getSuppressed()[0]);
	}

	/**
	 * A request to close the guard that arrives while it is closing does nothing,
	 * so the test is ended once.
	 *
	 * @throws Exception if a step fails
	 */
	@Test
	void closingAgainWhileClosingResetsOnce() throws Exception {
		JupiterSecurityExtension extension = nonArmingExtension();
		ExtensionContext context = contextWithStore();
		extension.beforeTestExecution(context);
		AtomicInteger resets = new AtomicInteger();
		ClassLoader standIn = loaderWithStandInSettings(() -> {
			if (resets.incrementAndGet() == 1) {
				try {
					extension.afterTestExecution(context);
				} catch (Exception unexpected) {
					throw new IllegalStateException(unexpected);
				}
			}
		});
		Thread thread = Thread.currentThread();
		ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(standIn);
		try {
			extension.afterTestExecution(context);
		} finally {
			thread.setContextClassLoader(previous);
		}

		assertEquals(1, resets.get());
	}

	/**
	 * Builds a class loader whose settings class is a stand-in: its method that
	 * ends a test runs the given step instead of ending anything, and the one that
	 * moves the exemption does nothing.
	 *
	 * @param endSupervision the step the method runs
	 * @return the class loader that holds the stand-in
	 */
	private static ClassLoader loaderWithStandInSettings(Runnable endSupervision) {
		return new ByteBuddy().subclass(Object.class).name(SETTINGS)
				.defineMethod("endSupervision", void.class, Visibility.PUBLIC, Ownership.STATIC)
				.intercept(MethodCall.run(endSupervision))
				.defineMethod("moveExemptionToCallingThread", void.class, Visibility.PUBLIC, Ownership.STATIC)
				.intercept(StubMethod.INSTANCE).make()
				.load(JupiterSecurityExtensionLifecycleTest.class.getClassLoader(),
						ClassLoadingStrategy.Default.CHILD_FIRST)
				.getLoaded().getClassLoader();
	}

	/**
	 * Reads a setting and turns a reflection failure into an assertion failure.
	 *
	 * @param field the setting
	 * @return its value
	 */
	private static Object readSetting(Field field) {
		try {
			return field.get(null);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * Writes a setting and turns a reflection failure into an assertion failure.
	 *
	 * @param field the setting
	 * @param value its new value
	 */
	private static void writeSetting(Field field, Object value) {
		try {
			field.set(null, value);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * Gives a setting of the settings copy in the JVM's own class loader, where the
	 * attached Ares agent placed it. Without the agent there is no such copy, and
	 * the test is skipped.
	 *
	 * @param name the setting
	 * @return the field
	 */
	private static Field bootSettingsField(String name) {
		try {
			Field field = Class.forName(SETTINGS, false, null).getDeclaredField(name);
			field.setAccessible(true);
			return field;
		} catch (ClassNotFoundException absent) {
			Assumptions.abort("the Ares agent is not attached, so there is no copy in the JVM's own class loader");
			throw new IllegalStateException(absent);
		} catch (NoSuchFieldException missing) {
			throw new AssertionError(missing);
		}
	}

	/**
	 * Gives a setting of the settings copy of the usual class loader.
	 *
	 * @param name the setting
	 * @return the field
	 */
	private static Field appSettingsField(String name) {
		try {
			return settingsField(name);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * Reads the read allowances and the thread that ended the last test, in both
	 * copies of the settings class.
	 *
	 * @return the four values, the usual copy first
	 */
	private static List<Object> bothCopies() {
		return Arrays.asList(readSetting(appSettingsField(ALLOWED_READS)),
				readSetting(bootSettingsField(ALLOWED_READS)), readSetting(appSettingsField(ENDED_ON_THREAD)),
				readSetting(bootSettingsField(ENDED_ON_THREAD)));
	}

	/**
	 * Writes back the values {@link #bothCopies()} read.
	 *
	 * @param values the four values, the usual copy first
	 */
	private static void restoreBothCopies(List<Object> values) {
		writeSetting(appSettingsField(ALLOWED_READS), values.get(0));
		writeSetting(bootSettingsField(ALLOWED_READS), values.get(1));
		writeSetting(appSettingsField(ENDED_ON_THREAD), values.get(2));
		writeSetting(bootSettingsField(ENDED_ON_THREAD), values.get(3));
	}
}
