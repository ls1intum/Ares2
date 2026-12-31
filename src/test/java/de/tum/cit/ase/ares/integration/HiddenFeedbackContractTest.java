package de.tum.cit.ase.ares.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.ReportingUtils;
import de.tum.cit.ase.ares.api.internal.SchedulingClockFixture;
import de.tum.cit.ase.ares.api.internal.TestGuardUtils;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.ClockedHiddenClassUsers;
import de.tum.cit.ase.ares.integration.testuser.FutureHiddenClassSetupUsers;
import de.tum.cit.ase.ares.integration.testuser.FutureHiddenConstructorUser;
import de.tum.cit.ase.ares.integration.testuser.FutureHiddenSetupUser;
import de.tum.cit.ase.ares.integration.testuser.HiddenCallbackFailureUser;
import de.tum.cit.ase.ares.integration.testuser.HiddenFeedbackUser;
import de.tum.cit.ase.ares.integration.testuser.HiddenLifecycleOutputUser;
import de.tum.cit.ase.ares.integration.testuser.HiddenSecurityCallbackFailureUser;
import de.tum.cit.ase.ares.integration.testuser.HiddenSourceUsers;
import de.tum.cit.ase.ares.integration.testuser.InheritedMixedVisibilityOutputUser;
import de.tum.cit.ase.ares.integration.testuser.InstructorCallbackHiddenUser;
import de.tum.cit.ase.ares.integration.testuser.MixedLifecycleRegressionUser;
import de.tum.cit.ase.ares.integration.testuser.MixedVisibilityOutputUser;
import de.tum.cit.ase.ares.integration.testuser.NestedHiddenLifecycleUser;
import de.tum.cit.ase.ares.integration.testuser.SharedHiddenVisibilityUsers;
import de.tum.cit.ase.ares.integration.testuser.UnsupervisedFailureUser;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Verifies the shared hidden-result contract through Jupiter and direct
 * reporting.
 */
@UserBased(HiddenFeedbackUser.class)
class HiddenFeedbackContractTest {

	/** Results of the supervised fixture class. */
	@UserTestResults
	private static Events tests;

	/** Hidden failures keep failed status and drop their throwable details. */
	@Test
	void hiddenFailureHasNoDiagnostics() {
		assertHiddenFailure("hiddenTestLeakingSecret");
		assertHiddenFailure("hiddenTestWithInternalAresError");
		assertHiddenFailure("hiddenTimeoutWithSecret");
	}

	/**
	 * A hidden test whose code aborts, here with a failed assumption, fails as a
	 * hidden failure without its private reason instead of being skipped.
	 */
	@Test
	void hiddenAbortFailsWithoutReason() {
		assertHiddenFailure("hiddenAbortWithSecret");
		assertHiddenFailure("hiddenAssumptionWithSecret");
	}

	/**
	 * Constructor, lifecycle, and custom-manager output stay off standard streams.
	 */
	@Test
	void hiddenLifecycleAndCustomIoHaveNoStreams() {
		HiddenLifecycleOutputUser.PHASES.clear();
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events lifecycle = EngineTestKit.engine("junit-jupiter")
					.selectors(selectClass(HiddenLifecycleOutputUser.class)).execute().testEvents();
			assertThat(lifecycle.failed().count()).isEqualTo(1);
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
		assertThat(HiddenLifecycleOutputUser.PHASES).containsExactly("beforeAll", "constructor", "beforeEach", "body",
				"afterEach", "afterAll");
		assertThat(output.toString(StandardCharsets.UTF_8)).doesNotContain("SECRET_HIDDEN_");
	}

	/** A mixed class with hidden tests suppresses shared lifecycle output. */
	@Test
	void mixedClassKeepsPublicBodyButHidesSharedLifecycle() {
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events mixed = EngineTestKit.engine("junit-jupiter").selectors(selectClass(MixedVisibilityOutputUser.class))
					.execute().testEvents();
			assertThat(mixed.failed().count()).isEqualTo(1);
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
		assertThat(output.toString(StandardCharsets.UTF_8)).contains("VISIBLE_PUBLIC_MIXED_BODY")
				.doesNotContain("SECRET_HIDDEN_MIXED");
	}

	/**
	 * Public setup diagnostics and hidden I/O assertions survive in a mixed class.
	 */
	@Test
	void mixedPerTestSetupKeepsItsOwnVisibilityAndRecording() {
		PrintStream previousOut = System.out;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		Events mixed;
		try {
			System.setOut(capture);
			mixed = EngineTestKit.engine("junit-jupiter").selectors(selectClass(MixedLifecycleRegressionUser.class))
					.execute().testEvents();
		} finally {
			System.setOut(previousOut);
			capture.close();
		}
		assertThat(mixed.succeeded().count()).isEqualTo(1);
		assertThat(mixed.failed().count()).isEqualTo(1);
		assertThat(mixed.failed().stream().findFirst().orElseThrow().getRequiredPayload(TestExecutionResult.class)
				.getThrowable().orElseThrow().getMessage()).contains("VISIBLE_PUBLIC_SETUP_FAILURE");
		assertThat(output.toString(StandardCharsets.UTF_8)).doesNotContain("SECRET_SHARED_SETUP");
	}

	/** Composed and inherited hidden methods protect shared class output. */
	@Test
	void composedAndInterfaceHiddenMethodsProtectSharedOutput() {
		assertSharedOutputHidden(selectClass(SharedHiddenVisibilityUsers.Composed.class), "SECRET_COMPOSED_SHARED");
		assertSharedOutputHidden(selectClass(SharedHiddenVisibilityUsers.Interface.class), "SECRET_INTERFACE_SHARED");
	}

	/**
	 * A hidden test a subclass overrides with a public one does not hide the
	 * subclass's shared output, since that class runs only public tests.
	 */
	@Test
	void anOverriddenHiddenMethodLeavesSharedOutputVisible() {
		assertThat(sharedOutputOf(selectClass(SharedHiddenVisibilityUsers.OverridesHidden.class)))
				.contains("VISIBLE_OVERRIDE_SHARED");
	}

	/**
	 * A hidden test inherited from a superclass, or from the more specific of two
	 * interfaces, hides shared output however the supertypes are declared, since
	 * that is the declaration JUnit runs.
	 */
	@Test
	void theInheritedDeclarationJUnitRunsDecidesSharedVisibility() {
		assertSharedOutputHidden(selectClass(SharedHiddenVisibilityUsers.SuperclassBeatsDefault.class),
				"SECRET_SUPERCLASS_SHARED");
		assertSharedOutputHidden(selectClass(SharedHiddenVisibilityUsers.SubinterfaceBeatsParent.class),
				"SECRET_SUBINTERFACE_SHARED");
	}

	/**
	 * A hidden test counts exactly when JUnit runs it, following Java's access
	 * rules: a package-private method in another package overrides nothing, a
	 * private one hides no default, and a protected override replaces the test.
	 */
	@Test
	void hiddenTestsFollowJavaOverridingRules() {
		assertAll(
				() -> assertThat(sharedOutputOf(
						selectClass(SharedHiddenVisibilityUsers.PackagePrivateDoesNotHideDefault.class), 1))
								.doesNotContain("SECRET_PACKAGE_PRIVATE_DEFAULT_SHARED"),
				() -> assertSharedOutputHidden(
						selectClass(SharedHiddenVisibilityUsers.PackagePrivateHiddenIsNotOverridden.class),
						"SECRET_PACKAGE_PRIVATE_SUPERCLASS_SHARED"),
				() -> assertSharedOutputHidden(selectClass(SharedHiddenVisibilityUsers.PrivateDoesNotHideDefault.class),
						"SECRET_PRIVATE_DEFAULT_SHARED"),
				() -> assertThat(sharedOutputOf(
						selectClass(SharedHiddenVisibilityUsers.ProtectedOverrideReplacesHidden.class), 1))
								.contains("VISIBLE_PROTECTED_OVERRIDE_SHARED"));
	}

	/** Runs one mixed fixture and checks that its shared marker stayed private. */
	private static void assertSharedOutputHidden(org.junit.platform.engine.discovery.ClassSelector fixture,
			String marker) {
		assertThat(sharedOutputOf(fixture)).doesNotContain(marker);
	}

	/** Runs a fixture whose two tests pass and returns what it printed. */
	private static String sharedOutputOf(org.junit.platform.engine.discovery.ClassSelector fixture) {
		return sharedOutputOf(fixture, 2);
	}

	/**
	 * Runs a fixture, checks how many of its tests passed and returns its output.
	 */
	private static String sharedOutputOf(org.junit.platform.engine.discovery.ClassSelector fixture, long passing) {
		PrintStream previousOut = System.out;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			Events events = EngineTestKit.engine("junit-jupiter").selectors(fixture).execute().testEvents();
			assertThat(events.succeeded().count()).isEqualTo(passing);
		} finally {
			System.setOut(previousOut);
			capture.close();
		}
		return output.toString(StandardCharsets.UTF_8);
	}

	/** Inherited hidden methods also protect shared class lifecycle output. */
	@Test
	void inheritedHiddenMethodHidesSharedLifecycle() {
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events inherited = EngineTestKit.engine("junit-jupiter")
					.selectors(selectClass(InheritedMixedVisibilityOutputUser.class)).execute().testEvents();
			assertThat(inherited.failed().count()).isEqualTo(1);
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
		assertThat(output.toString(StandardCharsets.UTF_8)).contains("VISIBLE_PUBLIC_MIXED_BODY")
				.doesNotContain("SECRET_HIDDEN_MIXED");
	}

	/**
	 * A hidden test two {@code @Nested} levels down makes the outer class setup and
	 * teardown hidden too.
	 */
	@Test
	void nestedHiddenTestHidesTheOuterLifecycle() {
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events nested = EngineTestKit.engine("junit-jupiter")
					.selectors(selectClass(NestedHiddenLifecycleUser.class)).execute().testEvents();
			assertThat(nested.failed().count()).isEqualTo(1);
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
		assertThat(output.toString(StandardCharsets.UTF_8)).contains("VISIBLE_NESTED_PUBLIC_BODY")
				.doesNotContain("SECRET_NESTED");
	}

	/**
	 * Before the deadline a hidden test's constructor is held back, so its failure
	 * and its output never happen and the test fails with the scheduling message.
	 */
	@Test
	void futureConstructorIsHeldBack() {
		FutureHiddenConstructorUser.bodyRan = false;
		FutureHiddenConstructorUser.constructorRan = false;
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events future = EngineTestKit.engine("junit-jupiter")
					.selectors(selectClass(FutureHiddenConstructorUser.class)).execute().testEvents();
			assertThat(future.failed().count()).isEqualTo(1);
			assertSchedulingFailure(future);
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
		assertThat(FutureHiddenConstructorUser.constructorRan).isFalse();
		assertThat(FutureHiddenConstructorUser.bodyRan).isFalse();
		assertThat(output.toString(StandardCharsets.UTF_8)).doesNotContain("SECRET_FUTURE_CONSTRUCTOR");
	}

	/**
	 * Before the deadline a hidden test's own setup and teardown do not run, and
	 * the test fails with the scheduling message.
	 */
	@Test
	void futureSetupAndTeardownAreHeldBack() {
		FutureHiddenSetupUser.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(FutureHiddenSetupUser.class))
				.execute().testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertSchedulingFailure(events);
		assertThat(FutureHiddenSetupUser.PHASES).isEmpty();
	}

	/**
	 * Before the deadline, a hidden template test or template class fails once with
	 * the scheduling message, and JUnit never reads its argument source.
	 */
	@Test
	void aFutureHiddenTemplateReadsNoArguments() {
		for (Class<?> fixture : List.of(HiddenSourceUsers.FutureSource.class, HiddenSourceUsers.FutureRepeated.class,
				HiddenSourceUsers.FutureClassSource.class)) {
			HiddenSourceUsers.sourceRan = false;
			ConsoleRun run = runOnCapturedConsole(fixture);
			assertThat(run.events().failed().count()).as(fixture.getSimpleName()).isEqualTo(1);
			assertSchedulingFailure(run.events());
			assertThat(HiddenSourceUsers.sourceRan).as(fixture.getSimpleName()).isFalse();
			assertThat(run.console()).doesNotContain("SECRET");
		}
	}

	/**
	 * After the deadline, a hidden template's argument source runs without showing
	 * its output, while public tests and sources keep theirs.
	 */
	@Test
	void aHiddenTemplatesArgumentSourcePrintsNothing() {
		ConsoleRun hidden = runOnCapturedConsole(HiddenSourceUsers.PastSource.class);
		assertThat(hidden.events().failed().count()).isZero();
		assertThat(hidden.console()).doesNotContain("SECRET");
		assertThat(runOnCapturedConsole(HiddenSourceUsers.PublicSource.class).console()).contains("VISIBLE_SOURCE");
		ConsoleRun mixed = runOnCapturedConsole(HiddenSourceUsers.MixedClassSource.class);
		assertThat(mixed.events().failed().count()).isZero();
		assertThat(mixed.console()).contains("VISIBLE_BODY").doesNotContain("SECRET");
		ConsoleRun nested = runOnCapturedConsole(HiddenSourceUsers.NestedClassSource.class);
		assertThat(nested.events().failed().count()).isZero();
		assertThat(nested.console()).contains("VISIBLE_SETUP").doesNotContain("SECRET");
	}

	/**
	 * A hidden factory that fails while JUnit reads its tests shows only the fixed
	 * text, and a public one keeps its own.
	 */
	@Test
	void aLateFactoryFailureIsHidden() {
		List<Throwable> hidden = failures(runOnCapturedConsole(HiddenSourceUsers.LateHiddenFactories.class).events());
		assertThat(hidden).hasSize(3).allSatisfy(HiddenFeedbackContractTest::assertNoThrowableDetails);
		assertThat(failures(runOnCapturedConsole(HiddenSourceUsers.LatePublicFactory.class).events())).singleElement()
				.satisfies(failure -> assertThat(failure).hasMessageContaining("VISIBLE_LATE"));
	}

	/**
	 * The result of a run and what it printed.
	 *
	 * @param events  all events of the run.
	 * @param console what reached the console.
	 */
	private record ConsoleRun(Events events, String console) {
	}

	/**
	 * Runs a fixture class while recording the console.
	 *
	 * @param fixture the fixture class.
	 * @return the events and the console text
	 */
	private static ConsoleRun runOnCapturedConsole(Class<?> fixture) {
		PrintStream previousOut = System.out;
		PrintStream previousErr = System.err;
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8);
		try {
			System.setOut(capture);
			System.setErr(capture);
			Events events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute().allEvents();
			return new ConsoleRun(events, output.toString(StandardCharsets.UTF_8));
		} finally {
			System.setOut(previousOut);
			System.setErr(previousErr);
			capture.close();
		}
	}

	/**
	 * Lists the failures of a run.
	 *
	 * @param events the events of the run.
	 * @return the failures
	 */
	private static List<Throwable> failures(Events events) {
		return events.failed().stream().map(event -> event.getRequiredPayload(TestExecutionResult.class))
				.map(result -> result.getThrowable().orElseThrow()).toList();
	}

	/** Inside the early-run window a hidden test's own phases all run. */
	@Test
	void earlyRunWindowRunsSetupAndTeardown() {
		FutureHiddenSetupUser.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenSetupUser.EarlyRun.class)).execute().testEvents();
		assertThat(events.succeeded().count()).isEqualTo(1);
		assertThat(FutureHiddenSetupUser.PHASES).containsExactly("constructor", "beforeEach", "body", "afterEach");
	}

	/**
	 * Before the deadline of a class whose tests are all hidden, its static
	 * {@code @BeforeAll} and {@code @AfterAll} do not run, and each test fails with
	 * the scheduling message, nested tests included.
	 */
	@Test
	void futureHiddenClassSkipsItsSharedPhases() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.StaticPhases.class)).execute().testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertSchedulingFailure(events);
		Events nested = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.HiddenNested.class)).execute().testEvents();
		assertThat(nested.failed().count()).isEqualTo(2);
		assertSchedulingFailure(nested);
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
	}

	/**
	 * Before the deadline of a class whose tests are all hidden, its shared
	 * instance is not built, and the class fails with the scheduling message.
	 */
	@Test
	void futureHiddenClassBuildsNoSharedInstance() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.SharedInstance.class)).execute();
		assertThat(results.testEvents().succeeded().count()).isZero();
		assertSchedulingFailure(results.containerEvents());
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
	}

	/**
	 * A public test that JUnit never runs, because it or its nested class is
	 * disabled, does not let the shared phases of a hidden class run.
	 */
	@Test
	void aDisabledPublicTestKeepsTheSharedPhasesBack() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.WithDisabledPublicCase.class)).execute()
				.testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertSchedulingFailure(events);
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
	}

	/**
	 * A public test in a nested class JUnit does not run, an abstract or a static
	 * one, does not let the shared phases of a hidden class run.
	 */
	@Test
	void aPublicTestInANestedClassJUnitSkipsKeepsTheSharedPhasesBack() {
		for (Class<?> fixture : List.of(FutureHiddenClassSetupUsers.WithAbstractPublicNested.class,
				FutureHiddenClassSetupUsers.WithStaticPublicNested.class)) {
			FutureHiddenClassSetupUsers.PHASES.clear();
			Events events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute()
					.testEvents();
			assertThat(events.succeeded().count()).as(fixture.getSimpleName()).isZero();
			assertSchedulingFailure(events);
			assertThat(FutureHiddenClassSetupUsers.PHASES).as(fixture.getSimpleName()).isEmpty();
		}
	}

	/**
	 * Of two nested classes of one name, the subclass's and the inherited one, only
	 * the one JUnit runs decides: an inherited public test JUnit skips keeps the
	 * shared phases back, and the subclass's public test lets them run.
	 */
	@Test
	void onlyTheNestedClassJUnitRunsDecidesForItsName() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events shadowed = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.ShadowingSubclass.class)).execute().testEvents();
		assertThat(shadowed.succeeded().count()).isZero();
		assertSchedulingFailure(shadowed);
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
		Events shadowing = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.PublicShadowingSubclass.class)).execute()
				.testEvents();
		assertThat(shadowing.succeeded().count()).isEqualTo(1);
		assertSchedulingFailure(shadowing);
		assertThat(FutureHiddenClassSetupUsers.PHASES).containsExactly("beforeAll", "innerPublicBody", "afterAll");
	}

	/**
	 * An inherited nested class of its own name with a public test lets the shared
	 * phases of a hidden class run, as JUnit runs it.
	 */
	@Test
	void anInheritedPublicNestedTestKeepsTheSharedPhases() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.InheritingHiddenClass.class)).execute().testEvents();
		assertThat(events.succeeded().count()).isEqualTo(1);
		assertSchedulingFailure(events);
		assertThat(FutureHiddenClassSetupUsers.PHASES).containsExactly("beforeAll", "inheritedPublicBody", "afterAll");
	}

	/** Puts the system clock back after a test that moved it. */
	@AfterEach
	void resetTheSchedulingClock() {
		SchedulingClockFixture.reset();
	}

	/**
	 * A hidden class admitted inside its early-run window keeps that decision when
	 * the window closes mid-class: its later test and its teardown still run.
	 */
	@Test
	void anAdmittedClassStaysAdmittedWhenItsWindowCloses() {
		Events events = runWithMovingClock(ClockedHiddenClassUsers.ClosingWindow.class);
		assertThat(events.succeeded().count()).isEqualTo(2);
		assertThat(ClockedHiddenClassUsers.PHASES).containsExactly("beforeAll", "first", "second", "afterAll");
	}

	/**
	 * A hidden class without shared setup is admitted at its first test, so its
	 * teardown runs even though its window has closed by then.
	 */
	@Test
	void aClassWithoutSharedSetupStillRunsItsTeardown() {
		Events events = runWithMovingClock(ClockedHiddenClassUsers.ClosingWindowWithoutSetup.class);
		assertThat(events.succeeded().count()).isEqualTo(2);
		assertThat(ClockedHiddenClassUsers.PHASES).containsExactly("first", "second", "afterAll");
	}

	/**
	 * A hidden class refused before its deadline stays refused when the deadline
	 * passes mid-class: every test fails with the scheduling message, and neither
	 * its setup nor its teardown runs.
	 */
	@Test
	void aRefusedClassStaysRefusedWhenItsDeadlinePasses() {
		Events events = runWithMovingClock(ClockedHiddenClassUsers.PassingDeadline.class);
		assertThat(events.failed().count()).isEqualTo(2);
		assertThat(events.failed().stream()).allSatisfy(
				failed -> assertThat(failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow())
						.hasMessage(Messages.localized("test_guard.hidden_test_before_deadline_message", TestGuardUtils
								.deadlineInMessages(TestGuardUtils.parseDeadline(ClockedHiddenClassUsers.DEADLINE)))));
		assertThat(ClockedHiddenClassUsers.PHASES).isEmpty();
	}

	/**
	 * Runs a clocked fixture class with the clock at its start time, moved past its
	 * dates after its first test.
	 *
	 * @param fixture the fixture class.
	 * @return its test events
	 */
	private static Events runWithMovingClock(Class<?> fixture) {
		ClockedHiddenClassUsers.PHASES.clear();
		SchedulingClockFixture.use(Clock.fixed(ClockedHiddenClassUsers.START, ZoneOffset.UTC));
		return EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute().testEvents();
	}

	/**
	 * A nested class with plain tests, hidden through its enclosing class, builds
	 * no shared instance and runs no shared phase before its own deadline.
	 */
	@Test
	void aNestedClassHiddenByItsEnclosingClassHoldsBackItsSharedPhases() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.HiddenByEnclosingClass.class)).execute();
		assertThat(results.testEvents().succeeded().count()).isZero();
		assertSchedulingFailure(results.containerEvents());
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
	}

	/**
	 * A hidden class whose every test is disabled runs no shared phase and builds
	 * no shared instance before its deadline, since no test needs them; a shared
	 * instance refused fails the class with the scheduling message.
	 */
	@Test
	void aHiddenClassWithOnlyDisabledTestsRunsNoSharedPhase() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(FutureHiddenClassSetupUsers.AllDisabled.class))
				.execute();
		EngineExecutionResults shared = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.AllDisabledSharedInstance.class)).execute();
		assertSchedulingFailure(shared.containerEvents());
		assertThat(FutureHiddenClassSetupUsers.PHASES).isEmpty();
	}

	/** Inside the early-run window a hidden class's shared phases all run. */
	@Test
	void earlyRunWindowRunsSharedPhases() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.EarlyRun.class)).execute().testEvents();
		assertThat(events.succeeded().count()).isEqualTo(1);
		assertThat(FutureHiddenClassSetupUsers.PHASES).containsExactly("constructor", "beforeAll", "body", "afterAll");
	}

	/**
	 * A hidden test that may run, or a public test, lets the shared phases run,
	 * while a hidden test still before its deadline is held back.
	 */
	@Test
	void aTestThatMayRunKeepsTheSharedPhases() {
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events due = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.OneTestDue.class)).execute().testEvents();
		assertThat(due.succeeded().count()).isEqualTo(1);
		assertSchedulingFailure(due);
		assertThat(FutureHiddenClassSetupUsers.PHASES).containsExactly("beforeAll", "dueBody", "afterAll");
		FutureHiddenClassSetupUsers.PHASES.clear();
		Events mixed = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(FutureHiddenClassSetupUsers.WithPublicCase.class)).execute().testEvents();
		assertThat(mixed.succeeded().count()).isEqualTo(1);
		assertSchedulingFailure(mixed);
		assertThat(FutureHiddenClassSetupUsers.PHASES).containsExactly("beforeAll", "publicBody", "afterAll");
	}

	/** Asserts every failure carries the hidden test's scheduling message. */
	private static void assertSchedulingFailure(Events events) {
		assertThat(events.failed().stream()).isNotEmpty().allSatisfy(
				failed -> assertThat(failed.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow())
						.isInstanceOf(SecurityException.class)
						.hasMessage(Messages.localized("test_guard.hidden_test_before_deadline_message", TestGuardUtils
								.deadlineInMessages(TestGuardUtils.parseDeadline("2999-01-01 00:00 UTC")))));
	}

	/** A hidden callback failure is redacted before JUnit receives it. */
	@Test
	void hiddenIoCallbackFailureHasNoDiagnostics() {
		HiddenCallbackFailureUser.callbackRan = false;
		Events events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(HiddenCallbackFailureUser.class))
				.execute().testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertThat(HiddenCallbackFailureUser.callbackRan).isTrue();
		assertNoThrowableDetails(events.failed().stream().findFirst().orElseThrow()
				.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow());
	}

	/** A hidden policy callback failure is redacted before JUnit receives it. */
	@Test
	void hiddenSecurityCallbackFailureHasNoDiagnostics() {
		HiddenSecurityCallbackFailureUser.bodyRan = false;
		Events events = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(HiddenSecurityCallbackFailureUser.class)).execute().testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertThat(HiddenSecurityCallbackFailureUser.bodyRan).isFalse();
		assertNoThrowableDetails(events.failed().stream().findFirst().orElseThrow()
				.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow());
	}

	/**
	 * An instructor's own extension that fails before a hidden test keeps its text,
	 * because Ares does not wrap other extensions' callbacks.
	 */
	@Test
	void instructorCallbackFailureKeepsItsText() {
		Events events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(InstructorCallbackHiddenUser.class))
				.execute().testEvents();
		assertThat(events.failed().count()).isEqualTo(1);
		assertThat(events.failed().stream().findFirst().orElseThrow().getRequiredPayload(TestExecutionResult.class)
				.getThrowable().orElseThrow().getMessage()).isEqualTo("INSTRUCTOR_CALLBACK_TEXT");
	}

	/** A plain JUnit test without Ares keeps its failure text and its output. */
	@Test
	void unsupervisedTestIsNotRedacted() {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		PrintStream previousOut = System.out;
		Events events;
		try (PrintStream capture = new PrintStream(output, true, StandardCharsets.UTF_8)) {
			System.setOut(capture);
			events = EngineTestKit.engine("junit-jupiter").selectors(selectClass(UnsupervisedFailureUser.class))
					.execute().testEvents();
		} finally {
			System.setOut(previousOut);
		}
		assertThat(events.failed().stream().findFirst().orElseThrow().getRequiredPayload(TestExecutionResult.class)
				.getThrowable().orElseThrow().getMessage()).isEqualTo("PLAIN_FAILURE_TEXT");
		assertThat(output.toString(StandardCharsets.UTF_8)).contains("PLAIN_OUTPUT");
	}

	/** A public result retains the message needed by students. */
	@Test
	void publicFailureRetainsDiagnostics() {
		TestExecutionResult result = result("publicTestWithVisibleMessage");
		assertEquals(TestExecutionResult.Status.FAILED, result.getStatus());
		assertThat(result.getThrowable().orElseThrow().getMessage()).contains("VISIBLE_PUBLIC_MESSAGE");
		assertThat(result("publicTestWithInternalAresError").getThrowable().orElseThrow().getMessage())
				.contains("Please contact your instructor");
		assertThat(result("publicTestWithStudentSecurityError").getThrowable().orElseThrow().getMessage())
				.contains("Unable to make field accessible");
	}

	/**
	 * A future hidden test fails with the scheduling message naming its deadline.
	 */
	@Test
	void futureDeadlineReportsTheDeadline() {
		TestExecutionResult result = result("futureHiddenMethod");
		assertEquals(TestExecutionResult.Status.FAILED, result.getStatus());
		assertThat(result.getThrowable().orElseThrow().getMessage())
				.isEqualTo(inFixtureLocale(() -> Messages.localized("test_guard.hidden_test_before_deadline_message",
						TestGuardUtils.deadlineInMessages(TestGuardUtils.parseDeadline("2999-01-01 00:00")))));
	}

	/**
	 * A hidden internal fault is logged as one fixed line, without its text or
	 * stack.
	 */
	@Test
	void internalErrorLogsOnlyAFixedLineForAHiddenTest() {
		List<ILoggingEvent> logged = logOfHidden(
				new SecurityException("Reason: Ares-Code; JavaAOPTestCaseSettings; SECRET_HIDDEN_INTERNAL"));
		assertThat(logged).hasSize(1);
		assertThat(logged.get(0).getFormattedMessage())
				.isEqualTo("Ares internal error during a hidden test; details are withheld because the test is hidden")
				.doesNotContain("SECRET_HIDDEN_INTERNAL");
		assertNull(logged.get(0).getThrowableProxy());
	}

	/**
	 * A hidden internal fault in setup or an Ares callback is logged as the same
	 * fixed line, and a student's own failure there logs nothing.
	 */
	@Test
	void internalErrorInAHiddenCallbackLogsOnlyAFixedLine() {
		List<ILoggingEvent> logged = logOf(() -> ReportingUtils.redactHiddenLifecycleFailure(
				new SecurityException("Reason: Ares-Code; JavaAOPTestCaseSettings; SECRET_HIDDEN_INTERNAL")));
		assertThat(logged).hasSize(1);
		assertThat(logged.get(0).getFormattedMessage())
				.isEqualTo("Ares internal error during a hidden test; details are withheld because the test is hidden");
		assertNull(logged.get(0).getThrowableProxy());
		assertThat(logOf(() -> ReportingUtils.redactHiddenLifecycleFailure(new SecurityException("SECRET_STUDENT"))))
				.isEmpty();
	}

	/** A student's own security exception in a hidden test logs nothing. */
	@Test
	void studentSecurityErrorInAHiddenTestLogsNothing() {
		assertThat(logOfHidden(new SecurityException("SECRET_HIDDEN_STUDENT"))).isEmpty();
	}

	/** Runs a throwable through the hidden path and returns what was logged. */
	private static List<ILoggingEvent> logOfHidden(Throwable thrown) {
		TestContext context = mock(TestContext.class);
		when(context.findTestType()).thenReturn(Optional.of(TestType.HIDDEN));
		return logOf(() -> ReportingUtils.processThrowable(thrown, context));
	}

	/**
	 * Runs a redaction, checks that its result carries no details and returns what
	 * was logged.
	 */
	private static List<ILoggingEvent> logOf(Supplier<Throwable> redaction) {
		Logger logger = (Logger) LoggerFactory.getLogger(ReportingUtils.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			assertNoThrowableDetails(redaction.get());
			return List.copyOf(appender.list);
		} finally {
			logger.detachAppender(appender);
			appender.stop();
		}
	}

	/** Checks a hidden failure's result and sanitised throwable. */
	private static void assertHiddenFailure(String methodName) {
		TestExecutionResult result = result(methodName);
		assertEquals(TestExecutionResult.Status.FAILED, result.getStatus());
		assertNoThrowableDetails(result.getThrowable().orElseThrow(),
				inFixtureLocale(() -> Messages.localized("test_guard.hidden_test_failed")));
	}

	/**
	 * Checks that a hidden throwable from a test that runs in the default language
	 * carries only the fixed hidden text in that language.
	 */
	private static void assertNoThrowableDetails(Throwable throwable) {
		assertNoThrowableDetails(throwable, Messages.localized("test_guard.hidden_test_failed"));
	}

	/**
	 * Checks that a student-visible hidden throwable carries only the given fixed
	 * hidden text: no cause, no suppressed failure, no stack and nothing secret.
	 */
	private static void assertNoThrowableDetails(Throwable throwable, String hiddenText) {
		assertNotNull(throwable);
		assertThat(throwable.getMessage()).isEqualTo(hiddenText);
		assertNull(throwable.getCause());
		assertThat(throwable.getSuppressed()).isEmpty();
		assertThat(throwable.getStackTrace()).isEmpty();
		assertThat(throwable.toString()).doesNotContain("SECRET");
	}

	/**
	 * Builds an expected text in the language that {@code @UseLocale} sets for the
	 * fixture class, since its failures are worded in that language and not in the
	 * default language of the machine.
	 */
	private static String inFixtureLocale(Supplier<String> text) {
		return AdviceActionWording
				.inLocale(Locale.forLanguageTag(HiddenFeedbackUser.class.getAnnotation(UseLocale.class).value()), text);
	}

	/** Finds the finished result for a fixture method by its display name. */
	private static TestExecutionResult result(String methodName) {
		return tests.finished().stream()
				.filter(event -> event.getTestDescriptor().getDisplayName().startsWith(methodName)).findFirst()
				.orElseThrow().getRequiredPayload(TestExecutionResult.class);
	}
}
