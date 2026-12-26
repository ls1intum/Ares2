package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.MockContexts;
import de.tum.cit.ase.ares.testutilities.MockStores;

/**
 * Proves that the test-behaviour lookups follow the build plugin's choice of
 * policy while a plugin is active, and keep their old path without one.
 */
class ConfigurationUtilsAutoInjectionTest {

	/** A policy whose only test behaviour is a strict timeout. */
	private static final Path TIMEOUT_POLICY = Path
			.of("src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml");

	/** The project folder of the fake build plugin. */
	@TempDir
	Path projectDirectory;

	/**
	 * Writes a readable and a broken policy into the project folder.
	 *
	 * @throws IOException if they cannot be written
	 */
	@BeforeEach
	void writePolicies() throws IOException {
		Files.copy(TIMEOUT_POLICY, projectDirectory.resolve("Timeout.yaml"));
		Files.writeString(projectDirectory.resolve("Broken.yaml"), "thisPolicyFileCompliesToThePolicyVersion: [");
	}

	/** A test without any policy annotation. */
	static class PlainClass {
		/** A test method with no policy. */
		void plain() {
		}
	}

	/** A test whose policy names a file relative to the project. */
	@Policy("Timeout.yaml")
	static class RelativePolicyClass {
		/** A test method under the relative policy. */
		void relative() {
		}
	}

	/** A test whose policy cannot be read. */
	@Policy("Broken.yaml")
	static class BrokenPolicyClass {
		/** A test method under the broken policy. */
		void broken() {
		}
	}

	/**
	 * The settings of an active build plugin.
	 *
	 * @param standardPolicy the standard policy setting
	 * @param enabled        whether the exercise has Ares on
	 * @return the settings
	 */
	private Map<String, String> plugin(String standardPolicy, boolean enabled) {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(projectDirectory.toString());
		parameters.put(AresAutoInjectionSettings.PROJECT_DIR, projectDirectory.toString());
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, standardPolicy);
		parameters.put(AresAutoInjectionSettings.ENABLED, String.valueOf(enabled));
		return parameters;
	}

	/**
	 * A test context for one method under the given settings.
	 *
	 * @param testClass  the class
	 * @param methodName the method
	 * @param parameters the plugin settings
	 * @return the context
	 * @throws NoSuchMethodException if the method is missing
	 */
	private static JupiterContext contextOf(Class<?> testClass, String methodName, Map<String, String> parameters)
			throws NoSuchMethodException {
		ExtensionContext context = MockContexts.forMethod(testClass, methodName);
		when(context.getRoot()).thenReturn(context);
		ExtensionContext.Store store = MockStores.workingStore();
		when(context.getStore(any())).thenReturn(store);
		when(context.getConfigurationParameter(anyString()))
				.thenAnswer(call -> Optional.ofNullable(parameters.get(call.<String>getArgument(0))));
		return JupiterContext.of(context);
	}

	/** The standard policy's timeout applies without an annotation. */
	@Test
	void theStandardPolicysTimeoutAppliesWithoutAnAnnotation() throws NoSuchMethodException {
		JupiterContext context = contextOf(PlainClass.class, "plain", plugin("Timeout.yaml", true));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isPresent());
		assertEquals(Optional.of("Timeout.yaml"), ConfigurationUtils.findPolicyFileName(context));
	}

	/** A relative policy resolves against the project directory. */
	@Test
	void aRelativePolicyResolvesAgainstTheProjectDirectory() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", plugin("", true));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isPresent());
	}

	/** A switched off exercise has no test behaviour. */
	@Test
	void aSwitchedOffExerciseHasNoTestBehaviour() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", plugin("Timeout.yaml", false));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isEmpty());
		assertTrue(ConfigurationUtils.findPolicyFileName(context).isEmpty());
	}

	/**
	 * An unreadable behaviour prints the failed line and the lookup still fails.
	 */
	@Test
	void anUnreadableBehaviourPrintsTheFailedLineAndTheLookupStillFails() throws NoSuchMethodException {
		JupiterContext context = contextOf(BrokenPolicyClass.class, "broken", plugin("", true));
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ReadinessConsole.keepConsole(context.getExtensionContext(),
				new PrintStream(output, true, StandardCharsets.UTF_8));
		ConfigurationUtils.prepareTestBehavior(context);
		List<String> lines = output.toString(StandardCharsets.UTF_8).lines().filter(line -> !line.isEmpty()).toList();
		assertEquals(1, lines.size(), lines.toString());
		assertTrue(lines.get(0).startsWith(ReadinessConsole.PREFIX + "FAILED code=POLICY_UNREADABLE "), lines.get(0));
		assertThrows(RuntimeException.class, () -> ConfigurationUtils.findPolicyStrictTimeout(context));
	}

	/**
	 * Without a plugin a relative policy stays relative to the working directory.
	 */
	@Test
	void withoutAPluginARelativePolicyStaysRelativeToTheWorkingDirectory() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", Map.of());
		assertThrows(SecurityException.class, () -> ConfigurationUtils.findPolicyStrictTimeout(context));
	}
}
