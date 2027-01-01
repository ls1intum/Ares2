package de.tum.cit.ase.ares.maven;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Resource;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.util.ProjectSourcesFinder;

/**
 * Changes one project's build in memory, never its pom.xml on disk, so that
 * Maven runs its tests under Ares: it refuses setups that would leave the tests
 * half watched, and adds the dependency, the weaver, the Surefire arguments and
 * the plugin's own checks.
 */
final class ProjectWiring {

	/** The compiler plugin's settings for the Java level, the strongest first. */
	private static final List<String> LEVELS = List.of("release", "source", "target");

	/** The same for the tests, whose own settings count before the shared ones. */
	private static final List<String> TEST_LEVELS = List.of("testRelease", "release", "testSource", "source",
			"testTarget", "target");

	/** This plugin's coordinates, as Maven keys a plugin. */
	static final String PLUGIN_KEY = "de.tum.cit.ase:ares-maven-plugin";

	/** Surefire's coordinates, as Maven keys a plugin. */
	static final String SUREFIRE_KEY = "org.apache.maven.plugins:maven-surefire-plugin";

	/** Failsafe's coordinates, as Maven keys a plugin. */
	static final String FAILSAFE_KEY = "org.apache.maven.plugins:maven-failsafe-plugin";

	/**
	 * The AspectJ Maven plugins a manual setup declares, which the plugin replaces.
	 */
	static final List<String> ASPECTJ_KEYS = List.of("dev.aspectj:aspectj-maven-plugin",
			"org.codehaus.mojo:aspectj-maven-plugin");

	/** The group of Ares and of this plugin. */
	static final String ARES_GROUP = "de.tum.cit.ase";

	/** The artefact name of Ares. */
	static final String ARES_ARTIFACT = "ares";

	/** The group of the AspectJ artefacts. */
	static final String ASPECTJ_GROUP = "org.aspectj";

	/** The classifier of the JAR whose only aspect marks test classes. */
	static final String INJECTION = "injection";

	/** The AspectJ Maven plugin this plugin adds. */
	private static final String WEAVER_KEY = ASPECTJ_KEYS.get(0);

	/** The Surefire setting that holds the test JVM's arguments. */
	static final String ARG_LINE = "argLine";

	/**
	 * The entry of Surefire's properties that hands JUnit its configuration. A
	 * Surefire setting of the same name directly in the configuration is ignored by
	 * Surefire 3.2, which would leave the tests without Ares.
	 */
	static final String CONFIGURATION_PARAMETERS = "configurationParameters";

	/** The Surefire setting holding the properties handed to the test provider. */
	static final String SUREFIRE_PROPERTIES = "properties";

	/** The Surefire setting for the number of test JVMs. */
	static final String FORK_COUNT = "forkCount";

	/** The Surefire setting that leaves named dependencies off the test JVM. */
	static final String DEPENDENCY_EXCLUDES = "classpathDependencyExcludes";

	/** The user property Surefire reads {@link #DEPENDENCY_EXCLUDES} from. */
	static final String DEPENDENCY_EXCLUDES_PROPERTY = "maven.test.dependency.excludes";

	/** The Surefire setting that leaves a whole scope off the test JVM. */
	static final String SCOPE_EXCLUDE = "classpathDependencyScopeExclude";

	/** The Surefire goal that runs the tests. */
	private static final String TEST_GOAL = "test";

	/** The phase after the test classes are compiled, before the tests run. */
	private static final String BEFORE_TESTS = "process-test-classes";

	/**
	 * The phase after the resources are copied, before the compiler could run an
	 * annotation processor a copied service file names.
	 */
	private static final String BEFORE_COMPILING = "process-resources";

	/** Not to be created. */
	private ProjectWiring() {
	}

	/**
	 * Tells whether a project declares this plugin, directly or through its parent.
	 *
	 * @param project the project
	 * @return true if it does
	 */
	static boolean declaresPlugin(MavenProject project) {
		return project.getBuild() != null && project.getBuild().getPluginsAsMap().containsKey(PLUGIN_KEY);
	}

	/**
	 * Collects where the project keeps the student code and the tests.
	 *
	 * @param project the project
	 * @return the folders
	 */
	static AresSettings.PolicyFolders folders(MavenProject project) {
		Build build = project.getBuild();
		List<Path> main = Stream
				.concat(project.getCompileSourceRoots().stream(),
						build.getResources().stream().map(Resource::getDirectory))
				.filter(Objects::nonNull).map(Path::of).toList();
		List<Path> test = Stream
				.concat(project.getTestCompileSourceRoots().stream(),
						build.getTestResources().stream().map(Resource::getDirectory))
				.filter(Objects::nonNull).map(Path::of).toList();
		return new AresSettings.PolicyFolders(project.getBasedir().toPath(), main, test);
	}

	/**
	 * Refuses a test output folder that is, lies in or holds the student's output
	 * folder or one of the student's source or resource folders, as written or
	 * where their symbolic links lead, or whose name holds the separator of the
	 * folder list Ares receives. Ares trusts every class in the test output folder,
	 * so a student class there would run without the checks.
	 *
	 * @param project the project
	 * @throws AresRefusal naming the folders, or the folder and the separator
	 */
	static void refuseSharedTestOutput(MavenProject project) throws AresRefusal {
		String sent = sentTestOutput(project);
		if (sent.contains(File.pathSeparator)) {
			throw AresMessages.refusal("ares.maven.testoutput.separator", sent, File.pathSeparator);
		}
		AresSettings.PolicyFolders folders = folders(project);
		Path base = folders.projectDirectory();
		Path testOutput = base.resolve(project.getBuild().getTestOutputDirectory()).normalize();
		Stream<Path> output = Stream.ofNullable(project.getBuild().getOutputDirectory())
				.map(folder -> base.resolve(folder).normalize());
		Optional<Path> shared = Stream.concat(output, folders.mainFolders().stream())
				.filter(student -> overlap(testOutput, student) || overlap(
						BuildToolConfiguration.canonicalise(testOutput), BuildToolConfiguration.canonicalise(student)))
				.findFirst();
		if (shared.isPresent()) {
			throw AresMessages.refusal("ares.maven.testoutput.shared", testOutput, shared.get());
		}
	}

	/**
	 * Whether one folder is, lies in or holds the other.
	 *
	 * @param first  a folder
	 * @param second another folder
	 * @return true if they overlap
	 */
	private static boolean overlap(Path first, Path second) {
		return first.startsWith(second) || second.startsWith(first);
	}

	/**
	 * Refuses a build whose effective class folder, after profiles and parent
	 * projects, is not the one Ares analyses, which it reads from the {@code build}
	 * element of {@code pom.xml}. Ares would otherwise check a folder the compiler
	 * does not fill.
	 *
	 * @param project the project
	 * @throws AresRefusal naming both folders, or why Ares cannot read its own
	 */
	static void refuseUnreadOutput(MavenProject project) throws AresRefusal {
		Path base = project.getBasedir().toPath();
		Path effective = BuildToolConfiguration.canonicalise(base.resolve(project.getBuild().getOutputDirectory()));
		Path read;
		try {
			read = BuildToolConfiguration.canonicalise(ProjectSourcesFinder.mavenProductionOutputRoot(base));
		} catch (IllegalStateException unreadable) {
			throw AresMessages.refusal("ares.maven.output.unreadable", unreadable.getMessage());
		}
		if (!effective.equals(read)) {
			throw AresMessages.refusal("ares.maven.output.unread", effective, read);
		}
	}

	/**
	 * Refuses every setup that would leave the tests half watched: Failsafe, a
	 * declared AspectJ plugin, an Ares agent the project attaches itself, and Ares
	 * declared in another version.
	 *
	 * @param project     the project
	 * @param aresVersion the version this plugin sets up
	 * @throws AresRefusal naming what to remove
	 */
	static void refuseConflicts(MavenProject project, String aresVersion) throws AresRefusal {
		Map<String, Plugin> plugins = project.getBuild().getPluginsAsMap();
		if (plugins.containsKey(FAILSAFE_KEY)) {
			throw AresMessages.refusal("ares.maven.failsafe");
		}
		for (String key : ASPECTJ_KEYS) {
			if (plugins.containsKey(key)) {
				throw AresMessages.refusal("ares.maven.aspectj.declared", key);
			}
		}
		refuseOldSurefire(plugins.get(SUREFIRE_KEY));
		List<String> argLines = new ArrayList<>(surefireValues(project, ARG_LINE));
		argLines.add(project.getProperties().getProperty(ARG_LINE));
		for (String argLine : argLines) {
			String agent = AresArgLine.manualAresAgent(argLine);
			if (agent != null) {
				throw AresMessages.refusal("ares.maven.argline.agent", agent);
			}
		}
		Dependency ares = declaredAres(project);
		if (ares != null && !aresVersion.equals(ares.getVersion())) {
			throw AresMessages.refusal("ares.maven.ares.version", ares.getVersion(), aresVersion);
		}
	}

	/**
	 * Refuses a Surefire older than 3, which does not know the setting that hands
	 * JUnit the Ares settings and would run the tests without them.
	 *
	 * @param surefire Surefire as the project uses it, or null
	 * @throws AresRefusal if it is older than 3
	 */
	private static void refuseOldSurefire(Plugin surefire) throws AresRefusal {
		String version = surefire == null ? null : surefire.getVersion();
		if (version != null && !version.isBlank() && Character.isDigit(version.charAt(0))
				&& Integer.parseInt(version.split("\\D", 2)[0]) < 3) {
			throw AresMessages.refusal("ares.maven.surefire.old", version);
		}
	}

	/**
	 * Refuses a run in Surefire's own JVM, where the argLine, and with it the
	 * agent, never reaches the tests.
	 *
	 * @param project          the project
	 * @param commandLine      the properties given on the command line
	 * @param systemProperties the properties of the JVM running Maven
	 * @throws AresRefusal if the effective forkCount is zero
	 */
	static void refuseForkCountZero(MavenProject project, Properties commandLine, Properties systemProperties)
			throws AresRefusal {
		List<String> values = new ArrayList<>(surefireValues(project, FORK_COUNT));
		if (values.isEmpty()) {
			values.add(Stream.of(commandLine, systemProperties, project.getProperties())
					.map(properties -> properties.getProperty(FORK_COUNT)).filter(Objects::nonNull).findFirst()
					.orElse(null));
		}
		for (String value : values) {
			if (isZero(value)) {
				throw AresMessages.refusal("ares.maven.forkcount.zero", value);
			}
		}
	}

	/**
	 * Refuses a Surefire setting that could leave Ares off the class path of the
	 * test JVM, where JUnit would then run every test without it: any excluded
	 * scope, and any excluded dependency whose name could match Ares.
	 *
	 * @param project          the project
	 * @param commandLine      the properties given on the command line
	 * @param systemProperties the properties of the JVM running Maven
	 * @throws AresRefusal naming the setting and its value
	 */
	static void refuseAresLeftOffTheClassPath(MavenProject project, Properties commandLine, Properties systemProperties)
			throws AresRefusal {
		for (String scope : surefireValues(project, SCOPE_EXCLUDE)) {
			if (!scope.isBlank()) {
				throw AresMessages.refusal("ares.maven.classpath.excluded", SCOPE_EXCLUDE, scope.strip());
			}
		}
		List<String> excludes = new ArrayList<>();
		surefireConfigurations(project).forEach(configuration -> excludes.addAll(listOf(configuration)));
		Stream.of(commandLine, systemProperties, project.getProperties())
				.map(properties -> properties.getProperty(DEPENDENCY_EXCLUDES_PROPERTY)).filter(Objects::nonNull)
				.forEach(value -> excludes.addAll(List.of(value.split(","))));
		for (String exclude : excludes) {
			if (couldNameAres(exclude.strip())) {
				throw AresMessages.refusal("ares.maven.classpath.excluded", DEPENDENCY_EXCLUDES, exclude.strip());
			}
		}
	}

	/**
	 * Reads the dependency exclusions of one configuration, written as nested
	 * elements or as one comma-separated value.
	 *
	 * @param configuration the configuration, or null
	 * @return every entry, in the order written
	 */
	private static List<String> listOf(Xpp3Dom configuration) {
		Xpp3Dom list = configuration == null ? null : configuration.getChild(DEPENDENCY_EXCLUDES);
		if (list == null) {
			return List.of();
		}
		if (list.getChildCount() == 0) {
			return list.getValue() == null ? List.of() : List.of(list.getValue().split(","));
		}
		return Stream.of(list.getChildren()).map(Xpp3Dom::getValue).filter(Objects::nonNull).toList();
	}

	/**
	 * Tells whether a Surefire exclusion pattern could match Ares. A pattern of one
	 * part names a group. The second part usually names the artefact, but Maven
	 * also compares it with the type and the version, so one that starts with no
	 * letter counts as a match.
	 *
	 * @param pattern the pattern
	 * @return true if it could leave Ares out
	 */
	static boolean couldNameAres(String pattern) {
		String[] parts = pattern.split(":", -1);
		if (pattern.isBlank() || !couldBe(parts[0].strip(), ARES_GROUP)) {
			return false;
		}
		String second = parts.length == 1 ? "" : parts[1].strip();
		return second.isEmpty() || !Character.isLetter(second.charAt(0)) || couldBe(second, ARES_ARTIFACT)
				|| couldBe(second, "jar");
	}

	/**
	 * Tells whether one part of a pattern matches a name, where an empty part
	 * matches everything, {@code *} any text and {@code ?} any one character.
	 *
	 * @param part the part
	 * @param name the name it is compared with
	 * @return true if it matches the name
	 */
	private static boolean couldBe(String part, String name) {
		String expression = Pattern.quote(part).replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q");
		return part.isEmpty() || name.matches(expression);
	}

	/**
	 * Tells whether a forkCount means no forked JVM: 0, or 0 per processor core.
	 *
	 * @param value the forkCount as written, or null
	 * @return true if it is zero
	 */
	static boolean isZero(String value) {
		if (value == null) {
			return false;
		}
		String number = value.strip().toUpperCase(Locale.ROOT);
		number = number.endsWith("C") ? number.substring(0, number.length() - 1) : number;
		try {
			return new BigDecimal(number).signum() == 0;
		} catch (NumberFormatException notANumber) {
			return false;
		}
	}

	/**
	 * Adds Ares in provided scope, so the weaver sees it while compiling the
	 * student code, and, when the weaver runs, the AspectJ runtime the woven code
	 * needs. A dependency the project already declares is kept.
	 *
	 * @param project  the project
	 * @param versions the versions this plugin sets up
	 * @param weaving  whether the weaver runs
	 */
	static void addDependencies(MavenProject project, AresVersions versions, boolean weaving) {
		if (declaredAres(project) == null) {
			project.getModel().addDependency(dependency(ARES_GROUP, ARES_ARTIFACT, versions.ares(), "provided"));
		}
		boolean hasRuntime = project.getModel().getDependencies().stream()
				.anyMatch(declared -> ASPECTJ_GROUP.equals(declared.getGroupId())
						&& "aspectjrt".equals(declared.getArtifactId()));
		if (weaving && !hasRuntime) {
			project.getModel().addDependency(dependency(ASPECTJ_GROUP, "aspectjrt", versions.aspectj(), null));
		}
	}

	/**
	 * Adds an execution that weaves the Ares checks into the finished classes of
	 * the student code. The Java compiler compiles them first, so it refuses what
	 * the chosen release does not have. A {@code maven.main.skip} left over from a
	 * manual setup would keep it from doing so and is switched off.
	 *
	 * @param project  the project
	 * @param versions the versions this plugin sets up
	 */
	static void addWeaver(MavenProject project, AresVersions versions) {
		Xpp3Dom configuration = weaverConfiguration(javaLevel(project, "default-compile", LEVELS), null);
		configuration.addChild(new Xpp3Dom("sources"));
		set(child(configuration, "weaveDirectories"), "weaveDirectory", project.getBuild().getOutputDirectory());
		aspectjPlugin(project, versions)
				.addExecution(execution("ares-weave-main-classes", "compile", "compile", configuration));
		project.getProperties().setProperty("maven.main.skip", "false");
	}

	/**
	 * Adds an execution that weaves the mark that starts Ares into the finished
	 * test classes of any language, and the dependency it needs. It compiles no
	 * sources and looks for no aspects among the student's classes, which the
	 * AspectJ plugin does on its own and which would let a student change the
	 * tests.
	 *
	 * @param project  the project
	 * @param versions the versions this plugin sets up
	 */
	static void addTestMarker(MavenProject project, AresVersions versions) {
		Dependency mark = dependency(ARES_GROUP, ARES_ARTIFACT, versions.ares(), "test");
		mark.setClassifier(INJECTION);
		project.getModel().addDependency(mark);
		Xpp3Dom configuration = weaverConfiguration(javaLevel(project, "default-testCompile", TEST_LEVELS), INJECTION);
		configuration.addChild(new Xpp3Dom("testSources"));
		set(configuration, "weaveWithAspectsInMainSourceFolder", "false");
		set(child(configuration, "weaveDirectories"), "weaveDirectory", sentTestOutput(project));
		aspectjPlugin(project, versions)
				.addExecution(execution("ares-mark-test-classes", BEFORE_TESTS, "test-compile", configuration));
	}

	/**
	 * The Java level the compiler plugin would use for one of its executions. For
	 * each setting, the execution counts before the plugin and the plugin before
	 * the property.
	 *
	 * @param project   the project
	 * @param execution the compiler plugin's execution
	 * @param settings  the compiler plugin's settings, the strongest first
	 * @return the level, 17 if the project sets none
	 */
	private static String javaLevel(MavenProject project, String execution, List<String> settings) {
		Plugin compiler = project.getBuild().getPluginsAsMap().get("org.apache.maven.plugins:maven-compiler-plugin");
		List<Object> configurations = new ArrayList<>();
		if (compiler != null) {
			compiler.getExecutions().stream().filter(candidate -> execution.equals(candidate.getId()))
					.forEach(candidate -> configurations.add(candidate.getConfiguration()));
			configurations.add(compiler.getConfiguration());
		}
		return settings.stream()
				.flatMap(setting -> Stream.concat(
						configurations.stream().filter(Objects::nonNull)
								.map(configuration -> valueOf((Xpp3Dom) configuration, setting)),
						Stream.of(project.getProperties().getProperty("maven.compiler." + setting))))
				.filter(value -> value != null && !value.isBlank()).map(String::strip).findFirst().orElse("17");
	}

	/**
	 * The settings of one execution of the AspectJ Maven plugin: the Java level and
	 * the one Ares JAR whose aspects it weaves. Each execution carries all of them,
	 * since Maven does not hand an execution added here what the plugin itself is
	 * configured with.
	 *
	 * @param level      the Java level
	 * @param classifier the classifier of the Ares JAR, or null for the main one
	 * @return the settings
	 */
	private static Xpp3Dom weaverConfiguration(String level, String classifier) {
		Xpp3Dom configuration = new Xpp3Dom("configuration");
		set(configuration, "forceAjcCompile", "true");
		set(configuration, "complianceLevel", level);
		set(configuration, "source", level);
		set(configuration, "target", level);
		Xpp3Dom library = child(child(configuration, "aspectLibraries"), "aspectLibrary");
		set(library, "groupId", ARES_GROUP);
		set(library, "artifactId", ARES_ARTIFACT);
		if (classifier != null) {
			set(library, "classifier", classifier);
		}
		return configuration;
	}

	/**
	 * Returns the AspectJ Maven plugin, adding it first if this plugin has not done
	 * so yet. It has no settings of its own, so nothing reaches both the student's
	 * classes and the tests.
	 *
	 * @param project  the project
	 * @param versions the versions this plugin sets up
	 * @return the plugin
	 */
	private static Plugin aspectjPlugin(MavenProject project, AresVersions versions) {
		Plugin present = project.getBuild().getPluginsAsMap().get(WEAVER_KEY);
		if (present != null) {
			return present;
		}
		Plugin weaver = new Plugin();
		weaver.setGroupId("dev.aspectj");
		weaver.setArtifactId("aspectj-maven-plugin");
		weaver.setVersion(versions.aspectjMavenPlugin());
		weaver.addDependency(dependency(ASPECTJ_GROUP, "aspectjtools", versions.aspectj(), null));
		project.getBuild().addPlugin(weaver);
		project.getBuild().flushPluginMap();
		return weaver;
	}

	/**
	 * The settings JUnit receives, which Ares reads when the tests start: every
	 * setting with its default filled in, the project folder and the folder of the
	 * compiled tests.
	 *
	 * @param project  the project
	 * @param settings the instructor's settings
	 * @return the settings, in a fixed order
	 */
	static Map<String, String> parameters(MavenProject project, AresSettings settings) {
		Map<String, String> parameters = new LinkedHashMap<>();
		parameters.put(AresAutoInjectionSettings.ACTIVE, "true");
		parameters.put(AresAutoInjectionSettings.ENABLED, String.valueOf(settings.enabled()));
		parameters.put(AresAutoInjectionSettings.STANDARD_POLICY, settings.standardPolicy());
		parameters.put(AresAutoInjectionSettings.AGENT_ENABLED, String.valueOf(settings.agentEnabled()));
		parameters.put(AresAutoInjectionSettings.WEAVER_ENABLED, String.valueOf(settings.weaverEnabled()));
		parameters.put(AresAutoInjectionSettings.PROJECT_DIR,
				project.getBasedir().toPath().toAbsolutePath().toString());
		parameters.put(AresAutoInjectionSettings.TEST_CLASSES_DIRS, sentTestOutput(project));
		return parameters;
	}

	/**
	 * The test output folder as Ares receives it, an absolute path that Ares reads
	 * as a list split at the platform's path separator.
	 *
	 * @param project the project
	 * @return the folder's absolute path
	 */
	private static String sentTestOutput(MavenProject project) {
		return Path.of(project.getBuild().getTestOutputDirectory()).toAbsolutePath().toString();
	}

	/**
	 * Hands Surefire the JUnit settings and, if given, the Ares arguments for the
	 * test JVM, adding both after what the project already configures; refuses a
	 * project that already hands JUnit a setting of Ares's.
	 *
	 * @param project       the project
	 * @param parameters    the JUnit settings
	 * @param aresArguments the arguments for the test JVM, or null to add none
	 * @throws AresRefusal if the project already sets one of those JUnit settings
	 */
	static void configureSurefire(MavenProject project, Map<String, String> parameters, List<String> aresArguments)
			throws AresRefusal {
		Plugin surefire = project.getBuild().getPluginsAsMap().get(SUREFIRE_KEY);
		if (surefire == null) {
			surefire = new Plugin();
			surefire.setGroupId("org.apache.maven.plugins");
			surefire.setArtifactId("maven-surefire-plugin");
			project.getBuild().addPlugin(surefire);
			project.getBuild().flushPluginMap();
		}
		List<Xpp3Dom> configurations = new ArrayList<>();
		configurations.add(configurationOf(surefire));
		for (PluginExecution execution : surefire.getExecutions()) {
			if (execution.getGoals().contains(TEST_GOAL)) {
				if (execution.getConfiguration() == null) {
					execution.setConfiguration(new Xpp3Dom("configuration"));
				}
				configurations.add((Xpp3Dom) execution.getConfiguration());
			}
		}
		for (Xpp3Dom configuration : configurations) {
			Xpp3Dom junitProperties = child(configuration, SUREFIRE_PROPERTIES);
			String existing = valueOf(junitProperties, CONFIGURATION_PARAMETERS);
			refusePresetParameters(existing);
			set(junitProperties, CONFIGURATION_PARAMETERS, joined(existing, parameters));
			if (aresArguments != null) {
				set(configuration, ARG_LINE, AresArgLine.appendTo(valueOf(configuration, ARG_LINE), aresArguments));
			}
		}
		if (aresArguments != null && project.getProperties().getProperty(ARG_LINE) == null) {
			project.getProperties().setProperty(ARG_LINE, "");
		}
	}

	/**
	 * Refuses JUnit settings the project hands over itself that Ares sets, since
	 * two values for one setting leave it unclear which one JUnit uses.
	 *
	 * @param existing the project's configurationParameters, or null
	 * @throws AresRefusal naming the first such setting
	 */
	private static void refusePresetParameters(String existing) throws AresRefusal {
		for (String key : presetParameters(existing).stringPropertyNames()) {
			if (key.toLowerCase(Locale.ROOT).startsWith(AresSettings.PREFIX)) {
				throw AresMessages.refusal("ares.maven.parameter.preset", key);
			}
		}
	}

	/**
	 * The JUnit settings the project hands over itself, read the way Surefire reads
	 * them.
	 *
	 * @param existing the project's configurationParameters, or null
	 * @return the settings, none for null
	 */
	private static Properties presetParameters(String existing) {
		Properties preset = new Properties();
		if (existing != null) {
			try {
				preset.load(new StringReader(existing));
			} catch (IOException exception) {
				throw new UncheckedIOException(exception);
			}
		}
		return preset;
	}

	/**
	 * Writes the project's own JUnit settings, as read, and then the Ares ones, in
	 * the properties format Surefire reads. Writing what was read, not the
	 * project's text, keeps a value ending in a backslash from swallowing the next
	 * setting.
	 *
	 * @param existing   the project's configurationParameters, or null
	 * @param parameters the settings to add
	 * @return the combined text
	 */
	static String joined(String existing, Map<String, String> parameters) {
		StringBuilder text = new StringBuilder();
		Properties preset = presetParameters(existing);
		preset.stringPropertyNames().stream().sorted()
				.forEach(key -> appendSetting(text, key, preset.getProperty(key)));
		parameters.forEach((key, value) -> appendSetting(text, key, value));
		return text.toString();
	}

	/**
	 * Adds one setting as a line of the properties format.
	 *
	 * @param text  the text to add to
	 * @param key   the setting's name
	 * @param value the setting's value
	 */
	private static void appendSetting(StringBuilder text, String key, String value) {
		text.append(escapedKey(key)).append('=').append(escaped(value)).append('\n');
	}

	/**
	 * Escapes a value for the properties format, so a Windows path keeps its
	 * backslashes and a leading space or a line break stays part of the value.
	 *
	 * @param value the value
	 * @return the escaped value
	 */
	static String escaped(String value) {
		String text = escapedControls(value);
		return text.startsWith(" ") ? "\\" + text : text;
	}

	/**
	 * Escapes a setting's name for the properties format, so a space, an equals
	 * sign, a colon or a comment sign stays part of the name.
	 *
	 * @param key the name
	 * @return the escaped name
	 */
	static String escapedKey(String key) {
		StringBuilder text = new StringBuilder();
		for (char character : escapedControls(key).toCharArray()) {
			if (" =:#!".indexOf(character) >= 0) {
				text.append('\\');
			}
			text.append(character);
		}
		return text.toString();
	}

	/**
	 * Escapes the backslash and the characters that end or blank a line in the
	 * properties format.
	 *
	 * @param text the text
	 * @return the escaped text
	 */
	private static String escapedControls(String text) {
		return text.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t").replace("\f",
				"\\f");
	}

	/**
	 * Binds the plugin's goals: with Ares on, the policy check before compiling,
	 * the reserved-package check once the resources are copied and again after the
	 * tests are compiled, then the readiness line; with Ares off, only the
	 * readiness line.
	 *
	 * @param project the project
	 * @param enabled whether Ares is on
	 */
	static void bindGoals(MavenProject project, boolean enabled) {
		Plugin plugin = project.getBuild().getPluginsAsMap().get(PLUGIN_KEY);
		if (enabled) {
			plugin.addExecution(execution("ares-check-policy", "validate", "check-policy", null));
			plugin.addExecution(
					execution("ares-verify-reserved-resources", BEFORE_COMPILING, "verify-reserved-packages", null));
			plugin.addExecution(
					execution("ares-verify-reserved-packages", BEFORE_TESTS, "verify-reserved-packages", null));
		}
		plugin.addExecution(execution("ares-readiness", BEFORE_TESTS, "readiness", null));
	}

	/**
	 * Finds the Ares dependency the project declares itself.
	 *
	 * @param project the project
	 * @return the dependency, or null
	 */
	private static Dependency declaredAres(MavenProject project) {
		return project.getModel().getDependencies().stream()
				.filter(declared -> ARES_GROUP.equals(declared.getGroupId())
						&& ARES_ARTIFACT.equals(declared.getArtifactId())
						&& (declared.getClassifier() == null || declared.getClassifier().isEmpty()))
				.findFirst().orElse(null);
	}

	/**
	 * Reads one Surefire setting from the plugin and from every execution that runs
	 * the tests.
	 *
	 * @param project the project
	 * @param name    the setting
	 * @return every value written, in no particular order
	 */
	private static List<String> surefireValues(MavenProject project, String name) {
		return surefireConfigurations(project).stream().map(configuration -> valueOf(configuration, name))
				.filter(Objects::nonNull).toList();
	}

	/**
	 * Lists the configurations of Surefire's plugin and of each of its executions.
	 *
	 * @param project the project
	 * @return each configuration, null where one is absent
	 */
	private static List<Xpp3Dom> surefireConfigurations(MavenProject project) {
		Plugin surefire = project.getBuild().getPluginsAsMap().get(SUREFIRE_KEY);
		if (surefire == null) {
			return List.of();
		}
		List<Xpp3Dom> configurations = new ArrayList<>();
		configurations.add((Xpp3Dom) surefire.getConfiguration());
		for (PluginExecution execution : surefire.getExecutions()) {
			configurations.add((Xpp3Dom) execution.getConfiguration());
		}
		return configurations;
	}

	/**
	 * Returns a plugin's configuration, creating an empty one if it has none.
	 *
	 * @param plugin the plugin
	 * @return its configuration
	 */
	private static Xpp3Dom configurationOf(Plugin plugin) {
		if (plugin.getConfiguration() == null) {
			plugin.setConfiguration(new Xpp3Dom("configuration"));
		}
		return (Xpp3Dom) plugin.getConfiguration();
	}

	/**
	 * Reads the text of one child element.
	 *
	 * @param configuration the configuration, or null
	 * @param name          the child's name
	 * @return its text, or null if it is absent
	 */
	private static String valueOf(Xpp3Dom configuration, String name) {
		Xpp3Dom child = configuration == null ? null : configuration.getChild(name);
		return child == null ? null : child.getValue();
	}

	/**
	 * Sets the text of one child element, creating it if needed.
	 *
	 * @param configuration the configuration
	 * @param name          the child's name
	 * @param value         its new text
	 */
	private static void set(Xpp3Dom configuration, String name, String value) {
		child(configuration, name).setValue(value);
	}

	/**
	 * Returns one child element, creating it if needed.
	 *
	 * @param configuration the configuration
	 * @param name          the child's name
	 * @return the child
	 */
	private static Xpp3Dom child(Xpp3Dom configuration, String name) {
		Xpp3Dom child = configuration.getChild(name);
		if (child == null) {
			child = new Xpp3Dom(name);
			configuration.addChild(child);
		}
		return child;
	}

	/**
	 * Builds a dependency.
	 *
	 * @param group    its group
	 * @param artifact its artefact name
	 * @param version  its version
	 * @param scope    its scope, or null for compile
	 * @return the dependency
	 */
	private static Dependency dependency(String group, String artifact, String version, String scope) {
		Dependency dependency = new Dependency();
		dependency.setGroupId(group);
		dependency.setArtifactId(artifact);
		dependency.setVersion(version);
		if (scope != null) {
			dependency.setScope(scope);
		}
		return dependency;
	}

	/**
	 * Builds a plugin execution bound to a phase.
	 *
	 * @param id            its name
	 * @param phase         the phase it runs in
	 * @param goal          the goal it runs
	 * @param configuration its configuration, or null
	 * @return the execution
	 */
	private static PluginExecution execution(String id, String phase, String goal, Xpp3Dom configuration) {
		PluginExecution execution = new PluginExecution();
		execution.setId(id);
		execution.setPhase(phase);
		execution.addGoal(goal);
		execution.setConfiguration(configuration);
		return execution;
	}
}
