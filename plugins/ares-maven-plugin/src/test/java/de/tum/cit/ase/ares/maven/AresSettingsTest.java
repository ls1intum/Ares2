package de.tum.cit.ase.ares.maven;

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
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings;

/**
 * Tests how the plugin reads the four settings from pom.xml and what it
 * refuses.
 */
class AresSettingsTest {

	/** The project folder. */
	@TempDir
	Path project;

	/**
	 * The folders of a project with Maven's standard layout.
	 *
	 * @return the folders
	 */
	private AresSettings.PolicyFolders standardFolders() {
		return new AresSettings.PolicyFolders(project, List.of(Path.of("src/main/java"), Path.of("src/main/resources")),
				List.of(Path.of("src/test/java"), Path.of("src/test/resources")));
	}

	/**
	 * Reads settings with the standard layout.
	 *
	 * @param properties the properties of pom.xml
	 * @return the settings
	 * @throws AresRefusal if a setting is wrong
	 */
	private AresSettings read(Properties properties) throws AresRefusal {
		return AresSettings.read(properties, standardFolders());
	}

	/**
	 * Builds properties from alternating names and values.
	 *
	 * @param keysAndValues the names and values
	 * @return the properties
	 */
	private static Properties with(String... keysAndValues) {
		Properties properties = new Properties();
		for (int index = 0; index < keysAndValues.length; index += 2) {
			properties.setProperty(keysAndValues[index], keysAndValues[index + 1]);
		}
		return properties;
	}

	/**
	 * Checks a policy path is refused with the given message in both languages.
	 *
	 * @param value the policy path
	 * @param key   the message's name
	 */
	private void assertPolicyRefused(String value, String key) {
		BothLanguages.assertRefused(AresRefusal.class, () -> read(with(STANDARD_POLICY, value)), BothLanguages.PLUGIN,
				key, STANDARD_POLICY, value);
	}

	/** Every setting takes its default when pom.xml writes none. */
	@Test
	void defaultsWhenNoPropertyIsSet() throws AresRefusal {
		assertEquals(new AresSettings(true, "", true, true), read(new Properties()));
	}

	/** Each switch reads true and false, ignoring case and surrounding spaces. */
	@Test
	void eachSwitchReadsTrueAndFalse() throws AresRefusal {
		assertEquals(new AresSettings(false, "", false, true),
				read(with(ENABLED, "FALSE", AGENT_ENABLED, "false", WEAVER_ENABLED, " true ")));
		assertEquals(new AresSettings(true, "", true, false), read(with(WEAVER_ENABLED, "False")));
	}

	/**
	 * A value that is neither true nor false stops the build with the shared
	 * message.
	 */
	@Test
	void malformedSwitchIsRefusedInBothLanguages() {
		BothLanguages.assertRefused(AresRefusal.class, () -> read(with(ENABLED, "flase")), BothLanguages.ARES,
				"security.autoinjection.setting.invalid", ENABLED, "flase");
	}

	/** The settings carry exactly the names the Ares runtime reads. */
	@Test
	void keysAreTheSharedRuntimeConstants() {
		assertEquals(
				List.of(AresAutoInjectionSettings.ENABLED, AresAutoInjectionSettings.STANDARD_POLICY,
						AresAutoInjectionSettings.AGENT_ENABLED, AresAutoInjectionSettings.WEAVER_ENABLED),
				AresSettings.KEYS);
	}

	/** A property that looks like a setting but is none stops the build. */
	@Test
	void refusesUnknownAresKey() {
		for (String key : List.of("ares.workflow", "ares.is-enable-for-this-exercise", "Ares.Version")) {
			BothLanguages.assertRefused(AresRefusal.class, () -> read(with(key, "true")), BothLanguages.PLUGIN,
					"ares.maven.setting.unknown", key, String.join(", ", AresSettings.KEYS));
		}
	}

	/**
	 * The Ares version property, which Maven projects keep, is no setting and is
	 * accepted.
	 */
	@Test
	void acceptsAresVersionProperty() {
		assertDoesNotThrow(() -> read(with(AresSettings.VERSION_PROPERTY, "2.2.2")));
	}

	/** Ares on with nothing to watch the student code stops the build. */
	@Test
	void refusesAresOnWithBothBackendsOff() {
		BothLanguages.assertRefused(AresRefusal.class,
				() -> read(with(AGENT_ENABLED, "false", WEAVER_ENABLED, "false")), BothLanguages.PLUGIN,
				"ares.maven.backends.off", ENABLED, AGENT_ENABLED, WEAVER_ENABLED);
	}

	/** Switching the agent off alone is allowed. */
	@Test
	void buildsWithOnlyAgentOff() throws AresRefusal {
		assertFalse(read(with(AGENT_ENABLED, "false")).agentEnabled());
	}

	/** Switching the weaver off alone is allowed. */
	@Test
	void buildsWithOnlyWeaverOff() throws AresRefusal {
		assertFalse(read(with(WEAVER_ENABLED, "false")).weaverEnabled());
	}

	/** With Ares off, both watchers may be off too. */
	@Test
	void bothBackendsOffWithAresOffIsAccepted() throws AresRefusal {
		assertFalse(read(with(ENABLED, "false", AGENT_ENABLED, "false", WEAVER_ENABLED, "false")).enabled());
	}

	/** An absolute policy path is refused. */
	@Test
	void refusesAbsolutePolicyPath() {
		assertPolicyRefused(project.resolve("SecurityPolicy.yaml").toString(), "ares.maven.policy.absolute");
	}

	/** A policy path leaving the project folder is refused. */
	@Test
	void refusesPolicyPathLeavingProject() {
		assertPolicyRefused("../policy.yaml", "ares.maven.policy.outside");
	}

	/** A policy in the student's source folder is refused. */
	@Test
	void refusesPolicyPathInMainSources() {
		assertPolicyRefused("src/main/java/SecurityPolicy.yaml", "ares.maven.policy.main");
	}

	/** A policy in the student's resources is refused. */
	@Test
	void refusesPolicyPathInMainResources() {
		assertPolicyRefused("src/main/resources/SecurityPolicy.yaml", "ares.maven.policy.main");
	}

	/**
	 * A policy elsewhere in the student's checkout, as Artemis lays it out, is
	 * refused.
	 */
	@Test
	void refusesPolicyInStudentCheckoutOutsideSources() {
		AresSettings.PolicyFolders artemis = new AresSettings.PolicyFolders(project, List.of(Path.of("assignment/src")),
				List.of(Path.of("test")));
		BothLanguages.assertRefused(AresRefusal.class,
				() -> AresSettings.read(with(STANDARD_POLICY, "assignment/SecurityPolicy.yaml"), artemis),
				BothLanguages.PLUGIN, "ares.maven.policy.elsewhere", STANDARD_POLICY, "assignment/SecurityPolicy.yaml");
	}

	/** A policy in the test resources is accepted. */
	@Test
	void acceptsPolicyInTestResources() {
		assertDoesNotThrow(() -> read(with(STANDARD_POLICY, "src/test/resources/SecurityPolicy.yaml")));
	}

	/** A policy directly in the project folder is accepted. */
	@Test
	void acceptsPolicyAtProjectRoot() {
		assertDoesNotThrow(() -> read(with(STANDARD_POLICY, "SecurityPolicy.yaml")));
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
		assertPolicyRefused("src/test/resources/SecurityPolicy.yaml", "ares.maven.policy.main");
		Path foreign = Files.writeString(outside.resolve("Foreign.yaml"), "");
		link(project.resolve("SecurityPolicy.yaml"), foreign);
		assertPolicyRefused("SecurityPolicy.yaml", "ares.maven.policy.outside");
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
		assertPolicyRefused("src/test/resources/SecurityPolicy.yaml", "ares.maven.policy.main");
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
			assertPolicyRefused(policy, "ares.maven.policy.main");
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

	/** With Ares off, the policy path is not checked, since nothing reads it. */
	@Test
	void policyPathIsNotCheckedWithAresOff() {
		assertDoesNotThrow(() -> read(with(ENABLED, "false", STANDARD_POLICY, "../policy.yaml")));
	}
}
