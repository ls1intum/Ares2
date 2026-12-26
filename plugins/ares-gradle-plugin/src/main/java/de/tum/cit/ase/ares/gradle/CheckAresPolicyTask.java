package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.nio.file.Path;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReader;

/**
 * Checks the exercise's base policy before the tests run: it must be meant for
 * Gradle, and must not need a part of Ares the build file switched off. A
 * policy that cannot be read is left to Ares, which reports it in the test run.
 */
@DisableCachingByDefault(because = "It only checks the build and produces no output to cache")
public abstract class CheckAresPolicyTask extends DefaultTask {

	/** Creates the object; Gradle fills in its properties. */
	public CheckAresPolicyTask() {
		super();
	}

	/**
	 * The base policy file, or nothing for Ares's built-in policy.
	 *
	 * @return the policy file
	 */
	@InputFiles
	@PathSensitive(PathSensitivity.RELATIVE)
	public abstract ConfigurableFileCollection getPolicy();

	/**
	 * The project folder, against which the policy's own paths are read.
	 *
	 * @return the folder's absolute path
	 */
	@Input
	public abstract Property<String> getProjectDirectory();

	/**
	 * Whether the instrumentation agent is attached.
	 *
	 * @return the switch
	 */
	@Input
	public abstract Property<Boolean> getAgentEnabled();

	/**
	 * Whether the AspectJ aspects are woven.
	 *
	 * @return the switch
	 */
	@Input
	public abstract Property<Boolean> getWeaverEnabled();

	/** Reads the policy and stops the build if it cannot run here. */
	@TaskAction
	public void check() {
		for (File file : getPolicy().getFiles()) {
			if (file.isFile()) {
				checkConfiguration(file, configurationOf(file.toPath()));
			}
		}
	}

	/**
	 * Reads the configuration a policy names, or null if Ares cannot read the
	 * policy.
	 */
	private ProgrammingLanguageConfiguration configurationOf(Path policy) {
		try {
			return SecurityPolicyYAMLReader.yamlBuilder().yamlMapper(new YAMLMapper())
					.projectRootPath(Path.of(getProjectDirectory().get())).build().readSecurityPolicyFrom(policy)
					.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed();
		} catch (RuntimeException unreadable) {
			getLogger().info("Ares reads {} again in the test run and reports what is wrong there", policy, unreadable);
			return null;
		}
	}

	/** Refuses a Maven configuration, and one whose backend is switched off. */
	private void checkConfiguration(File policy, ProgrammingLanguageConfiguration configuration) {
		if (configuration == null) {
			return;
		}
		String name = configuration.name();
		if (name.contains("_MAVEN_")) {
			throw AresMessages.refusal("ares.gradle.policy.maven", policy, name);
		}
		if (name.endsWith("_INSTRUMENTATION") && !getAgentEnabled().get()) {
			throw AresMessages.refusal("ares.gradle.policy.backend.off", policy, name,
					AresAutoInjectionSettings.AGENT_ENABLED);
		}
		if (name.endsWith("_ASPECTJ") && !getWeaverEnabled().get()) {
			throw AresMessages.refusal("ares.gradle.policy.backend.off", policy, name,
					AresAutoInjectionSettings.WEAVER_ENABLED);
		}
	}
}
