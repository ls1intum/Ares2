package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.spi.FileSystemProvider;

import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.AspectJJoinPoints;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;
import example.student.CommandAdviceProbe;
import example.student.DenialSentenceProbe;

/**
 * Checks the whole denial message of the AspectJ backend, above all how it
 * describes the blocked call: the signature, then the method that really runs
 * if it is another one, then the caller if it is known.
 * {@code DenialSentenceTest} compares both backends and leaves the text after
 * the signature open.
 */
class JavaAspectJDeniedCallWordingTest {

	/** The message key of a refused file access. */
	private static final String FILE = "security.advice.illegal.file.execution";

	/** The message key of a refused command. */
	private static final String COMMAND = "security.advice.illegal.command.execution";

	/** The method that enters the file check. */
	private static final String FILE_METHOD = "example.student.BaselineAdviceProbe.check";

	/** The method that enters the command check. */
	private static final String COMMAND_METHOD = "example.student.CommandAdviceProbe.execute";

	/** The settings that hold one allow-list per file-system action. */
	private static final String[] FILE_RULES = { "pathsAllowedToBeRead", "pathsAllowedToBeOverwritten",
			"pathsAllowedToBeCreated", "pathsAllowedToBeExecuted", "pathsAllowedToBeDeleted" };

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.called.by", "");
	}

	/** Starts every test from a policy that allows nothing. */
	@BeforeEach
	void allowNothing() {
		AOPMode.ASPECTJ.reset();
		set("aopMode", AOPMode.ASPECTJ.name());
		set("restrictedPackage", "example.student");
		set("allowedListedClasses", new String[0]);
		for (String rule : FILE_RULES) {
			set(rule, new String[0]);
		}
	}

	/** Clears the policy again, also after a failed test. */
	@AfterEach
	void clearSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/** A command found in the receiver of the call is refused with the caller. */
	@Test
	void aRefusedCommandNamesTheCallAndItsCaller() {
		allowCommands(new String[0], new String[0][]);
		ProcessBuilder builder = new ProcessBuilder("echo", "hi");
		String message = denial(() -> CommandAdviceProbe.execute(AOPMode.ASPECTJ, ProcessBuilder.class, "start",
				new Class<?>[0], builder, new Object[0]));
		assertEquals(sentence(COMMAND, COMMAND_METHOD, "execute", "\"echo hi\"",
				"java.lang.ProcessBuilder.start()" + callerNote(), reason("no.rule.command")), message);
	}

	/**
	 * An allowed command whose executable is not allowed is refused as a file, with
	 * a reason of its own and with the caller.
	 *
	 * @param directory a folder that does not hold the executable
	 */
	@Test
	void aRefusedExecutableNamesTheCallAndItsCaller(@TempDir Path directory) {
		allowCommands(new String[] { "ares-missing-command" }, new String[][] { { "*" } });
		set("pathsAllowedToBeExecuted", new String[] { directory.toString() });
		String message = denial(() -> DenialSentenceProbe.runtimeExec(AOPMode.ASPECTJ, "ares-missing-command", "hi"));
		assertEquals(sentence(FILE, "example.student.DenialSentenceProbe.runtimeExec", "execute",
				"ares-missing-command", "java.lang.Runtime.exec(java.lang.String[])" + callerNote(),
				reason("command.executable.path.not.allowed")), message);
	}

	/**
	 * A file access through a static method names the signature and the caller
	 * only.
	 *
	 * @param directory a fresh folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aRefusedFileNamesTheCallAndItsCaller(@TempDir Path directory) throws IOException {
		Path file = Files.writeString(directory.resolve("secret.txt"), "secret");
		Call read = new Call(Files.class, "readAllBytes", "(java.nio.file.Path)", new Class<?>[] { Path.class },
				new Object[] { file }, null);
		String message = denial(() -> BaselineAdviceProbe.check(AOPMode.ASPECTJ, "read", read));
		assertEquals(
				sentence(FILE, FILE_METHOD, "read", file.toAbsolutePath().toString(),
						"java.nio.file.Files.readAllBytes(java.nio.file.Path)" + callerNote(), reason("no.rule.file")),
				message);
	}

	/**
	 * Where another class implements the called method, its name stands between the
	 * signature and the caller.
	 *
	 * @param directory a fresh folder
	 * @throws Exception if the test file cannot be written or the method is missing
	 */
	@Test
	void theImplementationStandsBetweenTheCallAndItsCaller(@TempDir Path directory) throws Exception {
		Path file = Files.writeString(directory.resolve("kept.txt"), "kept");
		FileSystemProvider provider = file.getFileSystem().provider();
		String implementation = provider.getClass().getMethod("delete", Path.class).getDeclaringClass().getName();
		Call delete = new Call(FileSystemProvider.class, "delete", "(java.nio.file.Path)",
				new Class<?>[] { Path.class }, new Object[] { file }, provider);
		String message = denial(() -> BaselineAdviceProbe.check(AOPMode.ASPECTJ, "delete", delete));
		String call = "java.nio.file.spi.FileSystemProvider.delete(java.nio.file.Path) "
				+ Messages.localized("security.advice.resolved.runtime.declaration",
						implementation + ".delete(java.nio.file.Path)")
				+ callerNote();
		assertEquals(
				sentence(FILE, FILE_METHOD, "delete", file.toAbsolutePath().toString(), call, reason("no.rule.file")),
				message);
	}

	/**
	 * The refusal of an opening that would have replaced a file knows no caller, so
	 * nothing follows the signature.
	 *
	 * @param directory a fresh folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aRefusedReplacementNamesNoCaller(@TempDir Path directory) throws IOException {
		Path file = Files.writeString(directory.resolve("present.txt"), "old");
		JoinPoint write = AspectJJoinPoints.methodCall(getClass(), Files.class, "write",
				new Class<?>[] { Path.class, byte[].class, OpenOption[].class }, null, file, new byte[0],
				new OpenOption[0]);
		String message = JavaAspectJFileSystemAdviceDefinitions.refusedReplacement(file, write, "a.B.m").getMessage();
		assertEquals(sentence(FILE, "a.B.m", "overwrite", file.toAbsolutePath().toString(),
				"java.nio.file.Files.write(java.nio.file.Path, byte[], java.nio.file.OpenOption[])",
				reason("no.rule.file")), message);
	}

	/** A refused connection names the call and its caller. */
	@Test
	void aRefusedConnectionNamesTheCallAndItsCaller() {
		String message = denial(() -> DenialSentenceProbe.socketConnect(AOPMode.ASPECTJ, "student.example.com", 9));
		assertEquals(
				sentence("security.advice.illegal.network.execution",
						"example.student.DenialSentenceProbe.socketConnect", "connect", "student.example.com:9",
						"java.net.Socket.<init>(java.lang.String, int)" + callerNote(), reason("no.rule.network")),
				message);
	}

	/** A refused thread names the call and its caller. */
	@Test
	void aRefusedThreadNamesTheCallAndItsCaller() {
		String method = "example.student.DenialSentenceProbe.threadWithLambda";
		String message = denial(() -> DenialSentenceProbe.threadWithLambda(AOPMode.ASPECTJ));
		assertEquals(
				sentence("security.advice.illegal.thread.execution", method, "create",
						Messages.localized("security.advice.thread.lambda", method),
						"java.lang.Thread.<init>(java.lang.Runnable)" + callerNote(), reason("no.rule.thread")),
				message);
	}

	/**
	 * Runs a call that must be denied from a known caller.
	 *
	 * @param call the call
	 * @return the message of the denial
	 */
	private static String denial(Runnable call) {
		return assertThrows(SecurityException.class, () -> DenialSentenceProbe.callFromHere(call)).getMessage();
	}

	/**
	 * The note naming the caller {@link #denial} uses, with its leading space.
	 *
	 * @return the note
	 */
	private static String callerNote() {
		return " "
				+ Messages.localized("security.advice.called.by", "example.student.DenialSentenceProbe.callFromHere");
	}

	/**
	 * The text of a denial reason.
	 *
	 * @param key the last part of the reason's key
	 * @return the text
	 */
	private static String reason(String key) {
		return Messages.localized("security.advice.denial.reason." + key);
	}

	/**
	 * The whole expected message.
	 *
	 * @param key    the message key
	 * @param method the student method that made the call
	 * @param action the raw action name
	 * @param target what the call would have touched
	 * @param call   the description of the call
	 * @param reason the reason
	 * @return the message
	 */
	private static String sentence(String key, String method, String action, String target, String call,
			String reason) {
		return Messages.localized(key, method, Messages.localized("security.advice.action." + action), target, call,
				reason);
	}

	/**
	 * Publishes the command rules.
	 *
	 * @param commands  the allowed commands
	 * @param arguments the allowed arguments per command
	 */
	private static void allowCommands(String[] commands, String[][] arguments) {
		set("commandsAllowedToBeExecuted", commands);
		set("argumentsAllowedToBePassed", arguments);
	}

	/**
	 * Publishes one policy value for the AspectJ backend.
	 *
	 * @param name  the setting
	 * @param value its value
	 */
	private static void set(String name, Object value) {
		AdviceSettings.set(AOPMode.ASPECTJ, name, value);
	}
}
