package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.artifacts.ExternalModuleDependency;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.util.GradleVersion;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;

import io.freefair.gradle.plugins.aspectj.AjcAction;

/**
 * The Ares Gradle plugin: protects every test of a Java exercise with Ares,
 * doing what the manual Gradle setup does by hand, for the postcompile
 * workflow. Four settings in {@code build.gradle} switch Ares, its agent and
 * its weaver on or off and name the base policy.
 */
public class AresPlugin implements Plugin<Project> {

	/** The oldest Gradle version the plugin runs on. */
	static final String MINIMUM_GRADLE = "8.14";

	/** The group of every Ares artefact. */
	static final String ARES_GROUP = "de.tum.cit.ase";

	/** The name of the ares artefact. */
	static final String ARES_NAME = "ares";

	/** The build tool named in the readiness lines. */
	static final String BUILD_TOOL = "GRADLE";

	/** The classifier of the JAR whose only aspect marks test classes. */
	static final String INJECTION = ":injection";

	/** The languages whose compile tasks the weaving plugin can weave after. */
	private static final List<String> LANGUAGES = List.of("java", "kotlin", "groovy", "scala");

	/** The task that checks the reserved packages. */
	static final String BOUNDARY_TASK = "verifyAresReservedPackages";

	/** The task that checks the base policy. */
	static final String POLICY_TASK = "checkAresPolicy";

	/** The plugin that weaves the aspects into the compiled classes. */
	static final String WEAVING_PLUGIN = "io.freefair.aspectj.post-compile-weaving";

	/** Creates the plugin; Gradle calls this once per project it is applied to. */
	public AresPlugin() {
		super();
	}

	/**
	 * Sets the plugin up: checks the Gradle version, applies Java and the weaving
	 * plugin, registers the checks, and wires everything once the build file has
	 * run and the settings are known.
	 *
	 * @param project the exercise's project
	 */
	@Override
	public void apply(Project project) {
		refuseOldGradle(GradleVersion.current());
		project.getPluginManager().apply(JavaPlugin.class);
		project.getPluginManager().apply(WEAVING_PLUGIN);
		AresVersions versions = AresVersions.bundled();
		TaskProvider<VerifyAresReservedPackagesTask> boundary = project.getTasks().register(BOUNDARY_TASK,
				VerifyAresReservedPackagesTask.class, task -> {
					task.setGroup("verification");
					task.setDescription("Checks that the student code uses no package Ares reserves.");
					task.getStudentOutput().from(mainSourceSet(project).getOutput());
					VerifyAresReservedPackagesTask.useShippedList(task);
				});
		TaskProvider<CheckAresPolicyTask> policyCheck = project.getTasks().register(POLICY_TASK,
				CheckAresPolicyTask.class, task -> {
					task.setGroup("verification");
					task.setDescription("Checks that the exercise's base policy can run in this build.");
				});
		project.afterEvaluate(evaluated -> wire(evaluated, versions, boundary, policyCheck));
	}

	/**
	 * Refuses a Gradle version older than the oldest one the plugin supports.
	 *
	 * @param current the running Gradle version
	 */
	static void refuseOldGradle(GradleVersion current) {
		if (current.getBaseVersion().compareTo(GradleVersion.version(MINIMUM_GRADLE)) < 0) {
			throw AresMessages.refusal("ares.gradle.version.unsupported", current.getVersion(), MINIMUM_GRADLE);
		}
	}

	/** Reads the settings and wires the build for them. */
	private static void wire(Project project, AresVersions versions,
			TaskProvider<VerifyAresReservedPackagesTask> boundary, TaskProvider<CheckAresPolicyTask> policyCheck) {
		refuseManualDependencies(project);
		AresSettings settings = AresSettings.read(aresProperties(project), policyFolders(project));
		addAresToEveryTestSourceSet(project, aresCoordinates(versions, ""));
		project.getTasks().withType(Test.class)
				.configureEach(test -> test.doFirst(new ReadinessActions.RefuseManualAgent()));
		if (!settings.enabled()) {
			configureWeaving(project, null, null);
			project.getTasks().withType(Test.class)
					.configureEach(test -> configureSwitchedOffTest(project, settings, test));
			return;
		}
		if (settings.weaverEnabled()) {
			project.getDependencies().add("implementation", "org.aspectj:aspectjrt:" + versions.aspectj());
			project.getDependencies().add("aspect", aresCoordinates(versions, ""));
		}
		configureWeaving(project, settings.weaverEnabled() ? detached(project, aresCoordinates(versions, "")) : null,
				detached(project, aresCoordinates(versions, INJECTION)));
		configurePolicyCheck(project, settings, policyCheck);
		AresJvmArguments jvmArguments = project.getObjects().newInstance(AresJvmArguments.class);
		jvmArguments.getAgentJar().from(detached(project, aresCoordinates(versions, ":agent")));
		jvmArguments.getAspectjRuntimeJar().from(detached(project, "org.aspectj:aspectjrt:" + versions.aspectj()));
		jvmArguments.getAgentEnabled().set(settings.agentEnabled());
		project.getTasks().named("check").configure(check -> check.dependsOn(boundary));
		project.getTasks().withType(Test.class).configureEach(
				test -> configureSupervisedTest(project, settings, jvmArguments, test, List.of(boundary, policyCheck)));
	}

	/**
	 * Adds Ares to every source set but the main one, including a test suite that
	 * does not inherit the default test configuration, since the plugin supervises
	 * every test task and each needs Ares and what it depends on.
	 *
	 * @param project     the project
	 * @param coordinates the ares artefact
	 */
	private static void addAresToEveryTestSourceSet(Project project, String coordinates) {
		project.getExtensions().getByType(SourceSetContainer.class)
				.matching(sourceSet -> !SourceSet.MAIN_SOURCE_SET_NAME.equals(sourceSet.getName()))
				.configureEach(sourceSet -> project.getDependencies()
						.add(sourceSet.getImplementationConfigurationName(), coordinates));
	}

	/**
	 * Every property whose name starts with {@code ares.}: those Gradle knows from
	 * {@code gradle.properties} or {@code -P}, overridden by the {@code ext} lines
	 * of {@code build.gradle}, as Gradle itself ranks them.
	 */
	private static Map<String, Object> aresProperties(Project project) {
		Map<String, Object> properties = new LinkedHashMap<>(
				project.getProviders().gradlePropertiesPrefixedBy(AresSettings.PREFIX).get());
		project.getExtensions().getExtraProperties().getProperties().forEach((key, value) -> {
			if (key.toLowerCase(Locale.ROOT).startsWith(AresSettings.PREFIX)) {
				properties.put(key, value);
			}
		});
		return properties;
	}

	/**
	 * The coordinates of the ares artefact of the plugin's version, with an
	 * optional classifier.
	 */
	private static String aresCoordinates(AresVersions versions, String classifier) {
		return ARES_GROUP + ":" + ARES_NAME + ":" + versions.ares() + classifier;
	}

	/** A non-transitive configuration holding exactly the one artefact named. */
	private static FileCollection detached(Project project, String coordinates) {
		Configuration configuration = project.getConfigurations()
				.detachedConfiguration(project.getDependencies().create(coordinates));
		configuration.setTransitive(false);
		return configuration;
	}

	/**
	 * Refuses a build that declares the ares artefact itself, in any version, as
	 * the manual setup does, since two Ares versions would meet in one test run.
	 * Runs before the plugin adds its own.
	 */
	private static void refuseManualDependencies(Project project) {
		for (Configuration configuration : project.getConfigurations()) {
			for (Dependency dependency : configuration.getDependencies()) {
				if (dependency instanceof ExternalModuleDependency && ARES_GROUP.equals(dependency.getGroup())
						&& ARES_NAME.equals(dependency.getName())) {
					throw AresMessages.refusal("ares.gradle.manual.dependency", configuration.getName(),
							ARES_GROUP + ":" + ARES_NAME + ":" + dependency.getVersion());
				}
			}
		}
	}

	/**
	 * The project folder and the source folders the base-policy path is checked
	 * against.
	 */
	private static AresSettings.PolicyFolders policyFolders(Project project) {
		SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
		List<Path> main = mainSourceSet(project).getAllSource().getSrcDirs().stream().map(File::toPath).toList();
		List<Path> tests = sourceSets.stream()
				.filter(sourceSet -> !SourceSet.MAIN_SOURCE_SET_NAME.equals(sourceSet.getName()))
				.flatMap(sourceSet -> sourceSet.getAllSource().getSrcDirs().stream()).map(File::toPath).toList();
		return new AresSettings.PolicyFolders(project.getProjectDir().toPath(), main, tests);
	}

	/** The source set of the student's code. */
	private static SourceSet mainSourceSet(Project project) {
		return project.getExtensions().getByType(SourceSetContainer.class).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
	}

	/**
	 * Weaves the checks into the student's classes and the mark that starts Ares
	 * into the classes of every other source set. Neither reaches the other's
	 * classes. A task of no source set is not woven.
	 *
	 * @param project the project
	 * @param checks  the JAR with the checks, or null to weave none
	 * @param mark    the JAR with the mark, or null to weave none
	 */
	private static void configureWeaving(Project project, FileCollection checks, FileCollection mark) {
		SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
		project.getTasks().configureEach(task -> {
			AjcAction ajc = task.getExtensions().findByType(AjcAction.class);
			if (ajc != null) {
				FileCollection aspectPath = sourceSets.stream()
						.filter(sourceSet -> compileTaskNames(sourceSet).anyMatch(task.getName()::equals)).findFirst()
						.map(sourceSet -> SourceSet.MAIN_SOURCE_SET_NAME.equals(sourceSet.getName()) ? checks : mark)
						.orElse(null);
				ajc.getEnabled().set(aspectPath != null);
				if (aspectPath != null) {
					ajc.getOptions().getAspectpath().setFrom(aspectPath);
				}
			}
		});
	}

	/**
	 * The names of the tasks that compile one source set, one for each language.
	 *
	 * @param sourceSet the source set
	 * @return the names, also of languages the project does not use
	 */
	private static Stream<String> compileTaskNames(SourceSet sourceSet) {
		return LANGUAGES.stream().map(sourceSet::getCompileTaskName);
	}

	/** Points the policy check at the base policy and the two switches. */
	private static void configurePolicyCheck(Project project, AresSettings settings,
			TaskProvider<CheckAresPolicyTask> policyCheck) {
		policyCheck.configure(task -> {
			if (!settings.standardPolicy().isEmpty()) {
				task.getPolicy().from(project.file(settings.standardPolicy()));
			}
			task.getProjectDirectory().set(project.getProjectDir().getAbsolutePath());
			task.getAgentEnabled().set(settings.agentEnabled());
			task.getWeaverEnabled().set(settings.weaverEnabled());
		});
	}

	/**
	 * Sets up one test task under Ares: JUnit, the settings, the agent, the checks
	 * and the lines.
	 */
	private static void configureSupervisedTest(Project project, AresSettings settings, AresJvmArguments jvmArguments,
			Test test, List<TaskProvider<?>> checks) {
		test.useJUnitPlatform();
		test.getJvmArgumentProviders().add(systemProperties(project, test, settingProperties(project, settings)));
		test.getJvmArgumentProviders().add(jvmArguments);
		test.getJvmArgumentProviders().add(sourceRootReport(project, test));
		test.doNotTrackState("Ares reports the folders this task runs when each run starts");
		test.dependsOn(checks.toArray());
		test.doFirst(new ReadinessActions.ForwardLines());
		test.doFirst(new ReadinessActions.PrintLine(ReadinessConsole.configuredLine(BUILD_TOOL)));
		test.doFirst(new ReadinessActions.RefuseMissingAres());
	}

	/**
	 * The source-root report for one test task, which tells Ares the folders this
	 * task really compiles and runs.
	 *
	 * @param project the project
	 * @param test    the test task
	 * @return the report
	 */
	private static AresSourceRootReport sourceRootReport(Project project, Test test) {
		AresSourceRootReport report = project.getObjects().newInstance(AresSourceRootReport.class);
		report.getProjectDirectory().set(project.getProjectDir().getAbsolutePath());
		report.getSets().set(project.provider(() -> sourceSetFolders(project)));
		report.getModules().set(project.provider(() -> modules(project, test)));
		report.getRunsClasses().from(project.provider(test::getTestClassesDirs));
		report.getRuntime().from(project.provider(test::getClasspath));
		return report;
	}

	/**
	 * Every source set of the project, as the source-root report reads it.
	 *
	 * @param project the project
	 * @return the source sets
	 */
	private static List<SourceSetFolders> sourceSetFolders(Project project) {
		return project.getExtensions().getByType(SourceSetContainer.class).stream().map(set -> {
			TaskProvider<JavaCompile> compile = project.getTasks().named(set.getCompileJavaTaskName(),
					JavaCompile.class);
			return new SourceSetFolders(set.getName(), set.getJava().getDestinationDirectory(),
					compile.flatMap(JavaCompile::getDestinationDirectory), set.getOutput().getClassesDirs(),
					project.provider(() -> set.getOutput().getResourcesDir()), set.getJava().getSourceDirectories(),
					project.files(compile.map(JavaCompile::getSource)));
		}).toList();
	}

	/**
	 * The repository modules of the source set a test task runs, each as id|file;
	 * none if no single source set owns the task's classes, and one entry starting
	 * with an exclamation mark if they cannot be resolved.
	 *
	 * @param project the project
	 * @param test    the test task
	 * @return the modules
	 */
	private static List<String> modules(Project project, Test test) {
		Set<String> runs = test.getTestClassesDirs().getFiles().stream().map(AresSourceRootReport::canonical)
				.collect(Collectors.toSet());
		return project.getExtensions().getByType(SourceSetContainer.class).stream()
				.filter(set -> runs.equals(Set
						.of(AresSourceRootReport.canonical(set.getJava().getDestinationDirectory().get().getAsFile()))))
				.findFirst()
				.map(owner -> resolvedModules(
						project.getConfigurations().getByName(owner.getRuntimeClasspathConfigurationName())))
				.orElse(List.of());
	}

	/**
	 * The repository modules a class path configuration resolves, each as id|file.
	 *
	 * @param classPath the configuration
	 * @return the modules, or one entry naming why they cannot be resolved
	 */
	private static List<String> resolvedModules(Configuration classPath) {
		try {
			return classPath.getIncoming().artifactView(view -> view.lenient(true)).getArtifacts().getArtifacts()
					.stream()
					.filter(artifact -> artifact.getId().getComponentIdentifier() instanceof ModuleComponentIdentifier)
					.map(artifact -> artifact.getId().getComponentIdentifier().getDisplayName() + "|"
							+ AresSourceRootReport.canonical(artifact.getFile()))
					.sorted().toList();
		} catch (GradleException unresolvable) {
			return List.of("!" + unresolvable.getClass().getName());
		}
	}

	/**
	 * Sets up one test task with Ares switched off: the settings and the line,
	 * nothing else.
	 */
	private static void configureSwitchedOffTest(Project project, AresSettings settings, Test test) {
		test.getJvmArgumentProviders().add(systemProperties(project, test, settingProperties(project, settings)));
		test.doFirst(new ReadinessActions.PrintLine(ReadinessConsole.disabledLine(BUILD_TOOL)));
	}

	/** Every setting Ares reads in the test run, with its value for this build. */
	private static Map<String, String> settingProperties(Project project, AresSettings settings) {
		Map<String, String> properties = new LinkedHashMap<>();
		properties.put(AresAutoInjectionSettings.ACTIVE, "true");
		properties.put(AresAutoInjectionSettings.ENABLED, String.valueOf(settings.enabled()));
		properties.put(AresAutoInjectionSettings.STANDARD_POLICY, settings.standardPolicy());
		properties.put(AresAutoInjectionSettings.AGENT_ENABLED, String.valueOf(settings.agentEnabled()));
		properties.put(AresAutoInjectionSettings.WEAVER_ENABLED, String.valueOf(settings.weaverEnabled()));
		properties.put(AresAutoInjectionSettings.PROJECT_DIR, project.getProjectDir().getAbsolutePath());
		return properties;
	}

	/**
	 * The provider that hands one test task the settings and its own test output
	 * folders.
	 */
	private static AresSystemProperties systemProperties(Project project, Test test, Map<String, String> properties) {
		AresSystemProperties provider = project.getObjects().newInstance(AresSystemProperties.class);
		provider.getProperties().putAll(properties);
		provider.getTestClassesDirectories().from(project.provider(test::getTestClassesDirs));
		return provider;
	}
}
