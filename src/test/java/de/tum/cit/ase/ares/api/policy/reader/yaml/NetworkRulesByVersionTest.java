package de.tum.cit.ase.ares.api.policy.reader.yaml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.networkSystem.java.JavaNetworkSystemExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;

/**
 * Checks how the network rules of both policy versions are read. A version 1
 * file keeps its three flags, a version 2 file names computers to connect to
 * and ports to wait on, and one can build on the other. The addresses written
 * here are the input under test.
 */
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
class NetworkRulesByVersionTest {

	/** A version 1 list with one entry. */
	private static final String FLAGS = """
			    regardingNetworkConnections:
			      - onTheHost: one.example.org
			        onThePort: 443
			        openConnections: true
			        sendData: false
			        receiveData: true
			""";

	/** A version 2 list with one computer to connect to. */
	private static final String CONNECTION = """
			    regardingNetworkConnections:
			      - onTheHost: two.example.org
			        onThePort: 0
			""";

	/** The folder of the policy files. */
	@TempDir
	Path folder;

	/**
	 * Writes a policy file.
	 *
	 * @param name     the file name.
	 * @param version  the declared version.
	 * @param topLevel extra top-level lines, such as a parent.
	 * @param network  the network lists.
	 * @return the file.
	 * @throws IOException if it cannot be written.
	 */
	private Path policy(String name, int version, String topLevel, String network) throws IOException {
		return Files.writeString(folder.resolve(name),
				"thisPolicyFileCompliesToThePolicyVersion: " + version + "\n" + topLevel + """
						regardingTheSupervisedCode:
						  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
						  theFollowingClassesAreTestClasses: []
						  theFollowingResourceAccessesArePermitted:
						    regardingFileSystemInteractions: []
						    regardingCommandExecutions: []
						    regardingThreadCreations: []
						    regardingPackageImports: []
						    regardingTimeouts: []
						""" + network);
	}

	/**
	 * Reads what a policy file permits, with its parents.
	 *
	 * @param file the file.
	 * @return the permissions.
	 */
	private static ResourceAccesses read(Path file) {
		SecurityPolicy policy = SecurityPolicyReader.selectSecurityPolicyReader(file)
				.readComposedSecurityPolicyFrom(file, List.of()).securityPolicy();
		return policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();
	}

	/**
	 * Expects a policy file to be refused with a text.
	 *
	 * @param network the network lists of a version 2 file.
	 * @param text    a part of the message.
	 * @throws IOException if the file cannot be written.
	 */
	private void assertRefused(String network, String text) throws IOException {
		Path file = policy("refused.yaml", 2, "", network);
		assertThatThrownBy(() -> read(file)).isInstanceOf(SecurityException.class).hasStackTraceContaining(text);
	}

	/** A version 1 file is read as before, with its flags apart. */
	@Test
	void aVersionOneFileKeepsItsThreeFlags() throws IOException {
		ResourceAccesses accesses = read(policy("one.yaml", 1, "", FLAGS));
		assertThat(accesses.regardingNetworkConnections())
				.containsExactly(new NetworkPermission("one.example.org", 443, true, false, true));
		assertThat(accesses.regardingNetworkConnectionTargets()).isEmpty();
		assertThat(accesses.regardingNetworkListeners()).isEmpty();
	}

	/** A version 2 file names computers and ports. */
	@Test
	void aVersionTwoFileNamesComputersAndPorts() throws IOException {
		ResourceAccesses accesses = read(policy("two.yaml", 2, "", CONNECTION + """
				    regardingNetworkListeners:
				      - listenOnThePort: 0
				      - listenOnThePort: 8080
				        exposeOnThePort: 18080
				        acceptConnectionsFrom: [192.0.2.0/24, "2001:db8::1"]
				"""));
		assertThat(accesses.regardingNetworkConnections()).isEmpty();
		assertThat(accesses.regardingNetworkConnectionTargets())
				.containsExactly(new NetworkConnectionPermission("two.example.org", 0));
		assertThat(accesses.regardingNetworkListeners()).containsExactly(new NetworkListenerPermission(0),
				new NetworkListenerPermission(8080, 18080, List.of("192.0.2.0/24", "2001:db8::1")));
	}

	/** A version 2 file may leave out the ports to wait on. */
	@Test
	void theListOfPortsMayBeLeftOut() throws IOException {
		assertThat(read(policy("two.yaml", 2, "", CONNECTION)).regardingNetworkListeners()).isEmpty();
	}

	/** A version 2 file can build on a version 1 file, and both rules stay. */
	@Test
	void aVersionTwoFileCanExtendAVersionOneFile() throws IOException {
		policy("parent.yaml", 1, "", FLAGS);
		ResourceAccesses accesses = read(policy("two.yaml", 2, "extendsThePolicyFile: \"parent.yaml\"\n", CONNECTION));
		assertThat(accesses.everyNetworkPermission())
				.isEqualTo(List.of(new NetworkPermission("one.example.org", 443, true, false, true),
						new NetworkConnectionPermission("two.example.org", 0)));
	}

	/** Two files that expose one port for different ports contradict each other. */
	@Test
	void contradictingListenersOfTwoFilesAreRefused() throws IOException {
		String listener = """
				    regardingNetworkConnections: []
				    regardingNetworkListeners:
				      - listenOnThePort: %d
				        exposeOnThePort: 18080
				        acceptConnectionsFrom: [192.0.2.7]
				""";
		policy("parent.yaml", 2, "", listener.formatted(80));
		Path file = policy("two.yaml", 2, "extendsThePolicyFile: \"parent.yaml\"\n", listener.formatted(81));
		assertThatThrownBy(() -> read(file)).isInstanceOf(SecurityException.class)
				.hasMessageContaining(Messages.localized("policy.permission.network.listener.exposed.twice", 18080));
	}

	/** A flag of version 1 in a version 2 file says what to write instead. */
	@ParameterizedTest
	@ValueSource(strings = { "openConnections", "sendData", "receiveData" })
	void aFlagInAVersionTwoFileIsRefused(String flag) throws IOException {
		assertRefused(CONNECTION + "        " + flag + ": true\n", Messages.localized("policy.schema.network.flag",
				"regardingNetworkConnections[0]", flag, "2", "regardingNetworkListeners"));
	}

	/** The new list in a version 1 file names the version it needs. */
	@Test
	void theNewListInAVersionOneFileIsRefused() throws IOException {
		Path file = policy("one.yaml", 1, "", FLAGS + "    regardingNetworkListeners: []\n");
		assertThatThrownBy(() -> read(file)).isInstanceOf(SecurityException.class).hasStackTraceContaining(
				Messages.localized("policy.schema.listeners.version", "regardingNetworkListeners", "2"));
	}

	/** A wrong value of a port to wait on is refused, naming its field. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{listenOnThePort: 65536}|listenOnThePort is 65536",
			"{listenOnThePort: -1}|listenOnThePort is -1", "{listenOnThePort: \"80\"}|listenOnThePort is",
			"{exposeOnThePort: 1024}|listenOnThePort",
			"{listenOnThePort: 80, exposeOnThePort: 1023, acceptConnectionsFrom: [192.0.2.1]}|exposeOnThePort is 1023",
			"{listenOnThePort: 80, exposeOnThePort: 1024, acceptConnectionsFrom: [example.org]}|acceptConnectionsFrom[0] is",
			"{listenOnThePort: 80, exposeOnThePort: 1024, acceptConnectionsFrom: [192.0.2.0/33]}|acceptConnectionsFrom[0] is",
			"{listenOnThePort: 80, exposeOnThePort: 1024, acceptConnectionsFrom: 192.0.2.1}|acceptConnectionsFrom",
			"{listenOnThePort: 80, exposeOnThePort: 1024}|belong together",
			"{listenOnThePort: 80, acceptConnectionsFrom: [192.0.2.1]}|belong together",
			"{listenOnThePort: 0, exposeOnThePort: 1024, acceptConnectionsFrom: [192.0.2.1]}|needs a fixed port",
			"{listenOnThePort: 8080, exposeOnThePort: 8080, acceptConnectionsFrom: [192.0.2.1]}|names the same port" })
	void aWrongListenerIsRefused(String entry, String text) throws IOException {
		assertRefused("    regardingNetworkConnections: []\n    regardingNetworkListeners:\n      - " + entry + "\n",
				text);
	}

	/** A policy built in code with a new rule cannot declare version 1. */
	@Test
	void aPolicyInCodeNeedsVersionTwoForTheNewRules() {
		ResourceAccesses accesses = ResourceAccesses.builder()
				.regardingNetworkListeners(List.of(new NetworkListenerPermission(80))).build();
		SecurityPolicy policy = SecurityPolicy.builder()
				.regardingTheSupervisedCode(de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode.builder()
						.theFollowingProgrammingLanguageConfigurationIsUsed(
								de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ)
						.theFollowingResourceAccessesArePermitted(accesses).build())
				.build();
		assertThatIllegalArgumentException()
				.isThrownBy(() -> new SecurityPolicy(1, policy.regardingTheSupervisedCode()))
				.withMessage(Messages.localized("policy.version.network.listeners", 1, 2));
	}

	/** Every source stands beside the port it may reach. */
	@Test
	void theSettingsKeepEachSourceBesideItsPort() {
		Map<String, Object> settings = JavaNetworkSystemExtractor.settingsOf(
				List.of(new NetworkConnectionPermission("two.example.org", 443)),
				List.of(new NetworkListenerPermission(0),
						new NetworkListenerPermission(80, 1080, List.of("192.0.2.1", "192.0.2.2")),
						new NetworkListenerPermission(81, 1081, List.of("192.0.2.3"))));
		assertThat(settings).containsOnlyKeys("hostsAllowedToBeReached", "portsAllowedToBeReached",
				"portsAllowedToBeListenedOn", "sourcesAllowedToBeServed", "portsAllowedToBeServedOn");
		assertThat((String[]) settings.get("hostsAllowedToBeReached")).containsExactly("two.example.org");
		assertThat((int[]) settings.get("portsAllowedToBeReached")).containsExactly(443);
		assertThat((int[]) settings.get("portsAllowedToBeListenedOn")).containsExactly(0, 80, 81);
		assertThat((String[]) settings.get("sourcesAllowedToBeServed")).containsExactly("192.0.2.1", "192.0.2.2",
				"192.0.2.3");
		assertThat((int[]) settings.get("portsAllowedToBeServedOn")).containsExactly(80, 80, 81);
	}
}
