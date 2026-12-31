package de.tum.cit.ase.ares.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.engine.descriptor.JupiterEngineDescriptor;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;
import org.junit.platform.testkit.engine.EventType;
import org.junit.platform.testkit.engine.Events;
import org.opentest4j.TestAbortedException;

import de.tum.cit.ase.ares.integration.testuser.FeedbackLevelLifecycleUsers;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves that a blocked action in a test's constructor or lifecycle method
 * follows the LOW feedback level like one in the test itself, and that a
 * failing setup gets the policy's message when only privileged failures are
 * reported.
 */
@UserBased({ FeedbackLevelLifecycleUsers.ConstructorRead.class, FeedbackLevelLifecycleUsers.BeforeEachRead.class,
		FeedbackLevelLifecycleUsers.AfterEachRead.class, FeedbackLevelLifecycleUsers.AfterAllRead.class })
class FeedbackLevelLifecycleTest {

	/** Results of the fixture classes. */
	@UserTestResults
	private static Events tests;

	/** The LOW text, in English. */
	private static final String LOW = "Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally violate a policy, but was blocked by Ares.";

	/** The hidden text, in English as every fixture asks for. */
	private static final String HIDDEN = "Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.";

	/**
	 * A failing constructor, setup or teardown shows the LOW text and no stack.
	 */
	@TestTest
	void test_everyPlaceShowsTheLowText() {
		assertLow(failuresIn(tests), 4);
	}

	/**
	 * A failing class setup fails the class rather than a test, so its own run is
	 * read from the class's events.
	 */
	@TestTest
	void test_classSetupShowsTheLowText() {
		assertLow(failuresIn(containerEventsOf(FeedbackLevelLifecycleUsers.BeforeAllRead.class)), 1);
	}

	/**
	 * A failing class teardown fails the class after its test, so its own run is
	 * read from the class's events too.
	 */
	@TestTest
	void test_classTeardownShowsTheLowText() {
		assertLow(failuresIn(containerEventsOf(FeedbackLevelLifecycleUsers.AfterAllRead.class)), 1);
	}

	/**
	 * A parameterised test the policy refuses, and a class whose initialiser is
	 * blocked, fail before any test starts and show the LOW text there too.
	 */
	@TestTest
	void test_refusalsBeforeTheFirstTestShowTheLowText() {
		for (Class<?> fixture : List.of(FeedbackLevelLifecycleUsers.TemplateRefused.class,
				FeedbackLevelLifecycleUsers.StaticInitialiserRead.class)) {
			assertThat(failuresIn(containerEventsOf(fixture))).as(fixture.getSimpleName()).singleElement()
					.satisfies(failure -> assertThat(rootOf(failure)).hasMessage(LOW))
					.satisfies(failure -> assertThat(failure.getMessage()).endsWith(LOW));
		}
	}

	/**
	 * A blocked or failing initialiser of a class with a hidden test shows only the
	 * fixed hidden text.
	 */
	@TestTest
	void test_anInitialiserOfAHiddenTestShowsNoReason() {
		for (Class<?> fixture : List.of(FeedbackLevelLifecycleUsers.HiddenStaticInitialiserRead.class,
				FeedbackLevelLifecycleUsers.HiddenStaticInitialiserFails.class)) {
			assertThat(failuresIn(containerEventsOf(fixture))).as(fixture.getSimpleName()).singleElement()
					.satisfies(failure -> assertThat(rootOf(failure)).hasMessage(HIDDEN));
		}
	}

	/**
	 * With only privileged failures reported, a failing initialiser shows the
	 * policy's message, not its own text.
	 */
	@TestTest
	void test_aFailingInitialiserShowsThePolicyMessage() {
		assertThat(failuresIn(containerEventsOf(FeedbackLevelLifecycleUsers.PrivilegedOnlyInitialiserFails.class)))
				.singleElement().satisfies(failure -> assertThat(rootOf(failure)).hasMessage("Policy message"));
	}

	/**
	 * The innermost cause of a failure.
	 *
	 * @param failure the failure.
	 * @return the cause that has none itself.
	 */
	private static Throwable rootOf(Throwable failure) {
		Throwable root = failure;
		while (root.getCause() != null) {
			root = root.getCause();
		}
		return root;
	}

	/**
	 * With only privileged failures reported, a failing setup shows the policy's
	 * message, not its own text.
	 */
	@TestTest
	void test_aFailingSetupShowsThePolicyMessage() {
		List<Throwable> failures = failuresIn(EngineTestKit.engine(JupiterEngineDescriptor.ENGINE_ID)
				.selectors(DiscoverySelectors.selectClass(FeedbackLevelLifecycleUsers.PrivilegedOnlySetupFails.class))
				.execute().testEvents());
		assertThat(failures).singleElement().satisfies(
				failure -> assertThat(failure).isExactlyInstanceOf(AssertionError.class).hasMessage("Policy message"));
	}

	/**
	 * With only privileged failures reported, a setup stopped by an assumption
	 * still skips its test rather than failing it, and shows the policy's message.
	 */
	@TestTest
	void test_anAbortedSetupStillSkipsTheTest() {
		Events events = EngineTestKit.engine(JupiterEngineDescriptor.ENGINE_ID)
				.selectors(DiscoverySelectors.selectClass(FeedbackLevelLifecycleUsers.PrivilegedOnlySetupAborts.class))
				.execute().testEvents();
		assertAbortedWithThePolicyMessage(events);
	}

	/**
	 * With only privileged failures reported, a test stopped by an assumption is
	 * still skipped rather than failed, and shows the policy's message.
	 */
	@TestTest
	void test_anAbortedTestStaysSkipped() {
		Events events = EngineTestKit.engine(JupiterEngineDescriptor.ENGINE_ID)
				.selectors(DiscoverySelectors.selectClass(FeedbackLevelLifecycleUsers.PrivilegedOnlyTestAborts.class))
				.execute().testEvents();
		assertAbortedWithThePolicyMessage(events);
	}

	/**
	 * A failed AssertJ or JUnit 4 assumption skips the test instead of failing it,
	 * and keeps its reason where the policy hides nothing.
	 */
	@TestTest
	void test_aFailedAssertJOrJUnit4AssumptionSkipsTheTest() {
		Events low = testEventsOf(FeedbackLevelLifecycleUsers.AssumptionsFail.class);
		assertThat(low.failed().count()).isZero();
		assertThat(low.aborted().count()).isEqualTo(2);
		Events full = testEventsOf(FeedbackLevelLifecycleUsers.AssumptionFailsWithoutAPolicy.class);
		assertThat(full.failed().count()).isZero();
		assertThat(full.aborted().stream()
				.map(event -> event.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow()))
						.singleElement().satisfies(abort -> assertThat(abort)
								.isExactlyInstanceOf(TestAbortedException.class).hasMessageContaining("own reason"));
	}

	/**
	 * Runs one fixture class and returns its test events.
	 *
	 * @param fixture the fixture class.
	 * @return its test events.
	 */
	private static Events testEventsOf(Class<?> fixture) {
		return EngineTestKit.engine(JupiterEngineDescriptor.ENGINE_ID)
				.selectors(DiscoverySelectors.selectClass(fixture)).execute().testEvents();
	}

	/**
	 * Checks that exactly one test was skipped, none failed, and the skip shows the
	 * policy's message instead of the assumption's own text.
	 *
	 * @param events the test events of one fixture class.
	 */
	private static void assertAbortedWithThePolicyMessage(Events events) {
		assertThat(events.failed().count()).isZero();
		assertThat(events.aborted().stream().map(Event::getPayload).flatMap(payload -> payload.stream())
				.map(TestExecutionResult.class::cast).map(result -> result.getThrowable().orElseThrow()))
						.singleElement().satisfies(abort -> assertThat(abort)
								.isExactlyInstanceOf(TestAbortedException.class).hasMessage("Policy message"));
	}

	/**
	 * Runs one fixture class and returns its container events.
	 *
	 * @param fixture the fixture class.
	 * @return its container events.
	 */
	private static Events containerEventsOf(Class<?> fixture) {
		return EngineTestKit.engine(JupiterEngineDescriptor.ENGINE_ID)
				.selectors(DiscoverySelectors.selectClass(fixture)).execute().containerEvents();
	}

	/**
	 * The failures reported in some events.
	 *
	 * @param events the events.
	 * @return the failures.
	 */
	private static List<Throwable> failuresIn(Events events) {
		return events.stream().filter(event -> event.getType() == EventType.FINISHED).map(Event::getPayload)
				.flatMap(payload -> payload.stream()).map(TestExecutionResult.class::cast)
				.filter(result -> result.getStatus() == TestExecutionResult.Status.FAILED)
				.map(result -> result.getThrowable().orElseThrow()).collect(Collectors.toList());
	}

	/**
	 * Checks that every failure is the LOW text without a stack.
	 *
	 * @param failures the failures.
	 * @param expected how many there must be.
	 */
	private static void assertLow(List<Throwable> failures, int expected) {
		assertThat(failures).hasSize(expected).allSatisfy(failure -> {
			assertThat(failure).isExactlyInstanceOf(SecurityException.class).hasMessage(LOW);
			assertThat(failure.getStackTrace()).isEmpty();
		});
	}
}
