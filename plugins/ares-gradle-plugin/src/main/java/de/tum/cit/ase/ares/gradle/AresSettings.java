package de.tum.cit.ase.ares.gradle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.gradle.api.InvalidUserDataException;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * The four settings an instructor writes into {@code build.gradle}, read once
 * it has run. A missing one takes its default; an unusable one stops the build.
 *
 * @param enabled        whether Ares runs at all for this exercise
 * @param standardPolicy the base policy, relative to the project folder, or
 *                       empty for Ares's built-in policy
 * @param agentEnabled   whether the instrumentation agent is attached
 * @param weaverEnabled  whether the AspectJ aspects are woven
 */
record AresSettings(boolean enabled, String standardPolicy, boolean agentEnabled, boolean weaverEnabled) {

	/**
	 * The only setting names the plugin accepts, in the order the pages list them.
	 */
	static final List<String> KEYS = List.of(AresAutoInjectionSettings.ENABLED,
			AresAutoInjectionSettings.STANDARD_POLICY, AresAutoInjectionSettings.AGENT_ENABLED,
			AresAutoInjectionSettings.WEAVER_ENABLED);

	/** Every Ares setting name starts with this. */
	static final String PREFIX = "ares.";

	/** Checks that no part of the record is missing. */
	AresSettings {
		Objects.requireNonNull(standardPolicy, "standardPolicy must not be null");
	}

	/**
	 * Reads the settings from the project's properties and checks them.
	 *
	 * @param properties the project's properties, as Gradle gives them
	 * @param folders    the project folder and the source folders of the build
	 * @return the settings
	 * @throws InvalidUserDataException if a setting is unknown, unreadable, or not
	 *                                  allowed
	 */
	static AresSettings read(Map<String, ?> properties, PolicyFolders folders) {
		refuseUnknownKeys(properties);
		boolean enabled = switchValue(properties, AresAutoInjectionSettings.ENABLED);
		String policy = textValue(properties, AresAutoInjectionSettings.STANDARD_POLICY);
		boolean agent = switchValue(properties, AresAutoInjectionSettings.AGENT_ENABLED);
		boolean weaver = switchValue(properties, AresAutoInjectionSettings.WEAVER_ENABLED);
		if (enabled && !agent && !weaver) {
			throw AresMessages.refusal("ares.gradle.backends.off", AresAutoInjectionSettings.ENABLED,
					AresAutoInjectionSettings.AGENT_ENABLED, AresAutoInjectionSettings.WEAVER_ENABLED);
		}
		if (enabled && !policy.isEmpty()) {
			folders.refuseUnsafePolicy(AresAutoInjectionSettings.STANDARD_POLICY, policy);
		}
		return new AresSettings(enabled, policy, agent, weaver);
	}

	/**
	 * Refuses any property starting with {@code ares.} that is not one of the four.
	 */
	private static void refuseUnknownKeys(Map<String, ?> properties) {
		for (String key : properties.keySet()) {
			if (key.toLowerCase(Locale.ROOT).startsWith(PREFIX) && !KEYS.contains(key)) {
				throw AresMessages.refusal("ares.gradle.setting.unknown", key, String.join(", ", KEYS));
			}
		}
	}

	/**
	 * Reads a switch: {@code true} when missing, otherwise only true or false,
	 * ignoring case.
	 */
	private static boolean switchValue(Map<String, ?> properties, String key) {
		Object value = properties.get(key);
		if (value == null) {
			return true;
		}
		String normalised = String.valueOf(value).strip().toLowerCase(Locale.ROOT);
		if ("true".equals(normalised)) {
			return true;
		}
		if ("false".equals(normalised)) {
			return false;
		}
		throw new InvalidUserDataException(
				Messages.localized("security.autoinjection.setting.invalid", key, String.valueOf(value)));
	}

	/** Reads a text setting, empty when missing. */
	private static String textValue(Map<String, ?> properties, String key) {
		Object value = properties.get(key);
		return value == null ? "" : String.valueOf(value).strip();
	}

	/**
	 * The folders the base-policy path is checked against: the project folder, the
	 * student's source folders, and the source folders of every test source set.
	 *
	 * @param projectDirectory the project folder
	 * @param mainFolders      the source and resource folders of {@code main}
	 * @param testFolders      the source and resource folders of every other source
	 *                         set
	 */
	record PolicyFolders(Path projectDirectory, List<Path> mainFolders, List<Path> testFolders) {

		/** Normalises every folder, so the comparisons below are exact. */
		PolicyFolders {
			projectDirectory = projectDirectory.toAbsolutePath().normalize();
			mainFolders = mainFolders.stream().map(folder -> folder.toAbsolutePath().normalize()).toList();
			testFolders = testFolders.stream().map(folder -> folder.toAbsolutePath().normalize()).toList();
		}

		/**
		 * Refuses a policy path the student could control: one that is absolute, leaves
		 * the project folder, lies in the student's sources, or lies anywhere but
		 * directly in the project folder or in a test folder. An existing policy is
		 * checked again where the path as written, {@code ..} steps included, really
		 * leads, against the real folders, since Ares reads the file there.
		 *
		 * @param key   the setting's name, for the message
		 * @param value the path as written
		 */
		void refuseUnsafePolicy(String key, String value) {
			Path written = parsed(key, value);
			if (written.isAbsolute() || written.getRoot() != null) {
				throw AresMessages.refusal("ares.gradle.policy.absolute", key, value);
			}
			refuseMisplaced(this, projectDirectory.resolve(written).normalize(), key, value);
			Path asWritten = projectDirectory.resolve(written);
			if (Files.exists(asWritten)) {
				refuseMisplaced(real(key, value), real(asWritten, key, value), key, value);
			}
		}

		/**
		 * Refuses a policy file outside the project folder, in the student's sources,
		 * or anywhere but directly in the project folder or in a test folder.
		 *
		 * @param folders the folders to compare with
		 * @param policy  the policy file, absolute and normal
		 * @param key     the setting's name, for the message
		 * @param value   the path as written
		 */
		private static void refuseMisplaced(PolicyFolders folders, Path policy, String key, String value) {
			if (!policy.startsWith(folders.projectDirectory()) || policy.equals(folders.projectDirectory())) {
				throw AresMessages.refusal("ares.gradle.policy.outside", key, value);
			}
			if (folders.mainFolders().stream().anyMatch(policy::startsWith)) {
				throw AresMessages.refusal("ares.gradle.policy.main", key, value);
			}
			boolean atProjectRoot = folders.projectDirectory().equals(policy.getParent());
			if (!atProjectRoot && folders.testFolders().stream().noneMatch(policy::startsWith)) {
				throw AresMessages.refusal("ares.gradle.policy.elsewhere", key, value);
			}
		}

		/**
		 * These folders where their symbolic links really lead. A folder that does not
		 * exist keeps its written place, as nothing can be read through it.
		 *
		 * @param key   the setting's name, for the message
		 * @param value the path as written
		 * @return the real folders
		 */
		private PolicyFolders real(String key, String value) {
			List<Path> realMain = mainFolders.stream().map(folder -> realIfPresent(folder, key, value)).toList();
			List<Path> realTest = testFolders.stream().map(folder -> realIfPresent(folder, key, value)).toList();
			return new PolicyFolders(real(projectDirectory, key, value), realMain, realTest);
		}

		/**
		 * Where a folder really leads if it exists, or its written place if not.
		 *
		 * @param folder the folder
		 * @param key    the setting's name, for the message
		 * @param value  the path as written
		 * @return the real or written folder
		 */
		private static Path realIfPresent(Path folder, String key, String value) {
			return Files.exists(folder) ? real(folder, key, value) : folder;
		}

		/**
		 * Where a path really leads, following every symbolic link, refusing one that
		 * cannot be followed.
		 *
		 * @param path  an existing path
		 * @param key   the setting's name, for the message
		 * @param value the path as written
		 * @return the real path
		 */
		private static Path real(Path path, String key, String value) {
			try {
				return path.toRealPath();
			} catch (IOException unreadable) {
				throw new InvalidUserDataException(
						Messages.localized("security.autoinjection.setting.invalid", key, value), unreadable);
			}
		}

		/**
		 * Turns the written value into a path, refusing one the file system cannot
		 * name.
		 */
		private static Path parsed(String key, String value) {
			try {
				return Path.of(value);
			} catch (InvalidPathException invalid) {
				throw new InvalidUserDataException(
						Messages.localized("security.autoinjection.setting.invalid", key, value), invalid);
			}
		}
	}
}
