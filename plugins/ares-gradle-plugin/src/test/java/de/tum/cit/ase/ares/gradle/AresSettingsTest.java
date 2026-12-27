package de.tum.cit.ase.ares.gradle;

import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.AGENT_ENABLED;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.ENABLED;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.STANDARD_POLICY;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.WEAVER_ENABLED;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/**
 * Checks how the four settings are read, and every refusal of an unusable one.
 */
class AresSettingsTest {

	/** The project folder the settings are read for, new for every test. */
	@TempDir
	Path project;

	/**
	 * The folders of a project with Gradle's standard source sets.
	 *
	 * @return the folders
	 */
	private AresSettings.PolicyFolders standardFolders() {
		return new AresSettings.PolicyFolders(project,
				List.of(project.resolve("src/main/java"), project.resolve("src/main/resources")),
				List.of(project.resolve("src/test/java"), project.resolve("src/test/resources")));
	}

	/**
	 * The folders of a project laid out as an Artemis exercise.
	 *
	 * @return the folders
	 */
	private AresSettings.PolicyFolders artemisFolders() {
		Project gradleProject = ProjectBuilder.builder().withProjectDir(project.toFile()).build();
		gradleProject.getPluginManager().apply("java");
		SourceSetContainer sourceSets = gradleProject.getExtensions().getByType(SourceSetContainer.class);
		sourceSets.getByName("main").getJava().setSrcDirs(List.of("assignment/src"));
		sourceSets.getByName("main").getResources().setSrcDirs(List.of());
		sourceSets.getByName("test").getJava().setSrcDirs(List.of("test"));
		return new AresSettings.PolicyFolders(project,
				sourceSets.getByName("main").getAllSource().getSrcDirs().stream().map(java.io.File::toPath).toList(),
				sourceSets.getByName("test").getAllSource().getSrcDirs().stream().map(java.io.File::toPath).toList());
	}

	/**
	 * Reads the settings from the given build properties, with the standard
	 * folders.
	 *
	 * @param properties the build properties
	 * @return the settings
	 */
	private AresSettings read(Map<String, ?> properties) {
		return AresSettings.read(properties, standardFolders());
	}

	/**
	 * A map of the given keys and values, in order.
	 *
	 * @param keysAndValues keys and values, one after the other
	 * @return the map
	 */
	private static Map<String, Object> with(Object... keysAndValues) {
		Map<String, Object> properties = new HashMap<>();
		for (int index = 0; index < keysAndValues.length; index += 2) {
			properties.put((String) keysAndValues[index], keysAndValues[index + 1]);
		}
		return properties;
	}

	/**
	 * Asserts that the given policy path is refused, in English and German.
	 *
	 * @param value the policy path
	 * @param key   the message key of the refusal
	 */
	private void assertPolicyRefused(String value, String key) {
		BothLanguages.assertRefused(InvalidUserDataException.class, () -> read(with(STANDARD_POLICY, value)),
				BothLanguages.PLUGIN, key, STANDARD_POLICY, value);
	}

	/** Without any setting line, every setting takes its default. */
	@Test
	void defaultsWhenNoLineIsSet() {
		assertEquals(new AresSettings(true, "", true, true), read(Map.of()));
	}

	/**
	 * A switch accepts the strings {@code true} and {@code false} and Groovy
	 * booleans.
	 */
	@Test
	void switchesAcceptStringsAndGroovyBooleans() {
		assertEquals(new AresSettings(false, "", false, true),
				read(with(ENABLED, "FALSE", AGENT_ENABLED, Boolean.FALSE, WEAVER_ENABLED, " true ")));
		assertEquals(new AresSettings(true, "", true, false), read(with(WEAVER_ENABLED, false)));
	}

	/**
	 * A switch that is neither true nor false is refused, in English and German.
	 */
	@Test
	void malformedSwitchIsRefusedInBothLanguages() {
		BothLanguages.assertRefused(InvalidUserDataException.class, () -> read(with(ENABLED, "flase")),
				BothLanguages.ARES, "security.autoinjection.setting.invalid", ENABLED, "flase");
	}

	/** The four keys are the shared runtime's constants. */
	@Test
	void keysAreTheSharedRuntimeConstants() {
		assertEquals(
				List.of(AresAutoInjectionSettings.ENABLED, AresAutoInjectionSettings.STANDARD_POLICY,
						AresAutoInjectionSettings.AGENT_ENABLED, AresAutoInjectionSettings.WEAVER_ENABLED),
				AresSettings.KEYS);
	}

	/** An unknown key starting with {@code ares.} is refused. */
	@Test
	void refusesUnknownAresKey() {
		for (String key : List.of("ares.workflow", "ares.is-enable-for-this-exercise")) {
			BothLanguages.assertRefused(InvalidUserDataException.class, () -> read(with(key, "true")),
					BothLanguages.PLUGIN, "ares.gradle.setting.unknown", key, String.join(", ", AresSettings.KEYS));
		}
	}

	/** Ares switched on with the agent and the weaver both off is refused. */
	@Test
	void refusesAresOnWithBothBackendsOff() {
		BothLanguages.assertRefused(InvalidUserDataException.class,
				() -> read(with(AGENT_ENABLED, "false", WEAVER_ENABLED, "false")), BothLanguages.PLUGIN,
				"ares.gradle.backends.off", ENABLED, AGENT_ENABLED, WEAVER_ENABLED);
	}

	/** Switching off only the agent is accepted. */
	@Test
	void buildsWithOnlyAgentOff() {
		assertFalse(read(with(AGENT_ENABLED, "false")).agentEnabled());
	}

	/** Switching off only the weaver is accepted. */
	@Test
	void buildsWithOnlyWeaverOff() {
		assertFalse(read(with(WEAVER_ENABLED, "false")).weaverEnabled());
	}

	/** With Ares off, both backends off is accepted. */
	@Test
	void bothBackendsOffWithAresOffConfigures() {
		assertFalse(read(with(ENABLED, "false", AGENT_ENABLED, "false", WEAVER_ENABLED, "false")).enabled());
	}

	/** An absolute policy path is refused. */
	@Test
	void refusesAbsolutePolicyPath() {
		assertPolicyRefused(project.resolve("SecurityPolicy.yaml").toString(), "ares.gradle.policy.absolute");
	}

	/** A policy path that leaves the project folder is refused. */
	@Test
	void refusesPolicyPathLeavingProject() {
		assertPolicyRefused("../policy.yaml", "ares.gradle.policy.outside");
	}

	/** A policy among the student's main sources is refused. */
	@Test
	void refusesPolicyPathInMainSources() {
		assertPolicyRefused("src/main/java/SecurityPolicy.yaml", "ares.gradle.policy.main");
	}

	/** A policy among the student's main resources is refused. */
	@Test
	void refusesPolicyPathInMainResources() {
		assertPolicyRefused("src/main/resources/SecurityPolicy.yaml", "ares.gradle.policy.main");
	}

	/** A policy in the student's checkout outside the source folders is refused. */
	@Test
	void refusesPolicyInStudentCheckoutOutsideSources() {
		AresSettings.PolicyFolders folders = artemisFolders();
		BothLanguages.assertRefused(InvalidUserDataException.class,
				() -> AresSettings.read(with(STANDARD_POLICY, "assignment/SecurityPolicy.yaml"), folders),
				BothLanguages.PLUGIN, "ares.gradle.policy.elsewhere", STANDARD_POLICY,
				"assignment/SecurityPolicy.yaml");
	}

	/** A policy among the test resources is accepted. */
	@Test
	void acceptsPolicyInTestResources() {
		assertEquals("src/test/resources/SecurityPolicy.yaml",
				read(with(STANDARD_POLICY, "src/test/resources/SecurityPolicy.yaml")).standardPolicy());
	}

	/** A policy directly in the project folder is accepted. */
	@Test
	void acceptsPolicyAtProjectRoot() {
		assertDoesNotThrow(() -> AresSettings.read(with(STANDARD_POLICY, "SecurityPolicy.yaml"), artemisFolders()));
		assertDoesNotThrow(
				() -> AresSettings.read(with(STANDARD_POLICY, "test/SecurityPolicy.yaml"), artemisFolders()));
	}

	/**
	 * A policy at an allowed place that is a symbolic link into the student code,
	 * or out of the project, is refused where the link leads, since Ares reads it
	 * there.
	 *
	 * @param outside a folder outside the project
	 * @throws Exception if the files or links cannot be made
	 */
	@Test
	void refusesPolicyLinkedIntoStudentCodeOrOutOfTheProject(@TempDir Path outside) throws Exception {
		Path studentPolicy = Files.createDirectories(project.resolve("src/main/resources")).resolve("Student.yaml");
		Files.writeString(studentPolicy, "");
		Files.createDirectories(project.resolve("src/test/resources"));
		link(project.resolve("src/test/resources/SecurityPolicy.yaml"), studentPolicy);
		assertPolicyRefused("src/test/resources/SecurityPolicy.yaml", "ares.gradle.policy.main");
		Path foreign = Files.writeString(outside.resolve("Foreign.yaml"), "");
		link(project.resolve("SecurityPolicy.yaml"), foreign);
		assertPolicyRefused("SecurityPolicy.yaml", "ares.gradle.policy.outside");
	}

	/**
	 * A test folder that is a symbolic link into the student code does not make a
	 * policy in it safe, while a real policy at the project root is still accepted.
	 *
	 * @throws Exception if the files or links cannot be made
	 */
	@Test
	void refusesPolicyInATestFolderLinkedIntoStudentCode() throws Exception {
		Path studentFolder = Files.createDirectories(project.resolve("src/main/resources/tests"));
		Files.writeString(studentFolder.resolve("SecurityPolicy.yaml"), "");
		Files.createDirectories(project.resolve("src/test"));
		link(project.resolve("src/test/resources"), studentFolder);
		assertPolicyRefused("src/test/resources/SecurityPolicy.yaml", "ares.gradle.policy.main");
		Files.writeString(project.resolve("SecurityPolicy.yaml"), "");
		assertDoesNotThrow(() -> read(with(STANDARD_POLICY, "SecurityPolicy.yaml")));
	}

	/**
	 * A policy path that steps out of a link with {@code ..} is checked where the
	 * file system leads, as Ares reads it there: into the student code it is
	 * refused, while a platform that steps back by name reads the test folder's
	 * file.
	 *
	 * @throws Exception if the files or links cannot be made
	 */
	@Test
	void checksAPathSteppingOutOfALinkWhereTheFileSystemLeads() throws Exception {
		Path studentFolder = Files.createDirectories(project.resolve("src/main/resources/deep/inner"));
		Files.writeString(project.resolve("src/main/resources/deep/SecurityPolicy.yaml"), "student");
		Path testFolder = Files.createDirectories(project.resolve("src/test/resources"));
		Files.writeString(testFolder.resolve("SecurityPolicy.yaml"), "instructor");
		link(testFolder.resolve("link"), studentFolder);
		String policy = "src/test/resources/link/../SecurityPolicy.yaml";
		if ("student".equals(Files.readString(project.resolve(policy)))) {
			assertPolicyRefused(policy, "ares.gradle.policy.main");
		} else {
			assertDoesNotThrow(() -> read(with(STANDARD_POLICY, policy)));
		}
	}

	/**
	 * Makes a symbolic link, skipping the test where the file system cannot.
	 *
	 * @param link   the link to make
	 * @param target where it leads
	 * @throws Exception if it cannot be made for another reason
	 */
	private static void link(Path link, Path target) throws Exception {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | FileSystemException unsupported) {
			assumeTrue(false, "symbolic links are not available: " + unsupported.getMessage());
		}
	}

	/** While Ares is off, the policy path is not checked. */
	@Test
	void policyPathIsNotCheckedWhileAresIsOff() {
		assertDoesNotThrow(() -> read(with(ENABLED, "false", STANDARD_POLICY, "../policy.yaml")));
	}
}
