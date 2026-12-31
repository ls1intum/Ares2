package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.engine.EngineDiscoveryRequest;
import org.junit.platform.engine.ExecutionRequest;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestEngine;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.EngineDescriptor;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.LocalizedRefusal;

/**
 * Tests that, once auto-injection is on, the guard stops the run for a test of
 * another engine, a class without the plugin's mark and an Ares extension that
 * would run twice, and accepts an engine that found nothing.
 */
class AresEngineGuardTest {

	/** The id of an engine Ares does not supervise. */
	private static final String OTHER_ENGINE = "junit-vintage";

	/** The id of ArchUnit's engine, which Ares brings with it. */
	private static final String ARCHUNIT_ENGINE = "archunit";

	/**
	 * The id of the stand-in engine in the launcher runs; JUnit reserves the JUnit
	 * 4 engine's id.
	 */
	private static final String STAND_IN_ENGINE = "ares-stand-in";

	/**
	 * A discovery request with the given activation key and no off switch.
	 *
	 * @param active the activation key, or null
	 * @return the request
	 */
	private static LauncherDiscoveryRequest request(String active) {
		return request(active, null);
	}

	/**
	 * A discovery request with the given activation key and off switch.
	 *
	 * @param active  the activation key, or null
	 * @param enabled the off switch, or null
	 * @return the request
	 */
	private static LauncherDiscoveryRequest request(String active, String enabled) {
		ConfigurationParameters parameters = mock(ConfigurationParameters.class);
		when(parameters.get(AresAutoInjectionSettings.ACTIVE)).thenReturn(Optional.ofNullable(active));
		when(parameters.get(AresAutoInjectionSettings.ENABLED)).thenReturn(Optional.ofNullable(enabled));
		LauncherDiscoveryRequest request = mock(LauncherDiscoveryRequest.class);
		when(request.getConfigurationParameters()).thenReturn(parameters);
		return request;
	}

	/**
	 * A discovered test of the given engine.
	 *
	 * @param engine the engine's id
	 * @return the test
	 */
	private static TestDescriptor testOf(String engine) {
		TestDescriptor descriptor = mock(TestDescriptor.class);
		when(descriptor.getUniqueId()).thenReturn(UniqueId.forEngine(engine).append("test", "one"));
		when(descriptor.isTest()).thenReturn(true);
		when(descriptor.getSource()).thenReturn(Optional.of(ClassSource.from(MarkedFixture.class)));
		return descriptor;
	}

	/**
	 * Runs a discovery with the guard active, then ends it.
	 *
	 * @param guard     the guard
	 * @param request   the discovery request
	 * @param discovery what happens during the discovery
	 */
	private static void during(AresEngineGuard guard, LauncherDiscoveryRequest request, Runnable discovery) {
		guard.launcherDiscoveryStarted(request);
		try {
			discovery.run();
		} finally {
			guard.launcherDiscoveryFinished(request);
		}
	}

	/** A Jupiter test is accepted. */
	@Test
	void jupiterAloneIsAccepted() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true"), () -> assertDoesNotThrow(() -> guard.apply(testOf("junit-jupiter"))));
	}

	/**
	 * An ArchUnit test is refused, with the message in both languages, since its
	 * conditions may call student code outside Ares's supervision.
	 */
	@Test
	void archunitTestIsRefusedInBothLanguages() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true"),
				() -> LocalizedRefusal.assertInBothLanguages(SecurityException.class,
						() -> guard.apply(testOf(ARCHUNIT_ENGINE)), "security.autoinjection.engine.unsupported",
						ARCHUNIT_ENGINE));
	}

	/**
	 * The ArchUnit engine Ares brings, left without tests, is accepted, so its mere
	 * presence on the class path does not stop the run.
	 */
	@Test
	void emptyArchunitEngineIsAccepted() {
		AresEngineGuard guard = new AresEngineGuard();
		EngineDescriptor root = new EngineDescriptor(UniqueId.forEngine(ARCHUNIT_ENGINE), ARCHUNIT_ENGINE);
		during(guard, request("true"), () -> assertDoesNotThrow(() -> guard.apply(root)));
	}

	/** Switched off, an ArchUnit test is accepted, as if Ares were not there. */
	@Test
	void switchedOffAcceptsAnArchunitTest() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true", "false"), () -> assertDoesNotThrow(() -> guard.apply(testOf(ARCHUNIT_ENGINE))));
	}

	/** A test of another engine is refused, with the message in both languages. */
	@Test
	void anotherEnginesTestIsRefusedInBothLanguages() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true"), () -> LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> guard.apply(testOf(OTHER_ENGINE)), "security.autoinjection.engine.unsupported", OTHER_ENGINE));
	}

	/**
	 * A container of another engine that may register tests while it runs is
	 * refused, since the tests it registers never pass the filter.
	 */
	@Test
	void anotherEnginesDynamicContainerIsRefused() {
		AresEngineGuard guard = new AresEngineGuard();
		TestDescriptor container = mock(TestDescriptor.class);
		when(container.getUniqueId()).thenReturn(UniqueId.forEngine(OTHER_ENGINE).append("container", "one"));
		when(container.mayRegisterTests()).thenReturn(true);
		during(guard, request("true"), () -> assertThrows(SecurityException.class, () -> guard.apply(container)));
	}

	/** A Jupiter container that may register tests is accepted. */
	@Test
	void jupitersDynamicContainerIsAccepted() {
		AresEngineGuard guard = new AresEngineGuard();
		TestDescriptor container = mock(TestDescriptor.class);
		when(container.getUniqueId()).thenReturn(UniqueId.forEngine("junit-jupiter").append("container", "one"));
		when(container.mayRegisterTests()).thenReturn(true);
		when(container.getSource()).thenReturn(Optional.of(ClassSource.from(MarkedFixture.class)));
		during(guard, request("true"), () -> assertDoesNotThrow(() -> guard.apply(container)));
	}

	/**
	 * Discovers a class through the real launcher and Jupiter engine, as a build
	 * plugin's test run does, and gives the reason of a refusal.
	 *
	 * @param testClass the class
	 * @param enabled   whether Ares is on for the exercise
	 * @return the refusal, or empty if the run may start
	 */
	private static Optional<SecurityException> refusalOf(Class<?> testClass, boolean enabled) {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(DiscoverySelectors.selectClass(testClass))
				.configurationParameter(AresAutoInjectionSettings.ACTIVE, "true")
				.configurationParameter(AresAutoInjectionSettings.ENABLED, String.valueOf(enabled)).build();
		try {
			LauncherFactory.create().discover(request);
			return Optional.empty();
		} catch (RuntimeException failure) {
			Throwable reason = failure;
			while (reason != null && !(reason instanceof SecurityException)) {
				reason = reason.getCause();
			}
			return Optional.of((SecurityException) reason);
		}
	}

	/**
	 * A class without the plugin's mark, as one from a JAR, stops the run and is
	 * named, whatever kind of test it holds.
	 *
	 * @param testClass the class
	 */
	@ParameterizedTest
	@ValueSource(classes = { UnmarkedFixture.class, UnmarkedTemplateFixture.class, UnmarkedClassTemplateFixture.class })
	void anUnmarkedClassIsRefusedAndNamed(Class<?> testClass) {
		SecurityException refusal = refusalOf(testClass, true).orElseThrow();
		assertEquals(Messages.localized("security.autoinjection.class.unmarked", testClass.getName()),
				refusal.getMessage());
	}

	/** The refusal of an unmarked class exists in both languages. */
	@Test
	void anUnmarkedClassIsRefusedInBothLanguages() {
		AresEngineGuard guard = new AresEngineGuard();
		TestDescriptor descriptor = testOf("junit-jupiter");
		when(descriptor.getSource()).thenReturn(Optional.of(ClassSource.from(UnmarkedFixture.class)));
		during(guard, request("true"),
				() -> LocalizedRefusal.assertInBothLanguages(SecurityException.class, () -> guard.apply(descriptor),
						"security.autoinjection.class.unmarked", UnmarkedFixture.class.getName()));
	}

	/** A Jupiter test whose class JUnit does not name is refused. */
	@Test
	void aTestWithoutAClassIsRefused() {
		AresEngineGuard guard = new AresEngineGuard();
		TestDescriptor descriptor = testOf("junit-jupiter");
		when(descriptor.getSource()).thenReturn(Optional.empty());
		during(guard, request("true"), () -> assertThrows(SecurityException.class, () -> guard.apply(descriptor)));
	}

	/** With Ares off, a class without the mark is accepted. */
	@Test
	void switchedOffAcceptsAnUnmarkedClass() {
		assertEquals(Optional.empty(), refusalOf(UnmarkedFixture.class, false));
	}

	/**
	 * A marked class is accepted, also one that names an Ares extension itself in
	 * an {@code @ExtendWith}, since JUnit runs that one once.
	 *
	 * @param testClass the class
	 */
	@ParameterizedTest
	@ValueSource(classes = { MarkedFixture.class, SameExtensionFixture.class })
	void aMarkedClassIsAccepted(Class<?> testClass) {
		assertEquals(Optional.empty(), refusalOf(testClass, true));
	}

	/**
	 * An Ares extension in a field, or a subclass of one, stops the run, since that
	 * part of Ares would run twice.
	 *
	 * @param testClass the class
	 */
	@ParameterizedTest
	@ValueSource(classes = { StaticFieldFixture.class, InstanceFieldFixture.class, SubclassFixture.class,
			SubclassOnAMethodFixture.class, SubclassOnAParameterFixture.class, SubclassOnAFieldFixture.class,
			InheritsANestedTestFixture.class })
	void anAresExtensionThatWouldRunTwiceIsRefused(Class<?> testClass) {
		String refusal = refusalOf(testClass, true).orElseThrow().getMessage();
		assertTrue(refusal.contains(testClass.getName()), refusal);
		assertTrue(refusal.contains(JupiterIOExtension.class.getSimpleName()), refusal);
	}

	/** The refusal of a doubled extension exists in both languages. */
	@Test
	void aDoubledExtensionIsRefusedInBothLanguages() {
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> OwnAresRegistrations.refuseDeclared(StaticFieldFixture.class),
				"security.autoinjection.registration.twice", StaticFieldFixture.class.getName() + ".io",
				JupiterIOExtension.class.getSimpleName());
	}

	/** Judging a class before the run does not run its static initialiser. */
	@Test
	void judgingAClassDoesNotInitialiseIt() {
		System.clearProperty(INITIALISED);
		assertTrue(refusalOf(InitialiserFixture.class, true).isPresent());
		assertEquals(null, System.getProperty(INITIALISED));
	}

	/** The system property {@link InitialiserFixture} sets once initialised. */
	private static final String INITIALISED = "ares.test.guard.initialised";

	/** A subclass of an Ares extension. */
	static class OwnConsole extends JupiterIOExtension {
	}

	/** A marked class with a nested test for others to inherit. */
	static class HoldsANestedTestFixture implements AresInjectedTest {
		/** The nested class. */
		@Nested
		class Inner implements AresInjectedTest {
			/** A plain test. */
			@Test
			void test() {
			}
		}
	}

	/** A class without own tests that inherits a nested one and doubles Ares. */
	@ExtendWith(OwnConsole.class)
	static class InheritsANestedTestFixture extends HoldsANestedTestFixture {
	}

	/** A class with the plugin's mark. */
	static class MarkedFixture implements AresInjectedTest {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A class without the plugin's mark. */
	static class UnmarkedFixture {
		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** An unmarked class whose only test is a template. */
	static class UnmarkedTemplateFixture {
		/**
		 * A template test.
		 *
		 * @param value the argument
		 */
		@ParameterizedTest
		@ValueSource(ints = 1)
		void test(int value) {
		}
	}

	/** An unmarked template class. */
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class UnmarkedClassTemplateFixture {
		/** The run the template is in. */
		@Parameter
		int run;

		/** A plain test. */
		@Test
		void test() {
		}
	}

	/** A marked class that names an Ares extension the mark registers too. */
	@ExtendWith(JupiterIOExtension.class)
	static class SameExtensionFixture extends MarkedFixture {
	}

	/** A marked class with an Ares extension in a static field. */
	static class StaticFieldFixture extends MarkedFixture {
		/** The doubled extension. */
		@RegisterExtension
		static JupiterIOExtension io = new JupiterIOExtension();
	}

	/** A marked class with an Ares extension in an instance field. */
	static class InstanceFieldFixture extends MarkedFixture {
		/** The doubled extension. */
		@RegisterExtension
		JupiterIOExtension io = new JupiterIOExtension();
	}

	/** A marked class that names a subclass of an Ares extension. */
	@ExtendWith(OwnConsole.class)
	static class SubclassFixture extends MarkedFixture {
	}

	/** A marked class with a test naming a subclass of an Ares extension. */
	static class SubclassOnAMethodFixture implements AresInjectedTest {
		/** A test naming the subclass. */
		@Test
		@ExtendWith(OwnConsole.class)
		void test() {
		}
	}

	/** A marked class with a parameter naming a subclass of an Ares extension. */
	static class SubclassOnAParameterFixture implements AresInjectedTest {
		/**
		 * A test whose parameter names the subclass.
		 *
		 * @param tester the console tester
		 */
		@Test
		void test(@ExtendWith(OwnConsole.class) IOTester tester) {
		}
	}

	/** A marked class with a field naming a subclass of an Ares extension. */
	static class SubclassOnAFieldFixture extends MarkedFixture {
		/** A field naming the subclass. */
		@ExtendWith(OwnConsole.class)
		Object io;
	}

	/** A refused class that would show it was initialised. */
	static class InitialiserFixture extends MarkedFixture {
		/** The doubled extension, whose creation runs code of the class. */
		@RegisterExtension
		static JupiterIOExtension io = noted();

		/**
		 * Notes that the class was initialised.
		 *
		 * @return the extension
		 */
		private static JupiterIOExtension noted() {
			System.setProperty(INITIALISED, "true");
			return new JupiterIOExtension();
		}
	}

	/** Without the plugin, every engine's tests are accepted. */
	@Test
	void withoutThePluginEveryEngineIsAccepted() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request(null), () -> assertDoesNotThrow(() -> guard.apply(testOf(OTHER_ENGINE))));
	}

	/** The activation ends with its discovery. */
	@Test
	void activationEndsWithItsDiscovery() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true"), () -> {
		});
		assertDoesNotThrow(() -> guard.apply(testOf(OTHER_ENGINE)));
	}

	/** Switched off, every engine's tests are accepted. */
	@Test
	void switchedOffAcceptsEveryEngine() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true", "false"), () -> assertDoesNotThrow(() -> guard.apply(testOf(OTHER_ENGINE))));
	}

	/** A missing off switch means on, so another engine's test is still refused. */
	@Test
	void missingSwitchStillRefuses() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true", null), () -> LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> guard.apply(testOf(OTHER_ENGINE)), "security.autoinjection.engine.unsupported", OTHER_ENGINE));
	}

	/** A switch that is neither true nor false is refused. */
	@Test
	void malformedSwitchIsRefused() {
		AresEngineGuard guard = new AresEngineGuard();
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> guard.launcherDiscoveryStarted(request("true", "flase")),
				"security.autoinjection.setting.invalid", AresAutoInjectionSettings.ENABLED, "flase");
	}

	/** Switched on explicitly, another engine's test is refused. */
	@Test
	void switchedOnStillRefuses() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request("true", "true"), () -> LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> guard.apply(testOf(OTHER_ENGINE)), "security.autoinjection.engine.unsupported", OTHER_ENGINE));
	}

	/** Without the plugin, the off switch is not even read. */
	@Test
	void withoutThePluginTheSwitchIsNotRead() {
		AresEngineGuard guard = new AresEngineGuard();
		during(guard, request(null, "flase"), () -> assertDoesNotThrow(() -> guard.apply(testOf(OTHER_ENGINE))));
	}

	/**
	 * Through the real launcher, which finds the guard on its own: an engine that
	 * found nothing, as the JUnit 4 engine Surefire adds, does not stop the run.
	 */
	@Test
	void anEngineThatFoundNothingIsAcceptedByTheLauncher() {
		TestPlan plan = LauncherFactory.create(launcher(new StandInEngine(false))).discover(activeRequest());
		assertEquals(0, plan.countTestIdentifiers(identifier -> identifier.isTest()));
	}

	/**
	 * Through the real launcher, an engine that found a test stops the discovery.
	 */
	@Test
	void anEngineThatFoundATestStopsTheLauncher() {
		RuntimeException refusal = assertThrows(RuntimeException.class,
				() -> LauncherFactory.create(launcher(new StandInEngine(true))).discover(activeRequest()));
		assertTrue(String.valueOf(refusal.getMessage()).contains(STAND_IN_ENGINE)
				|| String.valueOf(refusal.getCause()).contains(STAND_IN_ENGINE), String.valueOf(refusal));
	}

	/**
	 * A launcher with only the stand-in engine, and the guard registered the way
	 * JUnit finds it in a test run.
	 *
	 * @param engine the stand-in engine
	 * @return the launcher's configuration
	 */
	private static LauncherConfig launcher(TestEngine engine) {
		return LauncherConfig.builder().enableTestEngineAutoRegistration(false).addTestEngines(engine).build();
	}

	/**
	 * A discovery request with auto-injection on, as the build plugins send it.
	 *
	 * @return the request
	 */
	private static LauncherDiscoveryRequest activeRequest() {
		return LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectPackage("org.example"))
				.configurationParameter(AresAutoInjectionSettings.ACTIVE, "true")
				.configurationParameter(AresAutoInjectionSettings.ENABLED, "true").build();
	}

	/** The one test the stand-in engine finds. */
	private static final class StandInTest extends AbstractTestDescriptor {

		/**
		 * Creates the test.
		 *
		 * @param uniqueId its id
		 */
		StandInTest(UniqueId uniqueId) {
			super(uniqueId, "one");
		}

		/**
		 * Marks the descriptor as a test.
		 *
		 * @return the type
		 */
		@Override
		public Type getType() {
			return Type.TEST;
		}
	}

	/**
	 * An engine standing in for JUnit 4's, which finds either nothing or one test.
	 */
	private static final class StandInEngine implements TestEngine {

		/** Whether the engine finds a test. */
		private final boolean findsATest;

		/**
		 * Creates the engine.
		 *
		 * @param findsATest whether it finds a test
		 */
		StandInEngine(boolean findsATest) {
			this.findsATest = findsATest;
		}

		/**
		 * The engine's id.
		 *
		 * @return the id
		 */
		@Override
		public String getId() {
			return STAND_IN_ENGINE;
		}

		/**
		 * Finds nothing or one test.
		 *
		 * @param request  the discovery request
		 * @param uniqueId the engine's id
		 * @return the engine's tree
		 */
		@Override
		public TestDescriptor discover(EngineDiscoveryRequest request, UniqueId uniqueId) {
			EngineDescriptor root = new EngineDescriptor(uniqueId, STAND_IN_ENGINE);
			if (findsATest) {
				root.addChild(new StandInTest(uniqueId.append("test", "one")));
			}
			return root;
		}

		/**
		 * Runs nothing; the tests only discover.
		 *
		 * @param request the execution request
		 */
		@Override
		public void execute(ExecutionRequest request) {
			throw new UnsupportedOperationException("The stand-in engine only discovers");
		}
	}
}
