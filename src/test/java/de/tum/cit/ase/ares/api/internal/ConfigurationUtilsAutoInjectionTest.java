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

	@TempDir
	Path projectDirectory;

	@BeforeEach
	void writePolicies() throws IOException {
		Files.copy(TIMEOUT_POLICY, projectDirectory.resolve("Timeout.yaml"));
		Files.writeString(projectDirectory.resolve("Broken.yaml"), "thisPolicyFileCompliesToThePolicyVersion: [");
	}

	/** A test without any policy annotation. */
	static class PlainClass {
		void plain() {
		}
	}

	/** A test whose policy names a file relative to the project. */
	@Policy("Timeout.yaml")
	static class RelativePolicyClass {
		void relative() {
		}
	}

	/** A test whose policy cannot be read. */
	@Policy("Broken.yaml")
	static class BrokenPolicyClass {
		void broken() {
		}
	}

	private Map<String, String> plugin(String standardPolicy, boolean enabled) {
		Map<String, String> parameters = AutoInjectionRun.activeParameters(projectDirectory.toString());
		parameters.put(AresAutoInjectionSettings.PROJECT_DIR, projectDirectory.toString());
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, standardPolicy);
		parameters.put(AresAutoInjectionSettings.ENABLED, String.valueOf(enabled));
		return parameters;
	}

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

	@Test
	void theStandardPolicysTimeoutAppliesWithoutAnAnnotation() throws NoSuchMethodException {
		JupiterContext context = contextOf(PlainClass.class, "plain", plugin("Timeout.yaml", true));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isPresent());
		assertEquals(Optional.of("Timeout.yaml"), ConfigurationUtils.findPolicyFileName(context));
	}

	@Test
	void aRelativePolicyResolvesAgainstTheProjectDirectory() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", plugin("", true));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isPresent());
	}

	@Test
	void aSwitchedOffExerciseHasNoTestBehaviour() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", plugin("Timeout.yaml", false));
		assertTrue(ConfigurationUtils.findPolicyStrictTimeout(context).isEmpty());
		assertTrue(ConfigurationUtils.findPolicyFileName(context).isEmpty());
	}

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

	@Test
	void withoutAPluginARelativePolicyStaysRelativeToTheWorkingDirectory() throws NoSuchMethodException {
		JupiterContext context = contextOf(RelativePolicyClass.class, "relative", Map.of());
		assertThrows(SecurityException.class, () -> ConfigurationUtils.findPolicyStrictTimeout(context));
	}
}
