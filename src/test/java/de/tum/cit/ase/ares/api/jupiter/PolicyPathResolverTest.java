package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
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
import de.tum.cit.ase.ares.testutilities.MethodContexts;

class PolicyPathResolverTest {

	/** The project folder of the fake build plugin. */
	@TempDir
	Path projectDirectory;

	/** The standard policy file. */
	private Path standardPolicy;
	/** The policy file of the class. */
	private Path classPolicy;
	/** The policy file of one method. */
	private Path methodPolicy;

	/**
	 * Writes the three policy files.
	 *
	 * @throws IOException if they cannot be written
	 */
	@BeforeEach
	void writePolicies() throws IOException {
		standardPolicy = Files.writeString(projectDirectory.resolve("Standard.yaml"), "standard");
		classPolicy = Files.writeString(projectDirectory.resolve("Class.yaml"), "class");
		methodPolicy = Files.writeString(projectDirectory.resolve("Method.yaml"), "method");
	}

	/** A class whose own policy is overridden by one method. */
	@Policy("Class.yaml")
	static class AnnotatedClass {
		/** A method with its own policy. */
		@Policy("Method.yaml")
		void methodPolicy() {
		}

		/** A method under the class policy. */
		void classPolicy() {
		}
	}

	/** A class without any policy. */
	static class PlainClass {
		/** A method with no policy. */
		void plain() {
		}

		/** A method whose policy is switched off. */
		@Policy(value = "Missing.yaml", activated = false)
		void deactivated() {
		}

		/** A method whose policy file is missing. */
		@Policy("Missing.yaml")
		void missing() {
		}
	}

	/** Tests with a blank policy, with and without presets. */
	static class BlankPolicyClass {
		/** A method with presets on a blank policy. */
		@Policy(presets = SecurityPolicyPreset.NO_EXTERNAL_ACCESS)
		void withPresets() {
		}

		/** A method with a blank policy. */
		@Policy
		void withoutPresets() {
		}
	}

	/**
	 * The settings of an active plugin.
	 *
	 * @param standard the standard policy setting
	 * @return the settings
	 */
	private AresAutoInjectionSettings settings(String standard) {
		return new AresAutoInjectionSettings(true, true, standard, true, true, projectDirectory, List.of());
	}

	/**
	 * A test context for one method.
	 *
	 * @param testClass  the class
	 * @param methodName the method
	 * @return the context
	 * @throws NoSuchMethodException if the method is missing
	 */
	private static JupiterContext contextOf(Class<?> testClass, String methodName) throws NoSuchMethodException {
		return JupiterContext.of(MethodContexts.contextFor(testClass, methodName));
	}

	/** Method policy wins over class policy and setting. */
	@Test
	void methodPolicyWinsOverClassPolicyAndSetting() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(AnnotatedClass.class, "methodPolicy"), settings("Standard.yaml"));
		assertEquals(methodPolicy, resolution.policyPath());
	}

	/** Class policy wins over setting. */
	@Test
	void classPolicyWinsOverSetting() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(AnnotatedClass.class, "classPolicy"), settings("Standard.yaml"));
		assertEquals(classPolicy, resolution.policyPath());
	}

	/** Setting applies without annotation. */
	@Test
	void settingAppliesWithoutAnnotation() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				settings("Standard.yaml"));
		assertEquals(standardPolicy, resolution.policyPath());
		assertFalse(resolution.annotated());
		assertEquals(projectDirectory, resolution.projectFolder());
	}

	/** No policy anywhere means the restrictive default. */
	@Test
	void noPolicyAnywhereMeansTheRestrictiveDefault() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				settings(""));
		assertNull(resolution.policyPath());
		assertTrue(resolution.activated());
	}

	/** Deactivated policy is not looked up. */
	@Test
	void deactivatedPolicyIsNotLookedUp() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver
				.resolve(contextOf(PlainClass.class, "deactivated"), settings(""));
		assertFalse(resolution.activated());
		assertNull(resolution.policyPath());
	}

	/** Missing policy is refused in both languages. */
	@Test
	void missingPolicyIsRefusedInBothLanguages() throws NoSuchMethodException {
		JupiterContext context = contextOf(PlainClass.class, "missing");
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.resolve(context, settings("")), "security.policy.reader.path.not.exists",
				projectDirectory.resolve("Missing.yaml"));
	}

	/** Invalid policy path is refused in both languages. */
	@Test
	void invalidPolicyPathIsRefusedInBothLanguages() {
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> PolicyPathResolver.existingPolicyFile("bad\0path", settings("")),
				"security.policy.reader.path.invalid", "bad\0path");
	}

	/**
	 * A policy path stepping out of a link with {@code ..} selects the file the
	 * file system opens for it: the one beside the link's target where the system
	 * follows the link first, as Linux and macOS do, and the textual one where it
	 * removes the step first, as Windows does. Both files exist with different
	 * contents, so the file opened tells which one the system names.
	 *
	 * @throws IOException if the folders, files or link cannot be made
	 */
	@Test
	void aPathSteppingOutOfALinkSelectsTheFileTheFileSystemNames() throws IOException {
		Path target = Files.createDirectories(projectDirectory.resolve("alternate/sub"));
		Path beside = Files.writeString(projectDirectory.resolve("alternate/Later.yaml"), "beside");
		Path textual = Files.writeString(projectDirectory.resolve("Later.yaml"), "textual");
		try {
			Files.createSymbolicLink(projectDirectory.resolve("link"), target);
		} catch (UnsupportedOperationException | FileSystemException unsupported) {
			assumeTrue(false, "symbolic links are not available: " + unsupported.getMessage());
		}
		Path opened = "beside".equals(Files.readString(projectDirectory.resolve("link/../Later.yaml"))) ? beside
				: textual;
		assertEquals(opened.toRealPath(),
				PolicyPathResolver.existingPolicyFile("link/../Later.yaml", settings("")).toRealPath());
		assertEquals(opened.toRealPath(),
				PolicyPathResolver.followingLinks(projectDirectory.resolve("link/../Later.yaml")));
	}

	/** Without plugin paths stay relative to the working directory. */
	@Test
	void withoutPluginPathsStayRelativeToTheWorkingDirectory() throws NoSuchMethodException {
		PolicyPathResolver.Resolution resolution = PolicyPathResolver.resolve(contextOf(PlainClass.class, "plain"),
				AresAutoInjectionSettings.inactive());
		assertNull(resolution.policyPath());
		assertEquals(Path.of("").toAbsolutePath(), resolution.projectFolder());
		assertEquals(Path.of("pom.xml"),
				PolicyPathResolver.existingPolicyFile("pom.xml", AresAutoInjectionSettings.inactive()));
	}

	/** Presets on a blank policy stay refused under a standard policy. */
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

	/** Blank policy without presets falls back to the standard policy. */
	@Test
	void blankPolicyWithoutPresetsFallsBackToTheStandardPolicy() throws NoSuchMethodException {
		JupiterContext context = contextOf(BlankPolicyClass.class, "withoutPresets");
		assertEquals(standardPolicy, PolicyPathResolver.resolve(context, settings("Standard.yaml")).policyPath());
		assertEquals(standardPolicy.toAbsolutePath().normalize(),
				PolicyPathResolver.forBehaviour(ConfigurationUtils.findPolicy(context), settings("Standard.yaml"))
						.orElseThrow().policyPath());
	}
}
