package de.tum.cit.ase.ares.maven;

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReader;

/**
 * Checks the base policy before anything is compiled: it must be meant for
 * Maven, and the part of Ares it needs must be switched on. A policy that
 * cannot be read is left to the test run, which reports what is wrong with it.
 */
@Mojo(name = "check-policy", defaultPhase = LifecyclePhase.VALIDATE, threadSafe = true)
public class CheckPolicyMojo extends AbstractAresMojo {

	/** Creates the goal; Maven fills in its fields. */
	public CheckPolicyMojo() {
		super();
	}

	/**
	 * Runs the check.
	 *
	 * @throws MojoFailureException if the policy does not fit this build
	 */
	@Override
	public void execute() throws MojoFailureException {
		AresSettings settings = settings();
		if (!settings.enabled() || settings.standardPolicy().isEmpty()) {
			return;
		}
		Path policy = project().getBasedir().toPath().resolve(settings.standardPolicy());
		if (Files.isRegularFile(policy)) {
			check(policy, configurationOf(policy), settings);
		}
	}

	/**
	 * Reads which configuration the policy names.
	 *
	 * @param policy the policy file
	 * @return the configuration, or null if the policy cannot be read
	 */
	private ProgrammingLanguageConfiguration configurationOf(Path policy) {
		try {
			return SecurityPolicyYAMLReader.yamlBuilder().yamlMapper(new YAMLMapper())
					.projectRootPath(project().getBasedir().toPath()).build().readSecurityPolicyFrom(policy)
					.regardingTheSupervisedCode().theFollowingProgrammingLanguageConfigurationIsUsed();
		} catch (RuntimeException unreadable) {
			getLog().info("Ares reads " + policy + " again in the test run and reports what is wrong there");
			return null;
		}
	}

	/**
	 * Refuses a configuration for Gradle, and one whose part of Ares is off.
	 *
	 * @param policy        the policy file, for the message
	 * @param configuration the configuration it names, or null
	 * @param settings      the instructor's settings
	 * @throws MojoFailureException if the configuration does not fit
	 */
	private static void check(Path policy, ProgrammingLanguageConfiguration configuration, AresSettings settings)
			throws MojoFailureException {
		if (configuration == null) {
			return;
		}
		String name = configuration.name();
		if (name.contains("_GRADLE_")) {
			throw failure("ares.maven.policy.gradle", policy, name);
		}
		if (name.endsWith("_INSTRUMENTATION") && !settings.agentEnabled()) {
			throw failure("ares.maven.policy.backend.off", policy, name, AresAutoInjectionSettings.AGENT_ENABLED);
		}
		if (name.endsWith("_ASPECTJ") && !settings.weaverEnabled()) {
			throw failure("ares.maven.policy.backend.off", policy, name, AresAutoInjectionSettings.WEAVER_ENABLED);
		}
	}

	/**
	 * Builds the failure that stops the build with one of the plugin's messages.
	 *
	 * @param key       the message's name
	 * @param arguments the values for its placeholders
	 * @return the failure, to be thrown
	 */
	private static MojoFailureException failure(String key, Object... arguments) {
		return new MojoFailureException(AresMessages.localized(key, arguments));
	}
}
