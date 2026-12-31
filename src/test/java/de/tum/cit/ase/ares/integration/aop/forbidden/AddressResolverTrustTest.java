package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.testutilities.StudentResolverFixture;

/**
 * Checks, each in a fresh JVM since the JVM chooses its resolver for host names
 * only once, that a rule allowing a host by name matches only while the JDK's
 * own resolver answers, in all four Maven modes. Nothing listens on the ports:
 * a failed connection that is not an Ares refusal shows Ares let it through.
 * The addresses written here are the input under test.
 */
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
class AddressResolverTrustTest {

	/** Folder of the student code the static analysis inspects. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/networkSystem/resolver";

	/** The rule allowing localhost by name on the checked port. */
	private static final String NAME_RULE = rule("localhost", 47123);

	/** The rule allowing the loopback address on the checked port. */
	private static final String LITERAL_RULE = rule("127.0.0.1", 47123);

	/** The rule allowing any host on the second port. */
	private static final String WILDCARD_RULE = rule("*", 47124);

	/** The JVM option that lets Ares read the resolver without the agent. */
	private static final String OPEN_JAVA_NET = "java.base/java.net=ALL-UNNAMED";

	/** The start of the refusal for a resolver other than the JDK's. */
	private static final String UNTRUSTED = "resolved by a resolver other than the one of the JDK";

	/**
	 * With the JDK's resolver, a host-name rule admits localhost by name and by
	 * address and still refuses another address. A comment-only service file is
	 * ignored, a hostile thread or context loader is never called, and a student
	 * resolver exposed after arming changes nothing.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void theJdkResolverLetsHostNameRulesMatch(ProgrammingLanguageConfiguration mode, @TempDir Path folder)
			throws Exception {
		Path provider = StudentResolverFixture.compile(folder);
		Path commentOnly = Files.createDirectories(folder.resolve("comment-only"));
		Files.createDirectories(commentOnly.resolve(StudentResolverFixture.SERVICE_FILE).getParent());
		Files.writeString(commentOnly.resolve(StudentResolverFixture.SERVICE_FILE), "# no resolver registered here\n");
		Map<String, String> outcomes = runProbe(mode, "trusted", policy(folder, mode, NAME_RULE), provider, commentOnly,
				true);
		assertEquals("ALLOWED", outcomes.get("byName"), outcomes.toString());
		assertEquals("ALLOWED", outcomes.get("loopback"), outcomes.toString());
		assertTrue(outcomes.get("forbidden").startsWith("REFUSED"), outcomes.toString());
		assertEquals("ALLOWED", outcomes.get("hostileThread"), outcomes.toString());
		assertEquals("ALLOWED", outcomes.get("hostileLoader"), outcomes.toString());
		assertEquals("0", outcomes.get("HOSTILE_CALLS"), outcomes.toString());
		if (provider != null) {
			assertTrue(outcomes.get("SELECTED_AFTER_ARMING").contains("127.0.0.1"), outcomes.toString());
			assertEquals("ALLOWED", outcomes.get("byNameAfterExposure"), outcomes.toString());
			assertTrue(outcomes.get("forbiddenAfterExposure").startsWith("REFUSED"), outcomes.toString());
		}
	}

	/**
	 * A student resolver the JVM chose before Ares armed never lets a host-name
	 * rule admit an address, while address and wildcard rules still match, in
	 * either order. With instrumentation the agent chose the JDK's resolver first,
	 * so the student resolver never took effect.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void aStudentResolverChosenFirstNeverWidensARule(ProgrammingLanguageConfiguration mode, @TempDir Path folder)
			throws Exception {
		Path provider = StudentResolverFixture.compile(folder);
		Assumptions.assumeTrue(provider != null, "a resolver can only be supplied from Java 18 on");
		boolean aspectJ = mode.name().endsWith("ASPECTJ");
		for (String rules : List.of(NAME_RULE + LITERAL_RULE + WILDCARD_RULE,
				WILDCARD_RULE + LITERAL_RULE + NAME_RULE)) {
			Map<String, String> outcomes = runProbe(mode, "providerFirst", policy(folder, mode, rules), provider, null,
					true);
			assertTrue(outcomes.get("SELECTED").contains(aspectJ ? "10.255.255.1" : "127.0.0.1"), outcomes.toString());
			assertEquals("ALLOWED", outcomes.get("loopback"), outcomes.toString());
			assertEquals("ALLOWED", outcomes.get("wildcard"), outcomes.toString());
			assertTrue(outcomes.get("forbidden").startsWith("REFUSED"), outcomes.toString());
			if (aspectJ) {
				assertTrue(outcomes.get("forbidden").contains(UNTRUSTED), outcomes.toString());
				assertTrue(outcomes.get("byName").contains(UNTRUSTED), outcomes.toString());
			} else {
				assertEquals("ALLOWED", outcomes.get("byName"), outcomes.toString());
			}
		}
	}

	/**
	 * A student resolver chosen first does not widen a rule either when a version 2
	 * policy builds on a version 1 one: the name rule of one of them is skipped,
	 * and the address and wildcard rules of the other still match.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void aStudentResolverWidensNoRuleOfEitherVersion(ProgrammingLanguageConfiguration mode, @TempDir Path folder)
			throws Exception {
		Path provider = StudentResolverFixture.compile(folder);
		Assumptions.assumeTrue(provider != null, "a resolver can only be supplied from Java 18 on");
		boolean aspectJ = mode.name().endsWith("ASPECTJ");
		String others = LITERAL_RULE + WILDCARD_RULE;
		for (Path policy : List.of(layeredPolicy(folder, mode, NAME_RULE, others),
				layeredPolicy(folder, mode, others, NAME_RULE))) {
			Map<String, String> outcomes = runProbe(mode, "providerFirst", policy, provider, null, true);
			assertEquals("ALLOWED", outcomes.get("loopback"), outcomes.toString());
			assertEquals("ALLOWED", outcomes.get("wildcard"), outcomes.toString());
			assertTrue(outcomes.get("forbidden").startsWith("REFUSED"), outcomes.toString());
			assertEquals(aspectJ, outcomes.get("forbidden").contains(UNTRUSTED), outcomes.toString());
			assertEquals(aspectJ, outcomes.get("byName").contains(UNTRUSTED), outcomes.toString());
		}
	}

	/**
	 * A rule naming the loopback address admits the name localhost with the JDK's
	 * resolver. That it does not without a readable resolver is checked where the
	 * other rules are.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void aLoopbackRuleAdmitsLocalhostWithTheJdkResolver(ProgrammingLanguageConfiguration mode, @TempDir Path folder)
			throws Exception {
		Map<String, String> trusted = runProbe(mode, "trusted", policy(folder, mode, LITERAL_RULE), null, null, true);
		assertEquals("ALLOWED", trusted.get("byUnresolvedName"), trusted.toString());
		assertTrue(trusted.get("forbidden").startsWith("REFUSED"), trusted.toString());
	}

	/**
	 * Without {@code java.net} opened, AspectJ cannot read the resolver and refuses
	 * a host-name rule, naming the argument; the agent opens it itself. Before Java
	 * 18 the JDK's resolver is the only one, so nothing is refused.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void withoutJavaNetOpenedOnlyTheAgentReadsTheResolver(ProgrammingLanguageConfiguration mode, @TempDir Path folder)
			throws Exception {
		Map<String, String> outcomes = runProbe(mode, "unreadable", policy(folder, mode, NAME_RULE), null, null, false);
		Map<String, String> literal = runProbe(mode, "unreadable", policy(folder, mode, LITERAL_RULE), null, null,
				false);
		assertEquals("ALLOWED".equals(outcomes.get("byName")), "ALLOWED".equals(literal.get("byUnresolvedName")),
				literal.toString());
		if (mode.name().endsWith("ASPECTJ") && Runtime.version().feature() >= 18) {
			assertTrue(outcomes.get("byName").contains("--add-opens java.base/java.net=ALL-UNNAMED"),
					outcomes.toString());
		} else {
			assertEquals("ALLOWED", outcomes.get("byName"), outcomes.toString());
		}
	}

	/**
	 * While the JVM has not chosen a resolver, a host-name rule cannot match an
	 * address; once a name was resolved with the JDK's resolver, it does. The
	 * policy is armed on a subclass of {@code Thread}, where Ares does not choose
	 * the resolver itself; from Java 18 on the agent has always chosen it.
	 */
	@ParameterizedTest
	@EnumSource(value = ProgrammingLanguageConfiguration.class, names = { "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ",
			"JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", "JAVA_USING_MAVEN_WALA_AND_ASPECTJ",
			"JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION" })
	void beforeAResolverIsChosenAHostNameRuleMatchesNoAddress(ProgrammingLanguageConfiguration mode,
			@TempDir Path folder) throws Exception {
		Map<String, String> outcomes = runProbe(mode, "unselected", policy(folder, mode, NAME_RULE), null, null, true);
		if ("false".equals(outcomes.get("RESOLVER_SELECTED"))) {
			assertTrue(outcomes.get("loopback").contains("No host name has been resolved yet"), outcomes.toString());
		} else {
			assertEquals("ALLOWED", outcomes.get("loopback"), outcomes.toString());
		}
		if (!mode.name().endsWith("ASPECTJ") && Runtime.version().feature() >= 18) {
			assertEquals("true", outcomes.get("RESOLVER_SELECTED"), outcomes.toString());
		}
		assertEquals("ALLOWED", outcomes.get("byName"), outcomes.toString());
	}

	/**
	 * Writes a policy in the given mode for the student folder with the given
	 * network rules.
	 *
	 * @param folder the folder to write into
	 * @param mode   the mode
	 * @param rules  the network rules, as YAML list entries
	 * @return the policy file
	 * @throws IOException if it cannot be written
	 */
	private static Path policy(Path folder, ProgrammingLanguageConfiguration mode, String rules) throws IOException {
		String policy = """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: %s
				  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.resolver"
				  theMainClassInsideThisPackageIs: "ResolverConnectMain"
				  theFollowingClassesAreTestClasses:
				    - "de.tum.cit.ase.ares.integration.aop.forbidden.ResolverTrustProbe"
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: [ ]
				    regardingNetworkConnections:
				%s    regardingCommandExecutions: [ ]
				    regardingThreadCreations: [ ]
				    regardingPackageImports:
				      - importTheFollowingPackage: "java.net"
				    regardingTimeouts:
				      - timeout: 3000
				"""
				.formatted(mode.name(), rules);
		return Files.writeString(Files.createTempFile(folder, "policy", ".yaml"), policy);
	}

	/**
	 * Writes a version 2 policy that builds on a version 1 one.
	 *
	 * @param folder     the folder to write into
	 * @param mode       the mode of both
	 * @param versionOne the network rules of the version 1 policy
	 * @param versionTwo those of the version 2 policy, whose flags are left out
	 * @return the version 2 policy file
	 * @throws IOException if one cannot be written
	 */
	private static Path layeredPolicy(Path folder, ProgrammingLanguageConfiguration mode, String versionOne,
			String versionTwo) throws IOException {
		Path base = policy(folder, mode, versionOne);
		Path extending = policy(folder, mode, versionTwo.replaceAll(" +\\w+: true\n", ""));
		String content = Files.readString(extending).replace("ThePolicyVersion: 1\n",
				"ThePolicyVersion: 2\nextendsThePolicyFile: \"" + base.getFileName() + "\"\n");
		return Files.writeString(extending, content);
	}

	/**
	 * Returns one network rule as a YAML list entry, allowing every action.
	 *
	 * @param host the host
	 * @param port the port
	 * @return the entry
	 */
	private static String rule(String host, int port) {
		return """
				      - onTheHost: "%s"
				        onThePort: %d
				        openConnections: true
				        sendData: true
				        receiveData: true
				""".formatted(host, port);
	}

	/**
	 * Runs {@link ResolverTrustProbe} in a fresh JVM, with the agent only in an
	 * instrumentation mode, and returns what it printed by label.
	 *
	 * @param mode        the mode
	 * @param scenario    the probe's scenario
	 * @param policy      the policy file
	 * @param provider    the student resolver's folder, or {@code null}
	 * @param classPath   a folder put first on the class path, or {@code null}
	 * @param openJavaNet whether {@code java.net} is opened to unnamed modules
	 * @return the outcomes and markers by label
	 * @throws IOException          if the JVM cannot be started
	 * @throws InterruptedException if waiting is interrupted
	 */
	private static Map<String, String> runProbe(ProgrammingLanguageConfiguration mode, String scenario, Path policy,
			Path provider, Path classPath, boolean openJavaNet) throws IOException, InterruptedException {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		command.addAll(copiedOptions(mode.name().endsWith("INSTRUMENTATION"), openJavaNet));
		command.add("-Duser.language=en");
		command.add("-Duser.country=US");
		command.add("-cp");
		String testClassPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
		command.add(classPath == null ? testClassPath : classPath + java.io.File.pathSeparator + testClassPath);
		command.add(ResolverTrustProbe.class.getName());
		command.add(scenario);
		command.add(policy.toString());
		command.add(WITHIN_PATH);
		command.add(provider == null ? "-" : provider.toString());
		Path log = Files.createTempFile(policy.getParent(), "probe", ".log");
		Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(process.waitFor(180, TimeUnit.SECONDS), "the probe JVM did not finish");
			String output = Files.readString(log, StandardCharsets.UTF_8);
			if (!output.contains("PROBE_DONE")) {
				fail("the probe JVM did not finish its scenario:\n" + output);
			}
			return outcomes(output);
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * Collects the probe's lines by label: an outcome line gives its outcome, any
	 * other marker line the rest of the line.
	 *
	 * @param output what the probe printed
	 * @return the values by label
	 */
	private static Map<String, String> outcomes(String output) {
		Map<String, String> values = new HashMap<>();
		for (String line : output.split("\\R")) {
			String[] words = line.split(" ", 3);
			if ("OUTCOME".equals(words[0]) && words.length == 3) {
				values.put(words[1], words[2]);
			} else if (words.length >= 2 && words[0].equals(words[0].toUpperCase(java.util.Locale.ROOT))
					&& words[0].matches("[A-Z_]+")) {
				values.put(words[0], line.substring(words[0].length() + 1));
			}
		}
		return values;
	}

	/**
	 * Returns the options of this JVM a forked JVM needs: the boot class path and
	 * module flags, the agent only if asked for, and the opening of
	 * {@code java.net} only if asked for.
	 *
	 * @param withAgent   whether to include the agent
	 * @param openJavaNet whether to keep the opening of {@code java.net}
	 * @return the options
	 */
	private static List<String> copiedOptions(boolean withAgent, boolean openJavaNet) {
		List<String> arguments = ManagementFactory.getRuntimeMXBean().getInputArguments();
		List<String> copied = new ArrayList<>();
		for (int index = 0; index < arguments.size(); index++) {
			String argument = arguments.get(index);
			if (argument.startsWith("-javaagent:")) {
				if (withAgent) {
					copied.add(argument);
				}
			} else if (("--add-opens=" + OPEN_JAVA_NET).equals(argument)) {
				if (openJavaNet) {
					copied.add(argument);
				}
			} else if ("--add-opens".equals(argument) && index + 1 < arguments.size()) {
				String value = arguments.get(++index);
				if (openJavaNet || !OPEN_JAVA_NET.equals(value)) {
					copied.add(argument);
					copied.add(value);
				}
			} else if (argument.startsWith("-Xbootclasspath/a:") || argument.startsWith("--add-opens=")
					|| argument.startsWith("--add-exports=") || argument.startsWith("--add-reads=")
					|| argument.startsWith("--add-modules=")) {
				copied.add(argument);
			} else if (List.of("--add-exports", "--add-reads", "--add-modules").contains(argument)
					&& index + 1 < arguments.size()) {
				copied.add(argument);
				copied.add(arguments.get(++index));
			}
		}
		return copied;
	}
}
