package de.tum.cit.ase.ares.api.phobos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.util.FileTools;

class PhobosShellContractTest {
	private static final Path TEMPLATES = FileTools.resolveFileOnSourceDirectory("templates", "phobos");

	/**
	 * Where bash is looked for, in order: /bin/bash on Linux and macOS, and the
	 * bash of Git for Windows in its default folder. Windows has no /bin/bash, and
	 * a search of the path could find the Windows Subsystem for Linux launcher,
	 * also named bash, before it.
	 */
	private static final List<Path> BASH_LOCATIONS = List.of(Path.of("/bin/bash"),
			Path.of(System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files"), "Git", "bin", "bash.exe"));

	/**
	 * Makes the folders of these tests in the build folder. Git for Windows also
	 * names the system's folder for temporary files {@code /tmp}, so two spellings
	 * of one path would differ there.
	 */
	static final class BuildFolder implements TempDirFactory {

		/** Makes a folder below {@code target}. */
		@Override
		public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context) throws IOException {
			return Files.createTempDirectory(Files.createDirectories(Path.of("target").toAbsolutePath()), "phobos");
		}
	}

	@Test
	void copyToolAssignsTargetDirectoryWithAsciiQuotes() throws Exception {
		Path copyTool = TEMPLATES.resolve("PhobosCopyTool.sh");
		String contents = Files.readString(copyTool, StandardCharsets.UTF_8);

		// The script must not contain Unicode curly quotation marks (U+201C / U+201D).
		assertFalse(contents.indexOf('“') >= 0 || contents.indexOf('”') >= 0,
				"PhobosCopyTool.sh must not contain Unicode curly quotation marks");

		// Parse the assignment purely in Java: the fixture is never executed and its
		// path is never interpolated into a shell command. Exactly one TARGET_DIR
		// assignment must exist so a malformed or duplicate line cannot satisfy the
		// test.
		List<String> assignments = contents.lines().map(String::stripLeading)
				.filter(line -> line.startsWith("TARGET_DIR=")).toList();
		assertEquals(1, assignments.size(), "PhobosCopyTool.sh must contain exactly one TARGET_DIR assignment");

		// The assignment must use ASCII double quotes around exactly /var/tmp/opt/core.
		Matcher matcher = Pattern.compile("^TARGET_DIR=\"(/var/tmp/opt/core)\"$").matcher(assignments.get(0));
		assertTrue(matcher.matches(),
				"TARGET_DIR must be assigned with ASCII double quotes as \"/var/tmp/opt/core\", but was: "
						+ assignments.get(0));
		assertEquals("/var/tmp/opt/core", matcher.group(1));

		// Validate Bash syntax without building a shell command string or passing the
		// fixture path to Bash: feed the already-read script content to `bash -n` via
		// stdin.
		ProcessResult syntax = runBashSyntaxCheck(contents);
		assertEquals(0, syntax.exitCode(), syntax.output());
	}

	/**
	 * A relative path starts at the project's folder, since Phobos accepts complete
	 * paths only. Everything else is copied as it is.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolCompletesRelativePaths(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "my project");
		Files.createDirectories(project.resolve("data"));

		ProcessResult result = copy(project, """
				[read]
				data
				./other/new/file.txt
				/etc/hosts

				[delete]
				.

				[connect]
				allow localhost:*

				[limits]
				timeout=1.234
				""");

		String real = shellPath(project);
		assertEquals(0, result.exitCode(), result.output());
		assertEquals("""
				[read]
				%1$s/data
				%1$s/other/new/file.txt
				/etc/hosts

				[delete]
				%1$s

				[connect]
				allow localhost:*

				[limits]
				timeout=1.234
				""".formatted(real), Files.readString(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * Phobos refuses an entry that repeats a part of what its base configuration
	 * grants on a folder above. Such an entry is left out, and named. A right the
	 * base does not grant there stays.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolLeavesOutWhatTheBaseAlreadyGrants(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		String real = shellPath(project);
		Files.writeString(folder.resolve("core/BaseLanguage.cfg"), """
				# A comment about [execute]
				[read]
				  %1$s   # the exercise

				[restructure]
				%1$s/build
				""".formatted(real));

		ProcessResult result = copy(project, """
				[read]
				data
				/etc/hosts

				[execute]
				data

				[create]
				build/new
				buildings
				""");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals("""
				[read]
				/etc/hosts

				[execute]
				%1$s/data

				[create]
				%1$s/buildings
				""".formatted(real), Files.readString(folder.resolve("core/SpecificExercise.cfg")));
		assertTrue(result.output().contains(real + "/data"), result.output());
	}

	/**
	 * A folder of the policy covers what lies below it, wherever its path is
	 * written as a relative one. A right it does not grant stays.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolLeavesOutWhatAFolderAboveGrants(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		String real = shellPath(project);

		ProcessResult result = copy(project, "[read]\n.\ndata\n" + real + "/build\n\n[write]\ndata\ndatabase\n");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals("[read]\n%1$s\n\n[write]\n%1$s/data\n%1$s/database\n".formatted(real),
				Files.readString(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * A rule holds where its path leads. A link that leaves a permitted folder
	 * keeps its own rule, and a link into one needs none.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolComparesWhereLinksLead(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		String real = shellPath(folder);
		Files.createDirectories(folder.resolve("tree"));
		Files.createDirectories(folder.resolve("shared"));
		createLinkOrSkip(folder.resolve("tree/link"), folder.resolve("shared"));
		createLinkOrSkip(folder.resolve("short"), folder.resolve("tree"));
		Files.writeString(folder.resolve("core/BaseLanguage.cfg"), "[execute]\n" + real + "/tree\n");
		String entries = "%1$s/short/tool\n%1$s/tree\n%1$s/tree/link/report\n".formatted(real);

		ProcessResult result = copy(project, "[execute]\n" + entries + "\n[read]\n" + entries);

		assertEquals(0, result.exitCode(), result.output());
		assertEquals("[execute]\n%1$s/tree/link/report\n\n[read]\n%1$s/tree\n%1$s/tree/link/report\n".formatted(real),
				Files.readString(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * A link to a folder whose name differs from the project's only by a line break
	 * leads out of the project.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void copyToolSeesALineBreakInALinksTarget(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		createLinkOrSkip(project.resolve("link"), Files.createDirectories(folder.resolve("project\n")));

		assertRefused(copy(project, "[read]\nlink\n"), folder, "link");
	}

	/**
	 * Phobos reads the target of a link line by line, so one with a line break in
	 * its name would be taken for another folder. A link the policy names by its
	 * complete path is no exception.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void copyToolRefusesALinkToANameWithALineBreak(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		createLinkOrSkip(project.resolve("link"), Files.createDirectories(project.resolve("data\n")));

		assertRefused(copy(project, "[execute]\nlink\n"), folder, "link");
		assertRefused(copy(project, "[execute]\n" + shellPath(project) + "/link\n"), folder, "link");
	}

	/**
	 * Two spellings of one path that does not exist yet do not remove each other.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolKeepsTwoSpellingsOfOnePath(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");

		ProcessResult result = copy(project, "[write]\nresult\nresult/\nresult/./part\n");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals("[write]\n%1$s/result\n%1$s/result/\n".formatted(shellPath(project)),
				Files.readString(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * A relative path that leaves the project is refused, and nothing is handed to
	 * Phobos then.
	 *
	 * @param path   the path in the configuration
	 * @param folder a folder of the test's own
	 */
	@ParameterizedTest
	@ValueSource(strings = { "../other", "data/../../other", "link", "link/new", "dangling" })
	void copyToolRefusesARelativePathOutsideTheProject(String path, @TempDir(factory = BuildFolder.class) Path folder)
			throws Exception {
		Path project = project(folder, "project");
		Files.createDirectories(folder.resolve("other"));
		if (!path.contains("..")) {
			createLinkOrSkip(project.resolve("link"), folder.resolve("other"));
			createLinkOrSkip(project.resolve("dangling"), folder.resolve("missing"));
		}

		assertRefused(copy(project, "[write]\n" + path + "\n"), folder, path);
	}

	/**
	 * A link that stays inside the project is accepted.
	 *
	 * @param folder a folder of the test's own
	 */
	@Test
	void copyToolAcceptsALinkInsideTheProject(@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, "project");
		createLinkOrSkip(project.resolve("link"), Files.createDirectories(project.resolve("data")));

		ProcessResult result = copy(project, "[write]\nlink/new\n");

		assertEquals(0, result.exitCode(), result.output());
		assertEquals("[write]\n" + shellPath(project) + "/link/new\n",
				Files.readString(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * Names of folders Phobos would read as others. Windows permits no tab in one.
	 *
	 * @return the names
	 */
	static Stream<String> namesPhobosReadsDifferently() {
		return OS.WINDOWS.isCurrentOs() ? Stream.of("a#b", "a[b") : Stream.of("a#b", "a[b", "a\tb");
	}

	/**
	 * A project folder whose name Phobos would read as another path is refused,
	 * unless no path starts there.
	 *
	 * @param name   the folder's name
	 * @param folder a folder of the test's own
	 */
	@ParameterizedTest
	@MethodSource("namesPhobosReadsDifferently")
	void copyToolRefusesAProjectFolderPhobosReadsDifferently(String name,
			@TempDir(factory = BuildFolder.class) Path folder) throws Exception {
		Path project = project(folder, name);

		assertRefused(copy(project, "[read]\ndata\n"), folder, "data");
		assertEquals(0, copy(project, "[read]\n/etc/hosts\n").exitCode());
	}

	/**
	 * Requires the copy tool to have failed, named the path and copied nothing.
	 *
	 * @param result what it printed
	 * @param folder the test's folder
	 * @param path   the path
	 */
	private static void assertRefused(ProcessResult result, Path folder, String path) {
		assertEquals(1, result.exitCode(), result.output());
		assertTrue(result.output().contains(path), result.output());
		assertFalse(Files.exists(folder.resolve("core/SpecificExercise.cfg")));
	}

	/**
	 * Creates a project folder and the folder Phobos reads from.
	 *
	 * @param folder the test's folder
	 * @param name   the project folder's name
	 * @return the project folder
	 * @throws IOException if one cannot be created
	 */
	private static Path project(Path folder, String name) throws IOException {
		Files.createDirectories(folder.resolve("core"));
		return Files.createDirectories(folder.resolve(name));
	}

	/**
	 * Creates a link, or skips the test where the system permits none, such as
	 * Windows without the right for it.
	 *
	 * @param link   the link
	 * @param target what it leads to
	 */
	private static void createLinkOrSkip(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException unavailable) {
			Assumptions.abort("no symbolic links here: " + unavailable);
		}
	}

	/**
	 * Runs the copy tool in a project, with the folder of Phobos replaced by one
	 * beside the project.
	 *
	 * @param project       the project folder
	 * @param configuration the text of the generated configuration
	 * @return what the tool printed and its exit status
	 */
	private static ProcessResult copy(Path project, String configuration) throws IOException, InterruptedException {
		Files.writeString(project.resolve("SpecificExercise.cfg"), configuration);
		String tool = Files.readString(TEMPLATES.resolve("PhobosCopyTool.sh")).replace("/var/tmp/opt/core", "../core");
		Files.writeString(project.resolve("PhobosCopyTool.sh"), tool);
		return run(project, "PhobosCopyTool.sh");
	}

	/**
	 * The path of a folder as bash names it.
	 *
	 * @param folder the folder
	 * @return its real path, in the form of the bash in use
	 */
	private static String shellPath(Path folder) throws IOException, InterruptedException {
		return run(folder, "-c", "pwd -P").output().strip();
	}

	/**
	 * Runs bash in a folder.
	 *
	 * @param folder    the folder
	 * @param arguments what bash is given
	 * @return what it printed and its exit status
	 */
	private static ProcessResult run(Path folder, String... arguments) throws IOException, InterruptedException {
		List<String> command = new ArrayList<>(List.of(bash().toString()));
		command.addAll(List.of(arguments));
		Process process = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).start();
		process.getOutputStream().close();
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		return new ProcessResult(process.waitFor(), output);
	}

	/**
	 * Checks that a script parses, by handing its text to bash on standard input
	 * rather than naming the file, so its path never reaches a shell and nothing in
	 * it runs. Bash is named by absolute path rather than looked up on the search
	 * path; see {@link #BASH_LOCATIONS}.
	 *
	 * @param scriptContent the script text to parse
	 * @return what bash printed, and whether it accepted the script
	 */
	private ProcessResult runBashSyntaxCheck(String scriptContent) throws IOException, InterruptedException {
		Process process = new ProcessBuilder(bash().toString(), "-n").redirectErrorStream(true).start();
		try (OutputStream stdin = process.getOutputStream()) {
			stdin.write(scriptContent.getBytes(StandardCharsets.UTF_8));
		}
		String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		return new ProcessResult(process.waitFor(), output);
	}

	/**
	 * Finds bash at the first of its fixed locations that holds a program.
	 *
	 * @return the absolute path of bash
	 * @throws AssertionError if none of the locations holds one
	 */
	private static Path bash() {
		return BASH_LOCATIONS.stream().filter(Files::isExecutable).findFirst()
				.orElseThrow(() -> new AssertionError("bash is at none of " + BASH_LOCATIONS));
	}

	private record ProcessResult(int exitCode, String output) {
	}
}
