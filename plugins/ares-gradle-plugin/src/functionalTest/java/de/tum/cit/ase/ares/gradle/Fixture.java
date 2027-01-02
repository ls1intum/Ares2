package de.tum.cit.ase.ares.gradle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;

/**
 * A minimal exercise for one functional test: a student class that reads an
 * allowed and a forbidden file, a plain test without any Ares annotation, and a
 * build file the test completes. It runs through a real Gradle build with the
 * plugin under test.
 */
final class Fixture {

	/** Switches Ares on or off for the exercise. */
	static final String ENABLED = "ares.is-enabled-for-this-exercise";

	/** Names the base policy. */
	static final String POLICY = "ares.the-standard-policy-for-this-exercise-is";

	/** Switches the instrumentation agent on or off. */
	static final String AGENT = "ares.instrumentation.agent-is-enabled-in-this-exercise";

	/** Switches the AspectJ weaver on or off. */
	static final String WEAVER = "ares.aspectj.weaver-is-enabled-in-this-exercise";

	/** How every readiness line starts. */
	static final String READINESS = "[Ares] readiness v1 ";

	/** The test class every fixture carries. */
	static final String TEST_CLASS = "org.example.StudentTest";

	/** The line every fixture's plugin block carries. */
	static final String PLUGINS = "plugins {\n    id 'java'\n    id 'de.tum.cit.ase.ares'\n}\n\nrepositories {\n    mavenCentral()\n}\n\n";

	/** The test that reads both files and the class that does the reading. */
	private static final String STUDENT = """
			package org.example;

			import java.io.IOException;
			import java.nio.file.Files;
			import java.nio.file.Path;

			public final class Student {
			    public static String readAllowed() throws IOException {
			        return Files.readString(Path.of("allowed.txt")).trim();
			    }

			    public static String readForbidden() throws IOException {
			        return Files.readString(Path.of("secret.txt")).trim();
			    }
			}
			""";

	/** A plain JUnit Jupiter test, with no Ares annotation. */
	private static final String STUDENT_TEST = """
			package org.example;

			import static org.junit.jupiter.api.Assertions.assertEquals;

			import org.junit.jupiter.api.Test;

			class StudentTest {
			    @Test
			    void readsAllowed() throws Exception {
			        assertEquals("allowed", Student.readAllowed());
			    }

			    @Test
			    void readsForbidden() throws Exception {
			        assertEquals("secret", Student.readForbidden());
			    }
			}
			""";

	/** The folder of the fixture. */
	private final Path folder;

	/** Extra lines appended to the build file. */
	private final List<String> buildLines = new ArrayList<>();

	/** The build file's beginning, the plugin block by default. */
	private String head = PLUGINS;

	/** The lines of the fixture's gradle.properties, an English build first. */
	private final List<String> gradleProperties = new ArrayList<>(
			List.of("org.gradle.jvmargs=-Duser.language=en -Duser.country=US"));

	/**
	 * The build file's name: build.gradle, or build.gradle.kts for the Kotlin DSL.
	 */
	private String buildFile = "build.gradle";

	/**
	 * Creates the fixture's files in the given folder.
	 *
	 * @param folder an empty folder
	 */
	Fixture(Path folder) {
		this.folder = folder;
		write("settings.gradle", "rootProject.name = 'fixture'\n");
		write("allowed.txt", "allowed\n");
		write("secret.txt", "secret\n");
		write("src/main/java/org/example/Student.java", STUDENT);
		write("src/test/java/org/example/StudentTest.java", STUDENT_TEST);
	}

	/**
	 * Returns the fixture's folder.
	 *
	 * @return the folder
	 */
	Path folder() {
		return folder;
	}

	/**
	 * Replaces the beginning of the build file.
	 *
	 * @param newHead the new beginning
	 * @return this fixture
	 */
	Fixture head(String newHead) {
		head = newHead;
		return this;
	}

	/**
	 * Writes the build file in the Kotlin DSL from now on.
	 *
	 * @return this fixture
	 */
	Fixture kotlin() {
		buildFile = "build.gradle.kts";
		return this;
	}

	/**
	 * Adds a line to gradle.properties.
	 *
	 * @param line the line
	 * @return this fixture
	 */
	Fixture gradleProperty(String line) {
		gradleProperties.add(line);
		return this;
	}

	/**
	 * Adds a line to the build file.
	 *
	 * @param line the line
	 * @return this fixture
	 */
	Fixture line(String line) {
		buildLines.add(line);
		return this;
	}

	/**
	 * Sets one Ares setting as an {@code ext} line.
	 *
	 * @param key   the setting
	 * @param value its value
	 * @return this fixture
	 */
	Fixture setting(String key, String value) {
		return line("ext['" + key + "'] = '" + value + "'");
	}

	/**
	 * Writes a policy that allows reading {@code allowed.txt} only, for the given
	 * configuration, and names it as the base policy.
	 *
	 * @param configuration the policy's programming language configuration
	 * @return this fixture
	 */
	Fixture policy(String configuration) {
		write("src/test/resources/SecurityPolicy.yaml", policyText(configuration));
		return setting("ares.the-standard-policy-for-this-exercise-is", "src/test/resources/SecurityPolicy.yaml");
	}

	/**
	 * A policy allowing a read of {@code allowed.txt} only.
	 *
	 * @param configuration the policy's programming language configuration
	 * @return the policy's text
	 */
	static String policyText(String configuration) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: %s
				  theSupervisedCodeUsesTheFollowingPackage: "org.example"
				  theMainClassInsideThisPackageIs: "Student"
				  theFollowingClassesAreTestClasses: [ ]
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions:
				      - readAllFiles: true
				        overwriteAllFiles: false
				        createAllFiles: false
				        executeAllFiles: false
				        deleteAllFiles: false
				        onThisPathAndAllPathsBelow: "allowed.txt"
				    regardingNetworkConnections: [ ]
				    regardingCommandExecutions: [ ]
				    regardingThreadCreations: [ ]
				    regardingPackageImports:
				      - importTheFollowingPackage: "java.nio.file"
				    regardingTimeouts:
				      - timeout: 3000
				""".formatted(configuration);
	}

	/**
	 * Writes a file of the fixture, creating its folders.
	 *
	 * @param relative the file's path inside the fixture
	 * @param text     its content
	 * @return this fixture
	 */
	Fixture write(String relative, String text) {
		try {
			Path file = folder.resolve(relative);
			Files.createDirectories(file.getParent());
			Files.writeString(file, text);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		return this;
	}

	/**
	 * Writes the build file and prepares a run with the given arguments.
	 *
	 * @param arguments the Gradle arguments
	 * @return the runner
	 */
	GradleRunner runner(String... arguments) {
		write(buildFile, head + String.join("\n", buildLines) + "\n");
		write("gradle.properties", String.join("\n", gradleProperties) + "\n");
		List<String> all = new ArrayList<>(List.of(arguments));
		all.addAll(List.of("--init-script", initScript().toString(), "--stacktrace"));
		GradleRunner runner = GradleRunner.create().withProjectDir(folder.toFile()).withPluginClasspath()
				.withArguments(all);
		String version = System.getProperty("ares.functionalTest.gradleVersion");
		return version == null ? runner : runner.withGradleVersion(version);
	}

	/**
	 * Runs a build that must succeed.
	 *
	 * @param arguments the Gradle arguments
	 * @return the result
	 */
	BuildResult build(String... arguments) {
		return runner(arguments).build();
	}

	/**
	 * Runs a build that must fail.
	 *
	 * @param arguments the Gradle arguments
	 * @return the result
	 */
	BuildResult fail(String... arguments) {
		return runner(arguments).buildAndFail();
	}

	/**
	 * Writes the init script that takes Ares from the local Maven repository only.
	 */
	private Path initScript() {
		String repository = System.getProperty("ares.functionalTest.mavenLocal");
		Path script = folder.resolve("ares-local.init.gradle");
		write("ares-local.init.gradle", """
				allprojects {
				    repositories {
				        exclusiveContent {
				            forRepository { maven { url = uri('%s') } }
				            filter { includeGroup 'de.tum.cit.ase' }
				        }
				    }
				}
				""".formatted(Path.of(repository).toUri()));
		return script;
	}

	/**
	 * The Ares version under test.
	 *
	 * @return the version
	 */
	static String aresVersion() {
		return System.getProperty("ares.functionalTest.aresVersion");
	}

	/**
	 * Whether a file or folder of the fixture exists.
	 *
	 * @param relative its path inside the fixture
	 * @return true if it exists
	 */
	boolean exists(String relative) {
		return Files.exists(folder.resolve(relative));
	}

	/**
	 * Reads the test report of one test class.
	 *
	 * @param task      the test task's name
	 * @param testClass the test class's full name
	 * @return the report's XML text
	 */
	String report(String task, String testClass) {
		try {
			return Files.readString(folder.resolve("build/test-results/" + task + "/TEST-" + testClass + ".xml"));
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * Reads every XML test result a test task wrote, together. Gradle 8 reports a
	 * failure of the whole test run only there, not on the console.
	 *
	 * @param task the test task's name
	 * @return the results' XML text, empty if there are none
	 */
	String allReports(String task) {
		Path results = folder.resolve("build/test-results/" + task);
		if (!Files.isDirectory(results)) {
			return "";
		}
		try (Stream<Path> files = Files.list(results)) {
			StringBuilder text = new StringBuilder();
			for (Path file : files.filter(file -> file.toString().endsWith(".xml")).sorted().toList()) {
				text.append(Files.readString(file));
			}
			return text.toString();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * Cuts one test's entry out of a report, empty if the test is missing.
	 *
	 * @param report the report's XML text
	 * @param method the test method's name
	 * @return the entry
	 */
	static String testCase(String report, String method) {
		int start = report.indexOf("<testcase name=\"" + method + "\"");
		if (start < 0) {
			return "";
		}
		int tagEnd = report.indexOf('>', start);
		if (report.charAt(tagEnd - 1) == '/') {
			return report.substring(start, tagEnd + 1);
		}
		return report.substring(start, report.indexOf("</testcase>", start));
	}

	/**
	 * Whether Ares stopped one test because the student's code did something the
	 * policy forbids, rather than refusing to set itself up.
	 *
	 * @param report the report's XML text
	 * @param method the test method's name
	 * @return true if it failed with a student-code security exception
	 */
	static boolean blocked(String report, String method) {
		String entry = testCase(report, method);
		return entry.contains("<failure") && entry.contains("SecurityException") && entry.contains("Student-Code");
	}

	/**
	 * Whether one test of the report ran and passed.
	 *
	 * @param report the report's XML text
	 * @param method the test method's name
	 * @return true if it is present and has neither a failure nor an error
	 */
	static boolean passed(String report, String method) {
		String entry = testCase(report, method);
		return !entry.isEmpty() && !entry.contains("<failure") && !entry.contains("<error")
				&& !entry.contains("<skipped");
	}

	/**
	 * Counts how often a line occurs in the build output.
	 *
	 * @param output the build output
	 * @param prefix how the line starts
	 * @return the number of lines starting so
	 */
	static long linesStartingWith(String output, String prefix) {
		return output.lines().map(String::strip).filter(line -> line.startsWith(prefix)).count();
	}
}
