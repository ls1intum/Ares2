package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;
import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.MockStores;

class ReadinessConsoleTest {

	/** The documentation page that shows the readiness lines. */
	private static final Path AUTO_INJECTION_PAGE = Path
			.of("documentation/docs/instructor/protect-a-java-project/auto-injection.md");

	/** The project folder of the fake build plugin. */
	@TempDir
	Path projectDirectory;

	/**
	 * A run without plugin settings.
	 *
	 * @return the root context of the run
	 */
	private static ExtensionContext run() {
		return run(Map.of());
	}

	/**
	 * A run under the given settings, with a store of its own.
	 *
	 * @param parameters the plugin settings
	 * @return the root context of the run
	 */
	private static ExtensionContext run(Map<String, String> parameters) {
		ExtensionContext root = mock(ExtensionContext.class);
		when(root.getRoot()).thenReturn(root);
		ExtensionContext.Store store = MockStores.workingStore();
		when(root.getStore(any())).thenReturn(store);
		when(root.getConfigurationParameter(anyString()))
				.thenAnswer(call -> Optional.ofNullable(parameters.get(call.<String>getArgument(0))));
		return root;
	}

	/**
	 * The non-empty lines printed so far.
	 *
	 * @param output what was printed
	 * @return the lines
	 */
	private static List<String> lines(ByteArrayOutputStream output) {
		return output.toString(StandardCharsets.UTF_8).lines().filter(line -> !line.isEmpty()).toList();
	}

	/**
	 * A console printing into the given buffer.
	 *
	 * @param output the buffer
	 * @return the console
	 */
	private static PrintStream streamOn(ByteArrayOutputStream output) {
		return new PrintStream(output, true, StandardCharsets.UTF_8);
	}

	/** Plugin lines have the v1 shape. */
	@Test
	void pluginLinesHaveTheV1Shape() {
		assertTrue(ReadinessConsole.configuredLine("GRADLE")
				.matches("\\[Ares\\] readiness v1 CONFIGURED buildTool=GRADLE aresVersion=\\S+"));
		assertTrue(ReadinessConsole.disabledLine("MAVEN")
				.matches("\\[Ares\\] readiness v1 DISABLED buildTool=MAVEN aresVersion=\\S+"));
	}

	/** The initialised line names the policy, its hash and the modes. */
	@Test
	void initializedLineNamesThePolicyItsHashAndTheModes() throws IOException {
		Path policy = Files.writeString(projectDirectory.resolve("my policy%.yaml"), "x");
		String line = ReadinessConsole.initializedLine(policy, projectDirectory,
				"JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
		assertTrue(line.matches("\\[Ares\\] readiness v1 INITIALIZED policy=my%20policy%25\\.yaml sha256="
				+ "2d711642b726b04401627ca9fbac32f5c8530fb1903cc4db02258717921a4881"
				+ " configuration=JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ aresVersion=\\S+"), line);
	}

	/** Built-in policy is shown as default. */
	@Test
	void builtInPolicyIsShownAsDefault() {
		String line = ReadinessConsole.initializedLine(null, projectDirectory, "JAVA_USING_MAVEN_WALA_AND_ASPECTJ");
		assertTrue(line.startsWith(ReadinessConsole.PREFIX + "INITIALIZED policy=default sha256=- "), line);
	}

	/** Failed line keeps the message readable on one line. */
	@Test
	void failedLineKeepsTheMessageReadableOnOneLine() {
		String line = ReadinessConsole.failedLine(ReadinessConsole.FailureCode.POLICY_UNREADABLE,
				"Die Richtlinie fehlt:\n  Pr\u00fcfung 100%\r\nnicht m\u00f6glich");
		assertTrue(line.matches("\\[Ares\\] readiness v1 FAILED code=POLICY_UNREADABLE aresVersion=\\S+ message=.*"),
				line);
		assertTrue(line.endsWith(" message=Die Richtlinie fehlt:   Pr\u00fcfung 100% nicht m\u00f6glich"), line);
		assertEquals(1, line.lines().count());
		assertTrue(ReadinessConsole.failedLine(ReadinessConsole.FailureCode.BACKEND_UNAVAILABLE, null)
				.endsWith(" message=-"));
	}

	/** No line carries workflow. */
	@Test
	void noLineCarriesWorkflow() throws IOException {
		Path policy = Files.writeString(projectDirectory.resolve("Policy.yaml"), "x");
		List<String> lines = List.of(ReadinessConsole.configuredLine("MAVEN"), ReadinessConsole.disabledLine("GRADLE"),
				ReadinessConsole.initializedLine(policy, projectDirectory,
						"JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION"),
				ReadinessConsole.failedLine(ReadinessConsole.FailureCode.BACKEND_UNAVAILABLE, "broken"));
		assertTrue(lines.stream().noneMatch(line -> line.contains("workflow=")), lines.toString());
	}

	/** Each line is printed once per run. */
	@Test
	void eachLineIsPrintedOncePerRun() {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ExtensionContext run = run();
		ReadinessConsole.keepConsole(run, streamOn(output));
		String first = ReadinessConsole.initializedLine(null, projectDirectory, "A");
		String second = ReadinessConsole.initializedLine(null, projectDirectory, "B");
		String failed = ReadinessConsole.failedLine(ReadinessConsole.FailureCode.POLICY_UNREADABLE, "broken");
		ReadinessConsole.print(run, first);
		ReadinessConsole.print(run, first);
		ReadinessConsole.print(run, second);
		ReadinessConsole.print(run, failed);
		assertEquals(List.of(first, second, failed), lines(output));
	}

	/** Each run prints its own lines. */
	@Test
	void eachRunPrintsItsOwnLines() {
		ByteArrayOutputStream firstOutput = new ByteArrayOutputStream();
		ByteArrayOutputStream secondOutput = new ByteArrayOutputStream();
		ExtensionContext firstRun = run();
		ExtensionContext secondRun = run();
		ReadinessConsole.keepConsole(firstRun, streamOn(firstOutput));
		ReadinessConsole.keepConsole(secondRun, streamOn(secondOutput));
		String line = ReadinessConsole.disabledLine("GRADLE");
		ReadinessConsole.print(firstRun, line);
		ReadinessConsole.print(secondRun, line);
		assertEquals(List.of(line), lines(firstOutput));
		assertEquals(List.of(line), lines(secondOutput));
	}

	/** The kept console ignores a later replaced system out. */
	@Test
	void theKeptConsoleIgnoresALaterReplacedSystemOut() {
		ByteArrayOutputStream kept = new ByteArrayOutputStream();
		ByteArrayOutputStream later = new ByteArrayOutputStream();
		ByteArrayOutputStream ignored = new ByteArrayOutputStream();
		ExtensionContext run = run();
		ReadinessConsole.keepConsole(run, streamOn(kept));
		ReadinessConsole.keepConsole(run, streamOn(ignored));
		PrintStream original = System.out;
		try {
			System.setOut(streamOn(later));
			ReadinessConsole.print(run, ReadinessConsole.disabledLine("MAVEN"));
		} finally {
			System.setOut(original);
		}
		assertEquals(1, lines(kept).size());
		assertEquals(List.of(), lines(later));
		assertEquals(List.of(), lines(ignored));
	}

	/** The extension keeps the console it was created with. */
	@Test
	void theExtensionKeepsTheConsoleItWasCreatedWith() {
		ByteArrayOutputStream atCreation = new ByteArrayOutputStream();
		ByteArrayOutputStream beforeFirstCallback = new ByteArrayOutputStream();
		ExtensionContext run = run(AutoInjectionRun.activeParameters(projectDirectory.toString()));
		PrintStream original = System.out;
		try {
			System.setOut(streamOn(atCreation));
			AresAutoInjectionExtension extension = new AresAutoInjectionExtension();
			System.setOut(streamOn(beforeFirstCallback));
			extension.getTestInstantiationExtensionContextScope(run);
			ReadinessConsole.print(run, ReadinessConsole.disabledLine("GRADLE"));
		} finally {
			System.setOut(original);
		}
		assertEquals(1, lines(atCreation).size());
		assertEquals(List.of(), lines(beforeFirstCallback));
	}

	/**
	 * A line starts a line of its own even when output before it ended without a
	 * line break, so a reader looking for lines that start with the prefix finds
	 * it.
	 */
	@Test
	void aLineStartsOnAFreshLine() {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ExtensionContext run = run();
		PrintStream console = streamOn(output);
		ReadinessConsole.keepConsole(run, console);
		console.print("abc");
		String line = ReadinessConsole.disabledLine("GRADLE");
		ReadinessConsole.print(run, line);
		assertEquals(List.of("abc", line), lines(output));
	}

	/**
	 * Tabs and line breaks in a field are encoded, so a policy file whose name
	 * holds one still gives one complete line.
	 */
	@Test
	void lineBreaksAndTabsInAFieldAreEncoded() {
		assertEquals("a%0Ab%0Dc%09d%20e%25", ReadinessConsole.encoded("a\nb\rc\td e%"));
	}

	/**
	 * In a fresh test process, {@code System.out} is already Ares's own stream when
	 * the extension is created. Capturing a hidden test's output switches that
	 * stream away from the console, so the line must go to the console behind it.
	 */
	@Test
	void aHiddenTestsCaptureCannotSwallowTheLine() {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		ExtensionContext run = run(AutoInjectionRun.activeParameters(projectDirectory.toString()));
		String line = ReadinessConsole.disabledLine("GRADLE");
		PrintStream original = System.out;
		PrintStream console = streamOn(output);
		try {
			System.setOut(console);
			Runnable putBack = PermanentConsoleStreams.redirectConsoleTo(console);
			try {
				AresAutoInjectionExtension extension = new AresAutoInjectionExtension();
				extension.getTestInstantiationExtensionContextScope(run);
				HiddenOutputCapture capture = HiddenOutputCapture.start();
				try {
					ReadinessConsole.print(run, line);
				} finally {
					capture.close();
				}
			} finally {
				putBack.run();
			}
		} finally {
			System.setOut(original);
		}
		assertEquals(List.of(line), lines(output));
	}

	/** The documentation examples are what the formatters print. */
	@Test
	void theDocumentationExamplesAreWhatTheFormattersPrint() throws IOException {
		String page = Files.readString(AUTO_INJECTION_PAGE);
		Matcher examples = Pattern.compile("(?m)^\\[Ares\\] readiness v1 .*$").matcher(page);
		List<String> documented = examples.results()
				.map(result -> result.group().replaceAll("aresVersion=\\S+", "aresVersion=VERSION")).toList();
		List<String> printed = List
				.of(ReadinessConsole.configuredLine("BUILD_TOOL"), ReadinessConsole.disabledLine("BUILD_TOOL"),
						ReadinessConsole.initializedLine(null, Path.of("").toAbsolutePath(),
								"JAVA_USING_BUILD_TOOL_ARCHUNIT_AND_ASPECTJ"),
						ReadinessConsole.failedLine(ReadinessConsole.FailureCode.POLICY_UNREADABLE,
								"The following policy file path does not exist: /exercise/test/Policy.yaml"))
				.stream().map(line -> line.replaceAll("aresVersion=\\S+", "aresVersion=VERSION")).toList();
		assertEquals(printed, documented);
	}
}
