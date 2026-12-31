package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/** Tests how the plugin changes a project's build in memory. */
class ProjectWiringTest {

	/** The versions the tests set up. */
	private static final AresVersions VERSIONS = new AresVersions("2.2.2", "1.9.27", "1.14.1");

	/**
	 * Builds a project with Surefire bound like Maven binds it, and this plugin.
	 *
	 * @return the project
	 */
	private static MavenProject project() {
		Model model = new Model();
		model.setGroupId("org.example");
		model.setArtifactId("fixture");
		model.setVersion("1");
		Build build = new Build();
		build.setTestOutputDirectory("/work/fixture/target/test-classes");
		Plugin surefire = new Plugin();
		surefire.setGroupId("org.apache.maven.plugins");
		surefire.setArtifactId("maven-surefire-plugin");
		surefire.setVersion("3.2.5");
		PluginExecution test = new PluginExecution();
		test.setId("default-test");
		test.addGoal("test");
		surefire.addExecution(test);
		build.addPlugin(surefire);
		Plugin ares = new Plugin();
		ares.setGroupId(ProjectWiring.ARES_GROUP);
		ares.setArtifactId("ares-maven-plugin");
		build.addPlugin(ares);
		model.setBuild(build);
		MavenProject project = new MavenProject(model);
		project.setFile(new File("/work/fixture/pom.xml"));
		return project;
	}

	/**
	 * Reads the JUnit settings Surefire's test execution received.
	 *
	 * @param project the project
	 * @return the configurationParameters text
	 */
	private static String testParameters(MavenProject project) {
		Plugin surefire = project.getBuild().getPluginsAsMap().get(ProjectWiring.SUREFIRE_KEY);
		Xpp3Dom configuration = (Xpp3Dom) surefire.getExecutions().get(0).getConfiguration();
		return configuration.getChild(ProjectWiring.SUREFIRE_PROPERTIES)
				.getChild(ProjectWiring.CONFIGURATION_PARAMETERS).getValue();
	}

	/**
	 * The JUnit settings go where Surefire hands them to JUnit, for the execution
	 * that runs the tests.
	 */
	@Test
	void handsJUnitTheSettingsThroughSurefireProperties() throws AresRefusal {
		MavenProject project = project();
		AresSettings settings = new AresSettings(true, "SecurityPolicy.yaml", true, true);
		ProjectWiring.configureSurefire(project, ProjectWiring.parameters(project, settings), List.of("-x"));
		String parameters = testParameters(project);
		assertTrue(parameters.contains(AresAutoInjectionSettings.ACTIVE + "=true\n"), parameters);
		assertTrue(parameters.contains(AresAutoInjectionSettings.STANDARD_POLICY + "=SecurityPolicy.yaml\n"));
		assertTrue(parameters.contains(AresAutoInjectionSettings.TEST_CLASSES_DIRS + "="));
		assertEquals("", project.getProperties().getProperty(ProjectWiring.ARG_LINE));
	}

	/** With Ares off, JUnit is told so and no argument is added. */
	@Test
	void switchedOffTellsJUnitAndAddsNoArguments() throws AresRefusal {
		MavenProject project = project();
		AresSettings settings = new AresSettings(false, "", true, true);
		ProjectWiring.configureSurefire(project, ProjectWiring.parameters(project, settings), null);
		String parameters = testParameters(project);
		assertTrue(parameters.contains(AresAutoInjectionSettings.ENABLED + "=false\n"), parameters);
		assertFalse(project.getProperties().containsKey(ProjectWiring.ARG_LINE));
	}

	/**
	 * JUnit settings of the project's own stay, and one of Ares's own is refused.
	 */
	@Test
	void keepsOwnParametersAndRefusesAresOnes() throws AresRefusal {
		Map<String, String> parameters = new LinkedHashMap<>();
		parameters.put("a", "b");
		assertEquals("x=y\na=b\n", ProjectWiring.joined("x=y\n", parameters));
		MavenProject project = project();
		Xpp3Dom configuration = new Xpp3Dom("configuration");
		Xpp3Dom properties = new Xpp3Dom(ProjectWiring.SUREFIRE_PROPERTIES);
		Xpp3Dom preset = new Xpp3Dom(ProjectWiring.CONFIGURATION_PARAMETERS);
		preset.setValue("ares.is-enabled-for-this-exercise = false");
		properties.addChild(preset);
		configuration.addChild(properties);
		project.getBuild().getPluginsAsMap().get(ProjectWiring.SUREFIRE_KEY).getExecutions().get(0)
				.setConfiguration(configuration);
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.configureSurefire(project, parameters, null),
				BothLanguages.PLUGIN, "ares.maven.parameter.preset", "ares.is-enabled-for-this-exercise");
	}

	/**
	 * A setting of the project's own whose value ends in a backslash, or whose name
	 * holds a space, does not swallow or change the setting Ares adds after it.
	 */
	@Test
	void aProjectSettingEndingInABackslashKeepsAresActive() throws IOException {
		Map<String, String> parameters = new LinkedHashMap<>();
		parameters.put(AresAutoInjectionSettings.ACTIVE, "true");
		Properties read = new Properties();
		read.load(new StringReader(ProjectWiring.joined("x = one\\\n  ", parameters)));
		assertEquals("true", read.getProperty(AresAutoInjectionSettings.ACTIVE), read.toString());
		assertEquals("one", read.getProperty("x"), read.toString());
		Properties spaced = new Properties();
		spaced.load(new StringReader(ProjectWiring.joined("a\\ b=\\ c\\:d", Map.of())));
		assertEquals(" c:d", spaced.getProperty("a b"), spaced.toString());
	}

	/** A Windows path keeps its backslashes in the properties format. */
	@Test
	void escapesBackslashes() {
		assertEquals("C:\\\\work\\\\fixture", ProjectWiring.escaped("C:\\work\\fixture"));
	}

	/** Zero test JVMs is recognised however it is written. */
	@Test
	void recognisesForkCountZero() {
		for (String zero : new String[] { "0", " 0 ", "0C", "0.0C" }) {
			assertTrue(ProjectWiring.isZero(zero), zero);
		}
		for (String other : new String[] { "1", "1C", "0.5C", "${forkCount}" }) {
			assertFalse(ProjectWiring.isZero(other), other);
		}
	}

	/** forkCount 0 from the command line is refused. */
	@Test
	void refusesForkCountZeroFromTheCommandLine() {
		Properties commandLine = new Properties();
		commandLine.setProperty(ProjectWiring.FORK_COUNT, "0");
		BothLanguages.assertRefused(AresRefusal.class,
				() -> ProjectWiring.refuseForkCountZero(project(), commandLine, new Properties()), BothLanguages.PLUGIN,
				"ares.maven.forkcount.zero", "0");
	}

	/**
	 * A Surefire setting that could leave Ares off the test JVM's class path is
	 * refused, from the plugin, from an execution or from the command line, while
	 * excluding another dependency is accepted.
	 */
	@Test
	void refusesLeavingAresOffTheClassPath() {
		BothLanguages.assertRefused(AresRefusal.class,
				() -> ProjectWiring.refuseAresLeftOffTheClassPath(excluding(ProjectWiring.SCOPE_EXCLUDE, "test", false),
						new Properties(), new Properties()),
				BothLanguages.PLUGIN, "ares.maven.classpath.excluded", ProjectWiring.SCOPE_EXCLUDE, "test");
		BothLanguages
				.assertRefused(AresRefusal.class,
						() -> ProjectWiring.refuseAresLeftOffTheClassPath(excluding(ProjectWiring.DEPENDENCY_EXCLUDES,
								"org.other:lib, de.tum.cit.ase:ares", true), new Properties(), new Properties()),
						BothLanguages.PLUGIN, "ares.maven.classpath.excluded", ProjectWiring.DEPENDENCY_EXCLUDES,
						"de.tum.cit.ase:ares");
		Properties commandLine = new Properties();
		commandLine.setProperty(ProjectWiring.DEPENDENCY_EXCLUDES_PROPERTY, "de.tum.cit.ase:*");
		BothLanguages.assertRefused(AresRefusal.class,
				() -> ProjectWiring.refuseAresLeftOffTheClassPath(project(), commandLine, new Properties()),
				BothLanguages.PLUGIN, "ares.maven.classpath.excluded", ProjectWiring.DEPENDENCY_EXCLUDES,
				"de.tum.cit.ase:*");
		MavenProject nested = excluding(ProjectWiring.DEPENDENCY_EXCLUDES, null, false);
		Xpp3Dom entry = new Xpp3Dom("classpathDependencyExclude");
		entry.setValue("de.tum.cit.ase:ares");
		((Xpp3Dom) nested.getBuild().getPluginsAsMap().get(ProjectWiring.SUREFIRE_KEY).getConfiguration())
				.getChild(ProjectWiring.DEPENDENCY_EXCLUDES).addChild(entry);
		assertThrows(AresRefusal.class,
				() -> ProjectWiring.refuseAresLeftOffTheClassPath(nested, new Properties(), new Properties()));
		for (String pattern : List.of("*:ares", "*", "**", "de.tum.cit.ase", "de.tum.*", ":ares", "*:jar", "*:2.2.2",
				"de.tum.cit.ase:a?es", "de.tum.cit.ase:ares:jar:2.2.2")) {
			assertTrue(ProjectWiring.couldNameAres(pattern), pattern);
		}
		for (String pattern : List.of("de.tum.cit.ase:ares-agent", "org.other", "org.*", "org.*:lib", "*:junit", "",
				"!de.tum.cit.ase:ares")) {
			assertFalse(ProjectWiring.couldNameAres(pattern), pattern);
		}
		assertDoesNotThrow(() -> ProjectWiring.refuseAresLeftOffTheClassPath(
				excluding(ProjectWiring.DEPENDENCY_EXCLUDES, "org.other:lib", false), new Properties(),
				new Properties()));
	}

	/**
	 * Builds a project whose Surefire leaves something off the test class path.
	 *
	 * @param setting     the Surefire setting
	 * @param value       its value, entries separated by commas, or null
	 * @param inExecution whether the test execution, not the plugin, sets it
	 * @return the project
	 */
	private static MavenProject excluding(String setting, String value, boolean inExecution) {
		MavenProject project = project();
		Xpp3Dom configuration = new Xpp3Dom("configuration");
		Xpp3Dom element = new Xpp3Dom(setting);
		element.setValue(value);
		configuration.addChild(element);
		Plugin surefire = project.getBuild().getPluginsAsMap().get(ProjectWiring.SUREFIRE_KEY);
		if (inExecution) {
			surefire.getExecutions().get(0).setConfiguration(configuration);
		} else {
			surefire.setConfiguration(configuration);
		}
		return project;
	}

	/**
	 * The weaver uses the Java level the compiler plugin would use: a release
	 * before a source level, the execution before the plugin, the plugin before the
	 * property, and for the tests their own settings first.
	 */
	@Test
	void weavesWithTheJavaLevelOfTheCompilerPlugin() {
		MavenProject project = project();
		assertEquals(List.of("17", "17"), levels(project));
		project.getProperties().setProperty("maven.compiler.source", "18");
		assertEquals(List.of("18", "18"), levels(project));
		Plugin compiler = plugin("org.apache.maven.plugins", "maven-compiler-plugin", "3.13.0");
		compiler.setConfiguration(setting("release", "21"));
		project.getBuild().addPlugin(compiler);
		assertEquals(List.of("21", "21"), levels(project));
		compiler.addExecution(execution("default-compile", setting("release", "22")));
		compiler.addExecution(execution("default-testCompile", setting("testRelease", "23")));
		assertEquals(List.of("22", "23"), levels(project));
	}

	/**
	 * Reads the Java levels the weaver would use for the student code and the
	 * tests, on a copy of the project.
	 *
	 * @param project the project
	 * @return both levels
	 */
	private static List<String> levels(MavenProject project) {
		MavenProject copy = new MavenProject(project.getModel().clone());
		copy.setFile(project.getFile());
		ProjectWiring.addWeaver(copy, VERSIONS);
		ProjectWiring.addTestMarker(copy, VERSIONS);
		return copy.getBuild().getPluginsAsMap().get("dev.aspectj:aspectj-maven-plugin").getExecutions().stream()
				.map(weaving -> ((Xpp3Dom) weaving.getConfiguration()).getChild("complianceLevel").getValue()).toList();
	}

	/**
	 * Builds a plugin configuration with one setting.
	 *
	 * @param name  the setting
	 * @param value its value
	 * @return the configuration
	 */
	private static Xpp3Dom setting(String name, String value) {
		Xpp3Dom configuration = new Xpp3Dom("configuration");
		Xpp3Dom element = new Xpp3Dom(name);
		element.setValue(value);
		configuration.addChild(element);
		return configuration;
	}

	/**
	 * Builds an execution of a plugin.
	 *
	 * @param id            its name
	 * @param configuration its settings
	 * @return the execution
	 */
	private static PluginExecution execution(String id, Xpp3Dom configuration) {
		PluginExecution execution = new PluginExecution();
		execution.setId(id);
		execution.setConfiguration(configuration);
		return execution;
	}

	/**
	 * Failsafe, a declared AspectJ plugin, an old Surefire and Ares in another
	 * version are refused.
	 */
	@Test
	void refusesConflictingSetups() {
		MavenProject failsafe = project();
		failsafe.getBuild().addPlugin(plugin("org.apache.maven.plugins", "maven-failsafe-plugin", "3.7.0"));
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseConflicts(failsafe, "2.2.2"),
				BothLanguages.PLUGIN, "ares.maven.failsafe");
		MavenProject aspectj = project();
		aspectj.getBuild().addPlugin(plugin("org.codehaus.mojo", "aspectj-maven-plugin", "1.17.0"));
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseConflicts(aspectj, "2.2.2"),
				BothLanguages.PLUGIN, "ares.maven.aspectj.declared", "org.codehaus.mojo:aspectj-maven-plugin");
		MavenProject old = project();
		old.getBuild().getPluginsAsMap().get(ProjectWiring.SUREFIRE_KEY).setVersion("2.22.2");
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseConflicts(old, "2.2.2"),
				BothLanguages.PLUGIN, "ares.maven.surefire.old", "2.22.2");
		MavenProject ares = project();
		org.apache.maven.model.Dependency declared = new org.apache.maven.model.Dependency();
		declared.setGroupId(ProjectWiring.ARES_GROUP);
		declared.setArtifactId(ProjectWiring.ARES_ARTIFACT);
		declared.setVersion("2.2.1");
		ares.getModel().addDependency(declared);
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseConflicts(ares, "2.2.2"),
				BothLanguages.PLUGIN, "ares.maven.ares.version", "2.2.1", "2.2.2");
	}

	/**
	 * A test output folder that is, lies in or holds the student's output or source
	 * folder is refused, since Ares trusts every class in it, while Maven's own
	 * separate folders are accepted.
	 */
	@Test
	void refusesATestOutputFolderSharedWithStudentCode() {
		MavenProject separate = project();
		separate.getBuild().setOutputDirectory("/work/fixture/target/classes");
		assertDoesNotThrow(() -> ProjectWiring.refuseSharedTestOutput(separate));
		for (String[] folders : new String[][] {
				{ "/work/fixture/target/test-classes", "/work/fixture/target/test-classes" },
				{ "/work/fixture/target/test-classes", "/work/fixture/target" },
				{ "/work/fixture/target", "/work/fixture/target/classes" } }) {
			MavenProject shared = project();
			shared.getBuild().setTestOutputDirectory(folders[0]);
			shared.getBuild().setOutputDirectory(folders[1]);
			BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseSharedTestOutput(shared),
					BothLanguages.PLUGIN, "ares.maven.testoutput.shared", inProject(folders[0]), inProject(folders[1]));
		}
		MavenProject inSources = project();
		inSources.getBuild().setOutputDirectory("/work/fixture/target/classes");
		inSources.addCompileSourceRoot("/work/fixture/target/test-classes/generated");
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseSharedTestOutput(inSources),
				BothLanguages.PLUGIN, "ares.maven.testoutput.shared", inProject("/work/fixture/target/test-classes"),
				inProject("/work/fixture/target/test-classes/generated"));
	}

	/**
	 * A test output folder whose name holds the path separator would reach Ares as
	 * two folders, one of them the student's output, so it is refused, while the
	 * usual folder passes.
	 */
	@Test
	void refusesATestOutputFolderNamedWithThePathSeparator() {
		MavenProject plain = project();
		plain.getBuild().setOutputDirectory("/work/fixture/target/classes");
		assertDoesNotThrow(() -> ProjectWiring.refuseSharedTestOutput(plain));
		MavenProject split = project();
		split.getBuild().setOutputDirectory("/work/fixture/target/classes");
		split.getBuild().setTestOutputDirectory(
				"/work/fixture/target/tests" + File.pathSeparator + "/work/fixture/target/classes");
		String sent = Path.of(split.getBuild().getTestOutputDirectory()).toAbsolutePath().toString();
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseSharedTestOutput(split),
				BothLanguages.PLUGIN, "ares.maven.testoutput.separator", sent, File.pathSeparator);
	}

	/**
	 * A test output folder reached through a symbolic link into the student's
	 * output is refused, as the tests run from where the link leads, while a
	 * separate real folder is accepted.
	 *
	 * @param folder a project folder of the test's own
	 * @throws IOException if the folders cannot be made
	 */
	@Test
	void refusesATestOutputFolderLinkedIntoStudentOutput(@TempDir Path folder) throws IOException {
		Files.createDirectories(folder.resolve("target/classes"));
		Files.createDirectories(folder.resolve("target/test-classes"));
		MavenProject separate = onDisk(folder, "target/classes");
		separate.getBuild().setTestOutputDirectory(folder.resolve("target/test-classes").toString());
		assertDoesNotThrow(() -> ProjectWiring.refuseSharedTestOutput(separate));
		try {
			Files.createSymbolicLink(folder.resolve("alias"), folder.resolve("target/classes"));
		} catch (UnsupportedOperationException | FileSystemException unsupported) {
			assumeTrue(false, "symbolic links are not available: " + unsupported.getMessage());
		}
		MavenProject aliased = onDisk(folder, "target/classes");
		aliased.getBuild().setTestOutputDirectory(folder.resolve("alias/test-classes").toString());
		Path base = folder.toAbsolutePath().normalize();
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseSharedTestOutput(aliased),
				BothLanguages.PLUGIN, "ares.maven.testoutput.shared", base.resolve("alias/test-classes"),
				base.resolve("target/classes"));
	}

	/**
	 * A build whose class folder is the one {@code pom.xml} names passes, while one
	 * a profile moved elsewhere, or one {@code pom.xml} names through a property
	 * Ares cannot resolve, is refused.
	 *
	 * @param folder a project folder of the test's own
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void refusesAClassFolderAresDoesNotAnalyse(@TempDir Path folder) throws IOException {
		Files.writeString(folder.resolve("pom.xml"), "<project><build><directory>out</directory></build></project>");
		MavenProject named = onDisk(folder, "out/classes");
		assertDoesNotThrow(() -> ProjectWiring.refuseUnreadOutput(named));
		MavenProject moved = onDisk(folder, "elsewhere/classes");
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseUnreadOutput(moved),
				BothLanguages.PLUGIN, "ares.maven.output.unread",
				BuildToolConfiguration.canonicalise(folder.resolve("elsewhere/classes")),
				BuildToolConfiguration.canonicalise(folder.resolve("out/classes")));
		Files.writeString(folder.resolve("pom.xml"),
				"<project><build><outputDirectory>${classes.folder}</outputDirectory></build></project>");
		AresRefusal unreadable = assertThrows(AresRefusal.class, () -> ProjectWiring.refuseUnreadOutput(named));
		assertTrue(unreadable.getMessage().contains("${classes.folder}"), unreadable.getMessage());
	}

	/**
	 * A project whose descriptor lies in the given folder, with the given class
	 * folder as Maven reports it after profiles.
	 *
	 * @param folder the project folder
	 * @param output the class folder, relative to it
	 * @return the project
	 */
	private static MavenProject onDisk(Path folder, String output) {
		MavenProject project = project();
		project.setFile(folder.resolve("pom.xml").toFile());
		project.getBuild().setOutputDirectory(folder.resolve(output).toString());
		return project;
	}

	/**
	 * A folder as the plugin sees it from the fixture's project folder.
	 *
	 * @param folder the folder as written
	 * @return the folder, absolute and normal
	 */
	private static Path inProject(String folder) {
		return Path.of("/work/fixture").toAbsolutePath().resolve(folder).normalize();
	}

	/**
	 * An Ares agent in the argLine property is refused like one in Surefire's
	 * argLine.
	 */
	@Test
	void refusesManualAgentInArgLineProperty() {
		MavenProject project = project();
		project.getProperties().setProperty(ProjectWiring.ARG_LINE, "-javaagent:target/ares/ares-agent.jar");
		BothLanguages.assertRefused(AresRefusal.class, () -> ProjectWiring.refuseConflicts(project, "2.2.2"),
				BothLanguages.PLUGIN, "ares.maven.argline.agent", "-javaagent:target/ares/ares-agent.jar");
	}

	/**
	 * The weaver is added with Ares as aspect library. It weaves the finished
	 * classes and compiles no source, and javac compiles the student code even if
	 * the project still switches it off.
	 */
	@Test
	void addsTheWeaver() {
		MavenProject project = project();
		project.getProperties().setProperty("maven.compiler.release", "21");
		project.getProperties().setProperty("maven.main.skip", "true");
		ProjectWiring.addDependencies(project, VERSIONS, true);
		ProjectWiring.addWeaver(project, VERSIONS);
		Xpp3Dom configuration = weaving(project, "ares-weave-main-classes");
		assertEquals("21", configuration.getChild("complianceLevel").getValue());
		assertEquals(ProjectWiring.ARES_ARTIFACT,
				configuration.getChild("aspectLibraries").getChild("aspectLibrary").getChild("artifactId").getValue());
		assertEquals(0, configuration.getChild("sources").getChildCount());
		assertEquals(project.getBuild().getOutputDirectory(),
				configuration.getChild("weaveDirectories").getChild("weaveDirectory").getValue());
		assertEquals("false", project.getProperties().getProperty("maven.main.skip"));
		assertEquals("provided", project.getDependencies().get(0).getScope());
		assertEquals(2, project.getDependencies().size());
	}

	/**
	 * The marker weaves the compiled test classes with the aspect of its own JAR
	 * only. It compiles no source, takes no aspect from the student code and leaves
	 * the student code to javac.
	 */
	@Test
	void addsTheTestMarker() {
		MavenProject project = project();
		ProjectWiring.addTestMarker(project, VERSIONS);
		Xpp3Dom configuration = weaving(project, "ares-mark-test-classes");
		Xpp3Dom[] libraries = configuration.getChild("aspectLibraries").getChildren();
		assertEquals(1, libraries.length);
		assertEquals(ProjectWiring.INJECTION, libraries[0].getChild("classifier").getValue());
		assertEquals(0, configuration.getChild("testSources").getChildCount());
		assertEquals("false", configuration.getChild("weaveWithAspectsInMainSourceFolder").getValue());
		assertEquals(1, configuration.getChild("weaveDirectories").getChildCount());
		assertNull(project.getProperties().getProperty("maven.main.skip"));
		assertEquals("test", project.getDependencies().get(0).getScope());
		assertEquals(ProjectWiring.INJECTION, project.getDependencies().get(0).getClassifier());
	}

	/**
	 * The settings of one weaving step. The AspectJ plugin itself must have none,
	 * since Maven hands those to no step added this late.
	 *
	 * @param project the project
	 * @param id      the identifier of the step
	 * @return its settings
	 */
	private static Xpp3Dom weaving(MavenProject project, String id) {
		Plugin weaver = project.getBuild().getPluginsAsMap().get("dev.aspectj:aspectj-maven-plugin");
		assertNull(weaver.getConfiguration());
		return (Xpp3Dom) weaver.getExecutionsAsMap().get(id).getConfiguration();
	}

	/**
	 * With Ares on, the reserved-package check runs once the resources are copied,
	 * before the compiler could run a processor they name, and again after the
	 * tests are compiled.
	 */
	@Test
	void checksTheReservedFilesBeforeAndAfterCompiling() {
		MavenProject project = project();
		ProjectWiring.bindGoals(project, true);
		Plugin plugin = project.getBuild().getPluginsAsMap().get(ProjectWiring.PLUGIN_KEY);
		assertEquals(List.of("process-resources", "process-test-classes"),
				plugin.getExecutions().stream().filter(e -> e.getGoals().contains("verify-reserved-packages"))
						.map(PluginExecution::getPhase).toList());
	}

	/** With Ares off, only the readiness goal is bound. */
	@Test
	void bindsOnlyReadinessWhenOff() {
		MavenProject project = project();
		ProjectWiring.bindGoals(project, false);
		Plugin plugin = project.getBuild().getPluginsAsMap().get(ProjectWiring.PLUGIN_KEY);
		assertEquals(List.of("readiness"),
				plugin.getExecutions().stream().flatMap(e -> e.getGoals().stream()).toList());
	}

	/**
	 * Builds a plugin.
	 *
	 * @param group    its group
	 * @param artifact its artefact name
	 * @param version  its version
	 * @return the plugin
	 */
	private static Plugin plugin(String group, String artifact, String version) {
		Plugin plugin = new Plugin();
		plugin.setGroupId(group);
		plugin.setArtifactId(artifact);
		plugin.setVersion(version);
		return plugin;
	}
}
