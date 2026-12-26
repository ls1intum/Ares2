package de.tum.cit.ase.ares.api.jupiter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * The settings an Ares build plugin hands to the test JVM, read once per run
 * and then frozen, so a later {@code System.setProperty} cannot change them.
 * Each component matches one key below; {@code standardPolicy} is empty for the
 * built-in default.
 *
 * @param active                      whether a plugin switched it on
 * @param enabledForThisExercise      whether Ares runs
 * @param standardPolicy              the policy path
 * @param instrumentationAgentEnabled agent attached
 * @param aspectjWeaverEnabled        aspects woven
 * @param projectDirectory            project folder
 * @param testClassesDirectories      test output folders
 */
@API(status = Status.INTERNAL)
public record AresAutoInjectionSettings(boolean active, boolean enabledForThisExercise, @Nonnull String standardPolicy,
		boolean instrumentationAgentEnabled, boolean aspectjWeaverEnabled, @Nonnull Path projectDirectory,
		@Nonnull List<Path> testClassesDirectories) {

	/** The key only a build plugin sets, switching auto-injection on. */
	public static final String ACTIVE = "ares.autoinjection.active";
	/** Whether Ares runs at all for this exercise. */
	public static final String ENABLED = "ares.is-enabled-for-this-exercise";
	/** The exercise's policy path, relative to the project directory. */
	public static final String STANDARD_POLICY = "ares.the-standard-policy-for-this-exercise-is";
	/** Whether the plugin attaches the instrumentation agent. */
	public static final String AGENT_ENABLED = "ares.instrumentation.agent-is-enabled-in-this-exercise";
	/** Whether the plugin weaves the AspectJ aspects. */
	public static final String WEAVER_ENABLED = "ares.aspectj.weaver-is-enabled-in-this-exercise";
	/** The project directory, the base of relative policy paths. */
	public static final String PROJECT_DIR = "ares.project.dir";
	/** The test output folders, separated by the platform path separator. */
	public static final String TEST_CLASSES_DIRS = "ares.test.classes.dirs";

	/** Every key a plugin must pass once it set {@link #ACTIVE}. */
	public static final List<String> REQUIRED_KEYS = List.of(ENABLED, STANDARD_POLICY, AGENT_ENABLED, WEAVER_ENABLED,
			PROJECT_DIR, TEST_CLASSES_DIRS);

	/** The JUnit file a student resource could ship to change a setting. */
	static final String JUNIT_PROPERTIES_FILE = "junit-platform.properties";

	/** Namespace of the frozen settings in the root store. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(AresAutoInjectionSettings.class);

	/** Copies the folder list, so the record cannot change after it is built. */
	public AresAutoInjectionSettings {
		Objects.requireNonNull(standardPolicy, "standardPolicy must not be null");
		Objects.requireNonNull(projectDirectory, "projectDirectory must not be null");
		testClassesDirectories = List.copyOf(testClassesDirectories);
	}

	/** The settings of a run without a plugin: everything as before. */
	@Nonnull
	public static AresAutoInjectionSettings inactive() {
		return new AresAutoInjectionSettings(false, true, "", true, true, Path.of("").toAbsolutePath(), List.of());
	}

	/**
	 * Returns the settings of the test run the context belongs to, reading them on
	 * the first call and returning the same object afterwards.
	 */
	@Nonnull
	public static AresAutoInjectionSettings of(@Nonnull ExtensionContext extensionContext) {
		ExtensionContext root = extensionContext.getRoot();
		return root.getStore(NAMESPACE).computeIfAbsent(AresAutoInjectionSettings.class,
				type -> read(root::getConfigurationParameter, contextClassLoader()), AresAutoInjectionSettings.class);
	}

	/** Whether Ares stands down entirely, because the plugin switched it off. */
	public boolean switchedOff() {
		return active && !enabledForThisExercise;
	}

	/** Whether the plugin is active and Ares runs. */
	public boolean supervising() {
		return active && enabledForThisExercise;
	}

	/**
	 * Reads the settings through the given lookup. Without the activation key the
	 * result is {@link #inactive()}; with it every key must be present and valid,
	 * and no class-path JUnit file may name an Ares key.
	 */
	@Nonnull
	static AresAutoInjectionSettings read(@Nonnull Function<String, Optional<String>> lookup,
			@Nullable ClassLoader classLoader) {
		Optional<String> activeValue = lookup.apply(ACTIVE);
		if (activeValue.isEmpty() || !parseBoolean(ACTIVE, activeValue.get())) {
			return inactive();
		}
		refuseAresKeysInClassPathJUnitProperties(classLoader);
		boolean enabled = parseBoolean(ENABLED, required(lookup, ENABLED));
		String policy = required(lookup, STANDARD_POLICY).strip();
		boolean agent = parseBoolean(AGENT_ENABLED, required(lookup, AGENT_ENABLED));
		boolean weaver = parseBoolean(WEAVER_ENABLED, required(lookup, WEAVER_ENABLED));
		Path projectDirectory = parseAbsolutePath(PROJECT_DIR, required(lookup, PROJECT_DIR));
		List<Path> testClassesDirectories = parsePathList(required(lookup, TEST_CLASSES_DIRS));
		return new AresAutoInjectionSettings(true, enabled, policy, agent, weaver, projectDirectory,
				testClassesDirectories);
	}

	/** Returns the value of a key the plugin must pass, or refuses the run. */
	private static String required(Function<String, Optional<String>> lookup, String key) {
		return lookup.apply(key).orElseThrow(
				() -> new SecurityException(Messages.localized("security.autoinjection.setting.missing", key)));
	}

	/** Accepts only {@code true} or {@code false}, in any case. */
	static boolean parseBoolean(String key, String value) {
		String normalised = value.strip().toLowerCase(Locale.ROOT);
		if ("true".equals(normalised)) {
			return true;
		}
		if ("false".equals(normalised)) {
			return false;
		}
		throw invalid(key, value);
	}

	/**
	 * Accepts only a non-blank absolute path, taken as written, so a space that
	 * belongs to a folder name stays part of it.
	 */
	private static Path parseAbsolutePath(String key, String value) {
		try {
			Path path = Path.of(value);
			if (value.isBlank() || !path.isAbsolute()) {
				throw invalid(key, value);
			}
			return path.normalize();
		} catch (InvalidPathException exception) {
			throw invalid(key, value);
		}
	}

	/** Splits a folder list at the platform path separator; blank means none. */
	private static List<Path> parsePathList(String value) {
		List<Path> paths = new ArrayList<>();
		for (String part : value.split(File.pathSeparator, -1)) {
			if (!part.isBlank()) {
				paths.add(parseAbsolutePath(TEST_CLASSES_DIRS, part));
			}
		}
		return Collections.unmodifiableList(paths);
	}

	/** Builds the refusal for an unreadable value. */
	private static SecurityException invalid(String key, String value) {
		return new SecurityException(Messages.localized("security.autoinjection.setting.invalid", key, value));
	}

	/**
	 * Refuses a run in which a {@code junit-platform.properties} on the class path
	 * names an Ares key. JUnit falls back to that file, and a student resource can
	 * ship one, so a key there could stand in for one the plugin passed.
	 */
	static void refuseAresKeysInClassPathJUnitProperties(@Nullable ClassLoader classLoader) {
		ClassLoader loader = classLoader == null ? ClassLoader.getSystemClassLoader() : classLoader;
		try {
			for (URL resource : Collections.list(loader.getResources(JUNIT_PROPERTIES_FILE))) {
				refuseAresKeysIn(resource);
			}
		} catch (IOException exception) {
			throw new SecurityException(
					Messages.localized("security.autoinjection.setting.classpath", JUNIT_PROPERTIES_FILE), exception);
		}
	}

	/** Refuses one JUnit file that names an Ares key. */
	private static void refuseAresKeysIn(URL resource) throws IOException {
		Properties properties = new Properties();
		try (InputStream stream = resource.openStream()) {
			properties.load(stream);
		}
		for (String key : properties.stringPropertyNames()) {
			if (key.strip().toLowerCase(Locale.ROOT).startsWith("ares.")) {
				throw new SecurityException(Messages.localized("security.autoinjection.setting.classpath", resource));
			}
		}
	}

	/** The loader JUnit loads test resources through. */
	@Nullable
	private static ClassLoader contextClassLoader() {
		return Thread.currentThread().getContextClassLoader();
	}
}
