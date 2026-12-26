package de.tum.cit.ase.ares.api.util;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.annotation.Nonnull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Replaces four placeholders in the text of a security policy:
 * {@code ${PROJECT_ROOT}}, {@code ${java.home}}, {@code ${user.home}} and
 * {@code ${java.io.tmpdir}}. The last three take the values the JVM had when
 * this class was first used, not the values at the time of each reading, so
 * code that changes these settings later cannot change what a policy allows.
 * Unknown placeholders stay as they are.
 *
 * @since 2.0.1
 * @author Markus Paulsen
 * @version 2.0.1
 */
public final class YamlPlaceholderResolver {

	/** The placeholders that stand for a JVM setting, mapped to that setting. */
	@Nonnull
	private static final Map<String, String> PLACEHOLDER_PROPERTIES = Map.of("${java.home}", "java.home",
			"${user.home}", "user.home", "${java.io.tmpdir}", "java.io.tmpdir");

	/**
	 * The JVM setting that names the working folder, used when no root is given.
	 */
	@Nonnull
	private static final String WORKING_DIRECTORY_PROPERTY = "user.dir";

	/**
	 * The JVM settings the placeholders use, read once when this class is first
	 * used in its class loader, an unset setting as the empty string.
	 */
	@Nonnull
	private static final Map<String, String> VALUES_AT_FIRST_USE = valuesNow();

	/** Not instantiable: it only offers static methods. */
	private YamlPlaceholderResolver() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "YamlPlaceholderResolver"));
	}

	/**
	 * Reads the JVM settings the placeholders use, an unset setting as the empty
	 * string.
	 *
	 * @return the settings by name, unchangeable
	 */
	@Nonnull
	private static Map<String, String> valuesNow() {
		Map<String, String> values = new HashMap<>();
		for (String property : List.of("java.home", "user.home", "java.io.tmpdir", WORKING_DIRECTORY_PROPERTY)) {
			values.put(property, System.getProperty(property, ""));
		}
		return Map.copyOf(values);
	}

	/**
	 * Expands the four placeholders, taking {@code ${PROJECT_ROOT}} as the working
	 * folder this class saw when it was first used.
	 *
	 * @param content the text, which may contain placeholders
	 * @return the text with the placeholders replaced
	 */
	@Nonnull
	public static String expand(@Nonnull String content) {
		return expand(content, Path.of(VALUES_AT_FIRST_USE.get(WORKING_DIRECTORY_PROPERTY)));
	}

	/**
	 * Expands the four placeholders in one text value.
	 *
	 * @param content     the text, which may contain placeholders
	 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for
	 * @return the text with the placeholders replaced
	 */
	@Nonnull
	public static String expand(@Nonnull String content, @Nonnull Path projectRoot) {
		return expand(content, projectRoot, VALUES_AT_FIRST_USE);
	}

	/**
	 * Returns the JVM settings every expansion uses that is given no others: the
	 * ones taken when this class was first used, an unset setting as the empty
	 * string.
	 *
	 * @return the settings by name, unchangeable
	 */
	@Nonnull
	public static Map<String, String> valuesAtFirstUse() {
		return Map.copyOf(VALUES_AT_FIRST_USE);
	}

	/**
	 * Expands placeholders in one already-parsed scalar value with the given
	 * property values. A value missing from the map becomes the empty string.
	 *
	 * @param content        the scalar content
	 * @param projectRoot    the explicit project root used for {@code PROJECT_ROOT}
	 * @param propertyValues the values by property name, as
	 *                       {@link #valuesAtFirstUse()} returns them
	 * @return the expanded scalar content
	 */
	@Nonnull
	public static String expand(@Nonnull String content, @Nonnull Path projectRoot,
			@Nonnull Map<String, String> propertyValues) {
		Objects.requireNonNull(propertyValues, "propertyValues must not be null");
		String expanded = Objects.requireNonNull(content, "content must not be null");
		expanded = expanded.replace("${PROJECT_ROOT}", Objects
				.requireNonNull(projectRoot, "projectRoot must not be null").toAbsolutePath().normalize().toString());
		for (Map.Entry<String, String> entry : PLACEHOLDER_PROPERTIES.entrySet()) {
			String token = entry.getKey();
			if (!expanded.contains(token)) {
				continue;
			}
			expanded = expanded.replace(token, propertyValues.getOrDefault(entry.getValue(), ""));
		}
		return expanded;
	}

	/**
	 * Expands the placeholders only inside the text values of a parsed YAML tree.
	 * The YAML is parsed first, so a replaced value can never add keys, comments,
	 * aliases or documents.
	 *
	 * @param node        the YAML tree to update
	 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for
	 * @return the same tree with its text values expanded
	 */
	@Nonnull
	public static JsonNode expandScalars(@Nonnull JsonNode node, @Nonnull Path projectRoot) {
		return expandScalars(node, projectRoot, VALUES_AT_FIRST_USE);
	}

	/**
	 * Expands placeholders only inside textual nodes of a parsed YAML tree, with
	 * the given property values.
	 *
	 * @param node           the YAML tree to update
	 * @param projectRoot    the explicit project root
	 * @param propertyValues the values by property name, as
	 *                       {@link #valuesAtFirstUse()} returns them
	 * @return the same tree with textual scalar values expanded
	 */
	@Nonnull
	public static JsonNode expandScalars(@Nonnull JsonNode node, @Nonnull Path projectRoot,
			@Nonnull Map<String, String> propertyValues) {
		Objects.requireNonNull(node, "node must not be null");
		Objects.requireNonNull(projectRoot, "projectRoot must not be null");
		if (node.isObject()) {
			ObjectNode objectNode = (ObjectNode) node;
			objectNode.properties().forEach(entry -> objectNode.set(entry.getKey(),
					expandScalars(entry.getValue(), projectRoot, propertyValues)));
			return objectNode;
		}
		if (node.isArray()) {
			ArrayNode arrayNode = (ArrayNode) node;
			for (int index = 0; index < arrayNode.size(); index++) {
				arrayNode.set(index, expandScalars(arrayNode.get(index), projectRoot, propertyValues));
			}
			return arrayNode;
		}
		if (node.isTextual()) {
			return TextNode.valueOf(expand(node.textValue(), projectRoot, propertyValues));
		}
		return node;
	}
}
