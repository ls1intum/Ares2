package de.tum.cit.ase.ares.api.securitytest.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Starts real JVMs in a project folder, with the class path a build tool would
 * hand them, and lets Ares arm its checks there. So the folders come from the
 * JVM and not from the test. The name of the folder holds a space and an
 * umlaut.
 */
class OutputFolderCheckForkedTest {

	/** The folder for the project. */
	@TempDir
	Path temporaryDirectory;

	/** The project the JVM runs in. */
	private Path project;

	/**
	 * Creates the project folder.
	 *
	 * @throws IOException if that fails
	 */
	@BeforeEach
	void createTheProject() throws IOException {
		project = Files
				.createDirectories(BuildToolConfiguration.canonicalise(temporaryDirectory).resolve("\u00dcbung 1"));
	}

	/**
	 * With the default folders Ares arms its checks.
	 *
	 * @param tool the build tool
	 * @throws Exception if the JVM cannot be run
	 */
	@ParameterizedTest
	@ValueSource(strings = { "MAVEN", "GRADLE" })
	void armsWithTheDefaultFolders(String tool) throws Exception {
		describe(tool);

		assertTrue(probe(policy(tool), compiled(production(tool)), compiledTests(tests(tool))).contains("ARMED"));
	}

	/**
	 * A build that writes the production classes elsewhere is refused before
	 * anything is armed, while the default folder holds the classes of an earlier
	 * build, is empty or is missing.
	 *
	 * @param tool    the build tool
	 * @param earlier the state of the default folder
	 * @throws Exception if the JVM cannot be run
	 */
	@ParameterizedTest
	@CsvSource({ "MAVEN,stale", "MAVEN,empty", "MAVEN,missing", "GRADLE,stale", "GRADLE,empty", "GRADLE,missing" })
	void refusesAnotherProductionFolder(String tool, String earlier) throws Exception {
		describe(tool);
		Path production = production(tool);
		if ("empty".equals(earlier)) {
			Files.createDirectories(production);
		}
		if ("stale".equals(earlier)) {
			compiled(production);
		}
		Path other = compiled(project.resolve("out/main"));

		assertRefused(other, production, probe(policy(tool), other, compiledTests(tests(tool))));
	}

	/**
	 * Another context class loader or a changed class path property does not hide
	 * the folder: Ares asks the loader that loaded Ares itself.
	 *
	 * @throws Exception if the JVM cannot be run
	 */
	@Test
	void findsTheFolderWhateverTheThreadSays() throws Exception {
		describe("MAVEN");
		Path production = compiled(production("MAVEN"));
		Path other = compiled(project.resolve("out/main"));

		assertRefused(other, production, probeAs("tamper", policy("MAVEN"), other, compiledTests(tests("MAVEN"))));
	}

	/**
	 * Without a policy Maven is refused as well when the default folder holds the
	 * classes of an earlier build.
	 *
	 * @throws Exception if the JVM cannot be run
	 */
	@Test
	void refusesAnotherProductionFolderWithoutAPolicy() throws Exception {
		describe("MAVEN");
		Path production = compiled(production("MAVEN"));
		Path other = compiled(project.resolve("out/main"));
		source("src/main/java", "p/Student.java", "package p; public class Student { }");

		assertRefused(other, production, probe(null, other, compiledTests(tests("MAVEN"))));
	}

	/**
	 * Test classes missing from the default folder are refused earlier, and the
	 * message names the setting as a possible cause.
	 *
	 * @throws Exception if the JVM cannot be run
	 */
	@Test
	void namesTheSettingWhenTheTestClassesAreElsewhere() throws Exception {
		describe("MAVEN");

		String output = probe(policy("MAVEN"), compiled(production("MAVEN")),
				compiledTests(project.resolve("out/test")));

		assertTrue(output.contains("REFUSED "
				+ Messages.localized("security.policy.exempted.test.class.unverified", "p.CheckTest", tests("MAVEN"))),
				output);
		assertTrue(output.contains("GradleSourceRoots.gradle"), output);
	}

	/**
	 * An empty submission is armed with and without a policy, so the tests can give
	 * their feedback.
	 *
	 * @param withPolicy whether a policy applies
	 * @throws Exception if the JVM cannot be run
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void armsAnEmptySubmission(boolean withPolicy) throws Exception {
		describe("MAVEN");
		Path production = Files.createDirectories(production("MAVEN"));

		String output = probe(withPolicy ? policy("MAVEN") : null, production, compiledTests(tests("MAVEN")));

		assertTrue(output.contains("ARMED"), output);
	}

	/**
	 * The output of a further source set passes without a report from Gradle.
	 *
	 * @throws Exception if the JVM cannot be run
	 */
	@Test
	void armsWithAFurtherSourceSet() throws Exception {
		describe("GRADLE");
		Path further = compiled(project.resolve("build/classes/java/integrationTest"));

		String output = probe(policy("GRADLE"), compiled(production("GRADLE")), compiledTests(tests("GRADLE")),
				further);

		assertTrue(output.contains("ARMED"), output);
	}

	/**
	 * Writes the build file by which Ares recognises the tool.
	 *
	 * @param tool the build tool
	 * @throws IOException if it cannot be written
	 */
	private void describe(String tool) throws IOException {
		Files.writeString(project.resolve("MAVEN".equals(tool) ? "pom.xml" : "build.gradle"),
				"MAVEN".equals(tool) ? "<project/>" : "");
	}

	/**
	 * The default folder of the production classes.
	 *
	 * @param tool the build tool
	 * @return the folder
	 */
	private Path production(String tool) {
		return project.resolve("MAVEN".equals(tool) ? "target/classes" : "build/classes/java/main");
	}

	/**
	 * The default folder of the test classes.
	 *
	 * @param tool the build tool
	 * @return the folder
	 */
	private Path tests(String tool) {
		return project.resolve("MAVEN".equals(tool) ? "target/test-classes" : "build/classes/java/test");
	}

	/**
	 * Compiles the student's class into a folder.
	 *
	 * @param output the folder
	 * @return the folder
	 * @throws IOException if the source cannot be written
	 */
	private Path compiled(Path output) throws IOException {
		return compile("p/Student.java", "package p; public class Student { }", output);
	}

	/**
	 * Compiles the test class into a folder.
	 *
	 * @param output the folder
	 * @return the folder
	 * @throws IOException if the source cannot be written
	 */
	private Path compiledTests(Path output) throws IOException {
		return compile("p/CheckTest.java", "package p; class CheckTest { }", output);
	}

	/**
	 * Compiles one source, kept outside the source folders, into a folder.
	 *
	 * @param name   the file
	 * @param text   the source
	 * @param output the folder
	 * @return the folder
	 * @throws IOException if the source cannot be written
	 */
	private Path compile(String name, String text, Path output) throws IOException {
		Path source = source("sources", name, text);
		int status = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d",
				Files.createDirectories(output).toString(), source.toString());
		assertEquals(0, status, "the fixture does not compile: " + name);
		return output;
	}

	/**
	 * Writes a source file.
	 *
	 * @param root the source folder
	 * @param name the file
	 * @param text the source
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private Path source(String root, String name, String text) throws IOException {
		Path file = project.resolve(root).resolve(name);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, text);
	}

	/**
	 * Writes a policy that permits nothing.
	 *
	 * @param tool the build tool
	 * @return the policy file
	 * @throws IOException if it cannot be written
	 */
	private Path policy(String tool) throws IOException {
		return Files.writeString(project.resolve("policy.yaml"),
				String.join("\n", "thisPolicyFileCompliesToThePolicyVersion: 1", "regardingTheSupervisedCode:",
						"  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_" + tool
								+ "_ARCHUNIT_AND_INSTRUMENTATION",
						"  theSupervisedCodeUsesTheFollowingPackage: \"p\"",
						"  theMainClassInsideThisPackageIs: \"Student\"",
						"  theFollowingClassesAreTestClasses: [ \"p.CheckTest\" ]",
						"  theFollowingResourceAccessesArePermitted:", "    regardingFileSystemInteractions: [ ]",
						"    regardingNetworkConnections: [ ]", "    regardingCommandExecutions: [ ]",
						"    regardingThreadCreations: [ ]", "    regardingPackageImports: [ ]",
						"    regardingTimeouts: [ ]", ""));
	}

	/**
	 * Asserts that Ares refused and named both folders.
	 *
	 * @param unknown    the folder the tests run from
	 * @param production the folder Ares reads
	 * @param output     what the JVM printed
	 */
	private static void assertRefused(Path unknown, Path production, String output) {
		assertTrue(
				output.contains("REFUSED " + Messages.localized("security.output.folder.unknown", unknown, production)),
				output);
	}

	/**
	 * Runs the probe without changing its thread or properties first.
	 *
	 * @param policy  the policy file, or null for none
	 * @param folders the output folders, which come first on the class path
	 * @return what it printed
	 * @throws Exception if the JVM cannot be run or times out
	 */
	private String probe(Path policy, Path... folders) throws Exception {
		return probeAs("plain", policy, folders);
	}

	/**
	 * Runs the probe in the project folder with the Ares agent.
	 *
	 * @param mode    {@code tamper} or {@code plain}
	 * @param policy  the policy file, or null for none
	 * @param folders the output folders, which come first on the class path
	 * @return what it printed
	 * @throws Exception if the JVM cannot be run or times out
	 */
	private String probeAs(String mode, Path policy, Path... folders) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
				.filter(argument -> argument.startsWith("-javaagent:") && argument.endsWith("-agent.jar")
						|| argument.startsWith("-Xbootclasspath/a:") || argument.startsWith("--add-"))
				.forEach(command::add);
		command.addAll(List.of("-Dstdout.encoding=UTF-8", "-Dfile.encoding=UTF-8",
				"-Duser.language=" + java.util.Locale.getDefault().getLanguage(), "-cp",
				String.join(File.pathSeparator,
						Stream.concat(Stream.of(folders).map(Path::toString),
								Stream.of(System.getProperty("surefire.test.class.path",
										System.getProperty("java.class.path"))))
								.toList()),
				OutputFolderCheckProbe.class.getName(), mode));
		if (policy != null) {
			command.add(policy.toString());
		}
		Path log = temporaryDirectory.resolve("probe.log");
		Process child = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true)
				.redirectOutput(log.toFile()).start();
		try {
			assertTrue(child.waitFor(3, TimeUnit.MINUTES), "the probe timed out");
			return Files.readString(log, StandardCharsets.UTF_8);
		} finally {
			child.destroyForcibly();
		}
	}
}
