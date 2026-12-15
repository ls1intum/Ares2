package de.tum.cit.ase.ares.api.policy.reader.yaml;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.CodeSource;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.fasterxml.jackson.databind.DatabindException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorFieldNames;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicySchemaValidator;

/**
 * Loads the presets shipped inside Ares, each a policy YAML file under
 * {@code policy/presets/}.
 * <p>
 * A preset is read only from Ares's own artefact, so a file the exercise ships
 * at the same path is ignored. It may grant permissions and raise limits, but
 * never name the supervised code, test classes, presets, a parent file, or test
 * behaviour other than the limits.
 *
 * @since 2.1.5
 * @author Luka Petrovic
 */
final class SecurityPolicyPresetResolver {

	/**
	 * Where the bundled preset files live, relative to the root of the Ares
	 * artefact.
	 */
	@Nonnull
	private static final String PRESET_RESOURCE_BASE_PATH = "de/tum/cit/ase/ares/api/policy/presets/";

	/**
	 * The test-behaviour fields a preset may set, by category: the limits only. A
	 * category missing here may not appear in a preset at all.
	 */
	@Nonnull
	private static final Map<String, Set<String>> LIMIT_FIELDS_BY_CATEGORY = Map.of(
			TestBehaviorFieldNames.STRICT_TIMEOUT,
			Set.of(TestBehaviorFieldNames.THE_STRICT_TIMEOUT_IS, TestBehaviorFieldNames.THE_GRACE_PERIOD_IS),
			TestBehaviorFieldNames.OUTPUT, Set.of(TestBehaviorFieldNames.THE_MAXIMUM_NUMBER_OF_OUTPUT_CHARACTERS_IS));

	/** Prevents instances: every method is static. */
	private SecurityPolicyPresetResolver() {
		throw new UnsupportedOperationException("SecurityPolicyPresetResolver is a utility class");
	}

	/**
	 * Reads the bundled file of a preset.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param preset       the preset to read; must not be null.
	 * @param objectMapper the mapper to read the file with; must not be null.
	 * @return the preset as a policy.
	 * @throws SecurityException if the file is missing or not a valid preset.
	 */
	@Nonnull
	static SecurityPolicy readPreset(@Nonnull SecurityPolicyPreset preset, @Nonnull ObjectMapper objectMapper) {
		return readPresetResource(preset.resourceFileName(), objectMapper);
	}

	/**
	 * Reads and checks a preset file by name. Package-visible so a test can show
	 * that a missing file fails closed, which no shipped preset can show.
	 *
	 * @since 2.1.5
	 * @author Luka Petrovic
	 * @param resourceFileName the file name under {@code policy/presets/}.
	 * @param objectMapper     the mapper to read it with.
	 * @return the preset as a policy.
	 * @throws SecurityException if the file is missing or not a valid preset.
	 */
	@Nonnull
	static SecurityPolicy readPresetResource(@Nonnull String resourceFileName, @Nonnull ObjectMapper objectMapper) {
		String resourcePath = "/" + PRESET_RESOURCE_BASE_PATH + resourceFileName;
		try (InputStream resourceStream = openFromOwnCodeSource(PRESET_RESOURCE_BASE_PATH + resourceFileName)) {
			JsonNode presetRoot = objectMapper.readTree(resourceStream);
			SecurityPolicySchemaValidator.validate(presetRoot, false);
			rejectTestBehaviorOtherThanLimits(presetRoot, resourcePath);
			SecurityPolicy presetPolicy = objectMapper.treeToValue(presetRoot, SecurityPolicy.class);
			if (presetPolicy == null || namesTheSupervisedCode(presetPolicy)) {
				throw new SecurityException(
						Messages.localized("security.policy.preset.resource.invalid", resourcePath));
			}
			return presetPolicy;
		} catch (DatabindException | IllegalArgumentException e) {
			throw new SecurityException(Messages.localized("security.policy.preset.resource.invalid", resourcePath), e);
		} catch (IOException e) {
			throw new SecurityException(Messages.localized("security.policy.preset.resource.missing", resourcePath), e);
		}
	}

	/**
	 * Refuses a preset whose test behaviour sets anything but a limit: the strict
	 * timeout, its grace, or the output character limit. Visibility, deadlines,
	 * feedback and the rest belong to the exercise.
	 *
	 * @param presetRoot   the preset's parsed tree, already schema-checked.
	 * @param resourcePath the preset's path, for the message.
	 * @throws SecurityException if it sets anything else.
	 */
	static void rejectTestBehaviorOtherThanLimits(@Nonnull JsonNode presetRoot, @Nonnull String resourcePath) {
		JsonNode behavior = presetRoot.path("regardingTheSupervisedCode").path(TestBehaviorFieldNames.WRAPPER);
		Iterator<Map.Entry<String, JsonNode>> categories = behavior.fields();
		while (categories.hasNext()) {
			Map.Entry<String, JsonNode> category = categories.next();
			Set<String> allowed = LIMIT_FIELDS_BY_CATEGORY.getOrDefault(category.getKey(), Set.of());
			Iterator<String> fields = category.getValue().fieldNames();
			boolean onlyLimits = !allowed.isEmpty();
			while (onlyLimits && fields.hasNext()) {
				onlyLimits = allowed.contains(fields.next());
			}
			if (!onlyLimits) {
				throw new SecurityException(
						Messages.localized("security.policy.preset.resource.invalid", resourcePath));
			}
		}
	}

	/**
	 * Tells whether a preset names a supervised package, a main class or a test
	 * class, which only the policy file may do.
	 *
	 * @param presetPolicy the bound preset; must not be null.
	 * @return true if the preset names any of them.
	 */
	private static boolean namesTheSupervisedCode(@Nonnull SecurityPolicy presetPolicy) {
		SupervisedCode presetSupervisedCode = presetPolicy.regardingTheSupervisedCode();
		return presetSupervisedCode.theSupervisedCodeUsesTheFollowingPackage() != null
				|| presetSupervisedCode.theMainClassInsideThisPackageIs() != null
				|| !presetSupervisedCode.theFollowingClassesAreTestClasses().isEmpty();
	}

	/**
	 * Opens a resource inside the Ares artefact only, ignoring copies elsewhere on
	 * the classpath: exercise classes come first there, so a plain lookup would let
	 * a student file replace a preset.
	 *
	 * @param relativePath the path from the artefact root, no leading slash.
	 * @return a stream over the copy inside Ares.
	 * @throws IOException       if the classpath cannot be read.
	 * @throws SecurityException if Ares holds no such resource.
	 */
	@Nonnull
	private static InputStream openFromOwnCodeSource(@Nonnull String relativePath) throws IOException {
		String ownPrefix = ownCodeSourcePrefix();
		ClassLoader loader = SecurityPolicyPresetResolver.class.getClassLoader();
		if (ownPrefix != null && loader != null) {
			Enumeration<URL> candidates = loader.getResources(relativePath);
			while (candidates.hasMoreElements()) {
				URL candidate = candidates.nextElement();
				if (candidate.toExternalForm().equals(ownPrefix + relativePath)) {
					return candidate.openStream();
				}
			}
		}
		throw new SecurityException(Messages.localized("security.policy.preset.resource.missing", "/" + relativePath));
	}

	/**
	 * Returns the URL prefix every resource inside the Ares artefact starts with:
	 * the directory itself, or {@code jar:<file>!/} for a JAR.
	 *
	 * @return the prefix, or null when the location of Ares is unknown.
	 */
	@Nullable
	private static String ownCodeSourcePrefix() {
		CodeSource codeSource = SecurityPolicyPresetResolver.class.getProtectionDomain().getCodeSource();
		if (codeSource == null || codeSource.getLocation() == null) {
			return null;
		}
		String location = codeSource.getLocation().toExternalForm();
		return location.endsWith("/") ? location : "jar:" + location + "!/";
	}
}
