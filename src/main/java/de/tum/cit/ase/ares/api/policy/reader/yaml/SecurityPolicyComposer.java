package de.tum.cit.ase.ares.api.policy.reader.yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;

import com.fasterxml.jackson.databind.ObjectMapper;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;

/**
 * Builds the policy Ares enforces from a policy file, the parent files it
 * extends, and the presets they and the test's annotation name.
 * <p>
 * A parent must lie in the folder of the file naming it, or below, after
 * following links; a chain that returns to a file is a cycle. Every failure
 * stops the run, as a policy that cannot be built completely must not run.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
final class SecurityPolicyComposer {

	/** Prevents instances of this utility. */
	private SecurityPolicyComposer() {
		throw new UnsupportedOperationException("SecurityPolicyComposer is a utility class");
	}

	/**
	 * Composes a policy file with its parents and presets; a file naming neither,
	 * without annotation presets, comes back unchanged.
	 *
	 * @param policyFile        the path the policy file was read from.
	 * @param policy            the policy file as read.
	 * @param annotationPresets the annotation's presets.
	 * @param fileReader        reads one parent file.
	 * @param objectMapper      reads presets.
	 * @return the composed policy and every file read.
	 * @throws SecurityException if a layer is unusable.
	 */
	@Nonnull
	static ComposedSecurityPolicy compose(@Nonnull Path policyFile, @Nonnull SecurityPolicy policy,
			@Nonnull List<SecurityPolicyPreset> annotationPresets, @Nonnull Function<Path, SecurityPolicy> fileReader,
			@Nonnull ObjectMapper objectMapper) {
		List<Path> chainFiles = new ArrayList<>();
		List<SecurityPolicy> chain = new ArrayList<>();
		collectChain(policyFile, policy, fileReader, chainFiles, chain);
		Set<SecurityPolicyPreset> presets = new LinkedHashSet<>();
		for (int index = chain.size() - 1; index >= 0; index--) {
			presets.addAll(chain.get(index).basedOnTheFollowingPresets());
		}
		presets.addAll(annotationPresets);
		if (chain.size() == 1 && presets.isEmpty()) {
			return new ComposedSecurityPolicy(policy, chainFiles);
		}
		List<SecurityPolicy> layers = new ArrayList<>();
		List<String> layerNames = new ArrayList<>();
		for (SecurityPolicyPreset preset : presets) {
			layers.add(SecurityPolicyPresetResolver.readPreset(preset, objectMapper));
			layerNames.add(preset.name());
		}
		for (int index = chain.size() - 1; index >= 0; index--) {
			layers.add(chain.get(index));
			layerNames.add(chainFiles.get(index).toString());
		}
		requireVersionOfEveryLayer(policyFile, policy, layers, layerNames);
		return new ComposedSecurityPolicy(SecurityPolicyMerger.merge(layers, List.copyOf(presets)), chainFiles);
	}

	/**
	 * Follows the parent files from the policy file upwards, keeping each file and
	 * its real path, the policy file first.
	 *
	 * @param realPolicyFile the path the policy file was read from.
	 * @param policy         the policy file as read.
	 * @param fileReader     reads one parent file.
	 * @param chainFiles     receives the real paths.
	 * @param chain          receives the files as read.
	 * @throws SecurityException if a parent is unusable or the chain is a cycle.
	 */
	private static void collectChain(@Nonnull Path realPolicyFile, @Nonnull SecurityPolicy policy,
			@Nonnull Function<Path, SecurityPolicy> fileReader, @Nonnull List<Path> chainFiles,
			@Nonnull List<SecurityPolicy> chain) {
		Set<Path> seen = new HashSet<>();
		Path current = realPolicyFile;
		SecurityPolicy currentPolicy = policy;
		seen.add(current);
		chainFiles.add(current);
		chain.add(currentPolicy);
		while (currentPolicy.extendsThePolicyFile() != null) {
			Path parent = resolveParent(current, currentPolicy.extendsThePolicyFile());
			if (!seen.add(parent)) {
				throw new SecurityException(Messages.localized("security.policy.parent.cycle", parent));
			}
			currentPolicy = fileReader.apply(parent);
			chainFiles.add(parent);
			chain.add(currentPolicy);
			current = parent;
		}
	}

	/**
	 * Resolves a parent path against the folder of the file naming it, follows
	 * links, and requires the result to lie in that folder or below and to have a
	 * single name.
	 *
	 * @param namingFile the real path of the file naming the parent.
	 * @param parentPath the parent path as written.
	 * @return the parent's real path.
	 * @throws SecurityException if the parent is absolute, missing, outside the
	 *                           folder, or a hard link.
	 */
	@Nonnull
	static Path resolveParent(@Nonnull Path namingFile, @Nonnull String parentPath) {
		Path folder = Objects.requireNonNull(namingFile.getParent(), "a policy file always has a folder");
		Path written;
		try {
			written = Path.of(parentPath);
		} catch (InvalidPathException invalid) {
			throw new SecurityException(Messages.localized("security.policy.parent.missing", parentPath, namingFile),
					invalid);
		}
		if (written.isAbsolute() || written.getRoot() != null) {
			throw new SecurityException(Messages.localized("security.policy.parent.outside", parentPath, namingFile));
		}
		Path real;
		try {
			real = folder.resolve(written).toRealPath();
		} catch (IOException | SecurityException unreadable) {
			throw new SecurityException(Messages.localized("security.policy.parent.missing", parentPath, namingFile),
					unreadable);
		}
		if (!real.startsWith(folder) || !Files.isRegularFile(real)) {
			throw new SecurityException(Messages.localized("security.policy.parent.outside", parentPath, namingFile));
		}
		if (hasSeveralNames(real)) {
			throw new SecurityException(Messages.localized("security.policy.parent.hard.link", real));
		}
		return real;
	}

	/**
	 * Tells whether a file has more than one name, a hard link. Such a file could
	 * be the same file as one outside the folder. A file system without link
	 * counts, such as Windows, reports one name: an accepted limit, since grading
	 * runs on Linux.
	 *
	 * @param file the file's real path.
	 * @return true when it has several names.
	 * @throws SecurityException if a reported count cannot be read.
	 */
	static boolean hasSeveralNames(@Nonnull Path file) {
		if (!file.getFileSystem().supportedFileAttributeViews().contains("unix")) {
			return false;
		}
		try {
			return ((Number) Files.getAttribute(file, "unix:nlink")).intValue() > 1;
		} catch (IOException | UnsupportedOperationException | ClassCastException unreadable) {
			throw new SecurityException(Messages.localized("security.policy.parent.hard.link", file), unreadable);
		}
	}

	/**
	 * Requires the policy file to declare at least the highest version of any layer
	 * it builds on, so a file cannot pull in a format it does not declare.
	 *
	 * @param policyFile the policy file, for the message.
	 * @param policy     the policy file as read.
	 * @param layers     every layer, bottom first.
	 * @param layerNames each layer's name, in the same order.
	 * @throws SecurityException naming the first layer with a higher version.
	 */
	private static void requireVersionOfEveryLayer(@Nonnull Path policyFile, @Nonnull SecurityPolicy policy,
			@Nonnull List<SecurityPolicy> layers, @Nonnull List<String> layerNames) {
		int declared = policy.thisPolicyFileCompliesToThePolicyVersion();
		for (int index = 0; index < layers.size(); index++) {
			int needed = layers.get(index).thisPolicyFileCompliesToThePolicyVersion();
			if (needed > declared) {
				throw new SecurityException(Messages.localized("security.policy.version.below.chain", policyFile,
						declared, layerNames.get(index), needed));
			}
		}
	}
}
