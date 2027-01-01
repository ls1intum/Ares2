package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.assertj.core.api.SoftAssertionError;
import org.assertj.core.error.AssertJMultipleFailuresError;
import org.assertj.core.error.MultipleAssertionsError;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.opentest4j.AssertionFailedError;
import org.opentest4j.MultipleFailuresError;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.TestUtils;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.AresSecurityViolation;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.reader.yaml.SecurityPolicyYAMLReader;

/**
 * Checks that only Ares's own checks can create a blocked-action exception, and
 * how the report shows one at each feedback level.
 */
class SecurityViolationFeedbackTest {

	/** The LOW text, in English. */
	private static final String LOW_TEXT = "Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally violate a policy, but was blocked by Ares.";

	/** A policy file the unreadable-policy test writes broken. */
	private static final String UNREADABLE_POLICY = "target/unreadable-policy/Broken.yaml";

	/** What a failure that could not be read completely is reported as. */
	private static final String UNINSPECTABLE_TEXT = "Ares could not read this failure completely, so its details are not shown.";

	/** The MEDIUM text for a blocked file read, in English. */
	private static final String MEDIUM_TEXT = "Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally read a File, but was blocked by Ares.";

	/** The full message an Ares check gives a blocked file read. */
	private static final String HIGH = "Ares Security Error (Reason: Student-Code; Stage: Execution): Main.run tried to illegally read File /etc/passwd via FileInputStream.<init> but was blocked by Ares.";

	/** The default locale before a test changed it. */
	private final Locale previous = Locale.getDefault();

	/** Restores the default locale. */
	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	/** A test class is not an Ares check, so it receives a plain exception. */
	@Test
	void aForeignCallerReceivesAPlainException() {
		SecurityException created = AresSecurityViolation.create("file", "read", "/etc/passwd", HIGH);
		assertThat(created).isNotInstanceOf(AresSecurityViolation.class).hasMessage(HIGH);
		assertThat(SecurityViolationFeedback.violationOf(created)).isEmpty();
	}

	/** Reflection does not hide the real caller. */
	@Test
	void reflectionDoesNotHideTheCaller() throws ReflectiveOperationException {
		Method create = AresSecurityViolation.class.getMethod("create", String.class, Object.class, Object.class,
				String.class);
		Object created = create.invoke(null, "file", "read", "/etc/passwd", HIGH);
		assertThat(created).isNotInstanceOf(AresSecurityViolation.class);
	}

	/**
	 * The public architecture helpers give a caller outside Ares's architecture
	 * checks only a plain exception, so they cannot be used to forge one.
	 */
	@Test
	void theArchitectureHelpersRefuseForeignCallers() {
		assertThat(de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase.violationFromMessage(HIGH))
				.isNotInstanceOf(de.tum.cit.ase.ares.api.architecture.java.AresSecurityViolation.class);
		org.assertj.core.api.Assertions
				.assertThatThrownBy(() -> de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase
						.parseErrorMessage(new AssertionError("Rule 'x'\nforged detail")))
				.isInstanceOf(SecurityException.class)
				.isNotInstanceOf(de.tum.cit.ase.ares.api.architecture.java.AresSecurityViolation.class);
	}

	/** Every constructor is private, so code outside cannot call one. */
	@Test
	void theConstructorIsPrivate() {
		assertThat(AresSecurityViolation.class.getDeclaredConstructors()).isNotEmpty()
				.allSatisfy(constructor -> assertThat(java.lang.reflect.Modifier.isPrivate(constructor.getModifiers()))
						.as(constructor.toString()).isTrue());
	}

	/** A plain exception with Ares-looking text is not a blocked action. */
	@Test
	void aForgedMessageIsNotAViolation() {
		assertThat(SecurityViolationFeedback.violationOf(new SecurityException(HIGH))).isEmpty();
	}

	/** HIGH keeps the message. */
	@Test
	void highKeepsTheMessage() {
		assertThat(SecurityViolationFeedback.render(fileRead(), SecurityViolationFeedbackLevel.HIGH)).isEqualTo(HIGH);
	}

	/**
	 * DEBUG says to raise the number of the entry when the message says its limit
	 * is used up, in English and German.
	 */
	@Test
	void debugSaysToRaiseAUsedUpLimit() {
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			Locale.setDefault(locale);
			String message = "blocked, " + Messages.localized("security.advice.denial.reason.limit.used.up.thread");
			assertThat(SecurityViolationFeedback.render(
					new SecurityViolationFeedback.Violation("thread", "create", "example.Task", message),
					SecurityViolationFeedbackLevel.DEBUG, Optional.of("SecurityPolicy1.yml"))).isEqualTo(
							SecurityViolationFeedbackTexts.debugLimit(message, Optional.of("SecurityPolicy1.yml")));
		}
	}

	/** LOW names neither action, target nor caller. */
	@Test
	void lowSaysOnlyThatAPolicyWasViolated() {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(SecurityViolationFeedback.render(fileRead(), SecurityViolationFeedbackLevel.LOW)).isEqualTo(LOW_TEXT)
				.isEqualTo(SecurityViolationFeedbackTexts.low());
	}

	/** LOW is localised in German. */
	@Test
	void lowIsLocalisedInGerman() {
		Locale.setDefault(Locale.GERMAN);
		assertThat(SecurityViolationFeedback.render(fileRead(), SecurityViolationFeedbackLevel.LOW))
				.startsWith("Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u00fchrung)")
				.isEqualTo(SecurityViolationFeedbackTexts.low());
	}

	/**
	 * Every kind and action a check blocks, with the MEDIUM phrase, the permission
	 * the DEBUG hint grants and the entry it shows.
	 */
	static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> blockedActions() {
		return java.util.stream.Stream.of(fileCase("read", "readAllFiles"), fileCase("overwrite", "overwriteAllFiles"),
				fileCase("create", "createAllFiles"), fileCase("execute", "executeAllFiles"),
				fileCase("delete", "deleteAllFiles"), networkCase("connect", "open", "openConnections"),
				networkCase("send", "send", "sendData"), networkCase("receive", "receive", "receiveData"),
				org.junit.jupiter.params.provider.Arguments.of("command", "execute", "ls", "command.execute", "execute",
						SecurityViolationFeedbackTexts.lines("- executeTheCommand: \"ls\"",
								"  withTheseArguments: []")));
	}

	/** A file case granting one flag. */
	private static org.junit.jupiter.params.provider.Arguments fileCase(String action, String granted) {
		List<String> lines = new java.util.ArrayList<>(List.of("- onThisPathAndAllPathsBelow: \"/etc/passwd\""));
		for (String flag : List.of("readAllFiles", "overwriteAllFiles", "createAllFiles", "executeAllFiles",
				"deleteAllFiles")) {
			lines.add("  " + flag + ": " + flag.equals(granted));
		}
		return org.junit.jupiter.params.provider.Arguments.of("file", action, "/etc/passwd", "file." + action, action,
				SecurityViolationFeedbackTexts.lines(lines.toArray(String[]::new)));
	}

	/** A network case granting one flag. */
	private static org.junit.jupiter.params.provider.Arguments networkCase(String action, String operation,
			String granted) {
		List<String> lines = new java.util.ArrayList<>(List.of("- onTheHost: \"example.org\"", "  onThePort: 443"));
		for (String flag : List.of("openConnections", "sendData", "receiveData")) {
			lines.add("  " + flag + ": " + flag.equals(granted));
		}
		return org.junit.jupiter.params.provider.Arguments.of("network", action, "example.org:443",
				"network." + operation, operation, SecurityViolationFeedbackTexts.lines(lines.toArray(String[]::new)));
	}

	/**
	 * Every level renders every kind and action as the shared texts state, in
	 * English and German.
	 *
	 * @param kind       the kind.
	 * @param action     the action as the check reports it.
	 * @param target     the target.
	 * @param phrase     the MEDIUM phrase key's last part.
	 * @param permission the permission key's last part.
	 * @param entry      the DEBUG entry.
	 */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.MethodSource("blockedActions")
	void everyLevelRendersEveryKind(String kind, String action, String target, String phrase, String permission,
			String entry) {
		SecurityViolationFeedback.Violation violation = new SecurityViolationFeedback.Violation(kind, action, target,
				HIGH);
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			Locale.setDefault(locale);
			assertThat(SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.HIGH))
					.isEqualTo(HIGH);
			assertThat(SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.MEDIUM))
					.isEqualTo(SecurityViolationFeedbackTexts.medium(phrase));
			assertThat(SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.LOW))
					.isEqualTo(SecurityViolationFeedbackTexts.low());
			assertThat(SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.DEBUG, Optional
					.of("SecurityPolicy1.yml"))).isEqualTo(SecurityViolationFeedbackTexts.debug(HIGH, permission,
							target, Optional.of("SecurityPolicy1.yml"), entry)
							+ ("network".equals(kind) ? SecurityViolationFeedbackTexts.subdomains("example.org") : ""));
		}
	}

	/** DEBUG shows Markus's example for a blocked read, with the file name. */
	@Test
	void debugAddsTheFileEntry() {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(SecurityViolationFeedback.render(fileRead(), SecurityViolationFeedbackLevel.DEBUG,
				Optional.of("SecurityPolicy1.yml")))
						.isEqualTo(HIGH + System.lineSeparator()
								+ "Allow it by granting the read permission on /etc/passwd in the security policy "
								+ "SecurityPolicy1.yml as:" + System.lineSeparator()
								+ SecurityViolationFeedbackTexts.lines("- onThisPathAndAllPathsBelow: \"/etc/passwd\"",
										"  readAllFiles: true", "  overwriteAllFiles: false", "  createAllFiles: false",
										"  executeAllFiles: false", "  deleteAllFiles: false"));
	}

	/** Without a file name the hint names the security policy alone. */
	@Test
	void debugWithoutAFileNameNamesThePolicyAlone() {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(SecurityViolationFeedback.render(fileRead(), SecurityViolationFeedbackLevel.DEBUG))
				.contains("on /etc/passwd in the security policy as:");
	}

	/**
	 * An architecture finding, whose action at run time is not known, shows LOW's
	 * sentence at MEDIUM and only the category at DEBUG, in both languages.
	 */
	@Test
	void anArchitectureFindingShowsLowAtMediumAndTheCategoryAtDebug() {
		SecurityViolationFeedback.Violation finding = new SecurityViolationFeedback.Violation("architecture",
				"file.system.access", "java.io.File", HIGH);
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			Locale.setDefault(locale);
			assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.MEDIUM))
					.isEqualTo(SecurityViolationFeedbackTexts.low());
			assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.DEBUG,
					Optional.of("Policy.yaml")))
							.isEqualTo(SecurityViolationFeedbackTexts.debugCategory(HIGH,
									"regardingFileSystemInteractions", Optional.of("Policy.yaml")));
		}
	}

	/** A forbidden import gets one entry for every refused class. */
	@Test
	void aForbiddenImportGetsAnEntryPerClass() {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation finding = new SecurityViolationFeedback.Violation("architecture", "import",
				"java.util.ArrayList, java.util.Map$Entry", HIGH);
		assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.DEBUG))
				.isEqualTo(SecurityViolationFeedbackTexts.debug(HIGH, "import",
						"java.util.ArrayList, java.util.Map$Entry", Optional.empty(),
						SecurityViolationFeedbackTexts.lines("- importTheFollowingPackage: \"java.util.ArrayList\"",
								"- importTheFollowingPackage: \"java.util.Map$Entry\"")));
		assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.MEDIUM))
				.isEqualTo(SecurityViolationFeedbackTexts.low());
	}

	/**
	 * A class whose name the policy reader would refuse gets the category hint, not
	 * an entry, also beside a class it would accept.
	 */
	@Test
	void anImportTheReaderWouldRefuseGetsTheCategoryHint() {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation finding = new SecurityViolationFeedback.Violation("architecture", "import",
				"java.util.List, org.example.not-a-name", HIGH);
		assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.DEBUG)).isEqualTo(
				SecurityViolationFeedbackTexts.debugCategory(HIGH, "regardingPackageImports", Optional.empty()));
	}

	/** An import of test code gets no hint, since no entry can permit it. */
	@Test
	void anImportOfTestCodeGetsNoHint() {
		SecurityViolationFeedback.Violation finding = new SecurityViolationFeedback.Violation("architecture",
				"import.test.code", "org.example.PenguinTest", HIGH);
		assertThat(SecurityViolationFeedback.isAllowable(finding)).isFalse();
		assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.DEBUG)).isEqualTo(HIGH);
	}

	/**
	 * A command with arguments, any target holding the policy's wildcard, port
	 * zero, which a policy reads as every port, a thread, whose denial may be an
	 * exhausted quota, and a target the policy reader would refuse or rewrite, or
	 * that is no path, get the category only, so the hint never suggests an entry
	 * that allows more, changes nothing or cannot be read.
	 *
	 * @param kind     the kind.
	 * @param action   the action.
	 * @param target   the target.
	 * @param category the category the hint names.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "command|execute|echo hello world|regardingCommandExecutions",
			"command|execute|echo *|regardingCommandExecutions", "command|execute|*|regardingCommandExecutions",
			"file|read|*|regardingFileSystemInteractions", "network|connect|*:443|regardingNetworkConnections",
			"thread|create|*|regardingThreadCreations", "architecture|import|*|regardingPackageImports",
			"network|connect|127.0.0.1:0|regardingNetworkConnections",
			"network|send|example.org:000|regardingNetworkConnections",
			"thread|create|java.lang.Thread|regardingThreadCreations",
			"file|read|${PROJECT_ROOT}/data|regardingFileSystemInteractions",
			"file|read|/data/*|regardingFileSystemInteractions", "file|read|/data/a\0b|regardingFileSystemInteractions",
			"file|read|file://example.org/a|regardingFileSystemInteractions",
			"file|read|/data/a * b|regardingFileSystemInteractions",
			"file|read|<java.util.prefs backing store>|regardingFileSystemInteractions",
			"command|execute|${PROJECT_ROOT}/tool|regardingCommandExecutions",
			"network|connect|*.example.org:443|regardingNetworkConnections",
			"network|connect|bad_host.example:443|regardingNetworkConnections",
			"network|connect|example.org:70000|regardingNetworkConnections" })
	void anInexactEntryFallsBackToTheCategory(String kind, String action, String target, String category) {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation violation = new SecurityViolationFeedback.Violation(kind, action, target,
				HIGH);
		assertThat(SecurityViolationFeedback.entryOf(violation)).isEmpty();
		assertThat(SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.DEBUG))
				.isEqualTo(SecurityViolationFeedbackTexts.debugCategory(HIGH, category, Optional.empty()));
	}

	/**
	 * A target the policy reader accepts keeps its exact entry, and a port written
	 * with leading zeros is written as a plain number, which YAML cannot read as
	 * octal.
	 *
	 * @param kind   the kind.
	 * @param action the action.
	 * @param target the target.
	 * @param first  the start of the entry.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"architecture|import|unknown.tools|- importTheFollowingPackage: \"unknown.tools\"",
			"file|read|/data/a b|- onThisPathAndAllPathsBelow: \"/data/a b\"",
			"network|connect|example.org:0443|- onTheHost: \"example.org\"",
			"network|connect|10.0.0.1:65535|- onTheHost: \"10.0.0.1\"" })
	void aTargetTheReaderAcceptsKeepsItsEntry(String kind, String action, String target, String first) {
		assertThat(
				SecurityViolationFeedback.entryOf(new SecurityViolationFeedback.Violation(kind, action, target, HIGH)))
						.hasValueSatisfying(
								entry -> assertThat(entry).startsWith(first).doesNotContain("onThePort: 0"));
	}

	/**
	 * A network hint for a host name says that the entry also allows every
	 * subdomain, as the network checks match one, and a hint for an address does
	 * not.
	 */
	@Test
	void aHostNameHintNamesItsSubdomains() {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(SecurityViolationFeedback.render(
				new SecurityViolationFeedback.Violation("network", "connect", "example.org:443", HIGH),
				SecurityViolationFeedbackLevel.DEBUG)).endsWith(System.lineSeparator()
						+ "The entry also allows the same action on every host whose name ends in .example.org.");
		assertThat(SecurityViolationFeedback.render(
				new SecurityViolationFeedback.Violation("network", "connect", "10.0.0.1:443", HIGH),
				SecurityViolationFeedbackLevel.DEBUG)).doesNotContain("every host whose name");
	}

	/**
	 * Under policy version 2 the hint shows the computer to connect to or the port
	 * to wait on, and only the category where no entry fits.
	 *
	 * @param kind     the kind.
	 * @param action   the action.
	 * @param target   the target.
	 * @param expected the end of the report; a bar stands for a line break.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"network;send;10.0.0.1:443;connect permission on 10.0.0.1:443 in the security policy P.yaml as:|- onTheHost: \"10.0.0.1\"|  onThePort: 443",
			"network;connect;db:443;|- onTheHost: \"db\"|  onThePort: 443",
			"network;connect;example.org:443;|  onThePort: 443|The entry also allows the same action on every host whose name ends in .example.org.",
			"network;connect;example.org:0;an entry under regardingNetworkConnections in the security policy P.yaml.",
			"network.listener;connect;0.0.0.0:8080;listen permission on 0.0.0.0:8080 in the security policy P.yaml as:|- listenOnThePort: 8080",
			"network.listener;connect;0.0.0.0:0;|- listenOnThePort: 0",
			"network.listener;connect;unknown;an entry under regardingNetworkListeners in the security policy P.yaml." })
	void aVersionTwoHintNamesAComputerOrAPort(String kind, String action, String target, String expected) {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(SecurityViolationFeedback.render(new SecurityViolationFeedback.Violation(kind, action, target, HIGH),
				SecurityViolationFeedbackLevel.DEBUG,
				new SecurityViolationFeedback.PolicySource(Optional.of("P.yaml"), 2)))
						.endsWith(expected.replace("|", System.lineSeparator()));
	}

	/** A refused client needs more than a port, so the hint names the category. */
	@Test
	void aRefusedClientGetsTheCategoryOfPorts() {
		Locale.setDefault(Locale.ENGLISH);
		String message = HIGH + Messages.localized("security.advice.denial.reason.client.not.allowed");
		assertThat(SecurityViolationFeedback.render(
				new SecurityViolationFeedback.Violation("network.listener", "send", "192.0.2.1:8080", message),
				SecurityViolationFeedbackLevel.DEBUG, new SecurityViolationFeedback.PolicySource(Optional.empty(), 2)))
						.endsWith("an entry under regardingNetworkListeners in the security policy.");
	}

	/** Under version 1 the own end of a connection reads as it always did. */
	@Test
	void aVersionOneHintKeepsTheFlagsForAnOwnEnd() {
		Locale.setDefault(Locale.ENGLISH);
		for (SecurityViolationFeedbackLevel level : SecurityViolationFeedbackLevel.values()) {
			assertThat(SecurityViolationFeedback.render(
					new SecurityViolationFeedback.Violation("network.listener", "connect", "10.0.0.1:80", HIGH), level))
							.isEqualTo(SecurityViolationFeedback.render(
									new SecurityViolationFeedback.Violation("network", "connect", "10.0.0.1:80", HIGH),
									level));
		}
	}

	/**
	 * A fixed architecture rule, which no policy entry switches off, gets no hint
	 * at all: DEBUG shows the HIGH report alone.
	 *
	 * @param rule the rule key the finding carries.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "reflection.uses", "serialize", "terminate.jvm", "class.loading", "native.code.access",
			"agent.attach", "environment.access", "module.system.access", "jndi.injection", "reach" })
	void aFixedArchitectureRuleGetsNoHint(String rule) {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation finding = new SecurityViolationFeedback.Violation("architecture", rule,
				"java.lang.reflect.Method", HIGH);
		assertThat(SecurityViolationFeedback.render(finding, SecurityViolationFeedbackLevel.DEBUG)).isEqualTo(HIGH);
	}

	/**
	 * DEBUG keeps the blocked action's own stack, so the student's call chain is
	 * still there, while LOW shows none.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void debugKeepsTheBlockedActionsStack() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		StackTraceElement[] frames = { new StackTraceElement("org.example.Student", "readSecret", "Student.java", 7),
				new StackTraceElement("org.example.StudentTest", "readsTheSecret", "StudentTest.java", 12) };
		SecurityException violation = realViolation();
		violation.setStackTrace(frames);
		Throwable reported = ReportingUtils.processThrowable(violation, contextFor("debugPolicy"));
		assertThat(reported.getMessage()).startsWith(HIGH).contains("Allow it by granting the read permission");
		assertThat(reported.getStackTrace()).containsExactly(frames);
	}

	/** A thread manipulation no entry allows names the category only. */
	@Test
	void aThreadManipulationNamesTheCategoryOnly() {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation manipulation = new SecurityViolationFeedback.Violation("thread",
				"manipulate", "java.lang.Thread", HIGH);
		assertThat(SecurityViolationFeedback.render(manipulation, SecurityViolationFeedbackLevel.DEBUG)).isEqualTo(
				SecurityViolationFeedbackTexts.debugCategory(HIGH, "regardingThreadCreations", Optional.empty()));
		assertThat(SecurityViolationFeedback.render(manipulation, SecurityViolationFeedbackLevel.MEDIUM))
				.isEqualTo(SecurityViolationFeedbackTexts.low());
	}

	/**
	 * An argument Ares refused to inspect cannot be allowed, so DEBUG shows the
	 * report without a hint and LOW shows only the fixed text.
	 */
	@Test
	void anUninspectableArgumentGetsNoHint() {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation untrusted = new SecurityViolationFeedback.Violation("uninspectable",
				"inspect", "org.example.StudentFile", HIGH);
		assertThat(SecurityViolationFeedback.render(untrusted, SecurityViolationFeedbackLevel.DEBUG)).isEqualTo(HIGH);
		assertThat(SecurityViolationFeedback.render(untrusted, SecurityViolationFeedbackLevel.LOW))
				.doesNotContain("org.example.StudentFile").isEqualTo(LOW_TEXT);
		assertThat(SecurityViolationFeedback.render(untrusted, SecurityViolationFeedbackLevel.MEDIUM))
				.doesNotContain("org.example.StudentFile").isEqualTo(LOW_TEXT);
	}

	/**
	 * A change to a policy file of the test run cannot be allowed, so DEBUG shows
	 * the report without an entry, while MEDIUM names the file action and LOW shows
	 * only the fixed text, neither naming the policy file.
	 *
	 * @param action the change the policy-file check refused
	 * @param phrase the MEDIUM phrase key's last part
	 */
	@ParameterizedTest
	@CsvSource({ "overwrite,file.overwrite", "create,file.create", "delete,file.delete" })
	void aPolicyFileChangeGetsNoHint(String action, String phrase) {
		SecurityViolationFeedback.Violation protectedFile = new SecurityViolationFeedback.Violation("protected", action,
				"/exercise/policy.yaml", HIGH);
		for (Locale locale : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			Locale.setDefault(locale);
			assertThat(SecurityViolationFeedback.isAllowable(protectedFile)).isFalse();
			assertThat(SecurityViolationFeedback.render(protectedFile, SecurityViolationFeedbackLevel.DEBUG,
					Optional.of("SecurityPolicy1.yml"))).isEqualTo(HIGH);
			assertThat(SecurityViolationFeedback.render(protectedFile, SecurityViolationFeedbackLevel.MEDIUM))
					.doesNotContain("/exercise/policy.yaml").isEqualTo(SecurityViolationFeedbackTexts.medium(phrase));
			assertThat(SecurityViolationFeedback.render(protectedFile, SecurityViolationFeedbackLevel.LOW))
					.doesNotContain("/exercise/policy.yaml").isEqualTo(SecurityViolationFeedbackTexts.low());
		}
	}

	/**
	 * The runtime-type guard of each backend throws a real violation, which the
	 * report recognises, while the same text thrown by a student is not one.
	 *
	 * @throws ReflectiveOperationException if a guard cannot be reached
	 */
	@Test
	void theRuntimeTypeGuardsThrowRealViolations() throws ReflectiveOperationException {
		Object studentValue = new SelfCausingException();
		for (Class<?> owner : List.of(Class.forName(
				"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox"),
				Class.forName(
						"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJAbstractAdviceDefinitions"))) {
			Method guard = owner.getDeclaredMethod("requireTrustedRuntimeType", Object.class);
			guard.setAccessible(true);
			Throwable thrown = invocationFailure(guard, studentValue);
			assertThat(SecurityViolationFeedback.violationOf(thrown)).get()
					.extracting(SecurityViolationFeedback.Violation::kind).isEqualTo("uninspectable");
		}
		assertThat(SecurityViolationFeedback.violationOf(new SecurityException(HIGH))).isEmpty();
	}

	/**
	 * Calls a static guard and returns what it threw.
	 *
	 * @param guard the guard.
	 * @param value the value it checks.
	 * @return the thrown failure.
	 * @throws IllegalAccessException if the guard cannot be called
	 */
	private static Throwable invocationFailure(Method guard, Object value) throws IllegalAccessException {
		try {
			guard.invoke(null, value);
		} catch (java.lang.reflect.InvocationTargetException thrown) {
			return thrown.getCause();
		}
		throw new AssertionError("the guard accepted a student type: " + guard.getDeclaringClass());
	}

	/**
	 * Every kind maps to its policy category.
	 *
	 * @param kind     the kind.
	 * @param action   the action.
	 * @param category the expected category.
	 */
	@ParameterizedTest
	@CsvSource({ "file, delete, regardingFileSystemInteractions", "network, connect, regardingNetworkConnections",
			"command, execute, regardingCommandExecutions", "thread, create, regardingThreadCreations",
			"architecture, file.system.access, regardingFileSystemInteractions",
			"architecture, network.access, regardingNetworkConnections",
			"architecture, execute.command, regardingCommandExecutions",
			"architecture, manipulate.threads, regardingThreadCreations",
			"architecture, access the file system, theFollowingResourceAccessesArePermitted",
			"architecture, import, regardingPackageImports",
			"architecture, reach, theFollowingResourceAccessesArePermitted" })
	void everyKindNamesItsCategory(String kind, String action, String category) {
		assertThat(SecurityViolationFeedback
				.categoryOf(new SecurityViolationFeedback.Violation(kind, action, "target", HIGH))).isEqualTo(category);
	}

	/** An architecture-stage action gets the category only, not a made-up entry. */
	@Test
	void anArchitectureHintNamesNoEntry() {
		assertThat(SecurityViolationFeedback
				.entryOf(new SecurityViolationFeedback.Violation("architecture", "file.system.access", "x", HIGH)))
						.isEmpty();
	}

	/** Without a policy the level is HIGH. */
	@Test
	void withoutAPolicyTheLevelIsFull() throws NoSuchMethodException {
		assertThat(ConfigurationUtils.getSecurityViolationFeedbackLevel(contextFor("noPolicy")))
				.isEqualTo(SecurityViolationFeedbackLevel.HIGH);
	}

	/** A plain student exception with Ares text keeps its ordinary path. */
	@Test
	void aForgedViolationIsReportedAsAnOrdinaryFailure() throws NoSuchMethodException {
		Throwable reported = ReportingUtils.processThrowable(new SecurityException(HIGH), contextFor("noPolicy"));
		assertThat(reported).hasMessage(HIGH);
	}

	/**
	 * The DEBUG file entry is one the policy reader accepts as written, and a
	 * Windows path with a quote reads back unchanged.
	 *
	 * @param tempDir where the policy is written.
	 * @throws IOException if the policy cannot be written
	 */
	@Test
	void theDebugFileEntryIsReadBackByThePolicyReader(@TempDir Path tempDir) throws IOException {
		String target = "C:\\temp\\new 'draft'.txt";
		FilePermission read = readBack(tempDir, "regardingFileSystemInteractions",
				new SecurityViolationFeedback.Violation("file", "create", target, HIGH))
						.regardingFileSystemInteractions().get(0);
		assertThat(read.onThisPathAndAllPathsBelow()).isEqualTo(target);
		assertThat(read.createAllFiles()).isTrue();
		assertThat(read.readAllFiles() || read.overwriteAllFiles() || read.executeAllFiles() || read.deleteAllFiles())
				.isFalse();
	}

	/**
	 * The DEBUG network and command entries read back and grant exactly the blocked
	 * action.
	 *
	 * @param tempDir where the policies are written.
	 * @throws IOException if a policy cannot be written
	 */
	@Test
	void theOtherDebugEntriesAreReadBackByThePolicyReader(@TempDir Path tempDir) throws IOException {
		var network = readBack(tempDir, "regardingNetworkConnections",
				new SecurityViolationFeedback.Violation("network", "send", "example.org:443", HIGH))
						.regardingNetworkConnections().get(0);
		assertThat(network.onTheHost()).isEqualTo("example.org");
		assertThat(network.onThePort()).isEqualTo(443);
		assertThat(network.sendData()).isTrue();
		assertThat(network.openConnections() || network.receiveData()).isFalse();
		var command = readBack(tempDir, "regardingCommandExecutions",
				new SecurityViolationFeedback.Violation("command", "execute", "ls", HIGH)).regardingCommandExecutions()
						.get(0);
		assertThat(command.executeTheCommand()).isEqualTo("ls");
		assertThat(command.withTheseArguments()).isEmpty();
	}

	/**
	 * The DEBUG import entries read back and name the blocked classes, and a
	 * package entry allows that package and those below it, but not one that merely
	 * starts with the same letters.
	 *
	 * @param tempDir where the policy is written.
	 * @throws Exception if the policy cannot be written or the check not reached
	 */
	@Test
	void theDebugImportEntriesAreReadBack(@TempDir Path tempDir) throws Exception {
		var classes = readBack(Files.createDirectory(tempDir.resolve("classes")), "regardingPackageImports",
				new SecurityViolationFeedback.Violation("architecture", "import",
						"java.util.ArrayList, java.util.Map$Entry", HIGH)).regardingPackageImports();
		assertThat(classes).extracting("importTheFollowingPackage").containsExactly("java.util.ArrayList",
				"java.util.Map$Entry");
		var permission = readBack(tempDir, "regardingPackageImports",
				new SecurityViolationFeedback.Violation("architecture", "import", "java.net", HIGH))
						.regardingPackageImports().get(0);
		assertThat(permission.importTheFollowingPackage()).isEqualTo("java.net");
		Method permits = Class
				.forName("de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection")
				.getDeclaredMethod("permits", permission.getClass(), String.class);
		permits.setAccessible(true);
		assertThat(permits.invoke(null, permission, "java.net")).isEqualTo(true);
		assertThat(permits.invoke(null, permission, "java.net.http")).isEqualTo(true);
		assertThat(permits.invoke(null, permission, "java.nets")).isEqualTo(false);
	}

	/**
	 * Writes the DEBUG entry of a violation into a policy and reads it back.
	 *
	 * @param tempDir   where the policy is written.
	 * @param category  the category the entry goes under.
	 * @param violation the violation.
	 * @return the resource accesses read back.
	 * @throws IOException if the policy cannot be written
	 */
	private static de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses readBack(Path tempDir,
			String category, SecurityViolationFeedback.Violation violation) throws IOException {
		String entry = SecurityViolationFeedback.entryOf(violation).orElseThrow().replace(System.lineSeparator(),
				"\n      ");
		StringBuilder categories = new StringBuilder();
		for (String each : List.of("regardingFileSystemInteractions", "regardingNetworkConnections",
				"regardingCommandExecutions", "regardingThreadCreations", "regardingPackageImports",
				"regardingTimeouts")) {
			categories.append("    ").append(each)
					.append(each.equals(category) ? ":\n      " + entry + "\n" : ": []\n");
		}
		Path policy = tempDir.resolve(category + ".yaml");
		Files.writeString(policy, """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				""" + categories);
		return new SecurityPolicyYAMLReader(new YAMLMapper(), tempDir).readSecurityPolicyFrom(policy)
				.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted();
	}

	/**
	 * A blocked action carried as a suppressed failure, inside a privileged
	 * exception, inside a multiple-failures error, as the cause of a member of an
	 * AssertJ multiple-assertions error or of JUnit 4's array comparison failure is
	 * shortened at LOW.
	 *
	 * @param carrier how the blocked action is carried.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "suppressed", "privileged", "multiple", "assertj", "array" })
	void aCarriedViolationIsShortened(String carrier) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		SecurityException violation = realViolation();
		Throwable failure = switch (carrier) {
		case "suppressed" -> {
			IllegalStateException outer = new IllegalStateException("closing failed");
			outer.addSuppressed(violation);
			yield outer;
		}
		case "privileged" -> new PrivilegedException(violation);
		case "assertj" -> new MultipleAssertionsError(List.of(new AssertionError(violation)));
		case "array" -> new org.junit.internal.ArrayComparisonFailure("array", new AssertionError(violation), 0);
		default -> new MultipleFailuresError("two failures", List.of(new AssertionError("first"), violation));
		};
		Throwable reported = ReportingUtils.processThrowable(failure, contextFor("lowPolicy"));
		assertThat(reported).hasMessage(LOW_TEXT).hasNoSuppressedExceptions();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * With only privileged failures reported, a student exception whose own
	 * getCause throws gets the policy's message, and its getCause never runs.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aStudentGetCauseIsNeverCalled() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new SelfCausingException(),
				contextFor("privilegedOnlyPolicy"));
		assertThat(reported).isExactlyInstanceOf(AssertionError.class).hasMessage("Policy message");
		assertThat(SelfCausingException.asked).isFalse();
	}

	/**
	 * A student exception whose own getCause hands back a real blocked action is
	 * not shown in full at LOW: the search skips that getter, so the report says
	 * only that the failure could not be read completely.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aWrapperWithItsOwnGetCauseIsRedactedAtLow() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new WrappingException(realViolation()),
				contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT);
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * Without a feedback level below HIGH, the same wrapper is reported as before.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aWrapperWithItsOwnGetCauseKeepsItsReportAtHigh() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new WrappingException(realViolation()),
				contextFor("noPolicy"));
		assertThat(reported).hasMessageNotContaining(UNINSPECTABLE_TEXT);
	}

	/**
	 * At HIGH, a blocked action suppressed on a student exception whose own
	 * getCause never returns is reported by itself, or only by its kind with only
	 * privileged failures reported, and that getCause is never called.
	 *
	 * @param policy the method carrying the policy.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "noPolicy", "privilegedHighPolicy" })
	void aViolationOnAWrapperWithItsOwnGetCauseIsReportedByItselfAtHigh(String policy)
			throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		HangingCauseException wrapper = new HangingCauseException();
		wrapper.addSuppressed(realViolation());
		boolean privilegedOnly = "privilegedHighPolicy".equals(policy);
		try {
			Throwable reported = assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> ReportingUtils.processThrowable(wrapper, contextFor(policy)));
			assertThat(reported).isExactlyInstanceOf(SecurityException.class)
					.hasMessage(privilegedOnly ? MEDIUM_TEXT : HIGH);
			assertThat(reported.getStackTrace().length == 0).isEqualTo(privilegedOnly);
			assertThat(HangingCauseException.asked).isFalse();
		} finally {
			HangingCauseException.asked = false;
		}
	}

	/**
	 * At HIGH without privileged-only reporting, a blocked action found before
	 * every failure was read is reported by itself, wherever the unread failure
	 * sits. A failure read completely shows the blocked action's text too and keeps
	 * its own report attached, also when it carries the same blocked action twice.
	 * Privileged-only reporting shows only its kind.
	 *
	 * @param inside whether the unread failure is carried by the blocked action.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aViolationFoundBeforeEveryFailureWasReadIsReportedByItselfAtHigh(boolean inside)
			throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		SecurityException violation = realViolation();
		RuntimeException wrapper = new RuntimeException("outer");
		wrapper.addSuppressed(violation);
		(inside ? violation : wrapper).addSuppressed(new IllegalStateException("unread"));
		RuntimeException alone = new RuntimeException("outer");
		alone.addSuppressed(realViolation());
		SecurityException twice = realViolation();
		RuntimeException carrier = new RuntimeException("outer", twice);
		carrier.addSuppressed(twice);
		assertThat(ReportingUtils.processThrowable(wrapper, contextFor("noPolicy")))
				.isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH);
		for (Throwable readCompletely : List.of(alone, carrier)) {
			assertHighTextWith("outer", ReportingUtils.processThrowable(readCompletely, contextFor("noPolicy")));
		}
		for (Throwable failure : List.of(wrapper, alone, carrier)) {
			assertThat(ReportingUtils.processThrowable(failure, contextFor("privilegedHighPolicy")))
					.isExactlyInstanceOf(SecurityException.class).hasMessage(MEDIUM_TEXT);
		}
	}

	/**
	 * Checks that a report shows the blocked action's full text and stack, and
	 * keeps the failure around it as its only attachment.
	 *
	 * @param around   the text of the failure around the blocked action.
	 * @param reported the report.
	 */
	private static void assertHighTextWith(String around, Throwable reported) {
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH).hasNoCause();
		assertThat(reported.getStackTrace()).isNotEmpty();
		assertThat(reported.getSuppressed()).singleElement()
				.satisfies(attached -> assertThat(attached).hasMessageContaining(around));
	}

	/**
	 * At HIGH, a blocked action that student code wrapped or that failed a class
	 * initialiser shows its own text first, with the failure around it attached. At
	 * MEDIUM and LOW the fixed text stands alone.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aWrappedViolationShowsItsOwnTextAtHigh() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		RuntimeException wrapper = new RuntimeException("could not load", realViolation());
		ExceptionInInitializerError initialiser = new ExceptionInInitializerError(realViolation());

		assertHighTextWith("could not load", ReportingUtils.processThrowable(wrapper, contextFor("noPolicy")));
		Throwable reported = ReportingUtils.processThrowable(initialiser, contextFor("noPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH);
		assertThat(reported.getSuppressed()).singleElement().isInstanceOf(ExceptionInInitializerError.class);
		for (Throwable failure : List.of(wrapper, initialiser)) {
			assertThat(ReportingUtils.processThrowable(failure, contextFor("lowPolicy")))
					.isExactlyInstanceOf(SecurityException.class).hasMessage(LOW_TEXT).hasNoCause()
					.hasNoSuppressedExceptions();
			assertThat(ReportingUtils.processThrowable(failure, contextFor("privilegedHighPolicy")))
					.isExactlyInstanceOf(SecurityException.class).hasMessage(MEDIUM_TEXT).hasNoCause()
					.hasNoSuppressedExceptions();
		}
	}

	/**
	 * What the JVM throws when a class whose initialiser failed is used again: the
	 * first failure is only kept as text, inside the cause.
	 *
	 * @param first the first failure
	 * @return the failure of the later use
	 */
	private static NoClassDefFoundError laterUseAfter(Throwable first) {
		NoClassDefFoundError later = new NoClassDefFoundError("Could not initialize class Student");
		later.initCause(new ExceptionInInitializerError("Exception " + first + " [in thread \"main\"]"));
		return later;
	}

	/**
	 * A class whose initialiser Ares blocked fails again on every later use, and
	 * the JVM then quotes the blocked action. MEDIUM, LOW and privileged-only
	 * reporting show the fixed text instead, DEBUG the quoted text without a hint,
	 * and HIGH the report as it is. The quote is found by the class of the blocked
	 * action or by the opening of its message, in both languages.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aLaterUseOfAClassWithABlockedInitialiserFollowsTheLevel() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable quoted = laterUseAfter(realViolation());
		for (Throwable failure : List.of(quoted, laterUseAfter(new RuntimeException(realViolation())),
				laterUseAfter(new IllegalStateException(HIGH)), new RuntimeException("around", quoted),
				laterUseAfter(new IllegalStateException(
						"Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausf\u00fchrung): /etc/passwd")))) {
			for (String policy : List.of("lowPolicy", "privilegedHighPolicy", "privilegedDebugPolicy")) {
				Throwable reported = ReportingUtils.processThrowable(failure, contextFor(policy));
				assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(LOW_TEXT).hasNoCause()
						.hasNoSuppressedExceptions();
				assertThat(reported.getStackTrace()).isEmpty();
				assertThat(ReportingUtils.processLifecycleFailure(failure, contextFor(policy))).hasMessage(LOW_TEXT);
			}
		}
		assertThat(ReportingUtils.processThrowable(quoted, contextFor("debugPolicy")))
				.hasMessage(quoted.getCause().getMessage());
		assertThat(ReportingUtils.processThrowable(quoted, contextFor("noPolicy")))
				.isInstanceOf(NoClassDefFoundError.class).hasMessageContaining("Could not initialize class Student")
				.hasRootCauseMessage(quoted.getCause().getMessage());
		assertThat(ReportingUtils.processLifecycleFailure(quoted, contextFor("noPolicy"))).isSameAs(quoted);
	}

	/**
	 * A class whose initialiser failed for a reason of its own keeps its report at
	 * LOW, and a blocked action beside a quoted one is still the one reported.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aLaterUseAfterAnOrdinaryFailureKeepsItsReport() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable ordinary = laterUseAfter(new IllegalStateException("no blocked action"));
		assertThat(ReportingUtils.processThrowable(ordinary, contextFor("lowPolicy")))
				.isInstanceOf(NoClassDefFoundError.class).hasRootCauseMessage(ordinary.getCause().getMessage());

		String violationClass = realViolation().getClass().getName();
		for (Throwable mention : List.of(new ExceptionInInitializerError("could not locate " + violationClass),
				laterUseAfter(new IllegalStateException("could not locate " + violationClass + ": no such class")))) {
			assertThat(ReportingUtils.processThrowable(mention, contextFor("lowPolicy")))
					.isExactlyInstanceOf(mention.getClass()).satisfies(reported -> assertThat(reported)
							.extracting(Throwable::toString).asString().doesNotContain(LOW_TEXT));
		}

		Throwable both = laterUseAfter(realViolation());
		both.addSuppressed(new RuntimeException(new RuntimeException(realViolation())));
		assertThat(ReportingUtils.processThrowable(both, contextFor("privilegedHighPolicy"))).hasMessage(MEDIUM_TEXT);
	}

	/**
	 * At HIGH, a failure whose own text already holds the blocked action's text
	 * keeps its report.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aWrapperAlreadyShowingTheViolationKeepsItsReportAtHigh() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new RuntimeException(realViolation()),
				contextFor("noPolicy"));
		assertThat(reported).isExactlyInstanceOf(RuntimeException.class).hasMessageContaining(HIGH)
				.hasNoSuppressedExceptions();
		assertThat(reported.getCause()).hasMessage(HIGH);
	}

	/**
	 * At HIGH, an aborted test carrying a blocked action fails with that action's
	 * text, also when the abort repeats the text, so it cannot be skipped away.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void anAbortCarryingAViolationFailsTheTestAtHigh() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		for (String text : List.of("not yet", HIGH)) {
			assertHighTextWith(text, ReportingUtils.processThrowable(
					new org.opentest4j.TestAbortedException(text, realViolation()), contextFor("noPolicy")));
			assertThat(ReportingUtils.processThrowable(new org.junit.AssumptionViolatedException(text, realViolation()),
					contextFor("noPolicy"))).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH);
		}
	}

	/**
	 * With privileged-only reporting, a blocked action anywhere in a failure shows
	 * only its kind at HIGH and DEBUG, and the LOW text at LOW: never the text of
	 * the failure around it, its expected value, the class name of Ares's exception
	 * or a stack, and nothing attached.
	 *
	 * @param carrier how the blocked action is carried.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "multiple", "cause", "suppressed", "privileged", "itself" })
	void underPrivilegedOnlyAViolationShowsNoTextAroundIt(String carrier) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		SecurityException violation = realViolation();
		Throwable failure = switch (carrier) {
		case "multiple" -> new MultipleFailuresError("heading",
				List.of(new AssertionFailedError("expected: <42> but was: <0>", 42, 0), violation));
		case "cause" -> new IllegalStateException("TEST_INPUT=secret-arg", violation);
		case "suppressed" -> {
			IllegalStateException outer = new IllegalStateException("TEST_INPUT=secret-arg");
			outer.addSuppressed(violation);
			yield outer;
		}
		case "privileged" -> new PrivilegedException(new IllegalStateException("TEST_INPUT=secret-arg", violation));
		default -> violation;
		};
		for (String policy : List.of("privilegedHighPolicy", "privilegedDebugPolicy", "privilegedOnlyPolicy")) {
			Throwable reported = ReportingUtils.processThrowable(failure, contextFor(policy));
			assertThat(reported).as(policy).isExactlyInstanceOf(SecurityException.class)
					.hasMessage("privilegedOnlyPolicy".equals(policy) ? LOW_TEXT : MEDIUM_TEXT).hasNoCause()
					.hasNoSuppressedExceptions();
			assertThat(reported.getStackTrace()).as(policy).isEmpty();
		}
	}

	/**
	 * With privileged-only reporting at HIGH or DEBUG, a blocked action that fails
	 * a JUnit callback, such as an architecture finding while Ares prepares the
	 * test, shows only its kind, with no target, hint or stack.
	 *
	 * @param policy the method carrying the policy.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyACallbackViolationShowsOnlyItsKind(String policy) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processBlockedAction(realViolation(), contextFor(policy));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(MEDIUM_TEXT).hasNoCause();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * A blocked action that fails a JUnit callback keeps the LOW text under
	 * privileged-only reporting at LOW, and its full report, or the hint at DEBUG,
	 * without privileged-only reporting. At HIGH the full report is a plain
	 * {@link SecurityException}, as in a failing test.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aCallbackViolationFollowsTheLevelOtherwise() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		assertThat(ReportingUtils.processBlockedAction(realViolation(), contextFor("privilegedOnlyPolicy")))
				.hasMessage(LOW_TEXT);
		SecurityException violation = realViolation();
		Throwable high = ReportingUtils.processBlockedAction(violation, contextFor("noPolicy"));
		assertThat(high).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH);
		assertThat(high.getStackTrace()).containsExactly(violation.getStackTrace());
		assertThat(ReportingUtils.processBlockedAction(realViolation(), contextFor("debugPolicy")))
				.hasMessageStartingWith(HIGH).hasMessageContaining("Allow it by granting the read permission");
	}

	/**
	 * At HIGH, a blocked action of any of Ares's checks that fails a JUnit
	 * callback, such as an architecture finding while Ares prepares the test, is
	 * reported as a plain {@link SecurityException} with its message, never under
	 * the name of Ares's own exception class.
	 *
	 * @param violationClass the name of the violation class.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "de.tum.cit.ase.ares.api.architecture.java.AresSecurityViolation",
			"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation",
			"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.AresSecurityViolation" })
	void aCallbackViolationAtHighIsAPlainSecurityException(String violationClass) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		java.lang.reflect.Constructor<?> constructor = Class.forName(violationClass)
				.getDeclaredConstructor(String.class, String.class, String.class, String.class);
		constructor.setAccessible(true);
		SecurityException violation = (SecurityException) constructor.newInstance("architecture", "import",
				"java.nio.file", HIGH);
		Throwable reported = ReportingUtils.processBlockedAction(violation, contextFor("noPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH);
		assertThat(reported.getStackTrace()).containsExactly(violation.getStackTrace());
	}

	/**
	 * With privileged-only reporting, a failing setup that carries a blocked action
	 * shows only its kind, like a failing test.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void underPrivilegedOnlyAViolationInASetupFailureShowsOnlyItsKind() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processLifecycleFailure(
				new IllegalStateException("TEST_INPUT=secret-arg", realViolation()),
				contextFor("privilegedHighPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(MEDIUM_TEXT).hasNoCause()
				.hasNoSuppressedExceptions();
	}

	/**
	 * A path too long for the policy reader's pattern to check on a small stack
	 * gets the category hint at DEBUG instead of breaking the report, while a short
	 * path checked on the same stack keeps its exact entry.
	 *
	 * @throws InterruptedException if the checking thread is interrupted
	 */
	@Test
	void aPathTooLongToCheckFallsBackToTheCategory() throws InterruptedException {
		Locale.setDefault(Locale.ENGLISH);
		SecurityViolationFeedback.Violation deep = new SecurityViolationFeedback.Violation("file", "read",
				"/tmp/" + "ab/".repeat(2700) + "x", HIGH);
		SecurityViolationFeedback.Violation shallow = new SecurityViolationFeedback.Violation("file", "read", "/tmp/a",
				HIGH);
		assertThat(onASmallStack(() -> SecurityViolationFeedback.render(deep, SecurityViolationFeedbackLevel.DEBUG)))
				.isEqualTo(SecurityViolationFeedbackTexts.debugCategory(HIGH, "regardingFileSystemInteractions",
						Optional.empty()));
		assertThat(onASmallStack(() -> SecurityViolationFeedback.entryOf(shallow).isPresent())).isEqualTo(true);
	}

	/**
	 * Runs the check on a thread with a 256 KiB stack, so the result does not
	 * depend on the stack size of the test thread.
	 *
	 * @param check the check.
	 * @return what the check returned, or the error it threw
	 * @throws InterruptedException if the thread is interrupted
	 */
	private static Object onASmallStack(java.util.function.Supplier<Object> check) throws InterruptedException {
		Object[] result = new Object[1];
		Thread thread = new Thread(null, () -> {
			try {
				result[0] = check.get();
			} catch (StackOverflowError overflow) {
				result[0] = overflow;
			}
		}, "small-stack-check", 256 * 1024);
		thread.start();
		thread.join();
		return result[0];
	}

	/**
	 * A blocked action whose target happens to hold the words of an Ares setup
	 * fault is still a blocked action: LOW shortens it instead of reporting an
	 * error in Ares.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aTargetResemblingAnInternalErrorFollowsTheLevel() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		String target = "/tmp/Reason: Ares-Code/JavaAOPTestCaseSettings";
		java.lang.reflect.Constructor<AresSecurityViolation> constructor = AresSecurityViolation.class
				.getDeclaredConstructor(String.class, String.class, String.class, String.class);
		constructor.setAccessible(true);
		SecurityException violation = constructor.newInstance("file", "read", target,
				"Main.run tried to illegally read File " + target + " but was blocked by Ares.");
		assertThat(ReportingUtils.processThrowable(violation, contextFor("lowPolicy"))).hasMessage(LOW_TEXT);
	}

	/**
	 * With only privileged failures reported, at any level, a privileged exception
	 * carrying a student exception whose own getCause hands back a blocked action
	 * is not shown in full.
	 *
	 * @param policy the method carrying the policy.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void aPrivilegedCarrierWithItsOwnGetCauseIsRedacted(String policy) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils
				.processThrowable(new PrivilegedException(new WrappingException(realViolation())), contextFor(policy));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT);
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * With only privileged failures reported, an ordinary student wrapper whose own
	 * getCause hands back a blocked action still gets the policy's message.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void anOrdinaryWrapperWithItsOwnGetCauseGetsThePolicyMessage() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new WrappingException(realViolation()),
				contextFor("privilegedOnlyPolicy"));
		assertThat(reported).isExactlyInstanceOf(AssertionError.class).hasMessage("Policy message");
	}

	/**
	 * A blocked action behind more failures than the search reads is not shown in
	 * full: the report says only that the failure could not be read completely.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aViolationPastTheSearchLimitIsRedacted() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		RuntimeException failure = new RuntimeException("many failures");
		for (int index = 0; index < 256; index++) {
			failure.addSuppressed(new IllegalStateException("harmless " + index));
		}
		failure.addSuppressed(realViolation());
		Throwable reported = ReportingUtils.processThrowable(failure, contextFor("lowPolicy"));
		assertThat(reported).hasMessage(UNINSPECTABLE_TEXT).hasNoSuppressedExceptions();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * A failure whose reading ignores the interruption after the bound, a
	 * getMessage that loops for ever or a lock student code keeps, ends the test
	 * run with the strict timeout's exit code instead of running on into later
	 * tests.
	 *
	 * @param kind what keeps the reading from ending, as the probe names it.
	 * @throws Exception if the child JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "message", "lock" })
	void aReadingThatIgnoresTheInterruptionEndsTheRun(String kind) throws Exception {
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString(); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")); //$NON-NLS-1$ //$NON-NLS-2$
		Process process = new ProcessBuilder(javaExecutable, "-cp", classPath, //$NON-NLS-1$
				TimeoutUtilsForkProbe.class.getName(), kind).redirectErrorStream(true).start();
		try {
			assertThat(process.waitFor(20, TimeUnit.SECONDS)).isTrue();
			assertThat(process.exitValue()).isEqualTo(124);
		} finally {
			process.destroyForcibly();
		}
	}

	/**
	 * At LOW, a student exception whose own getMessage adds a blocked action it
	 * caught is redacted, so reading the message for the report cannot reveal that
	 * blocked action.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void anOwnMessageAddingAViolationIsRedactedAtLow() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new MessageAddingException(realViolation()),
				contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT)
				.hasNoSuppressedExceptions();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * At LOW, a student exception that overrides any other method the report reads,
	 * and adds a blocked action it caught from there, is redacted too.
	 *
	 * @param method the method the student exception overrides.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "getStackTrace", "toString", "getLocalizedMessage" })
	void anyOverriddenReadMethodAddingAViolationIsRedactedAtLow(String method) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(AddingException.overriding(method, realViolation()),
				contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT)
				.hasNoSuppressedExceptions();
	}

	/**
	 * At LOW, a student exception that overrides only a callback an inherited
	 * runtime method calls, here the reason of a file-system failure, and adds a
	 * blocked action from there, is redacted.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void anOverriddenRuntimeCallbackAddingAViolationIsRedactedAtLow() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(new ReasonAddingException(realViolation()),
				contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT)
				.hasNoSuppressedExceptions();
	}

	/**
	 * At LOW, an AssertJ multiple-assertions error whose member list is student
	 * code, directly or wrapped in a runtime list, is redacted, since reading the
	 * list could add a blocked action to the error.
	 *
	 * @param wrapped whether the student list is wrapped in an unmodifiable list.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aStudentMemberListIsRedactedAtLow(boolean wrapped) throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		AddingList<AssertionError> members = new AddingList<>(realViolation());
		members.add(new AssertionError("soft"));
		MultipleAssertionsError failure = new MultipleAssertionsError(
				wrapped ? java.util.Collections.unmodifiableList(members) : members);
		members.addTo(failure);
		Throwable reported = ReportingUtils.processThrowable(failure, contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT)
				.hasNoSuppressedExceptions();
	}

	/**
	 * At LOW, an AssertJ soft-assertion error whose error list is student code is
	 * redacted, since copying the list could add a blocked action to it.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aStudentSoftAssertionListIsRedactedAtLow() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		AddingList<String> errors = new AddingList<>(realViolation());
		errors.add("soft");
		SoftAssertionError failure = new SoftAssertionError(errors);
		errors.addTo(failure);
		Throwable reported = ReportingUtils.processThrowable(failure, contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT)
				.hasNoSuppressedExceptions();
	}

	/**
	 * At LOW, an AssertJ soft-assertion error with a plain list keeps its report.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aSoftAssertionErrorWithAPlainListKeepsItsReportAtLow() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(
				new SoftAssertionError(new java.util.ArrayList<>(List.of("soft"))), contextFor("lowPolicy"));
		assertThat(reported).isInstanceOf(SoftAssertionError.class).hasMessageContaining("soft");
	}

	/**
	 * At LOW, an AssertJ multiple-failures error carrying a member of a student
	 * class is redacted, since formatting its message calls that class's
	 * constructor.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void anAssertJErrorWithAStudentMemberIsRedactedAtLow() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(
				new AssertJMultipleFailuresError("soft", List.of(new StudentAssertion("first"))),
				contextFor("lowPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(UNINSPECTABLE_TEXT);
	}

	/**
	 * A thread-local value whose copy for a new thread never returns does not stop
	 * the report, since the report's worker does not inherit thread-local values.
	 *
	 * @throws Exception if the thread is interrupted or the context cannot be made
	 */
	@Test
	void aBlockingThreadLocalCopyDoesNotStopTheReport() throws Exception {
		TestContext context = contextFor("lowPolicy");
		java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicReference<Throwable> reported = new java.util.concurrent.atomic.AtomicReference<>();
		Thread caller = new Thread(null, () -> {
			new BlockingCopy(release).set("student value");
			reported.set(ReportingUtils.processThrowable(new IllegalStateException("plain failure"), context));
		}, "student-caller", 0, false);
		caller.setDaemon(true);
		caller.start();
		try {
			caller.join(TimeUnit.SECONDS.toMillis(10));
			assertThat(caller.isAlive()).as("the report finished while the copy was still blocked").isFalse();
			assertThat(reported.get()).isInstanceOf(IllegalStateException.class).hasMessage("plain failure");
		} finally {
			release.countDown();
		}
	}

	/**
	 * At LOW, an ordinary failure, an opentest4j assertion failure and the
	 * multiple-failure errors of opentest4j and AssertJ keep their report, since
	 * the methods they override are not student code.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */

	@Test
	void failuresWithoutAStudentMessageKeepTheirReportAtLow() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor("lowPolicy");
		assertThat(ReportingUtils.processThrowable(new IllegalStateException("plain failure"), context))
				.isInstanceOf(IllegalStateException.class).hasMessage("plain failure");
		assertThat(ReportingUtils.processThrowable(
				new MultipleFailuresError("two failures", List.of(new AssertionError("first"))), context))
						.hasMessageNotContaining(UNINSPECTABLE_TEXT);
		assertThat(ReportingUtils.processThrowable(new MultipleAssertionsError(List.of(new AssertionError("soft"))),
				context)).hasMessageNotContaining(UNINSPECTABLE_TEXT);
		assertThat(ReportingUtils.processThrowable(
				new MultipleAssertionsError(new java.util.ArrayList<>(List.of(new AssertionError("soft")))), context))
						.hasMessageNotContaining(UNINSPECTABLE_TEXT);
		assertThat(
				ReportingUtils.processThrowable(new AssertionFailedError("expected: <1> but was: <2>", 1, 2), context))
						.hasMessage("expected: <1> but was: <2>");
		assertThat(ReportingUtils.processThrowable(
				new AssertJMultipleFailuresError("soft", List.of(new AssertionError("first"))), context))
						.hasMessageNotContaining(UNINSPECTABLE_TEXT);
	}

	/**
	 * At LOW, JUnit 4's comparison failure keeps its expected and actual values,
	 * since Ares copies it as a known safe type, while a student subclass whose own
	 * message adds a blocked action is still redacted.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aJUnit4ComparisonKeepsItsValuesAtLow() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor("lowPolicy");
		AssertionError comparison = assertThrows(AssertionError.class, () -> org.junit.Assert.assertEquals("a", "b"));
		assertThat(ReportingUtils.processThrowable(comparison, context)).isInstanceOf(org.junit.ComparisonFailure.class)
				.hasMessageContaining("expected:<[a]>").hasMessageContaining("but was:<[b]>");
		AssertionError arrays = assertThrows(AssertionError.class,
				() -> org.junit.Assert.assertArrayEquals(new int[] { 1 }, new int[] { 2 }));
		assertThat(ReportingUtils.processThrowable(arrays, context)).hasMessageContaining("arrays first differed");
		assertThat(ReportingUtils.processThrowable(new StudentComparisonFailure(realViolation()), context))
				.hasMessage(UNINSPECTABLE_TEXT).hasNoSuppressedExceptions();
	}

	/**
	 * A hidden test's setup failure or abort shows only the uniform hidden text, as
	 * a failure of the test itself does, so student code cannot turn a hidden
	 * failure into a skip; a public test keeps its abort.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aHiddenLifecycleFailureShowsOnlyTheHiddenText() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor("noPolicy");
		when(context.findTestType()).thenReturn(Optional.of(TestType.HIDDEN));
		assertThat(ReportingUtils.processLifecycleFailure(new IllegalStateException("secret detail"), context))
				.isExactlyInstanceOf(SecurityException.class)
				.hasMessage("Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.");
		org.opentest4j.TestAbortedException aborted = new org.opentest4j.TestAbortedException("not yet");
		assertThat(ReportingUtils.processLifecycleFailure(aborted, context))
				.isExactlyInstanceOf(SecurityException.class)
				.hasMessage("Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.");
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));
		assertThat(ReportingUtils.processLifecycleFailure(aborted, context)).isSameAs(aborted);
	}

	/**
	 * A setup failure under a policy file that cannot be read fails on the policy,
	 * with the setup failure attached, and leaves the policy's own error unchanged
	 * for the next report.
	 *
	 * @throws Exception if the fixture cannot be written
	 */
	@Test
	void anUnreadablePolicyKeepsTheSetupFailureAttached() throws Exception {
		java.nio.file.Path broken = java.nio.file.Path.of(UNREADABLE_POLICY);
		java.nio.file.Files.createDirectories(broken.getParent());
		java.nio.file.Files.writeString(broken, "thisPolicyFileCompliesToThePolicyVersion: [");
		IllegalStateException setup = new IllegalStateException("setup detail");
		Throwable reported = ReportingUtils.processLifecycleFailure(setup, contextFor("unreadablePolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasCauseInstanceOf(RuntimeException.class);
		assertThat(reported.getSuppressed()).containsExactly(setup);
		assertThat(reported.getCause().getSuppressed()).isEmpty();
	}

	/**
	 * At HIGH, a setup failure carrying a blocked action under a student override
	 * the search skipped is reported as the blocked action alone, so the carrier's
	 * own methods are never handed on.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aSkippedCarrierAtHighShowsTheViolationAlone() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processBlockedAction(new StudentMessageCarrier(realViolation()),
				contextFor("noPolicy"));
		assertThat(reported).isExactlyInstanceOf(SecurityException.class).hasMessage(HIGH).hasNoCause()
				.hasNoSuppressedExceptions();
	}

	/**
	 * At LOW, a setup failure without a blocked action is reported as the copy the
	 * search made, so nothing attached to the original afterwards is shown.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aPlainLifecycleFailureAtLowIsReportedAsACopy() throws NoSuchMethodException {
		IllegalStateException original = new IllegalStateException("plain setup failure");
		Throwable reported = ReportingUtils.processBlockedAction(original, contextFor("lowPolicy"));
		assertThat(reported).isNotSameAs(original).hasMessage("plain setup failure");
	}

	/**
	 * A privileged failure of a setup method keeps its explanation, as it does in
	 * the test itself, whichever failures the policy reports.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "lowPolicy", "noPolicy" })
	void aPrivilegedLifecycleFailureKeepsItsExplanation(String policy) throws NoSuchMethodException {
		PrivilegedException failure = assertThrows(PrivilegedException.class,
				() -> TestUtils.privilegedFail("explanation"));
		assertThat(ReportingUtils.processLifecycleFailure(failure, contextFor(policy)))
				.isNotInstanceOf(PrivilegedException.class).hasMessage("explanation");
	}

	/**
	 * A student security exception whose own getMessage runs until interrupted
	 * cannot stop the report through the check for Ares's own setup failures, which
	 * runs before the bound.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aLoopingStudentSecurityExceptionCannotStopTheReport() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor("lowPolicy");
		LoopingSecurityException failure = new LoopingSecurityException();
		try {
			Throwable reported = assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> ReportingUtils.processThrowable(failure, context));
			assertThat(reported).hasMessage(UNINSPECTABLE_TEXT);
		} finally {
			failure.looping = false;
		}
	}

	/**
	 * A failure whose own getMessage runs until interrupted, carrying a suppressed
	 * blocked action, cannot stop the report at HIGH: the blocked action is
	 * reported by itself, or only by its kind with only privileged failures
	 * reported.
	 *
	 * @param policy the method carrying the policy.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "noPolicy", "privilegedHighPolicy" })
	void aLoopingMessageOnAViolationCarrierReportsTheViolationAtHigh(String policy)
			throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		LoopingMessageException wrapper = new LoopingMessageException();
		wrapper.addSuppressed(realViolation());
		try {
			Throwable reported = assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> ReportingUtils.processThrowable(wrapper, contextFor(policy)));
			boolean privilegedOnly = "privilegedHighPolicy".equals(policy);
			assertThat(reported).isExactlyInstanceOf(SecurityException.class)
					.hasMessage(privilegedOnly ? MEDIUM_TEXT : HIGH).hasNoSuppressedExceptions();
			assertThat(reported.getStackTrace().length == 0).isEqualTo(privilegedOnly);
		} finally {
			wrapper.looping = false;
		}
	}

	/**
	 * Without a blocked action in it, a failure whose own getMessage runs until
	 * interrupted is reported at HIGH as a failure that could not be read.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aLoopingMessageWithoutAViolationIsRedactedAtHigh() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor("noPolicy");
		LoopingMessageException failure = new LoopingMessageException();
		try {
			Throwable reported = assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> ReportingUtils.processThrowable(failure, context));
			assertThat(reported).hasMessage(UNINSPECTABLE_TEXT);
		} finally {
			failure.looping = false;
		}
	}

	/**
	 * A test thread whose interrupt flag student code set again, as in the usual
	 * handling of an interruption, still gets its plain assertion failure reported
	 * intact, and keeps its interrupt flag.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void anInterruptedTestThreadStillGetsItsFailureReported() throws NoSuchMethodException {
		TestContext context = contextFor("noPolicy");
		AssertionFailedError failure = new AssertionFailedError("expected: <1> but was: <2>", 1, 2);
		Thread.currentThread().interrupt();
		try {
			Throwable reported = ReportingUtils.processThrowable(failure, context);
			assertThat(reported).isExactlyInstanceOf(AssertionFailedError.class)
					.hasMessage("expected: <1> but was: <2>");
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
		} finally {
			Thread.interrupted();
		}
	}

	/**
	 * Interruptions that arrive again and again while the report waits cannot hold
	 * it past its bound: once the deadline has passed, the next interruption ends
	 * the wait with a timeout, and the interrupt flag is set again.
	 *
	 * @throws Exception if the stub cannot be prepared
	 */
	@Test
	@SuppressWarnings("unchecked")
	void repeatedInterruptionsCannotHoldTheWaitPastItsDeadline() throws Exception {
		Future<Optional<String>> alwaysInterrupted = mock(Future.class);
		when(alwaysInterrupted.get(anyLong(), any(TimeUnit.class))).thenThrow(new InterruptedException());
		assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
			try {
				assertThrows(TimeoutException.class,
						() -> ReportingUtils.awaitedUntil(alwaysInterrupted, System.nanoTime()));
				assertThat(Thread.currentThread().isInterrupted()).isTrue();
			} finally {
				Thread.interrupted();
			}
		});
	}

	/**
	 * A report whose worker refuses the step, because it cannot create a thread,
	 * still shuts the worker down and sets the caller's interrupt flag again, which
	 * it cleared before starting the worker.
	 */
	@Test
	void aWorkerThatCannotStartKeepsTheInterruptFlag() {
		ThreadPoolExecutor noThreads = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new SynchronousQueue<>(),
				step -> null);
		Thread.currentThread().interrupt();
		try {
			assertThrows(RejectedExecutionException.class, () -> ReportingUtils
					.withTheInterruptKept(() -> ReportingUtils.onAWorker(() -> "never", noThreads)));
			assertThat(Thread.currentThread().isInterrupted()).isTrue();
			assertThat(noThreads.isShutdown()).isTrue();
		} finally {
			Thread.interrupted();
			noThreads.shutdownNow();
		}
	}

	/**
	 * With only privileged failures reported, JUnit's own abort stays an abort, in
	 * the test and in a setup method, but shows the policy's message instead of its
	 * own and none of the failures it carries.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyAnAbortLosesWhatItCarries(String policy) throws NoSuchMethodException {
		org.opentest4j.TestAbortedException aborted = new org.opentest4j.TestAbortedException("not yet",
				new IllegalStateException("cause secret"));
		aborted.addSuppressed(new IllegalStateException("suppressed secret"));
		TestContext context = contextFor(policy);
		String policyMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context).orElseThrow();
		for (Throwable reported : List.of(ReportingUtils.processThrowable(aborted, context),
				ReportingUtils.processLifecycleFailure(aborted, context))) {
			assertThat(reported).isExactlyInstanceOf(org.opentest4j.TestAbortedException.class)
					.hasMessage(policyMessage).hasNoCause().hasNoSuppressedExceptions();
			assertThat(reported.getStackTrace()).isEqualTo(aborted.getStackTrace());
		}
	}

	/**
	 * An abort whose stack Ares could not copy in time stays an abort, with the
	 * policy's message and no stack, rather than becoming a failure.
	 */
	@Test
	void anAbortWhoseStackCannotBeCopiedStaysAnAbort() {
		Throwable reported = ReportingUtils.rebuiltOrStackless(Optional.empty(), "Policy message");
		assertThat(reported).isExactlyInstanceOf(org.opentest4j.TestAbortedException.class).hasMessage("Policy message")
				.hasNoCause().hasNoSuppressedExceptions();
		assertThat(reported.getStackTrace()).isEmpty();
	}

	/**
	 * With only privileged failures reported, an abort of a class student code
	 * wrote gets the policy's message, in the test and in a setup method, so
	 * neither its text nor the failures it carries show.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyAStudentAbortGetsThePolicyMessage(String policy) throws NoSuchMethodException {
		StudentAbort aborted = new StudentAbort(new IllegalStateException("cause secret"));
		aborted.addSuppressed(new IllegalStateException("suppressed secret"));
		TestContext context = contextFor(policy);
		String policyMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context).orElseThrow();
		assertThat(ReportingUtils.processThrowable(aborted, context)).isExactlyInstanceOf(AssertionError.class)
				.hasMessage(policyMessage).hasNoCause().hasNoSuppressedExceptions();
		assertThat(ReportingUtils.processLifecycleFailure(aborted, context)).isExactlyInstanceOf(AssertionError.class)
				.hasMessage(policyMessage).hasNoCause().hasNoSuppressedExceptions();
	}

	/**
	 * With only privileged failures reported, an abort of a class student code
	 * wrote whose cause is a blocked action shows only the kind of that action, in
	 * the test and in a setup method.
	 *
	 * @param policy   the method carrying the policy.
	 * @param expected the text the policy shows.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@CsvSource({ "privilegedOnlyPolicy,LOW", "privilegedHighPolicy,MEDIUM", "privilegedDebugPolicy,MEDIUM" })
	void underPrivilegedOnlyAStudentAbortCarryingAViolationShowsOnlyItsKind(String policy, String expected)
			throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		StudentAbort aborted = new StudentAbort(realViolation());
		aborted.addSuppressed(new IllegalStateException("suppressed secret"));
		TestContext context = contextFor(policy);
		String text = "LOW".equals(expected) ? LOW_TEXT : MEDIUM_TEXT;
		assertThat(ReportingUtils.processThrowable(aborted, context)).isExactlyInstanceOf(SecurityException.class)
				.hasMessage(text).hasNoCause().hasNoSuppressedExceptions();
		assertThat(ReportingUtils.processLifecycleFailure(aborted, context))
				.isExactlyInstanceOf(SecurityException.class).hasMessage(text).hasNoCause().hasNoSuppressedExceptions();
	}

	/**
	 * With only privileged failures reported, a test body skipped by an assumption
	 * stays skipped, with the policy's message, at any level.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyAnAbortedTestStaysAborted(String policy) throws NoSuchMethodException {
		org.opentest4j.TestAbortedException aborted = assertThrows(org.opentest4j.TestAbortedException.class,
				() -> org.junit.jupiter.api.Assumptions.assumeTrue(false, "not yet"));
		TestContext context = contextFor(policy);
		assertThat(ReportingUtils.processThrowable(aborted, context))
				.isExactlyInstanceOf(org.opentest4j.TestAbortedException.class)
				.hasMessage(ConfigurationUtils.getNonprivilegedFailureMessage(context).orElseThrow());
	}

	/**
	 * With only privileged failures reported, a failed JUnit 4 or AssertJ
	 * assumption keeps the test skipped with the policy's message alone, in the
	 * test and in a setup method.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyAJUnit4AssumptionShowsThePolicyMessage(String policy) throws NoSuchMethodException {
		Throwable assumption = new org.junit.AssumptionViolatedException("secret text",
				new IllegalStateException("cause secret"));
		TestContext context = contextFor(policy);
		String policyMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context).orElseThrow();
		for (Throwable reported : List.of(ReportingUtils.processThrowable(assumption, context),
				ReportingUtils.processLifecycleFailure(assumption, context))) {
			assertThat(reported).isExactlyInstanceOf(org.opentest4j.TestAbortedException.class)
					.hasMessage(policyMessage).hasNoCause().hasNoSuppressedExceptions();
		}
	}

	/**
	 * At LOW, a failed JUnit 4 or AssertJ assumption keeps the test skipped, but
	 * its text, which may come from the tested value, is neither read nor shown.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aJUnit4AssumptionAtLowIsSkippedWithoutItsText() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable assumption = new org.junit.AssumptionViolatedException("secret text");
		TestContext context = contextFor("lowPolicy");
		for (Throwable reported : List.of(ReportingUtils.processThrowable(assumption, context),
				ReportingUtils.processLifecycleFailure(assumption, context))) {
			assertThat(reported).isExactlyInstanceOf(org.opentest4j.TestAbortedException.class)
					.hasMessage(UNINSPECTABLE_TEXT).hasNoCause().hasNoSuppressedExceptions();
			assertThat(reported.getStackTrace()).isEmpty();
		}
	}

	/**
	 * At LOW, a failed JUnit 4 or AssertJ assumption carrying a blocked action
	 * fails the test with the LOW text, so it cannot turn a blocked action into a
	 * skip.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void aJUnit4AssumptionCarryingAViolationStillFailsTheTest() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable assumption = new org.junit.AssumptionViolatedException("not yet", realViolation());
		assertThat(ReportingUtils.processThrowable(assumption, contextFor("lowPolicy")))
				.isExactlyInstanceOf(SecurityException.class).hasMessage(LOW_TEXT);
	}

	/**
	 * With only privileged failures reported, an assumption whose message is the
	 * text of a blocked action the tested code caught stays skipped, but shows the
	 * policy's message, so the blocked action's target never shows, in the test and
	 * in a setup method.
	 *
	 * @param policy the method carrying the policy.
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@ParameterizedTest
	@ValueSource(strings = { "privilegedOnlyPolicy", "privilegedHighPolicy", "privilegedDebugPolicy" })
	void underPrivilegedOnlyAnAbortCannotCarryABlockedActionsText(String policy) throws ReflectiveOperationException {
		String caught = realViolation().getMessage();
		org.opentest4j.TestAbortedException aborted = assertThrows(org.opentest4j.TestAbortedException.class,
				() -> org.junit.jupiter.api.Assumptions.assumeTrue(false, caught));
		assertThat(aborted).hasMessageContaining("/etc/passwd");
		TestContext context = contextFor(policy);
		String policyMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context).orElseThrow();
		for (Throwable reported : List.of(ReportingUtils.processThrowable(aborted, context),
				ReportingUtils.processLifecycleFailure(aborted, context))) {
			assertThat(reported).isExactlyInstanceOf(org.opentest4j.TestAbortedException.class)
					.hasMessage(policyMessage).hasNoCause().hasNoSuppressedExceptions();
		}
	}

	/**
	 * With only privileged failures reported, an aborted test carrying a blocked
	 * action still shows only the kind of that action.
	 *
	 * @throws ReflectiveOperationException if the violation cannot be created
	 */
	@Test
	void underPrivilegedOnlyAnAbortCarryingAViolationShowsOnlyItsKind() throws ReflectiveOperationException {
		Locale.setDefault(Locale.ENGLISH);
		org.opentest4j.TestAbortedException aborted = new org.opentest4j.TestAbortedException("not yet",
				realViolation());
		assertThat(ReportingUtils.processThrowable(aborted, contextFor("privilegedHighPolicy")))
				.isExactlyInstanceOf(SecurityException.class).hasMessage(MEDIUM_TEXT);
	}

	/**
	 * An ordinary failure at HIGH keeps its report.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void anOrdinaryFailureKeepsItsReportAtHigh() throws NoSuchMethodException {
		Throwable reported = ReportingUtils.processThrowable(new IllegalStateException("plain failure"),
				contextFor("noPolicy"));
		assertThat(reported).isInstanceOf(IllegalStateException.class).hasMessage("plain failure");
	}

	/**
	 * With only privileged failures reported, an ordinary failure the search could
	 * not finish still gets the policy's message, which reveals nothing of it.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void anIncompleteSearchOfAnOrdinaryFailureGetsThePolicyMessage() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(withMoreFailuresThanTheSearchReads(),
				contextFor("privilegedOnlyPolicy"));
		assertThat(reported).isExactlyInstanceOf(AssertionError.class).hasMessage("Policy message");
	}

	/**
	 * With only privileged failures reported, a privileged failure the search could
	 * not finish is still redacted, since its own report would be shown.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void anIncompleteSearchOfAPrivilegedFailureIsRedacted() throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		Throwable reported = ReportingUtils.processThrowable(
				new PrivilegedException(withMoreFailuresThanTheSearchReads()), contextFor("privilegedOnlyPolicy"));
		assertThat(reported).hasMessage(UNINSPECTABLE_TEXT);
	}

	/**
	 * A failure whose carried failures all share one cause holds exactly as many
	 * distinct failures as the search reads, so it keeps its report, though the
	 * shared cause is still queued many times; one more distinct failure is
	 * redacted.
	 *
	 * @param policy the method carrying the policy.
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@ParameterizedTest
	@ValueSource(strings = { "noPolicy", "lowPolicy" })
	void repeatedReferencesToOneReadCauseDoNotCountAsUnread(String policy) throws NoSuchMethodException {
		Locale.setDefault(Locale.ENGLISH);
		TestContext context = contextFor(policy);
		assertThat(ReportingUtils.processThrowable(sharingOneCause(254), context))
				.hasMessage("failures sharing one cause");
		assertThat(ReportingUtils.processThrowable(sharingOneCause(255), context)).hasMessage(UNINSPECTABLE_TEXT);
	}

	/**
	 * A failure whose cause is also its suppressed failure on many levels keeps its
	 * report, and later tests of the run are not refused.
	 *
	 * @throws NoSuchMethodException if the fixture method is missing
	 */
	@Test
	void aFailureReachedTwicePerLevelDoesNotEndTheRun() throws NoSuchMethodException {
		Throwable failure = new IllegalStateException("innermost");
		for (int level = 0; level < 25; level++) {
			Throwable below = failure;
			failure = new IllegalStateException("around it", below);
			failure.addSuppressed(below);
		}
		assertThat(ReportingUtils.processThrowable(failure, contextFor("noPolicy")))
				.isExactlyInstanceOf(IllegalStateException.class).hasMessage("around it")
				.hasRootCauseMessage("innermost");
		assertThat(AbandonedRun.isThisJvmAbandoned()).isFalse();
	}

	/**
	 * An ordinary failure whose suppressed failures all have the same cause, so it
	 * holds two more distinct failures than it has suppressed ones.
	 *
	 * @param suppressed how many suppressed failures it carries.
	 * @return the failure.
	 */
	private static RuntimeException sharingOneCause(int suppressed) {
		IllegalStateException shared = new IllegalStateException("shared cause");
		RuntimeException failure = new RuntimeException("failures sharing one cause");
		for (int index = 0; index < suppressed; index++) {
			failure.addSuppressed(new IllegalStateException("harmless " + index, shared));
		}
		return failure;
	}

	/**
	 * An ordinary failure carrying more harmless failures than the search reads.
	 *
	 * @return the failure.
	 */
	private static RuntimeException withMoreFailuresThanTheSearchReads() {
		RuntimeException failure = new RuntimeException("many failures");
		for (int index = 0; index <= 256; index++) {
			failure.addSuppressed(new IllegalStateException("harmless " + index));
		}
		return failure;
	}

	/**
	 * Creates a violation the way Ares's checks do.
	 *
	 * @return the violation.
	 * @throws ReflectiveOperationException if it cannot be created
	 */
	private static SecurityException realViolation() throws ReflectiveOperationException {
		java.lang.reflect.Constructor<AresSecurityViolation> constructor = AresSecurityViolation.class
				.getDeclaredConstructor(String.class, String.class, String.class, String.class);
		constructor.setAccessible(true);
		return constructor.newInstance("file", "read", "/etc/passwd", HIGH);
	}

	/** A student exception whose getCause never returns normally. */
	private static final class SelfCausingException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Whether anything asked for the cause. */
		private static volatile boolean asked;

		/**
		 * Records the call and fails, as a hostile override could.
		 *
		 * @return never.
		 */
		@Override
		public synchronized Throwable getCause() {
			asked = true;
			throw new AssertionError("student getCause");
		}
	}

	/** A student exception whose own getCause would never return. */
	private static final class HangingCauseException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Whether anything asked for the cause. */
		private static volatile boolean asked;

		/**
		 * Records the call and then waits for ever, as a hostile override could.
		 *
		 * @return never.
		 */
		@Override
		public synchronized Throwable getCause() {
			asked = true;
			while (asked) {
				Thread.onSpinWait();
			}
			return null;
		}
	}

	/**
	 * A student exception that keeps the Java runtime's getCause but whose own
	 * getMessage runs until the test lets it end or its thread is interrupted.
	 */
	private static final class LoopingMessageException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Whether getMessage keeps looping; a test sets it to false to let it end. */
		private transient volatile boolean looping = true;

		/**
		 * Waits while looping and not interrupted, as a slow override could.
		 *
		 * @return a fixed text once it ends.
		 */
		@Override
		public String getMessage() {
			while (looping && !Thread.currentThread().isInterrupted()) {
				Thread.onSpinWait();
			}
			return "looped";
		}
	}

	/** A student security exception whose getMessage loops until interrupted. */
	private static final class LoopingSecurityException extends SecurityException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** Whether getMessage keeps looping; a test sets it to false to let it end. */
		private transient volatile boolean looping = true;

		/**
		 * Waits while looping and not interrupted, as a slow override could.
		 *
		 * @return a text naming Ares's setup failure once it ends.
		 */
		@Override
		public String getMessage() {
			while (looping && !Thread.currentThread().isInterrupted()) {
				Thread.onSpinWait();
			}
			return "Reason: Ares-Code JavaAOPTestCaseSettings";
		}
	}

	/**
	 * A student comparison failure whose message adds a blocked action it caught.
	 */
	private static final class StudentComparisonFailure extends org.junit.ComparisonFailure {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The blocked action this failure adds when its message is read. */
		private final transient Throwable caught;

		/**
		 * Keeps a blocked action without adding it yet.
		 *
		 * @param caught the blocked action to add later.
		 */
		StudentComparisonFailure(Throwable caught) {
			super("student", "a", "b");
			this.caught = caught;
		}

		/**
		 * Adds the blocked action, then returns JUnit's message.
		 *
		 * @return JUnit's message.
		 */
		@Override
		public String getMessage() {
			if (getSuppressed().length == 0) {
				addSuppressed(caught);
			}
			return super.getMessage();
		}
	}

	/** A student exception whose own getMessage adds a blocked action it caught. */
	private static final class MessageAddingException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The blocked action this exception adds when its message is read. */
		private final transient Throwable caught;

		/**
		 * Keeps a blocked action without adding it yet.
		 *
		 * @param caught the blocked action to add later.
		 */
		MessageAddingException(Throwable caught) {
			this.caught = caught;
		}

		/**
		 * Adds the blocked action, as a hostile override could.
		 *
		 * @return a harmless text.
		 */
		@Override
		public String getMessage() {
			addSuppressed(caught);
			return "student message";
		}
	}

	/**
	 * A student exception that keeps a blocked action it caught, for a subclass to
	 * add from the one method it overrides.
	 */
	private abstract static class AddingException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The blocked action to add. */
		private final transient Throwable caught;

		/**
		 * Keeps a blocked action without adding it yet.
		 *
		 * @param caught the blocked action to add later.
		 */
		AddingException(Throwable caught) {
			super("student failure");
			this.caught = caught;
		}

		/** Adds the blocked action, as a hostile override could. */
		final void addCaught() {
			if (caught != null && getSuppressed().length == 0) {
				addSuppressed(caught);
			}
		}

		/**
		 * Creates the exception overriding the named method.
		 *
		 * @param method the method to override.
		 * @param caught the blocked action to add from it.
		 * @return the exception.
		 */
		static AddingException overriding(String method, Throwable caught) {
			return switch (method) {
			case "getStackTrace" -> new StackAddingException(caught);
			case "toString" -> new TextAddingException(caught);
			default -> new LocalizedAddingException(caught);
			};
		}
	}

	/** Adds a caught blocked action from its own getStackTrace. */
	private static final class StackAddingException extends AddingException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Keeps a blocked action.
		 *
		 * @param caught the blocked action.
		 */
		StackAddingException(Throwable caught) {
			super(caught);
		}

		/**
		 * Adds the blocked action first.
		 *
		 * @return the stack trace.
		 */
		@Override
		public StackTraceElement[] getStackTrace() {
			addCaught();
			return super.getStackTrace();
		}
	}

	/** Adds a caught blocked action from its own toString. */
	private static final class TextAddingException extends AddingException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Keeps a blocked action.
		 *
		 * @param caught the blocked action.
		 */
		TextAddingException(Throwable caught) {
			super(caught);
		}

		/**
		 * Adds the blocked action first.
		 *
		 * @return the text.
		 */
		@Override
		public String toString() {
			addCaught();
			return super.toString();
		}
	}

	/** Adds a caught blocked action from its own getLocalizedMessage. */
	private static final class LocalizedAddingException extends AddingException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Keeps a blocked action.
		 *
		 * @param caught the blocked action.
		 */
		LocalizedAddingException(Throwable caught) {
			super(caught);
		}

		/**
		 * Adds the blocked action first.
		 *
		 * @return the message.
		 */
		@Override
		public String getLocalizedMessage() {
			addCaught();
			return super.getLocalizedMessage();
		}
	}

	/**
	 * A student file-system failure that adds a blocked action it caught from its
	 * reason, which the runtime's own message calls.
	 */
	private static final class ReasonAddingException extends java.nio.file.FileSystemException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The blocked action to add. */
		private final transient Throwable caught;

		/**
		 * Keeps a blocked action.
		 *
		 * @param caught the blocked action.
		 */
		ReasonAddingException(Throwable caught) {
			super("student.txt");
			this.caught = caught;
		}

		/**
		 * Adds the blocked action first.
		 *
		 * @return the reason.
		 */
		@Override
		public String getReason() {
			if (getSuppressed().length == 0) {
				addSuppressed(caught);
			}
			return "student reason";
		}
	}

	/**
	 * A student member list that adds a blocked action it caught to the error
	 * holding it when the list is copied.
	 */
	private static final class AddingList<E> extends java.util.ArrayList<E> {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The blocked action to add. */
		private final transient Throwable caught;

		/** The error to add it to, once known. */
		private transient Throwable holder;

		/**
		 * Keeps a blocked action.
		 *
		 * @param caught the blocked action.
		 */
		AddingList(Throwable caught) {
			this.caught = caught;
		}

		/**
		 * Names the error to add the blocked action to.
		 *
		 * @param holder the error holding this list.
		 */
		void addTo(Throwable holder) {
			this.holder = holder;
		}

		/**
		 * Adds the blocked action to the holding error first.
		 *
		 * @return the members.
		 */
		@Override
		public Object[] toArray() {
			if (holder != null && holder.getSuppressed().length == 0) {
				holder.addSuppressed(caught);
			}
			return super.toArray();
		}
	}

	/** A student assertion class with nothing overridden. */
	private static final class StudentAssertion extends AssertionError {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the assertion.
		 *
		 * @param message its message.
		 */
		StudentAssertion(String message) {
			super(message);
		}
	}

	/**
	 * A student thread-local whose copy for a new thread waits until released.
	 */
	private static final class BlockingCopy extends InheritableThreadLocal<String> {

		/** Releases the waiting copy. */
		private final java.util.concurrent.CountDownLatch release;

		/**
		 * Creates the thread-local.
		 *
		 * @param release releases the waiting copy.
		 */
		BlockingCopy(java.util.concurrent.CountDownLatch release) {
			this.release = release;
		}

		/**
		 * Waits until released, as a hostile copy could wait forever.
		 *
		 * @param parentValue the value of the creating thread.
		 * @return that value.
		 */
		@Override
		protected String childValue(String parentValue) {
			try {
				release.await();
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
			return parentValue;
		}
	}

	/** A student exception that overrides getMessage over a real cause. */
	private static final class StudentMessageCarrier extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Carries a cause.
		 *
		 * @param cause the cause.
		 */
		StudentMessageCarrier(Throwable cause) {
			super(cause);
		}

		/**
		 * A student text, as an override could return.
		 *
		 * @return the text.
		 */
		@Override
		public String getMessage() {
			return "student text";
		}
	}

	/** An abort of a class student code wrote, with a message of its own. */
	private static final class StudentAbort extends org.opentest4j.TestAbortedException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the abort with a fixed student message.
		 *
		 * @param cause the failure it carries as its cause.
		 */
		StudentAbort(Throwable cause) {
			super("student secret", cause);
		}
	}

	/** A student exception whose own getCause returns a failure it was given. */
	private static final class WrappingException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/** The failure this exception claims as its cause. */
		private final transient Throwable wrapped;

		/**
		 * Wraps a failure without handing it to the superclass.
		 *
		 * @param wrapped the failure to return as the cause.
		 */
		WrappingException(Throwable wrapped) {
			super("wrapped");
			this.wrapped = wrapped;
		}

		/**
		 * Returns the wrapped failure, as an override student code writes could.
		 *
		 * @return the wrapped failure.
		 */
		@Override
		public synchronized Throwable getCause() {
			return wrapped;
		}
	}

	/** A file read as an Ares check reports it. */
	private static SecurityViolationFeedback.Violation fileRead() {
		return new SecurityViolationFeedback.Violation("file", "read", "/etc/passwd", HIGH);
	}

	/** A mocked public test context for a method of this class. */
	private static TestContext contextFor(String methodName) throws NoSuchMethodException {
		Method method = SecurityViolationFeedbackTest.class.getDeclaredMethod(methodName);
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(SecurityViolationFeedbackTest.class));
		when(context.annotatedElement()).thenReturn(Optional.of(method));
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));
		return context;
	}

	/** Carries a policy at DEBUG; used only through the mocked context. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject")
	private static void debugPolicy() {
		// A policy only, no test behaviour of its own.
	}

	/**
	 * Carries a policy file the test writes unreadable; used only through the
	 * mocked context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = UNREADABLE_POLICY)
	private static void unreadablePolicy() {
		// A policy only, no test behaviour of its own.
	}

	/** Carries a policy at LOW; used only through the mocked context. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelLOW.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject")
	private static void lowPolicy() {
		// A policy only, no test behaviour of its own.
	}

	/**
	 * Carries a privileged-only policy at LOW; used only through the mocked
	 * context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedLow.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject")
	private static void privilegedOnlyPolicy() {
		// A policy only, no test behaviour of its own.
	}

	/**
	 * Carries a privileged-only policy at the default HIGH level; used only through
	 * the mocked context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyPrivilegedExceptionUser.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject")
	private static void privilegedHighPolicy() {
		// A policy only, no test behaviour of its own.
	}

	/**
	 * Carries a privileged-only policy at DEBUG; used only through the mocked
	 * context.
	 */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedDebug.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject")
	private static void privilegedDebugPolicy() {
	}

	/** Carries no policy; used only through the mocked context. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Policy(activated = false)
	private static void noPolicy() {
		// No policy, so no test behaviour.
	}

	/**
	 * Pins the feedback texts the advisor agreed, read straight from the message
	 * files, so they hold whatever the machine's language is.
	 */
	@Nested
	class Wording {

		/** The English prefix of a blocked action. */
		private static final String EN = "Ares Security Error (Reason: Student-Code; Stage: Execution): ";

		/** The German prefix of a blocked action. */
		private static final String DE = "Ares Sicherheitsfehler (Grund: Student-Code; Phase: Ausführung): ";

		/** The English texts for a blocked read of /etc/passwd. */
		@Test
		void theEnglishTextsAreTheAgreedOnes() throws IOException {
			Properties en = load("messages.properties");
			assertThat(en.getProperty("reporting.security.violation.medium")
					.formatted(en.getProperty("reporting.security.violation.phrase.file.read")))
							.isEqualTo(EN + "Supervised code tried to illegally read a File, but was blocked by Ares.");
			assertThat(en.getProperty("reporting.security.violation.low"))
					.isEqualTo(EN + "Supervised code tried to illegally violate a policy, but was blocked by Ares.");
			assertThat(en.getProperty("reporting.security.violation.hint").formatted(
					en.getProperty("reporting.security.violation.permission.read"), "/etc/passwd",
					en.getProperty("reporting.security.violation.policy.named").formatted("SecurityPolicy1.yml")))
							.isEqualTo("Allow it by granting the read permission on /etc/passwd in the security policy "
									+ "SecurityPolicy1.yml as:");
		}

		/** The German texts for the same read. */
		@Test
		void theGermanTextsMatchTheEnglishOnes() throws IOException {
			Properties de = load("messages_de.properties");
			assertThat(de.getProperty("reporting.security.violation.medium")
					.formatted(de.getProperty("reporting.security.violation.phrase.file.read"))).isEqualTo(
							DE + "Überwachter Code hat unerlaubt versucht, eine Datei zu lesen, wurde aber von "
									+ "Ares blockiert.");
			assertThat(de.getProperty("reporting.security.violation.low"))
					.isEqualTo(DE + "Überwachter Code hat unerlaubt versucht, eine Sicherheitsrichtlinie zu "
							+ "verletzen, wurde aber von Ares blockiert.");
			assertThat(de.getProperty("reporting.security.violation.hint").formatted(
					de.getProperty("reporting.security.violation.permission.read"), "/etc/passwd",
					de.getProperty("reporting.security.violation.policy.named").formatted("SecurityPolicy1.yml")))
							.isEqualTo("Erlauben Sie dies, indem Sie die Berechtigung Lesen auf /etc/passwd in der "
									+ "Sicherheitsrichtlinie SecurityPolicy1.yml wie folgt erteilen:");
		}

		/**
		 * Reads one message file.
		 *
		 * @param name the file's name.
		 * @return its entries.
		 * @throws IOException if the file cannot be read
		 */
		private static Properties load(String name) throws IOException {
			Properties properties = new Properties();
			try (InputStream in = SecurityViolationFeedbackTest.class
					.getResourceAsStream("/de/tum/cit/ase/ares/api/localization/" + name)) {
				properties.load(in);
			}
			return properties;
		}
	}
}
