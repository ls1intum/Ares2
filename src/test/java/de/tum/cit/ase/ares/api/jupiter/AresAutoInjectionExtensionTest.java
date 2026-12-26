package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;

class AresAutoInjectionExtensionTest {

	/** Unique ids of the tests the auto-injected security delegate prepared. */
	private static final List<String> AUTO_PREPARED = new CopyOnWriteArrayList<>();
	/** Unique ids of the tests a test's own security extension prepared. */
	private static final List<String> OWN_PREPARED = new CopyOnWriteArrayList<>();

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

	@BeforeEach
	void clear() {
		AUTO_PREPARED.clear();
		OWN_PREPARED.clear();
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
}
