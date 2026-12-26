package de.tum.cit.ase.ares.maven;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * The four settings an instructor writes as properties in pom.xml. Only pom.xml
 * counts: a setting given on the command line changes nothing.
 *
 * @param enabled        whether Ares watches the tests at all
 * @param standardPolicy the base policy relative to the project folder, or
 *                       empty for Ares's built-in, most restrictive policy
 * @param agentEnabled   whether the instrumentation agent is attached
 * @param weaverEnabled  whether the AspectJ aspects are woven in
 */
record AresSettings(boolean enabled, String standardPolicy, boolean agentEnabled, boolean weaverEnabled) {

	/** The four settings, by the names the Ares runtime reads them under. */
	static final List<String> KEYS = List.of(AresAutoInjectionSettings.ENABLED,
			AresAutoInjectionSettings.STANDARD_POLICY, AresAutoInjectionSettings.AGENT_ENABLED,
			AresAutoInjectionSettings.WEAVER_ENABLED);

	/** What every setting's name starts with. */
	static final String PREFIX = "ares.";

	/**
	 * The one property starting with {@link #PREFIX} that is not a setting: Maven
	 * projects keep the Ares version in it, and the plugin never reads it.
	 */
	static final String VERSION_PROPERTY = "ares.version";

	/**
	 * Keeps the policy path from being absent.
	 *
	 * @param enabled        whether Ares watches the tests at all
	 * @param standardPolicy the base policy, or empty
	 * @param agentEnabled   whether the agent is attached
	 * @param weaverEnabled  whether the aspects are woven in
	 */
	AresSettings {
		Objects.requireNonNull(standardPolicy, "standardPolicy must not be null");
	}

	/**
	 * Reads the settings, filling in the default of each one not written, and
	 * refuses an unknown setting, a value that is neither true nor false, Ares on
	 * with both watchers off, and a base policy the student could change.
	 *
	 * @param properties the properties of pom.xml
	 * @param folders    where the project keeps its code, to check the policy path
	 * @return the settings
	 * @throws AresRefusal if a setting is wrong
	 */
	static AresSettings read(Properties properties, PolicyFolders folders) throws AresRefusal {
		refuseUnknownKeys(properties);
		boolean enabled = switchValue(properties, AresAutoInjectionSettings.ENABLED);
		String policy = textValue(properties, AresAutoInjectionSettings.STANDARD_POLICY);
		boolean agent = switchValue(properties, AresAutoInjectionSettings.AGENT_ENABLED);
		boolean weaver = switchValue(properties, AresAutoInjectionSettings.WEAVER_ENABLED);
		if (enabled && !agent && !weaver) {
			throw AresMessages.refusal("ares.maven.backends.off", AresAutoInjectionSettings.ENABLED,
					AresAutoInjectionSettings.AGENT_ENABLED, AresAutoInjectionSettings.WEAVER_ENABLED);
		}
		if (enabled && !policy.isEmpty()) {
			folders.refuseUnsafePolicy(AresAutoInjectionSettings.STANDARD_POLICY, policy);
		}
		return new AresSettings(enabled, policy, agent, weaver);
	}

	/**
	 * Refuses every property that starts like a setting but is none, since a typo
	 * in a setting's name would otherwise leave its default in force unnoticed.
	 *
	 * @param properties the properties of pom.xml
	 * @throws AresRefusal naming the first unknown setting
	 */
	private static void refuseUnknownKeys(Properties properties) throws AresRefusal {
		for (String key : properties.stringPropertyNames()) {
			boolean looksLikeSetting = key.toLowerCase(Locale.ROOT).startsWith(PREFIX);
			if (looksLikeSetting && !KEYS.contains(key) && !VERSION_PROPERTY.equals(key)) {
				throw AresMessages.refusal("ares.maven.setting.unknown", key, String.join(", ", KEYS));
			}
		}
	}

	/**
	 * Reads one switch: true when absent, otherwise true or false, ignoring case.
	 *
	 * @param properties the properties of pom.xml
	 * @param key        the switch's name
	 * @return its value
	 * @throws AresRefusal if the value is neither true nor false
	 */
	private static boolean switchValue(Properties properties, String key) throws AresRefusal {
		String value = properties.getProperty(key);
		if (value == null) {
			return true;
		}
		String normalised = value.strip().toLowerCase(Locale.ROOT);
		if ("true".equals(normalised)) {
			return true;
		}
		if ("false".equals(normalised)) {
			return false;
		}
		throw new AresRefusal(Messages.localized("security.autoinjection.setting.invalid", key, value));
	}

	/**
	 * Reads one text setting, empty when absent.
	 *
	 * @param properties the properties of pom.xml
	 * @param key        the setting's name
	 * @return its value without surrounding spaces
	 */
	private static String textValue(Properties properties, String key) {
		String value = properties.getProperty(key);
		return value == null ? "" : value.strip();
	}

	/**
	 * Where a project keeps its code, so the base policy can be kept out of the
	 * student's reach: it must lie directly in the project folder or in a test
	 * folder.
	 *
	 * @param projectDirectory the project folder
	 * @param mainFolders      the folders of the student code and its resources
	 * @param testFolders      the folders of the tests and their resources
	 */
	record PolicyFolders(Path projectDirectory, List<Path> mainFolders, List<Path> testFolders) {

		/**
		 * Makes every folder absolute and normal, so they compare reliably.
		 *
		 * @param projectDirectory the project folder
		 * @param mainFolders      the folders of the student code
		 * @param testFolders      the folders of the tests
		 */
		PolicyFolders {
			projectDirectory = projectDirectory.toAbsolutePath().normalize();
			Path base = projectDirectory;
			mainFolders = mainFolders.stream().map(folder -> base.resolve(folder).normalize()).toList();
			testFolders = testFolders.stream().map(folder -> base.resolve(folder).normalize()).toList();
		}

		/**
		 * Refuses a policy path that is absolute, leaves the project folder, lies in
		 * the student code, or lies anywhere but directly in the project folder or in a
		 * test folder. An existing policy is checked again where the path as written,
		 * {@code ..} steps included, really leads, against the real folders, since Ares
		 * reads the file there.
		 *
		 * @param key   the setting's name, for the message
		 * @param value the policy path as written
		 * @throws AresRefusal if the path is not allowed
		 */
		void refuseUnsafePolicy(String key, String value) throws AresRefusal {
			Path written = parsed(key, value);
			if (written.isAbsolute() || written.getRoot() != null) {
				throw AresMessages.refusal("ares.maven.policy.absolute", key, value);
			}
			Path resolved = projectDirectory.resolve(written).normalize();
			refuseMisplaced(this, resolved, key, value);
			Path asWritten = projectDirectory.resolve(written);
			if (Files.exists(asWritten)) {
				refuseMisplaced(real(key, value), real(asWritten, key, value), key, value);
			}
		}

		/**
		 * Refuses a policy file outside the project folder, in the student code, or
		 * anywhere but directly in the project folder or in a test folder.
		 *
		 * @param folders the folders to compare with
		 * @param policy  the policy file, absolute and normal
		 * @param key     the setting's name, for the message
		 * @param value   the policy path as written
		 * @throws AresRefusal if the place is not allowed
		 */
		private static void refuseMisplaced(PolicyFolders folders, Path policy, String key, String value)
				throws AresRefusal {
			if (!policy.startsWith(folders.projectDirectory()) || policy.equals(folders.projectDirectory())) {
				throw AresMessages.refusal("ares.maven.policy.outside", key, value);
			}
			if (folders.mainFolders().stream().anyMatch(policy::startsWith)) {
				throw AresMessages.refusal("ares.maven.policy.main", key, value);
			}
			boolean atProjectRoot = folders.projectDirectory().equals(policy.getParent());
			if (!atProjectRoot && folders.testFolders().stream().noneMatch(policy::startsWith)) {
				throw AresMessages.refusal("ares.maven.policy.elsewhere", key, value);
			}
		}

		/**
		 * These folders where their symbolic links really lead. A folder that does not
		 * exist keeps its written place, as nothing can be read through it.
		 *
		 * @param key   the setting's name, for the message
		 * @param value the policy path as written
		 * @return the real folders
		 * @throws AresRefusal if a folder cannot be followed
		 */
		private PolicyFolders real(String key, String value) throws AresRefusal {
			List<Path> realMain = new ArrayList<>();
			for (Path folder : mainFolders) {
				realMain.add(Files.exists(folder) ? real(folder, key, value) : folder);
			}
			List<Path> realTest = new ArrayList<>();
			for (Path folder : testFolders) {
				realTest.add(Files.exists(folder) ? real(folder, key, value) : folder);
			}
			return new PolicyFolders(real(projectDirectory, key, value), realMain, realTest);
		}

		/**
		 * Where a path really leads, following every symbolic link.
		 *
		 * @param path  an existing path
		 * @param key   the setting's name, for the message
		 * @param value the policy path as written
		 * @return the real path
		 * @throws AresRefusal if it cannot be followed
		 */
		private static Path real(Path path, String key, String value) throws AresRefusal {
			try {
				return path.toRealPath();
			} catch (IOException unreadable) {
				throw new AresRefusal(Messages.localized("security.autoinjection.setting.invalid", key, value),
						unreadable);
			}
		}

		/**
		 * Reads the written path.
		 *
		 * @param key   the setting's name, for the message
		 * @param value the policy path as written
		 * @return the path
		 * @throws AresRefusal if the text is no path at all
		 */
		private static Path parsed(String key, String value) throws AresRefusal {
			try {
				return Path.of(value);
			} catch (InvalidPathException invalid) {
				throw new AresRefusal(Messages.localized("security.autoinjection.setting.invalid", key, value),
						invalid);
			}
		}
	}
}
