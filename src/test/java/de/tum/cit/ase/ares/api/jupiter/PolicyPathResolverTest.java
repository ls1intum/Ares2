package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.testutilities.LocalizedRefusal;
import de.tum.cit.ase.ares.testutilities.MockContexts;

class PolicyPathResolverTest {

	@TempDir
	Path projectDirectory;

	private Path standardPolicy;
	private Path classPolicy;
	private Path methodPolicy;

	@BeforeEach
	void writePolicies() throws IOException {
		standardPolicy = Files.writeString(projectDirectory.resolve("Standard.yaml"), "standard");
		classPolicy = Files.writeString(projectDirectory.resolve("Class.yaml"), "class");
		methodPolicy = Files.writeString(projectDirectory.resolve("Method.yaml"), "method");
	}

	/** A class whose own policy is overridden by one method. */
	@Policy("Class.yaml")
	static class AnnotatedClass {
		@Policy("Method.yaml")
		void methodPolicy() {
		}

		void classPolicy() {
		}
	}

	/** A class without any policy. */
	static class PlainClass {
		void plain() {
		}

		@Policy(value = "Missing.yaml", activated = false)
		void deactivated() {
		}

		@Policy("Missing.yaml")
		void missing() {
		}
	}

	/** Tests with a blank policy, with and without presets. */
	static class BlankPolicyClass {
		@Policy(presets = SecurityPolicyPreset.NO_EXTERNAL_ACCESS)
		void withPresets() {
		}

		@Policy
		void withoutPresets() {
		}
	}

	private AresAutoInjectionSettings settings(String standard) {
		return new AresAutoInjectionSettings(true, true, standard, true, true, projectDirectory, List.of());
	}

	private static JupiterContext contextOf(Class<?> testClass, String methodName) throws NoSuchMethodException {
		return JupiterContext.of(MockContexts.forMethod(testClass, methodName));
	}

	@Test
	void methodPolicyWinsOverClassPolicyAndSetting() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(AnnotatedClass.class, "methodPolicy"), settings("Standard.yaml"));
		assertEquals(methodPolicy, resolution.policyPath());
	}

	@Test
	void classPolicyWinsOverSetting() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(AnnotatedClass.class, "classPolicy"), settings("Standard.yaml"));
		assertEquals(classPolicy, resolution.policyPath());
	}

	@Test
	void settingAppliesWithoutAnnotation() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				settings("Standard.yaml"));
		assertEquals(standardPolicy, resolution.policyPath());
		assertFalse(resolution.annotated());
		assertEquals(projectDirectory, resolution.projectFolder());
	}

	@Test
	void noPolicyAnywhereMeansTheRestrictiveDefault() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				settings(""));
		assertNull(resolution.policyPath());
		assertTrue(resolution.activated());
	}

	@Test
	void deactivatedPolicyIsNotLookedUp() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(PlainClass.class, "deactivated"), settings(""));
		assertFalse(resolution.activated());
		assertNull(resolution.policyPath());
	}

	@Test
	void missingPolicyIsRefusedInBothLanguages() throws NoSuchMethodException {
		JupiterContext context = contextOf(PlainClass.class, "missing");
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.resolve(context, settings("")), "security.policy.reader.path.not.exists",
				projectDirectory.resolve("Missing.yaml"));
	}

	@Test
	void invalidPolicyPathIsRefusedInBothLanguages() {
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.existingPolicyFile("bad\0path", settings("")),
				"security.policy.reader.path.invalid", "bad\0path");
	}

	@Test
	void withoutPluginPathsStayRelativeToTheWorkingDirectory() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				AresAutoInjectionSettings.inactive());
		assertNull(resolution.policyPath());
		assertEquals(Path.of("").toAbsolutePath(), resolution.projectFolder());
		assertEquals(Path.of("pom.xml"),
				PolicyPathResolver.existingPolicyFile("pom.xml", AresAutoInjectionSettings.inactive()));
	}

	@Test
	void presetsOnABlankPolicyStayRefusedUnderAStandardPolicy() throws NoSuchMethodException {
		JupiterContext context = contextOf(BlankPolicyClass.class, "withPresets");
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.resolve(context, settings("Standard.yaml")),
				"security.policy.annotation.presets.without.file", List.of(SecurityPolicyPreset.NO_EXTERNAL_ACCESS));
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.forBehaviour(ConfigurationUtils.findPolicy(context),
						settings("Standard.yaml")),
				"security.policy.annotation.presets.without.file", List.of(SecurityPolicyPreset.NO_EXTERNAL_ACCESS));
	}

	@Test
	void blankPolicyWithoutPresetsFallsBackToTheStandardPolicy() throws NoSuchMethodException {
		JupiterContext context = contextOf(BlankPolicyClass.class, "withoutPresets");
		assertEquals(standardPolicy, PolicyPathResolver.resolve(context, settings("Standard.yaml")).policyPath());
		assertEquals(standardPolicy.toAbsolutePath().normalize(),
				PolicyPathResolver.forBehaviour(ConfigurationUtils.findPolicy(context), settings("Standard.yaml"))
						.orElseThrow().policyPath());
	}
}
