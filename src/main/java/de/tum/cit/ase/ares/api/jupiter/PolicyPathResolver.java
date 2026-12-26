package de.tum.cit.ase.ares.api.jupiter;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.internal.ConfigurationUtils;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;

/**
 * Decides which policy file a test runs under: a method {@code @Policy} first,
 * then a class one, then the exercise's standard policy from the build plugin,
 * and otherwise none, which means Ares's built-in restrictive default.
 */
@API(status = Status.INTERNAL)
public final class PolicyPathResolver {

	/**
	 * What the resolver decided for one test.
	 *
	 * @param activated         false when {@code @Policy(activated=false)} applies
	 * @param annotated         whether the test or its class has {@code @Policy}
	 * @param policyPath        the policy file, or null for the default
	 * @param withinPath        the bytecode folder analysis is limited to
	 * @param projectFolder     the project folder of the analysis
	 * @param annotationPresets the presets the annotation adds
	 */
	public record Resolution(boolean activated, boolean annotated, @Nullable Path policyPath, @Nonnull Path withinPath,
			@Nonnull Path projectFolder, @Nonnull List<SecurityPolicyPreset> annotationPresets) {
	}

	/**
	 * The policy file whose test behaviour (timeouts, output, feedback, hidden
	 * tests) applies while a build plugin is active.
	 *
	 * @param policyPath the policy file, absolute and normalised
	 * @param presets    the presets the {@code @Policy} adds to the file
	 */
	public record BehaviourPolicy(@Nonnull Path policyPath, @Nonnull List<SecurityPolicyPreset> presets) {

		/** Copies the preset list, so the record cannot change after it is built. */
		public BehaviourPolicy {
			presets = List.copyOf(presets);
		}
	}

	/** Not instantiable. */
	private PolicyPathResolver() {
	}

	/**
	 * Resolves the policy of the test the context describes. With an active plugin,
	 * relative paths resolve against the project directory; without one, they stay
	 * relative to the working directory, as before. A deactivated policy is not
	 * looked up.
	 */
	@Nonnull
	public static Resolution resolve(@Nonnull JupiterContext testContext, @Nonnull AresAutoInjectionSettings settings) {
		Optional<Policy> policy = ConfigurationUtils.findPolicy(testContext);
		Optional<String> annotatedValue = policy.map(Policy::value).filter(value -> !value.isBlank());
		Optional<String> standardValue = standardValue(settings);
		boolean activated = policy.map(Policy::activated).orElse(true);
		Path policyPath = annotatedValue.or(() -> standardValue).filter(value -> activated)
				.map(value -> existingPolicyFile(value, settings)).orElse(null);
		Path withinPath = policy.filter(p -> activated && !p.withinPath().isBlank())
				.map(JupiterSecurityExtension::testAndGetPolicyWithinPath).orElse(Path.of(""));
		Path projectFolder = settings.active() ? settings.projectDirectory() : Path.of("").toAbsolutePath();
		List<SecurityPolicyPreset> annotationPresets = policy.filter(p -> activated)
				.map(ConfigurationUtils::annotationPresetsOf).orElse(List.of());
		return new Resolution(activated, policy.isPresent(), policyPath, withinPath, projectFolder, annotationPresets);
	}

	/**
	 * Decides which policy file's test behaviour applies while a build plugin is
	 * active, by the same rules as the security checks: none when the plugin
	 * switched Ares off or the {@code @Policy} is deactivated, else its file or the
	 * standard policy, relative to the project directory.
	 *
	 * @param policy   the nearest {@code @Policy}, if any
	 * @param settings the plugin's settings
	 * @return the policy file and presets; empty when no file applies
	 * @throws SecurityException if the file does not exist or is no path
	 */
	@Nonnull
	public static Optional<BehaviourPolicy> forBehaviour(@Nonnull Optional<Policy> policy,
			@Nonnull AresAutoInjectionSettings settings) {
		if (settings.switchedOff() || !policy.map(Policy::activated).orElse(true)) {
			return Optional.empty();
		}
		List<SecurityPolicyPreset> presets = policy.map(ConfigurationUtils::annotationPresetsOf).orElse(List.of());
		return policy.map(Policy::value).filter(value -> !value.isBlank()).or(() -> standardValue(settings))
				.map(value -> new BehaviourPolicy(followingLinks(existingPolicyFile(value, settings).toAbsolutePath()),
						presets));
	}

	/** The plugin's standard policy value, empty without a plugin or when blank. */
	private static Optional<String> standardValue(AresAutoInjectionSettings settings) {
		return Optional.of(settings.standardPolicy()).filter(value -> settings.active() && !value.isBlank());
	}

	/**
	 * Returns the policy file a value names, refusing one that does not exist or
	 * cannot be a path.
	 */
	@Nonnull
	static Path existingPolicyFile(@Nonnull String value, @Nonnull AresAutoInjectionSettings settings) {
		try {
			Path given = Path.of(value);
			Path policyPath = followingLinks(
					settings.active() && !given.isAbsolute() ? settings.projectDirectory().resolve(given) : given);
			if (!policyPath.toFile().exists()) {
				throw new SecurityException(Messages.localized("security.policy.reader.path.not.exists", policyPath));
			}
			return policyPath;
		} catch (InvalidPathException exception) {
			throw new SecurityException(Messages.localized("security.policy.reader.path.invalid", value));
		}
	}

	/**
	 * Removes the {@code ..} steps of a policy path as the file system reads them,
	 * following a link before stepping out of it, so the file read is the file the
	 * protection of policy files covers. A path without such a step is only tidied,
	 * and one that cannot be followed is returned unchanged.
	 *
	 * @param path the path
	 * @return the path without {@code ..} steps, where they can be followed
	 */
	@Nonnull
	static Path followingLinks(@Nonnull Path path) {
		for (Path part : path) {
			if ("..".equals(part.toString())) {
				try {
					return path.toRealPath();
				} catch (IOException unreachable) {
					return path;
				}
			}
		}
		return path.normalize();
	}
}
