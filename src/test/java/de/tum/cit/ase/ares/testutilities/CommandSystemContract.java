package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJCommandSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceCommandSystemToolbox;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.CommandAdviceProbe;

/**
 * Runs the same command rules against both runtime backends: which command
 * lines the allowlist admits, how a command is found in the arguments and the
 * receiver, which executable files may run, and why a call is refused. Nothing
 * is started; the probe only enters each backend's check.
 */
public abstract class CommandSystemContract {

	/** Key of the reason given when no rule admits the command. */
	private static final String NOT_ALLOWED = "security.advice.denial.reason.target.not.allowed.command";

	/** Key of the reason given when an allowed command's executable file is not. */
	private static final String FILE_NOT_ALLOWED = "security.advice.denial.reason.command.executable.path.not.allowed";

	/** Key of the reason given when only the folder of a command is not allowed. */
	private static final String OTHER_FOLDER = "security.advice.denial.reason.command.other.folder";

	/** A rule list that admits every command line. */
	private static final String[] ANY_COMMAND = { "*" };

	/** The argument lists that go with {@link #ANY_COMMAND}. */
	private static final String[][] ANY_ARGUMENTS = { { "*" } };

	/**
	 * Selects the backend the concrete test class checks.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode commandMode();

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.illegal.command.execution");
	}

	/** Starts every test from empty settings. */
	@BeforeEach
	void clearSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/** Clears the settings again, also after a failed test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Publishes the settings the command check reads, with an empty list of
	 * executable files, which leaves the decision to the command rules.
	 *
	 * @param commands  the allowed commands
	 * @param arguments the allowed argument lists, one per command
	 */
	private void allow(String[] commands, String[][] arguments) {
		set("aopMode", commandMode().name());
		set("restrictedPackage", "example.student");
		set("allowedListedClasses", new String[0]);
		set("commandsAllowedToBeExecuted", commands);
		set("argumentsAllowedToBePassed", arguments);
		set("pathsAllowedToBeExecuted", new String[0]);
	}

	/**
	 * Admits every command line, but only from the given executable files and
	 * folders.
	 *
	 * @param paths the allowed executable files and folders
	 */
	private void allowExecutables(String... paths) {
		allow(ANY_COMMAND, ANY_ARGUMENTS);
		set("pathsAllowedToBeExecuted", paths);
	}

	/**
	 * Sets one advice setting for the backend under test.
	 *
	 * @param name  the setting
	 * @param value its value
	 */
	private void set(String name, Object value) {
		JavaAOPTestCase.setJavaAdviceSettingValue(name, value, "ARCHUNIT", commandMode().name());
	}

	/**
	 * Enters the check as if a supervised class called the given method.
	 *
	 * @param owner          the class declaring the method
	 * @param method         the method name, or {@code <init>}
	 * @param parameterTypes the parameter types
	 * @param instance       the receiver, or null
	 * @param arguments      the arguments, one element per argument
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable call(Class<?> owner, String method, Class<?>[] parameterTypes, Object instance,
			Object[] arguments) {
		return () -> CommandAdviceProbe.execute(commandMode(), owner, method, parameterTypes, instance, arguments);
	}

	/**
	 * Enters the check for {@code Runtime.exec(String[])}.
	 *
	 * @param commandLine the command and its arguments
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable exec(String... commandLine) {
		return call(Runtime.class, "exec", new Class<?>[] { String[].class }, null, new Object[] { commandLine });
	}

	/**
	 * Enters the check for {@code Runtime.exec(String)}.
	 *
	 * @param commandLine the command line as one string
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable execString(String commandLine) {
		return call(Runtime.class, "exec", new Class<?>[] { String.class }, null, new Object[] { commandLine });
	}

	/**
	 * Enters the check for {@code ProcessBuilder.start()} on the given builder.
	 *
	 * @param builder the receiver
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable start(ProcessBuilder builder) {
		return call(ProcessBuilder.class, "start", new Class<?>[0], builder, new Object[0]);
	}

	/**
	 * Enters the check for {@code ProcessBuilder.startPipeline(List)}.
	 *
	 * @param pipeline the builders of the pipeline
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable startPipeline(List<?> pipeline) {
		return call(ProcessBuilder.class, "startPipeline", new Class<?>[] { List.class }, null,
				new Object[] { pipeline });
	}

	/**
	 * Enters the check for a call whose one argument is a list of command lines. No
	 * JDK method takes such a list; the call reaches the part of the check that
	 * reads lists inside lists.
	 *
	 * @param commandLines the command lines, as lists or arrays
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable runAll(List<?> commandLines) {
		return call(ProcessBuilder.class, "runAll", new Class<?>[] { List.class }, null, new Object[] { commandLines });
	}

	/**
	 * Expects the call to be refused naming the given command line, in quotes, and
	 * giving the given reason.
	 *
	 * @param call        the call
	 * @param commandLine the command line as the message shows it
	 * @param reasonKey   the key of the expected reason
	 */
	private static void assertRefused(ThrowingCallable call, String commandLine, String reasonKey) {
		assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessageContaining("\"" + commandLine + "\"")
				.hasMessageEndingWith(Messages.localized(reasonKey) + ".");
	}

	/**
	 * Expects the call to be refused because its executable file is not allowed.
	 *
	 * @param call the call
	 * @param file the file as the message shows it
	 */
	private static void assertFileRefused(ThrowingCallable call, String file) {
		assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessageContaining(" " + file + " ")
				.hasMessageEndingWith(Messages.localized(FILE_NOT_ALLOWED) + ".");
	}

	/**
	 * Creates an empty file standing in for an executable.
	 *
	 * @param folder the folder to create it in, created if missing
	 * @return the file's absolute path
	 * @throws IOException if the file cannot be created
	 */
	private static Path executable(Path folder) throws IOException {
		return Files.createFile(Files.createDirectories(folder).resolve("tool")).toAbsolutePath();
	}

	/**
	 * The path the refusal names for a file: its real path.
	 *
	 * @param file the file
	 * @return the real path as text
	 * @throws IOException if the file cannot be resolved
	 */
	private static String shown(Path file) throws IOException {
		return file.toRealPath().toString();
	}

	/** An allowed command with its allowed argument passes. */
	@Test
	void allowedCommandAndArgumentsPass() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatCode(exec("echo", "hello")).doesNotThrowAnyException();
	}

	/** Another command is refused, naming it and that it is not allowed. */
	@Test
	void otherCommandIsRefused() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(exec("forbidden-command"), "forbidden-command", NOT_ALLOWED);
	}

	/** The allowed command with another argument is refused. */
	@Test
	void otherArgumentIsRefused() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(exec("echo", "world"), "echo world", NOT_ALLOWED);
	}

	/** An extra argument and a missing argument are both refused. */
	@Test
	void argumentCountMustMatch() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(exec("echo", "hello", "again"), "echo hello again", NOT_ALLOWED);
		assertRefused(exec("echo"), "echo", NOT_ALLOWED);
	}

	/** Without any rule, every command is refused with that reason. */
	@Test
	void noRuleRefusesEveryCommand() {
		allow(new String[0], new String[0][]);
		assertRefused(exec("echo", "hello"), "echo hello", "security.advice.denial.reason.no.rule.command");
	}

	/** The command {@code *} with the sole argument {@code *} admits anything. */
	@Test
	void wildcardRuleAdmitsAnything() {
		allow(ANY_COMMAND, ANY_ARGUMENTS);
		assertThatCode(exec("anything", "with", "arguments")).doesNotThrowAnyException();
	}

	/** The command {@code *} with a pinned argument still checks that argument. */
	@Test
	void wildcardCommandKeepsPinnedArguments() {
		allow(ANY_COMMAND, new String[][] { { "hello" } });
		assertThatCode(exec("anything", "hello")).doesNotThrowAnyException();
		assertRefused(exec("anything", "world"), "anything world", NOT_ALLOWED);
	}

	/** A {@code *} among other arguments admits one argument at its place only. */
	@Test
	void positionalWildcardAdmitsOneArgument() {
		allow(new String[] { "echo" }, new String[][] { { "-n", "*" } });
		assertThatCode(exec("echo", "-n", "hi")).doesNotThrowAnyException();
		assertRefused(exec("echo", "-n", "hi", "there"), "echo -n hi there", NOT_ALLOWED);
		assertRefused(exec("echo", "-x", "hi"), "echo -x hi", NOT_ALLOWED);
	}

	/** A rule without arguments admits the bare command only. */
	@Test
	void ruleWithoutArgumentsAdmitsBareCommand() {
		allow(new String[] { "pwd" }, new String[][] { {} });
		assertThatCode(exec("pwd")).doesNotThrowAnyException();
		assertRefused(exec("pwd", "-L"), "pwd -L", NOT_ALLOWED);
	}

	/** A later rule admits a command that an earlier rule does not. */
	@Test
	void laterRuleAdmits() {
		allow(new String[] { "ls", "echo" }, new String[][] { { "-l" }, { "hello" } });
		assertThatCode(exec("echo", "hello")).doesNotThrowAnyException();
	}

	/** A rule whose argument list is missing admits nothing. */
	@Test
	void ruleWithoutArgumentListAdmitsNothing() {
		allow(new String[] { "echo" }, new String[][] { null });
		assertRefused(exec("echo"), "echo", NOT_ALLOWED);
	}

	/** A command line without a command name is refused. */
	@Test
	void missingCommandNameIsRefused() {
		allow(ANY_COMMAND, ANY_ARGUMENTS);
		assertRefused(exec((String) null), "<unknown>", NOT_ALLOWED);
	}

	/**
	 * Rule lists of different length are refused as a fault in Ares' settings,
	 * naming both lengths.
	 */
	@Test
	void ruleListsOfDifferentLengthAreRefused() {
		allow(new String[] { "echo", "ls" }, new String[][] { { "hello" } });
		assertThatThrownBy(exec("echo", "hello")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.command.allowed.size", 1, 2));
	}

	/**
	 * A command given as one string is split at spaces, tabs and line breaks, as
	 * the JDK does.
	 */
	@Test
	void commandStringIsSplitAtWhitespace() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatCode(execString("echo \t hello")).doesNotThrowAnyException();
		assertRefused(execString("echo hello there"), "echo hello there", NOT_ALLOWED);
	}

	/** A builder's command list is one command line, never split further. */
	@Test
	void commandListIsOneCommandLine() {
		ProcessBuilder allowed = new ProcessBuilder(List.of("echo", "hello world"));
		ProcessBuilder forbidden = new ProcessBuilder(List.of("echo", "hello", "world"));
		allow(new String[] { "echo" }, new String[][] { { "hello world" } });
		assertThatCode(start(allowed)).doesNotThrowAnyException();
		assertRefused(start(forbidden), "echo hello world", NOT_ALLOWED);
	}

	/** Starting a builder checks the command the builder holds. */
	@Test
	void startChecksTheBuilderCommand() {
		ProcessBuilder allowed = new ProcessBuilder("echo", "hello");
		ProcessBuilder forbidden = new ProcessBuilder("forbidden-command");
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatCode(start(allowed)).doesNotThrowAnyException();
		assertRefused(start(forbidden), "forbidden-command", NOT_ALLOWED);
	}

	/**
	 * The receiver's fields are checked in the order of their names, not in the
	 * order the JVM happens to list them, so the first refused field is the first
	 * by name.
	 */
	@Test
	void receiverFieldsAreCheckedInNameOrder() {
		NameOrderFixture receiver = new NameOrderFixture("zulu-command", "alpha-command");
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(call(NameOrderFixture.class, "run", new Class<?>[0], receiver, new Object[0]), "alpha-command",
				NOT_ALLOWED);
	}

	/**
	 * A pipeline is checked builder by builder, with each builder's command as it
	 * is when the pipeline starts.
	 */
	@Test
	void pipelineChecksEveryBuilder() {
		ProcessBuilder producer = new ProcessBuilder("echo", "hello");
		ProcessBuilder consumer = new ProcessBuilder("echo", "hello");
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatCode(startPipeline(List.of(producer, consumer))).doesNotThrowAnyException();
		consumer.command("forbidden-command");
		assertRefused(startPipeline(List.of(producer, consumer)), "forbidden-command", NOT_ALLOWED);
	}

	/** A pipeline holding anything but builders is refused. */
	@Test
	void pipelineWithOtherElementIsRefused() {
		ProcessBuilder builder = new ProcessBuilder("echo", "hello");
		allow(ANY_COMMAND, ANY_ARGUMENTS);
		assertThatThrownBy(startPipeline(List.of(builder, "echo hello"))).isInstanceOf(SecurityException.class)
				.hasMessageContaining(Messages.localized("security.advice.command.pipeline.element.invalid"));
	}

	/** A list of command lines is checked one command line at a time. */
	@Test
	void listOfCommandLinesIsCheckedOneByOne() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatCode(runAll(List.of(new String[] { "echo", "hello" }, List.of("echo", "hello"))))
				.doesNotThrowAnyException();
		assertRefused(runAll(List.of(new String[] { "echo", "hello" }, List.of("forbidden-command"))),
				"forbidden-command", NOT_ALLOWED);
	}

	/**
	 * Every argument is checked: allowed command lines of each shape and a null
	 * argument before a forbidden one do not end the check early. No JDK method
	 * takes these arguments together; the check reads them all the same way.
	 */
	@Test
	void everyArgumentIsChecked() {
		ProcessBuilder builder = new ProcessBuilder("echo", "hello");
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		Class<?>[] types = { List.class, List.class, List.class, String[].class, String[].class, String[].class };
		assertRefused(
				call(ProcessBuilder.class, "runEach", types, null,
						new Object[] { List.of(builder), List.of("echo", "hello"), List.of(List.of("echo", "hello")),
								new String[] { "echo", "hello" }, null, new String[] { "forbidden-command" } }),
				"forbidden-command", NOT_ALLOWED);
	}

	/** A list of a type that is not part of the JDK is refused unread. */
	@Test
	void listOfForeignTypeIsRefused() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertThatThrownBy(call(ProcessBuilder.class, "<init>", new Class<?>[] { List.class }, null,
				new Object[] { new ForeignCommandList() })).isInstanceOf(SecurityException.class)
						.hasMessageStartingWith("Ares Security Error (Reason: Student-Code")
						.hasMessageContaining(ForeignCommandList.class.getSimpleName())
						.hasMessageContaining("not a JDK type");
	}

	/**
	 * The environment given to {@code Runtime.exec} is not mistaken for a command,
	 * while the command beside it is still checked.
	 */
	@Test
	void environmentIsNotMistakenForCommand() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		Class<?>[] types = { String[].class, String[].class };
		String[] environment = { "LANG=C" };
		assertThatCode(call(Runtime.class, "exec", types, null,
				new Object[] { new String[] { "echo", "hello" }, environment })).doesNotThrowAnyException();
		assertRefused(
				call(Runtime.class, "exec", types, null,
						new Object[] { new String[] { "forbidden-command" }, environment }),
				"forbidden-command", NOT_ALLOWED);
	}

	/** The other backend's settings make this backend check nothing. */
	@Test
	void otherBackendChecksNothing() {
		allow(new String[0], new String[0][]);
		set("aopMode", commandMode() == AOPMode.ASPECTJ ? "INSTRUMENTATION" : "ASPECTJ");
		assertThatCode(exec("unlisted-command")).doesNotThrowAnyException();
	}

	/** Without a supervised package, nothing is checked. */
	@Test
	void noSupervisedPackageChecksNothing() {
		allow(new String[0], new String[0][]);
		set("restrictedPackage", null);
		assertThatCode(exec("unlisted-command")).doesNotThrowAnyException();
	}

	/** A caller outside the supervised package is not checked. */
	@Test
	void callerOutsideSupervisedPackageIsNotChecked() {
		allow(new String[0], new String[0][]);
		set("restrictedPackage", "example.teacher");
		assertThatCode(exec("unlisted-command")).doesNotThrowAnyException();
	}

	/**
	 * A file inside an allowed folder passes; with another folder allowed it is
	 * refused, naming its real path.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the files cannot be created
	 */
	@Test
	void executableMustBeInAllowedFolder(@TempDir Path folder) throws IOException {
		Path tool = executable(folder.resolve("bin"));
		Path other = Files.createDirectories(folder.resolve("other"));
		allowExecutables(folder.resolve("bin").toString());
		assertThatCode(exec(tool.toString())).doesNotThrowAnyException();
		allowExecutables(other.toString());
		assertFileRefused(exec(tool.toString()), shown(tool));
	}

	/**
	 * A path to a missing file is refused, even inside an allowed folder, naming
	 * the path as written.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void missingExecutableIsRefused(@TempDir Path folder) throws IOException {
		Path real = folder.toRealPath();
		String missing = real.resolve("missing").toString();
		allowExecutables(real.toString());
		assertFileRefused(exec(missing), missing);
	}

	/**
	 * A bare name that no folder on the search path holds is refused by name.
	 *
	 * @param folder a fresh folder
	 */
	@Test
	void unknownBareNameIsRefused(@TempDir Path folder) {
		allowExecutables(folder.toString());
		assertFileRefused(exec("ares-no-such-command"), "ares-no-such-command");
	}

	/**
	 * The entry {@code *} admits every program of an allowed command, as it admits
	 * every file elsewhere.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the file cannot be created
	 */
	@Test
	void aStarEntryAdmitsEveryPermittedProgram(@TempDir Path folder) throws IOException {
		Path tool = executable(folder.resolve("bin"));
		ProcessBuilder builder = new ProcessBuilder(tool.toString());
		allowExecutables(folder.resolve("other").toString(), "*");
		assertThatCode(exec(tool.toString())).doesNotThrowAnyException();
		assertThatCode(start(builder)).doesNotThrowAnyException();
		assertThatCode(startPipeline(List.of(builder, builder))).doesNotThrowAnyException();
	}

	/** The entry {@code *} permits no command that the command rules refuse. */
	@Test
	void aStarEntryDoesNotPermitAnUnlistedCommand() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		set("pathsAllowedToBeExecuted", new String[] { "*" });
		assertThatCode(exec("echo", "hello")).doesNotThrowAnyException();
		assertRefused(exec("forbidden-command"), "forbidden-command", NOT_ALLOWED);
		assertRefused(exec("echo", "world"), "echo world", NOT_ALLOWED);
	}

	/**
	 * An empty entry in the executable list does not admit the working folder. The
	 * refusal names the file relative to that folder, which is the project folder.
	 *
	 * @throws IOException if the file cannot be resolved
	 */
	@Test
	void emptyEntryAdmitsNoWorkingFolder() throws IOException {
		Path pom = Path.of("").toAbsolutePath().resolve("pom.xml");
		assertThat(pom).exists();
		allowExecutables("");
		assertFileRefused(exec(pom.toString()), "pom.xml");
	}

	/**
	 * A bare name is looked up on the search path: allowed when the folders of the
	 * search path are, refused when only another folder is.
	 *
	 * @param folder a fresh folder
	 */
	@Test
	void bareNameIsLookedUpOnSearchPath(@TempDir Path folder) {
		assumeFalse(File.separatorChar == '\\', "Windows looks names up with file extensions");
		String searchPath = System.getenv("PATH");
		assumeTrue(
				searchPath != null && Arrays.stream(searchPath.split(File.pathSeparator))
						.anyMatch(directory -> Files.isExecutable(Path.of(directory, "sh"))),
				"needs sh on the search path");
		allowExecutables(searchPath.split(File.pathSeparator));
		assertThatCode(exec("sh")).doesNotThrowAnyException();
		allowExecutables(folder.toString());
		assertThatThrownBy(exec("sh")).isInstanceOf(SecurityException.class)
				.hasMessageEndingWith(Messages.localized(FILE_NOT_ALLOWED) + ".");
	}

	/**
	 * Starting a builder checks the executable file of the command it holds.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the file cannot be created
	 */
	@Test
	void startChecksTheBuilderExecutable(@TempDir Path folder) throws IOException {
		Path tool = executable(folder.resolve("bin"));
		ProcessBuilder builder = new ProcessBuilder(tool.toString());
		allowExecutables(folder.resolve("bin").toString());
		assertThatCode(start(builder)).doesNotThrowAnyException();
		allowExecutables(Files.createDirectories(folder.resolve("other")).toString());
		assertFileRefused(start(builder), shown(tool));
	}

	/**
	 * A pipeline is checked builder by builder against the executable list.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the files cannot be created
	 */
	@Test
	void pipelineChecksEveryExecutable(@TempDir Path folder) throws IOException {
		Path inside = executable(folder.resolve("bin"));
		Path outside = executable(folder.resolve("other"));
		ProcessBuilder first = new ProcessBuilder(inside.toString());
		ProcessBuilder second = new ProcessBuilder(inside.toString());
		allowExecutables(folder.resolve("bin").toString());
		assertThatCode(startPipeline(List.of(first, second))).doesNotThrowAnyException();
		second.command(outside.toString());
		assertFileRefused(startPipeline(List.of(first, second)), shown(outside));
	}

	/**
	 * A list of command lines is checked one command line at a time against the
	 * executable list.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the files cannot be created
	 */
	@Test
	void listOfCommandLinesChecksEveryExecutable(@TempDir Path folder) throws IOException {
		Path inside = executable(folder.resolve("bin"));
		Path outside = executable(folder.resolve("other"));
		allowExecutables(folder.resolve("bin").toString());
		assertThatCode(runAll(List.of(new String[] { inside.toString() }, List.of(inside.toString()))))
				.doesNotThrowAnyException();
		assertFileRefused(runAll(List.of(new String[] { inside.toString() }, List.of(outside.toString()))),
				shown(outside));
	}

	/**
	 * Enters the check for {@code Runtime.exec(String[], String[], File)}.
	 *
	 * @param folder      the folder the command is to run in
	 * @param commandLine the command and its arguments
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable execIn(File folder, String... commandLine) {
		return call(Runtime.class, "exec", new Class<?>[] { String[].class, String[].class, File.class }, null,
				new Object[] { commandLine, null, folder });
	}

	/**
	 * An entry that names its arguments admits the command in the start folder
	 * only. A command given as one text, a builder and each member of a pipeline
	 * are held to that too.
	 *
	 * @param folder a fresh folder
	 */
	@Test
	void namedArgumentsHoldTheCommandInTheStartFolder(@TempDir Path folder) {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		File other = folder.toFile();
		assertRefused(execIn(other, "echo", "hello"), "echo hello", OTHER_FOLDER);
		assertRefused(call(Runtime.class, "exec", new Class<?>[] { String.class, String[].class, File.class }, null,
				new Object[] { "echo hello", null, other }), "echo hello", OTHER_FOLDER);
		assertRefused(start(new ProcessBuilder("echo", "hello").directory(other)), "echo hello", OTHER_FOLDER);
		assertRefused(startPipeline(
				List.of(new ProcessBuilder("echo", "hello"), new ProcessBuilder("echo", "hello").directory(other))),
				"echo hello", OTHER_FOLDER);
	}

	/** Every plain way to name the start folder admits the command. */
	@Test
	void startFolderMayBeNamed() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		File start = new File("").getAbsoluteFile();
		for (File folder : new File[] { null, new File("."), start, new File(start, ".") }) {
			assertThatCode(execIn(folder, "echo", "hello")).doesNotThrowAnyException();
			assertThatCode(start(new ProcessBuilder("echo", "hello").directory(folder))).doesNotThrowAnyException();
		}
		assertThatCode(startPipeline(
				List.of(new ProcessBuilder("echo", "hello").directory(start), new ProcessBuilder("echo", "hello"))))
						.doesNotThrowAnyException();
	}

	/** A way to the start folder through another one counts as another folder. */
	@Test
	void startFolderReachedThroughAnotherIsAnotherFolder() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(execIn(new File("src/.."), "echo", "hello"), "echo hello", OTHER_FOLDER);
	}

	/**
	 * The start folder written with other capital letters counts as another folder,
	 * also where the file system does not tell them apart.
	 */
	@Test
	void startFolderInOtherLettersIsAnotherFolder() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		String start = new File("").getAbsolutePath();
		String capitals = start.toUpperCase(Locale.ROOT);
		File other = new File(start.equals(capitals) ? start.toLowerCase(Locale.ROOT) : capitals);
		assertRefused(execIn(other, "echo", "hello"), "echo hello", OTHER_FOLDER);
	}

	/**
	 * The sole argument {@code *} admits the command in every folder, while a
	 * {@code *} beside another argument does not.
	 *
	 * @param folder a fresh folder
	 */
	@Test
	void anyArgumentsAdmitEveryFolder(@TempDir Path folder) {
		allow(new String[] { "echo" }, new String[][] { { "*" } });
		File other = folder.toFile();
		assertThatCode(execIn(other, "echo", "hello")).doesNotThrowAnyException();
		assertThatCode(start(new ProcessBuilder("echo", "hello").directory(other))).doesNotThrowAnyException();
		assertThatCode(startPipeline(List.of(new ProcessBuilder("echo", "hello").directory(other))))
				.doesNotThrowAnyException();
		allow(new String[] { "echo" }, new String[][] { { "-n", "*" } });
		assertRefused(execIn(other, "echo", "-n", "hi"), "echo -n hi", OTHER_FOLDER);
	}

	/**
	 * A command no entry allows keeps its reason in another folder.
	 *
	 * @param folder a fresh folder
	 */
	@Test
	void forbiddenCommandKeepsItsReasonInAnotherFolder(@TempDir Path folder) {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		assertRefused(execIn(folder.toFile(), "echo", "world"), "echo world", NOT_ALLOWED);
		assertRefused(startPipeline(List.of(new ProcessBuilder("echo", "hello").directory(folder.toFile()),
				new ProcessBuilder("echo", "world"))), "echo hello", NOT_ALLOWED);
		allow(new String[0], new String[0][]);
		assertRefused(execIn(folder.toFile(), "echo", "hello"), "echo hello",
				"security.advice.denial.reason.no.rule.command");
	}

	/** A folder of a class from outside the JDK is refused, even with {@code *}. */
	@Test
	void folderOfAForeignClassIsRefused() {
		allow(ANY_COMMAND, ANY_ARGUMENTS);
		File foreign = new ForeignFolder();
		assertThatThrownBy(execIn(foreign, "echo", "hello")).isInstanceOf(SecurityException.class)
				.hasMessageContaining(ForeignFolder.class.getName());
		assertThatThrownBy(start(new ProcessBuilder("echo", "hello").directory(foreign)))
				.isInstanceOf(SecurityException.class).hasMessageContaining(ForeignFolder.class.getName());
	}

	/**
	 * A relative program is looked up in the folder of the command, with the links
	 * of that folder followed.
	 *
	 * @param folder a fresh folder
	 * @throws IOException if the files cannot be created
	 */
	@Test
	void relativeExecutableIsFoundFromTheCommandFolder(@TempDir Path folder) throws IOException {
		assumeFalse(File.separatorChar == '\\', "Windows finds a relative program from the folder of the JVM");
		Path inside = executable(folder.resolve("bin"));
		Path outside = executable(folder.resolve("other"));
		allowExecutables(inside.getParent().toString());
		assertThatCode(execIn(inside.getParent().toFile(), "./tool")).doesNotThrowAnyException();
		assertFileRefused(execIn(outside.getParent().toFile(), "./tool"), shown(outside));
		assertFileRefused(start(new ProcessBuilder("./tool").directory(outside.getParent().toFile())), shown(outside));
		Path deep = Files.createDirectories(outside.getParent().resolve("deep"));
		Path link = Files.createSymbolicLink(inside.getParent().resolve("link"), deep);
		assertFileRefused(execIn(link.resolve("..").toFile(), "./tool"), shown(outside));
		assertFileRefused(execIn(inside.getParent().toFile(), "./link/../tool"), shown(outside));
		assertFileRefused(execIn(outside.getParent().toFile(), "./missing"),
				outside.toRealPath().resolveSibling("./missing").toString());
	}

	/** A folder type defined outside the JDK, which can change its answers. */
	private static final class ForeignFolder extends File {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** Creates the folder, naming the one the tests start in. */
		ForeignFolder() {
			super(".");
		}
	}

	/**
	 * A list type defined outside the JDK, which the checks must not read. It holds
	 * one allowed command line, so only the type itself can refuse it.
	 */
	private static final class ForeignCommandList extends ArrayList<Object> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** Creates the list holding the command line {@code echo hello}. */
		ForeignCommandList() {
			super(List.of((Object) new String[] { "echo", "hello" }));
		}
	}

	/**
	 * Names the class that holds the command helpers of the backend under test.
	 *
	 * @return the helper class
	 */
	private Class<?> commandHelpers() {
		return commandMode() == AOPMode.ASPECTJ ? JavaAspectJCommandSystemAdviceDefinitions.class
				: JavaInstrumentationAdviceCommandSystemToolbox.class;
	}

	/**
	 * Calls a hidden command helper of the backend under test.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private <T> T commandHelper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(commandHelpers(), name, types, arguments);
	}

	/**
	 * Names the backend's own type describing a command to check.
	 *
	 * @return the type
	 * @throws ClassNotFoundException if the type is missing
	 */
	private Class<?> commandTargetType() throws ClassNotFoundException {
		return Class.forName(commandHelpers().getPackageName() + ".CommandTarget", false,
				commandHelpers().getClassLoader());
	}

	/**
	 * Builds the backend's own description of a command.
	 *
	 * @param command   the command, or null
	 * @param arguments its arguments
	 * @return the description
	 * @throws ReflectiveOperationException if the description type is missing
	 */
	private Object commandTarget(String command, String... arguments) throws ReflectiveOperationException {
		Constructor<?> constructor = commandTargetType().getDeclaredConstructor(String.class, String[].class);
		constructor.setAccessible(true);
		return constructor.newInstance(command, arguments);
	}

	/**
	 * Without a command there is nothing to refuse, while missing lists refuse
	 * every command.
	 *
	 * @throws ReflectiveOperationException if the description type is missing
	 */
	@Test
	void missingPartsOfACommandCheckDecideAsDocumented() throws ReflectiveOperationException {
		Class<?>[] types = new Class<?>[] { commandTargetType(), String[].class, String[][].class };
		String[] commands = new String[] { "echo" };
		String[][] arguments = new String[][] { { "*" } };
		assertThat((Boolean) commandHelper("checkIfCommandIsForbidden", types, null, commands, arguments)).isFalse();
		assertThat((Boolean) commandHelper("checkIfCommandIsForbidden", types, commandTarget("echo"), commands, null))
				.isTrue();
		assertThat((Boolean) commandHelper("checkIfCommandIsForbidden", types, commandTarget("echo"), commands,
				new String[0][])).isTrue();
		assertThat((Boolean) commandHelper("checkIfCommandIsForbidden", types, commandTarget("echo"), null, arguments))
				.isTrue();
		assertThat(
				(Boolean) commandHelper("checkIfCommandIsForbidden", types, commandTarget(null), commands, arguments))
						.isTrue();
	}

	/**
	 * Arguments match when both are missing, not when only one is, and an allowed
	 * argument also matches a path ending in it after a separator.
	 */
	@Test
	void argumentsMatchAsDocumented() {
		Class<?>[] types = new Class<?>[] { String[].class, String[].class };
		assertThat((Boolean) commandHelper("argumentsMatch", types, null, null)).isTrue();
		assertThat((Boolean) commandHelper("argumentsMatch", types, null, new String[] { "a" })).isFalse();
		assertThat((Boolean) commandHelper("argumentsMatch", types, new String[] { "a" }, null)).isFalse();
		assertThat((Boolean) commandHelper("argumentsMatch", types, new String[] { "x.txt" },
				new String[] { Path.of("x.txt").toAbsolutePath().toString() })).isTrue();
		for (String elsewhere : List.of("/tmp/x.txt", "C:\\tmp\\x.txt", "/tmp/yx.txt", "other/x.txt", "sub/../x.txt",
				Path.of("other", "x.txt").toAbsolutePath().toString(), "\0x.txt")) {
			assertThat((Boolean) commandHelper("argumentsMatch", types, new String[] { "x.txt" },
					new String[] { elsewhere })).as(elsewhere).isFalse();
		}
		assertThat((Boolean) commandHelper("argumentsMatch", types, new String[] { "\0" }, new String[] { "x.txt" }))
				.isFalse();
		assertThat((Boolean) commandHelper("argumentsMatch", types, new String[] { "" }, new String[] { "/tmp/" }))
				.isFalse();
	}

	/**
	 * Nothing, a list holding something other than text and a blank command line
	 * name no command.
	 */
	@Test
	void onlyTextNamesACommand() {
		Class<?>[] types = new Class<?>[] { Object.class };
		assertThat((Object) commandHelper("variableToCommand", types, (Object) null)).isNull();
		assertThat((Object) commandHelper("variableToCommand", types, List.of("echo", 1))).isNull();
		assertThat((Object) commandHelper("variableToCommand", types, "   ")).isNull();
		assertThat((Object) commandHelper("variableToCommand", types, (Object) new String[0])).isNull();
		assertThat((Object) commandHelper("variableToCommand", types, 42)).isNull();
	}

	/**
	 * Nothing, bytes and values that hold no command are never refused or named,
	 * and nested lists are searched entry by entry.
	 */
	@Test
	void onlyACommandIsRefusedOrNamed() {
		Class<?>[] types = new Class<?>[] { Object.class, String[].class, String[][].class };
		String[] commands = new String[] { "echo" };
		String[][] arguments = new String[][] { { "*" } };
		List<List<String>> nested = List.of(List.of("echo", "hello"));
		assertThat((Boolean) commandHelper("analyseViolation", types, new Byte[] { 1 }, commands, arguments)).isFalse();
		assertThat((Boolean) commandHelper("analyseViolation", types, 42, commands, arguments)).isFalse();
		assertThat((Boolean) commandHelper("analyseViolation", types, nested, commands, arguments)).isFalse();
		assertThat((String) commandHelper("extractViolationPath", types, null, commands, arguments)).isNull();
		assertThat((String) commandHelper("extractViolationPath", types, new Byte[] { 1 }, commands, arguments))
				.isNull();
		assertThat((String) commandHelper("extractViolationPath", types, nested, commands, arguments)).isNull();
		assertThat((String) commandHelper("extractViolationPath", types, 42, commands, arguments)).isNull();
		assertThat((String) commandHelper("extractViolationPath", types, List.of(new ProcessBuilder("echo")), commands,
				arguments)).isNull();
		assertThat(
				(String) commandHelper("extractViolationPath", types, List.of(List.of("rm", "x")), commands, arguments))
						.contains("rm");
	}

	/**
	 * The executable check names nothing for values that hold no command, and names
	 * a pipeline with a foreign element as invalid.
	 */
	@Test
	void theExecutableCheckNamesOnlyCommands() {
		Class<?>[] types = new Class<?>[] { Object.class, String[].class };
		String[] paths = new String[] { "/nowhere" };
		assertThat((String) commandHelper("extractExecutablePathViolation", types, new Byte[] { 1 }, paths)).isNull();
		assertThat((String) commandHelper("extractExecutablePathViolation", types, 42, paths)).isNull();
		assertThat((String) commandHelper("extractExecutablePathViolation", types, List.of(List.of()), paths)).isNull();
		assertThat((String) commandHelper("extractExecutablePathViolation", types,
				List.of(new ProcessBuilder("echo"), "foreign"), paths))
						.isEqualTo(Messages.localized("security.advice.command.pipeline.element.invalid"));
	}

	/** A blank or malformed path is no path to compare. */
	@Test
	void aBlankOrMalformedPathIsNoPath() {
		Class<?>[] types = new Class<?>[] { String.class };
		assertThat((Path) commandHelper("commandToComparablePath", types, (Object) null)).isNull();
		assertThat((Path) commandHelper("commandToComparablePath", types, " ")).isNull();
		assertThat((Path) commandHelper("commandToComparablePath", types, "bad\u0000name")).isNull();
	}

	/**
	 * An empty entry of the search path, wherever it stands, is the folder the
	 * command runs in, while a space is a name. Without a search path there is no
	 * folder to look in.
	 */
	@Test
	void anEmptySearchPathEntryIsTheCommandFolder() {
		Class<?>[] types = new Class<?>[] { String.class };
		String separator = File.pathSeparator;
		assertThat(
				(String[]) commandHelper("searchFolders", types, "first" + separator + separator + "last" + separator))
						.containsExactly("first", ".", "last", ".");
		assertThat((String[]) commandHelper("searchFolders", types, "")).containsExactly(".");
		assertThat((String[]) commandHelper("searchFolders", types, " ")).containsExactly(" ");
		assertThat((String[]) commandHelper("searchFolders", types, (Object) null)).isEmpty();
	}

	/**
	 * On Windows a command is also looked for with the endings that mark a file as
	 * a program there, and elsewhere only as written.
	 */
	@Test
	void windowsAlsoTriesProgramEndings() {
		String previous = System.getProperty("os.name");
		String pathExtensions = System.getenv("PATHEXT");
		try {
			System.setProperty("os.name", "Windows 11");
			String[] endings = commandHelper("executableExtensions", new Class<?>[0]);
			if (pathExtensions == null || pathExtensions.isBlank()) {
				assertThat(endings).containsExactly("", ".EXE", ".BAT", ".CMD", ".COM");
			} else {
				assertThat(endings).startsWith("").hasSize(pathExtensions.split(File.pathSeparator).length + 1);
			}
			System.setProperty("os.name", "Linux");
			assertThat((String[]) commandHelper("executableExtensions", new Class<?>[0])).containsExactly("");
		} finally {
			System.setProperty("os.name", previous);
		}
	}

	/**
	 * A check started while another check runs on the same thread is skipped, as
	 * only the outermost call is checked; outside it the same call is refused.
	 */
	@Test
	void aNestedCommandCheckIsSkipped() {
		allow(new String[] { "echo" }, new String[][] { { "hello" } });
		AdviceSettings.whileACheckRuns(commandMode(),
				() -> assertThatCode(exec("forbidden-command")).doesNotThrowAnyException());
		assertRefused(exec("forbidden-command"), "forbidden-command", NOT_ALLOWED);
	}
}
