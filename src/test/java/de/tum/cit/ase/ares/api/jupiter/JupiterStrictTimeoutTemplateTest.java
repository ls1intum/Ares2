package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;

/**
 * Checks that the time limit between the invocations of a template test or
 * class applies under a build plugin, and that a plugin which switched Ares off
 * leaves the template without one.
 */
class JupiterStrictTimeoutTemplateTest {

	/** For every template JUnit asked about, whether it got a limit. */
	private static final List<Boolean> LIMITED = new CopyOnWriteArrayList<>();

	/** The folder handed to the run as its test-classes folder. */
	@TempDir
	Path temporaryFolder;

	/** Records whether each template got a limit, after setting it up. */
	public static class RecordingTimeoutExtension extends JupiterStrictTimeoutExtension {

		/**
		 * Records whether the template got a limit once it was set up.
		 *
		 * @param extensionContext the context
		 * @return whether the template is supported
		 */
		@Override
		public boolean supportsTestTemplate(ExtensionContext extensionContext) {
			boolean supported = super.supportsTestTemplate(extensionContext);
			LIMITED.add(limitsBetweenInvocations(extensionContext));
			return supported;
		}

		/**
		 * Records whether the template class got a limit once it was set up.
		 *
		 * @param extensionContext the context
		 * @return whether the template class is supported
		 */
		@Override
		public boolean supportsClassTemplate(ExtensionContext extensionContext) {
			boolean supported = super.supportsClassTemplate(extensionContext);
			LIMITED.add(limitsBetweenInvocations(extensionContext));
			return supported;
		}
	}

	/** A template class holding a template test. */
	@ParameterizedClass
	@ValueSource(ints = { 1 })
	@ExtendWith(RecordingTimeoutExtension.class)
	static class TemplateFixture {

		/** The argument of this run of the class. */
		@Parameter
		int run;

		/**
		 * One template test.
		 *
		 * @param value its argument
		 */
		@ParameterizedTest
		@ValueSource(ints = { 1 })
		void template(int value) {
			assertEquals(run, value);
		}
	}

	/** Forgets what an earlier run recorded. */
	@BeforeEach
	void clear() {
		LIMITED.clear();
	}

	/**
	 * Runs the fixture with Ares on or off.
	 *
	 * @param enabled the value of the switch the build plugin passes
	 */
	private void runWithAres(String enabled) {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(temporaryFolder.toString());
		parameters.put(AutoInjectionRun.AUTODETECTION, "false");
		parameters.put(AresAutoInjectionSettings.ENABLED, enabled);
		AutoInjectionRun.run(parameters, selectClass(TemplateFixture.class)).testEvents()
				.assertStatistics(statistics -> statistics.failed(0).succeeded(1));
	}

	/** With Ares on, the template class and the template test both get a limit. */
	@Test
	void templatesAreLimitedWhileAresIsOn() {
		runWithAres("true");
		assertEquals(List.of(true, true), LIMITED);
	}

	/** With Ares switched off by the build plugin, no template gets a limit. */
	@Test
	void templatesAreNotLimitedWhenTheBuildSwitchesAresOff() {
		runWithAres("false");
		assertEquals(List.of(false, false), LIMITED);
	}
}
