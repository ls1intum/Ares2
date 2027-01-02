package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks that the policy files named anywhere in the test plan are known before
 * the first test runs, that the class of a running test is searched when no
 * plan was handed over, and that a class or value that cannot be read refuses
 * the run.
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
				List.of(PolicyFilesOfTheRunFixtures.ListedFixture.class.getName())))
						.contains(Path.of("listed-fixture/ListedPolicy.yaml").toAbsolutePath());
	}

	/**
	 * A test class the policy lists that cannot be loaded refuses the run, as the
	 * policy file it names could not be protected. The refusal names neither the
	 * class nor a cause, as the test may be hidden.
	 */
	@Test
	void aListedClassThatCannotBeLoadedRefusesTheRun() {
		assertRefusedWithoutAName(Optional.empty(), List.of("no.such.TestClass"));
	}

	/**
	 * A policy value that is no valid path refuses the run, both on a listed class
	 * and on a class of a running plan, until that plan ends. The refusal shows
	 * neither the value nor a cause, as the test that names it may be hidden.
	 */
	@Test
	void aPolicyValueThatIsNoPathRefusesTheRun() {
		assertRefusedWithoutAName(Optional.empty(), List.of(PolicyFilesOfTheRunInvalidValueFixture.class.getName()));
		TestPlan plan = planOf(PolicyFilesOfTheRunInvalidValueFixture.class);
		PolicyFilesOfTheRun listener = new PolicyFilesOfTheRun();
		listener.testPlanExecutionStarted(plan);
		try {
			assertRefusedWithoutAName(Optional.empty(), List.of());
			assertRefusedWithoutAName(Optional.of(PolicyFilesOfTheRunRecordingFixture.class), List.of());
		} finally {
			listener.testPlanExecutionFinished(plan);
		}
		assertThatCode(() -> PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of())).doesNotThrowAnyException();
	}

	/**
	 * A fault in the class of the running test refuses it by that class, which its
	 * report names anyway. The value stays out, as a hidden test of the same class
	 * may name it. This also holds while a plan that holds the class runs.
	 */
	@Test
	void aFaultInTheClassOfTheRunningTestNamesOnlyThatClass() {
		assertRefusedByItsOwnClass(PolicyFilesOfTheRunInvalidValueFixture.class);
		TestPlan plan = planOf(PolicyFilesOfTheRunInvalidValueFixture.class);
		PolicyFilesOfTheRun listener = new PolicyFilesOfTheRun();
		listener.testPlanExecutionStarted(plan);
		try {
			assertRefusedByItsOwnClass(PolicyFilesOfTheRunInvalidValueFixture.class);
		} finally {
			listener.testPlanExecutionFinished(plan);
		}
	}

	/**
	 * A class whose methods cannot be read, as a type they need is missing, refuses
	 * the run rather than leaving the rest of it unsearched.
	 *
	 * @throws ClassNotFoundException if the fixture cannot be loaded
	 */
	@Test
	void aClassWhoseMethodsCannotBeReadRefusesTheRun() throws ClassNotFoundException {
		assertRefusedByItsOwnClass(Class.forName(PolicyFilesOfTheRunLinkageFixture.class.getName(), false,
				new HidingClassLoader(PolicyFilesOfTheRunLinkageFixture.class.getName(),
						PolicyFilesOfTheRunLinkageFixture.class.getName() + "$Missing")));
	}

	/**
	 * A nested class whose outer class cannot be loaded refuses the run rather than
	 * leaving its outer class unsearched.
	 *
	 * @throws ClassNotFoundException if the fixture cannot be loaded
	 */
	@Test
	void aClassWhoseOuterClassCannotBeLoadedRefusesTheRun() throws ClassNotFoundException {
		String nested = PolicyFilesOfTheRunLinkageFixture.class.getName() + "$Missing";
		assertRefusedByItsOwnClass(Class.forName(nested, false,
				new HidingClassLoader(nested, PolicyFilesOfTheRunLinkageFixture.class.getName())));
	}

	/**
	 * An optional nested class of a superclass, which JUnit would not run, does not
	 * refuse the run, whether its own methods or the class itself cannot be loaded.
	 *
	 * @throws ClassNotFoundException if the fixture cannot be loaded
	 */
	@Test
	void anOptionalNestedClassOfASuperclassIsLeftOut() throws ClassNotFoundException {
		String library = PolicyFilesOfTheRunLibraryFixture.class.getName();
		for (String missing : List.of(PolicyFilesOfTheRunLinkageFixture.class.getName(), library + "$Optional")) {
			Class<?> fixture = Class.forName(PolicyFilesOfTheRunLibraryLaterFixture.class.getName(), false,
					new HidingClassLoader("de.tum.cit.ase.ares.api.jupiter.PolicyFilesOfTheRunLibrary", missing));
			assertThat(PolicyFilesOfTheRun.namedWith(Optional.of(fixture), List.of()))
					.contains(Path.of("library-fixture/LaterPolicy.yaml").toAbsolutePath());
		}
	}

	/**
	 * Expects the refusal with the fixed text and without a cause, which a report
	 * would print.
	 *
	 * @param testClass   the class of the running test, if any
	 * @param testClasses the test classes the policy lists
	 */
	private static void assertRefusedWithoutAName(Optional<Class<?>> testClass, List<String> testClasses) {
		assertThatThrownBy(() -> PolicyFilesOfTheRun.namedWith(testClass, testClasses))
				.isInstanceOf(SecurityException.class).hasMessage(Messages.localized("security.policy.run.unreadable"))
				.hasNoCause().hasNoSuppressedExceptions();
	}

	/**
	 * Expects the refusal that names the class of the running test, without a
	 * cause, which a report would print.
	 *
	 * @param testClass the class of the running test
	 */
	private static void assertRefusedByItsOwnClass(Class<?> testClass) {
		assertThatThrownBy(() -> PolicyFilesOfTheRun.namedWith(Optional.of(testClass), List.of()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.run.unreadable.own", testClass.getName())).hasNoCause()
				.hasNoSuppressedExceptions();
	}

	/**
	 * A test plan holding one class, which JUnit need not discover.
	 *
	 * @param testClass the class
	 * @return the plan
	 */
	private static TestPlan planOf(Class<?> testClass) {
		TestIdentifier test = mock(TestIdentifier.class);
		when(test.getSource()).thenReturn(Optional.of(ClassSource.from(testClass)));
		TestPlan plan = mock(TestPlan.class);
		when(plan.getRoots()).thenReturn(Set.of(test));
		when(plan.getDescendants(test)).thenReturn(Set.of(test));
		return plan;
	}

	/**
	 * Loads fixture classes itself and refuses one type they need, so reading them
	 * fails. Every other class comes from the loader of the tests.
	 */
	private static final class HidingClassLoader extends ClassLoader {

		/** How the names of the classes this loader defines itself start. */
		private final String defined;

		/** The class this loader refuses. */
		private final String hidden;

		/**
		 * Creates the loader above the loader of the tests.
		 *
		 * @param defined how the names of the classes to define itself start
		 * @param hidden  the class to refuse
		 */
		HidingClassLoader(String defined, String hidden) {
			super(PolicyFilesOfTheRunTest.class.getClassLoader());
			this.defined = defined;
			this.hidden = hidden;
		}

		/**
		 * Defines a fixture from its class file, refuses the hidden type and asks the
		 * parent for any other class.
		 *
		 * @param name    the class
		 * @param resolve whether to link it
		 * @return the class
		 * @throws ClassNotFoundException for the hidden type
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (hidden.equals(name)) {
				throw new ClassNotFoundException(name);
			}
			if (!name.startsWith(defined)) {
				return super.loadClass(name, resolve);
			}
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				return loaded == null ? define(name) : loaded;
			}
		}

		/**
		 * Defines a class from the class file the parent finds.
		 *
		 * @param name the class
		 * @return the class
		 * @throws ClassNotFoundException if its class file cannot be read
		 */
		private Class<?> define(String name) throws ClassNotFoundException {
			try (InputStream classFile = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
				if (classFile == null) {
					throw new ClassNotFoundException(name);
				}
				byte[] bytes = classFile.readAllBytes();
				return defineClass(name, bytes, 0, bytes.length);
			} catch (IOException unreadable) {
				throw new ClassNotFoundException(name, unreadable);
			}
		}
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
	 * A policy named on the class around the superclass of a listed class is known,
	 * as a nested test inherited from that superclass runs under it.
	 */
	@Test
	void aPolicyAroundASuperclassIsKnown() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(),
				List.of(PolicyFilesOfTheRunSurroundedLaterFixture.class.getName())))
						.contains(Path.of("surrounding-fixture/SurroundingPolicy.yaml").toAbsolutePath());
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

	/**
	 * Under a build plugin, a relative policy resolves against the plugin's project
	 * directory, not the working directory, and the plugin's standard policy is
	 * protected too, even while no annotation names it.
	 */
	@Test
	void aPluginProjectAndItsStandardPolicyAreHonoured() {
		Path project = Path.of("plugin-project").toAbsolutePath();
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.of(PolicyFilesOfTheRunFixtures.ClassFixture.Inner.class),
				List.of(), project, Optional.of(Path.of("src/test/resources/StandardPolicy.yaml"))))
						.contains(project.resolve("class-fixture/OuterPolicy.yaml"),
								project.resolve("src/test/resources/StandardPolicy.yaml"))
						.doesNotContain(Path.of("class-fixture/OuterPolicy.yaml").toAbsolutePath());
	}

	/**
	 * A policy path stepping out of a link is protected both as named and as the
	 * file the file system opens for it, so the file the reader selects is
	 * protected too. Which file that is differs by system, as Windows removes the
	 * {@code ..} step before following the link, so the file opened decides.
	 *
	 * @param project the plugin's project folder
	 * @throws IOException if the folders, files or link cannot be made
	 */
	@Test
	void aPolicySteppingOutOfALinkIsProtectedWhereTheFileSystemLeads(@TempDir Path project) throws IOException {
		Path target = Files.createDirectories(project.resolve("alternate/sub"));
		Path beside = Files.writeString(project.resolve("alternate/Later.yaml"), "beside");
		Path textual = Files.writeString(project.resolve("Later.yaml"), "textual");
		try {
			Files.createSymbolicLink(project.resolve("link"), target);
		} catch (UnsupportedOperationException | FileSystemException unsupported) {
			assumeTrue(false, "symbolic links are not available: " + unsupported.getMessage());
		}
		Path opened = "beside".equals(Files.readString(project.resolve("link/../Later.yaml"))) ? beside : textual;
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.empty(), List.of(), project,
				Optional.of(Path.of("link/../Later.yaml")))).contains(project.resolve("link/../Later.yaml"),
						opened.toRealPath());
	}

	/** The class of a running test is searched even without a plan. */
	@Test
	void theClassOfTheRunningTestIsSearched() {
		assertThat(PolicyFilesOfTheRun.namedWith(Optional.of(PolicyFilesOfTheRunFixtures.ClassFixture.Inner.class),
				List.of())).contains(Path.of("class-fixture/OuterPolicy.yaml").toAbsolutePath());
	}
}
