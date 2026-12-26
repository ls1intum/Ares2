package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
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
		assertTrue(parameters.contains(ProjectWiring.AUTODETECTION + "=true\n"), parameters);
		assertTrue(parameters.contains(AresAutoInjectionSettings.STANDARD_POLICY + "=SecurityPolicy.yaml\n"));
		assertTrue(parameters.contains(AresAutoInjectionSettings.TEST_CLASSES_DIRS + "="));
		assertEquals("", project.getProperties().getProperty(ProjectWiring.ARG_LINE));
	}

	/** With Ares off, autodetection stays off and no argument is added. */
	@Test
	void switchedOffAddsNoAutodetectionAndNoArguments() throws AresRefusal {
		MavenProject project = project();
		AresSettings settings = new AresSettings(false, "", true, true);
		ProjectWiring.configureSurefire(project, ProjectWiring.parameters(project, settings), null);
		String parameters = testParameters(project);
		assertFalse(parameters.contains(ProjectWiring.AUTODETECTION), parameters);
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
	 * The weaver is added with Ares as aspect library, and javac stops compiling
	 * the student code.
	 */
	@Test
	void addsTheWeaver() {
		MavenProject project = project();
		project.getProperties().setProperty("maven.compiler.release", "21");
		ProjectWiring.addDependencies(project, VERSIONS, true);
		ProjectWiring.addWeaver(project, VERSIONS);
		Plugin weaver = project.getBuild().getPluginsAsMap().get("dev.aspectj:aspectj-maven-plugin");
		Xpp3Dom configuration = (Xpp3Dom) weaver.getConfiguration();
		assertEquals("21", configuration.getChild("complianceLevel").getValue());
		assertEquals(ProjectWiring.ARES_ARTIFACT,
				configuration.getChild("aspectLibraries").getChild("aspectLibrary").getChild("artifactId").getValue());
		assertEquals("true", project.getProperties().getProperty("maven.main.skip"));
		assertEquals("provided", project.getDependencies().get(0).getScope());
		assertEquals(2, project.getDependencies().size());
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
