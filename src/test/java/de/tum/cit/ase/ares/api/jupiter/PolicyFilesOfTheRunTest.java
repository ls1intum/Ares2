package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/**
 * Checks that the policy files named anywhere in the test plan are known before
 * the first test runs, and that the class of a running test is searched when no
 * plan was handed over.
 */
class PolicyFilesOfTheRunTest {

	/** The policy files the plan fixture names. */
	private static final List<Path> PLAN_POLICIES = List.of(Path.of("plan-fixture/ClassPolicy.yaml").toAbsolutePath(),
			Path.of("plan-fixture/MethodPolicy.yaml").toAbsolutePath(),
			Path.of("plan-fixture/NestedPolicy.yaml").toAbsolutePath());

	/**
	 * Every policy a discovered class names, on the class, a method or a nested
	 * class, is known once the plan starts.
	 */
	@Test
	void everyPolicyOfThePlanIsKnown() {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectClass(PolicyFilesOfTheRunFixtures.PlanFixture.class)).build();
		TestPlan plan = LauncherFactory.create().discover(request);

		PolicyFilesOfTheRun listener = new PolicyFilesOfTheRun();
		listener.testPlanExecutionStarted(plan);
		try {
			assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of())).containsAll(PLAN_POLICIES);
		} finally {
			listener.testPlanExecutionFinished(plan);
		}
	}

	/**
	 * The policy files of a finished plan are forgotten, so a later run in a reused
	 * test JVM does not carry them.
	 */
	@Test
	void aFinishedPlanIsForgotten() {
		TestPlan plan = discoverPlanFixture();
		PolicyFilesOfTheRun listener = new PolicyFilesOfTheRun();
		listener.testPlanExecutionStarted(plan);
		listener.testPlanExecutionFinished(plan);

		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of()))
				.doesNotContainAnyElementsOf(PLAN_POLICIES);
	}

	/**
	 * What one call finds for its test class is not kept for the next call. So no
	 * caller can rely on a class searched by another caller that has not finished
	 * searching it.
	 */
	@Test
	void nothingFoundForOneTestIsKeptForTheNext() {
		PolicyFilesOfTheRun.namedWith(Optional.empty(),
				List.of(PolicyFilesOfTheRunFixtures.ListedFixture.class.getName()));

		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of()))
				.doesNotContain(Path.of("listed-fixture/ListedPolicy.yaml").toAbsolutePath());
	}

	/**
	 * While a plan starts in one thread, every call in other threads sees either
	 * all of its policy files or none of them.
	 */
	@Test
	void aStartingPlanIsSeenWholeOrNotAtAll() throws Exception {
		TestPlan plan = discoverPlanFixture();
		PolicyFilesOfTheRun listener = new PolicyFilesOfTheRun();
		ExecutorService callers = Executors.newFixedThreadPool(4);
		AtomicBoolean started = new AtomicBoolean();
		try {
			List<Future<List<List<Path>>>> seen = new ArrayList<>();
			for (int caller = 0; caller < 4; caller++) {
				seen.add(callers.submit(() -> callUntilStarted(started)));
			}
			listener.testPlanExecutionStarted(plan);
			started.set(true);
			for (Future<List<List<Path>>> calls : seen) {
				for (List<Path> named : calls.get(30, TimeUnit.SECONDS)) {
					assertThat(named.containsAll(PLAN_POLICIES) || PLAN_POLICIES.stream().noneMatch(named::contains))
							.as("a part of the plan was seen: %s", named).isTrue();
				}
			}
		} finally {
			callers.shutdownNow();
			listener.testPlanExecutionFinished(plan);
		}
	}

	/**
	 * A real launcher, given no listener, loads this one by itself, so a policy
	 * that another class of the run names and no policy lists is known to a test.
	 */
	@Test
	void aLauncherLoadsTheListenerByItself() {
		PolicyFilesOfTheRunRecordingFixture.recorded = null;
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectClass(PolicyFilesOfTheRunRecordingFixture.class),
						selectClass(PolicyFilesOfTheRunNotListedFixture.class))
				.build();

		LauncherFactory.create().execute(request);

		assertThat(PolicyFilesOfTheRunRecordingFixture.recorded).isNotNull()
				.contains(Path.of("not-listed-fixture/NotListedPolicy.yaml").toAbsolutePath());
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of()))
				.doesNotContain(Path.of("not-listed-fixture/NotListedPolicy.yaml").toAbsolutePath());
	}

	/**
	 * Calls the search again and again until the plan has started, then once more.
	 */
	private static List<List<Path>> callUntilStarted(AtomicBoolean started) {
		List<List<Path>> seen = new ArrayList<>();
		while (!started.get()) {
			seen.add(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of()));
		}
		seen.add(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of()));
		return seen;
	}

	/** Discovers the plan of the plan fixture without running it. */
	private static TestPlan discoverPlanFixture() {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectClass(PolicyFilesOfTheRunFixtures.PlanFixture.class)).build();
		return LauncherFactory.create().discover(request);
	}

	/**
	 * A test class the policy lists is searched, so its policies are known even
	 * where it runs in another test JVM.
	 */
	@Test
	void aTestClassThePolicyListsIsSearched() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(),
				List.of(PolicyFilesOfTheRunFixtures.ListedFixture.class.getName(), "no.such.TestClass")))
						.contains(Path.of("listed-fixture/ListedPolicy.yaml").toAbsolutePath());
	}

	/**
	 * Policies named in nested classes that a listed class inherits from its
	 * superclass are known, also one level deeper.
	 */
	@Test
	void aPolicyInAnInheritedNestedClassIsKnown() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(),
				List.of(PolicyFilesOfTheRunNestedLaterFixture.class.getName()))).contains(
						Path.of("nested-fixture/NestedPolicy.yaml").toAbsolutePath(),
						Path.of("nested-fixture/DeeperPolicy.yaml").toAbsolutePath());
	}

	/**
	 * A policy named on a default test that a listed class inherits through the
	 * interfaces of its superclass is known.
	 */
	@Test
	void aPolicyOnAnInheritedDefaultTestIsKnown() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(),
				List.of(PolicyFilesOfTheRunInheritingFixture.class.getName())))
						.contains(Path.of("interface-fixture/InheritedPolicy.yaml").toAbsolutePath());
	}

	/** The class of a running test is searched even without a plan. */
	@Test
	void theClassOfTheRunningTestIsSearched() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.of(PolicyFilesOfTheRunFixtures.ClassFixture.Inner.class),
				List.of())).contains(Path.of("class-fixture/OuterPolicy.yaml").toAbsolutePath());
	}
}
