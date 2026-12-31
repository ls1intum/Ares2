package de.tum.cit.ase.ares.api.aop.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.fileSystem.java.JavaFileSystemExtractor;
import de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox.JavaAOPTestCaseToolbox;
import de.tum.cit.ase.ares.api.aop.networkSystem.java.JavaNetworkSystemExtractor;
import de.tum.cit.ase.ares.api.aop.threadSystem.java.JavaThreadSystemExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.CommandPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ThreadPermission;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks how a security test case of the runtime check writes its settings: as
 * source lines for each kind of permission, and straight into the settings
 * class, which refuses a setting that cannot be changed.
 */
class JavaAOPTestCaseWriterTest {

	/** Parameter types of the helper that writes one setting line. */
	private static final Class<?>[] LINE = new Class<?>[] { String.class, String.class, Object.class };

	/** Clears the settings after each test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Builds a test case of one kind.
	 *
	 * @param kind        the kind
	 * @param permissions the permissions it holds
	 * @return the test case
	 */
	private static JavaAOPTestCase testCase(JavaAOPTestCaseSupported kind, Supplier<List<?>> permissions) {
		return JavaAOPTestCase.builder().javaAOPTestCaseSupported(kind).resourceAccessSupplier(permissions)
				.allowedClasses(Set.of()).build();
	}

	/**
	 * Builds one setting line as the writer writes it, with the leading space the
	 * writer keeps in each setting name.
	 *
	 * @param type    the Java type of the setting
	 * @param name    the setting
	 * @param literal the value as Java source
	 * @return the line
	 */
	private static String line(String type, String name, String literal) {
		return String.format("private static %s  %s = %s;%n", type, name, literal);
	}

	/** A whole number and a table of whole numbers are written as Java source. */
	@Test
	void numbersAreWrittenAsSource() {
		assertThat((String) AdviceSettings.call(JavaAOPTestCase.class, "generateAdviceSettingValue", LINE, "int",
				"limit", 5)).isEqualTo(String.format("private static int limit = 5;%n"));
		assertThat((String) AdviceSettings.call(JavaAOPTestCase.class, "generateAdviceSettingValue", LINE,
				"Integer[][]", "grid", List.of(List.of(1, 2), List.of(3)))).isEqualTo(
						String.format("private static int[][] grid = new int[][] {new int[]{1, 2}, new int[]{3}};%n"));
	}

	/**
	 * A file test case writes the five path lists in order, the allowed path only
	 * in the list of its one allowed action and every other list empty.
	 */
	@Test
	void aFileCaseWritesThePathLists() {
		String written = testCase(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION,
				() -> List.of(new FilePermission("/tmp/data", false, false, true, false, false)))
						.writeAOPTestCase("ARCHUNIT", "ASPECTJ");
		assertThat(written).isEqualTo(line("String[]", "pathsAllowedToBeRead", "new String[] {}")
				+ line("String[]", "pathsAllowedToBeOverwritten", "new String[] {}")
				+ line("String[]", "pathsAllowedToBeCreated", "new String[] {\"/tmp/data\"}")
				+ line("String[]", "pathsAllowedToBeExecuted", "new String[] {}")
				+ line("String[]", "pathsAllowedToBeDeleted", "new String[] {}"));
	}

	/**
	 * A network test case writes the host and port lists in order, the allowed host
	 * and port only in the lists of its one allowed action.
	 */
	@Test
	void aNetworkCaseWritesTheHostLists() {
		String written = testCase(JavaAOPTestCaseSupported.NETWORK_CONNECTION,
				() -> List.of(new NetworkPermission("example.org", 443, false, true, false)))
						.writeAOPTestCase("ARCHUNIT", "ASPECTJ");
		assertThat(written).isEqualTo(line("String[]", "hostsAllowedToBeConnectedTo", "new String[] {}")
				+ line("int[]", "portsAllowedToBeConnectedTo", "new int[] {}")
				+ line("String[]", "hostsAllowedToBeSentTo", "new String[] {\"example.org\"}")
				+ line("int[]", "portsAllowedToBeSentTo", "new int[] {443}")
				+ line("String[]", "hostsAllowedToBeReceivedFrom", "new String[] {}")
				+ line("int[]", "portsAllowedToBeReceivedFrom", "new int[] {}") + versionTwoLines("", "", "", "", ""));
	}

	/**
	 * Writes the lines of the settings that hold the version 2 network rules.
	 *
	 * @param hosts       the hosts to connect to, as Java source
	 * @param ports       their ports
	 * @param listeners   the ports to wait on
	 * @param sources     the addresses to serve
	 * @param sourcePorts the port of each address
	 * @return the lines
	 */
	private static String versionTwoLines(String hosts, String ports, String listeners, String sources,
			String sourcePorts) {
		return line("String[]", "hostsAllowedToBeReached", "new String[] {" + hosts + "}")
				+ line("int[]", "portsAllowedToBeReached", "new int[] {" + ports + "}")
				+ line("int[]", "portsAllowedToBeListenedOn", "new int[] {" + listeners + "}")
				+ line("String[]", "sourcesAllowedToBeServed", "new String[] {" + sources + "}")
				+ line("int[]", "portsAllowedToBeServedOn", "new int[] {" + sourcePorts + "}");
	}

	/** The rules of version 2 reach the settings beside those of version 1. */
	@Test
	void aNetworkCaseWritesTheRulesOfVersionTwo() {
		String written = testCase(JavaAOPTestCaseSupported.NETWORK_CONNECTION,
				() -> List.of(new NetworkPermission("one.example.org", 80, true, false, false),
						new NetworkConnectionPermission("two.example.org", 443),
						new NetworkListenerPermission(8080, 18080, List.of("192.0.2.0/24"))))
								.writeAOPTestCase("ARCHUNIT", "ASPECTJ");
		assertThat(written)
				.startsWith(line("String[]", "hostsAllowedToBeConnectedTo", "new String[] {\"one.example.org\"}"))
				.endsWith(versionTwoLines("\"two.example.org\"", "443", "8080", "\"192.0.2.0/24\"", "8080"));
	}

	/** A thread test case writes the quota and the class, each in its own list. */
	@Test
	void aThreadCaseWritesTheThreadLists() {
		String written = testCase(JavaAOPTestCaseSupported.THREAD_CREATION,
				() -> List.of(new ThreadPermission(2, "java.lang.Runnable"))).writeAOPTestCase("ARCHUNIT", "ASPECTJ");
		assertThat(written).isEqualTo(line("int[]", "threadNumberAllowedToBeCreated", "new int[] {2}")
				+ line("String[]", "threadClassAllowedToBeCreated", "new String[] {\"java.lang.Runnable\"}"));
	}

	/**
	 * The extractors a test case hands out read the permissions it was built with.
	 */
	@Test
	void theExtractorsReadTheGivenPermissions() {
		JavaAOPTestCase threads = testCase(JavaAOPTestCaseSupported.THREAD_CREATION,
				() -> List.of(new ThreadPermission(2, "java.lang.Runnable")));
		assertThat(((JavaThreadSystemExtractor) threads.getThreadCreationExtractor()).getPermittedThreadClasses())
				.containsExactly("java.lang.Runnable");
		assertThat(threads.getFileSystemExtractor()).isInstanceOf(JavaFileSystemExtractor.class);
		assertThat(threads.getNetworkConnectionExtractor()).isInstanceOf(JavaNetworkSystemExtractor.class);
		assertThat(threads.getCommandExecutionExtractor()).isNotNull();
		JavaAOPTestCase commands = testCase(JavaAOPTestCaseSupported.COMMAND_EXECUTION,
				() -> List.of(new CommandPermission("echo", List.of("hi"))));
		assertThat(commands.getCommandExecutionExtractor()).isNotNull()
				.isNotSameAs(threads.getCommandExecutionExtractor());
	}

	/** A network extractor refuses a network action it does not know. */
	@Test
	void anUnknownNetworkActionIsRefused() {
		JavaNetworkSystemExtractor extractor = new JavaNetworkSystemExtractor(List::of);
		assertThatThrownBy(() -> extractor.getPermittedNetworkHosts("listen")).isInstanceOf(SecurityException.class)
				.hasMessageContaining("listen");
		assertThatThrownBy(() -> extractor.getPermittedNetworkPorts("listen")).isInstanceOf(SecurityException.class)
				.hasMessageContaining("listen");
	}

	/**
	 * The builder refuses a missing kind and missing permissions when they are set.
	 */
	@Test
	void theBuilderRefusesMissingParts() {
		assertThatThrownBy(() -> JavaAOPTestCase.builder().javaAOPTestCaseSupported(null))
				.isInstanceOf(SecurityException.class).hasMessageContaining("javaAOPTestCaseSupported");
		assertThatThrownBy(() -> JavaAOPTestCase.builder().resourceAccessSupplier(null))
				.isInstanceOf(SecurityException.class).hasMessageContaining("resourceAccessSupplier");
	}

	/** A setting that can never change is refused when written directly. */
	@Test
	void aFixedSettingCannotBeWritten() {
		assertThatThrownBy(
				() -> JavaAOPTestCase.setJavaAdviceSettingValue("SETTINGS_LOCK", new Object(), "ARCHUNIT", "ASPECTJ"))
						.isInstanceOf(SecurityException.class).hasMessage(Messages
								.localized("security.creation.advice.illegal.access.exception", "SETTINGS_LOCK"));
	}

	/**
	 * A table of texts keeps an entry already written as Java source, writes any
	 * other text as a one-element row, and a missing row as an empty one.
	 */
	@Test
	void aTableOfTextsKeepsRowsWrittenAsSource() {
		String written = JavaAOPTestCaseToolbox.getStringTwoDArrayAssignment("args",
				Arrays.asList("new String[] {\"a\"}", "b", null, 7));
		assertThat(written)
				.contains("new String[] {\"a\"}, new String[] {\"b\"}, new String[] {}, new String[] {\"7\"}");
	}

	/**
	 * The other ways of writing whole numbers and tables of them are written like
	 * their plain forms.
	 */
	@Test
	void boxedNumbersAreWrittenLikePlainOnes() {
		assertThat((String) AdviceSettings.call(JavaAOPTestCase.class, "generateAdviceSettingValue", LINE, "Integer",
				"limit", 5)).isEqualTo(String.format("private static int limit = 5;%n"));
		assertThat((String) AdviceSettings.call(JavaAOPTestCase.class, "generateAdviceSettingValue", LINE, "Integer[]",
				"limits", List.of(1, 2))).isEqualTo(String.format("private static int[] limits = new int[] {1, 2};%n"));
		assertThat((String) AdviceSettings.call(JavaAOPTestCase.class, "generateAdviceSettingValue", LINE, "int[][]",
				"grid", List.of(List.of(1))))
						.isEqualTo(String.format("private static int[][] grid = new int[][] {new int[]{1}};%n"));
	}

	/**
	 * Running a file test case puts its path, pinned to its real place, into the
	 * list of its one allowed action only, and running a command test case keeps
	 * each command's arguments.
	 *
	 * @param directory a test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void runningACaseSetsItsLists(@TempDir Path directory) throws IOException {
		String written = directory.resolve("data").toString();
		testCase(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION,
				() -> List.of(new FilePermission(written, true, false, false, false, false)))
						.executeAOPTestCase("ARCHUNIT", "ASPECTJ");
		assertThat((String[]) AdviceSettings.read(AOPMode.ASPECTJ, "pathsAllowedToBeRead"))
				.containsExactly(directory.toRealPath().resolve("data").toString());
		assertThat((String[]) AdviceSettings.read(AOPMode.ASPECTJ, "pathsAllowedToBeCreated")).isEmpty();
		testCase(JavaAOPTestCaseSupported.COMMAND_EXECUTION,
				() -> List.of(new CommandPermission("echo", List.of("hi", "there")))).executeAOPTestCase("ARCHUNIT",
						"ASPECTJ");
		assertThat((String[][]) AdviceSettings.read(AOPMode.ASPECTJ, "argumentsAllowedToBePassed"))
				.isDeepEqualTo(new String[][] { { "hi", "there" } });
	}

	/**
	 * Command arguments with quotation marks or a backslash give settings that
	 * compile and hold the same arguments.
	 *
	 * @param directory a test folder
	 * @throws Exception if the settings cannot be written, loaded or read
	 */
	@Test
	void writtenCommandArgumentsKeepTheirSpecialCharacters(@TempDir Path directory) throws Exception {
		List<String> arguments = List.of("say \"hi\"", "C:\\temp", "x\",\"y");
		String written = testCase(JavaAOPTestCaseSupported.COMMAND_EXECUTION,
				() -> List.of(new CommandPermission("echo", arguments))).writeAOPTestCase("ARCHUNIT", "ASPECTJ");
		Path source = directory.resolve("Written.java");
		Files.writeString(source, "class Written {\n" + written + "}\n");
		JavacFixtures.compileSources("", directory, List.of(source));
		try (var loader = new URLClassLoader(new URL[] { directory.toUri().toURL() }, null)) {
			Field setting = loader.loadClass("Written").getDeclaredField("argumentsAllowedToBePassed");
			setting.setAccessible(true);
			assertThat((String[][]) setting.get(null))
					.isDeepEqualTo(new String[][] { arguments.toArray(String[]::new) });
		}
	}
}
