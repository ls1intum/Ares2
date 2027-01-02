package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Checks, through a real JUnit run, that every phase of a test method is armed
 * afresh: its setup, the test itself and its teardown.
 */
class JupiterSecurityExtensionPhasesTest {

	/** What was asked of the test cases, in order. */
	private static final List<String> EVENTS = new CopyOnWriteArrayList<>();

	/** A director that records being armed and arms nothing. */
	private static final class RecordingDirector extends SecurityPolicyReaderAndDirector {

		/** Creates the director without a policy file. */
		RecordingDirector() {
			super(null);
		}

		/** Records the arming. */
		@Override
		public SecurityPolicyReaderAndDirector executeTestCases() {
			EVENTS.add("arm");
			return this;
		}
	}

	/** The extension under test, creating recording directors. */
	public static class RecordingExtension extends JupiterSecurityExtension {

		/** Records the creation. */
		@Override
		SecurityPolicyReaderAndDirector createTestCases(ExtensionContext extensionContext, NamedPolicy policy) {
			EVENTS.add("create");
			return new RecordingDirector();
		}
	}

	/** A class whose one test has a setup and a teardown. */
	@ExtendWith(RecordingExtension.class)
	static class ThreePhaseFixture {

		/** The phase before the test. */
		@BeforeEach
		void setUp() {
		}

		/** The test. */
		@Test
		void test() {
		}

		/** The phase after the test. */
		@AfterEach
		void tearDown() {
		}
	}

	/** Each of the three phases creates its test cases and arms them. */
	@Test
	void everyPhaseIsArmed() {
		EVENTS.clear();

		EngineTestKit.engine("junit-jupiter").selectors(selectClass(ThreePhaseFixture.class)).execute().testEvents()
				.assertStatistics(statistics -> statistics.succeeded(1).failed(0));

		assertEquals(List.of("create", "arm", "create", "arm", "create", "arm"), EVENTS);
	}
}
