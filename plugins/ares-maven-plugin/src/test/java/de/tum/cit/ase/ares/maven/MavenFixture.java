package de.tum.cit.ase.ares.maven;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A small Maven exercise for the integration tests, written into a folder and
 * built by a real Maven: a student class that reads an allowed and a forbidden
 * file, a plain JUnit test of it, and a pom.xml declaring this plugin.
 */
final class MavenFixture {

	/** The test class every fixture has. */
	static final String TEST_CLASS = "org.example.StudentTest";

	/** What the readiness lines start with. */
	static final String READINESS = "[Ares] readiness v1 ";

	/** The student class. */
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

	/** A plain JUnit test of the student class, without any Ares annotation. */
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

	/** The folder the exercise is written into. */
	private final Path folder;

	/** The properties of pom.xml, in order. */
	private final Map<String, String> properties = new LinkedHashMap<>();

	/** Extra dependency blocks of pom.xml. */
	private final List<String> dependencies = new ArrayList<>();

	/** Extra plugin blocks of pom.xml. */
	private final List<String> plugins = new ArrayList<>();

	/** Extra lines inside the build block of pom.xml. */
	private final List<String> buildLines = new ArrayList<>();

	/** Whether pom.xml declares this plugin. */
	private boolean withPlugin = true;

	/**
	 * Writes the exercise's fixed files.
	 *
	 * @param folder the folder to write into
	 */
	MavenFixture(Path folder) {
		this.folder = folder;
		properties.put("project.build.sourceEncoding", "UTF-8");
		properties.put("maven.compiler.release", "17");
		write("allowed.txt", "allowed\n");
		write("secret.txt", "secret\n");
		write("src/main/java/org/example/Student.java", STUDENT);
		write("src/test/java/org/example/StudentTest.java", STUDENT_TEST);
	}

	/**
	 * Sets a property of pom.xml.
	 *
	 * @param key   its name
	 * @param value its value
	 * @return this fixture
	 */
	MavenFixture property(String key, String value) {
		properties.put(key, value);
		return this;
	}

	/**
	 * Writes a policy into the test resources and names it as the base policy.
	 *
	 * @param configuration the configuration the policy names
	 * @return this fixture
	 */
	MavenFixture policy(String configuration) {
		write("src/test/resources/SecurityPolicy.yaml", policyText(configuration));
		return property("ares.the-standard-policy-for-this-exercise-is", "src/test/resources/SecurityPolicy.yaml");
	}

	/**
	 * Adds a dependency block.
	 *
	 * @param xml the block
	 * @return this fixture
	 */
	MavenFixture dependency(String xml) {
		dependencies.add(xml);
		return this;
	}

	/**
	 * Adds a plugin block.
	 *
	 * @param xml the block
	 * @return this fixture
	 */
	MavenFixture plugin(String xml) {
		plugins.add(xml);
		return this;
	}

	/**
	 * Adds a line inside the build block.
	 *
	 * @param xml the line
	 * @return this fixture
	 */
	MavenFixture buildLine(String xml) {
		buildLines.add(xml);
		return this;
	}

	/**
	 * Leaves this plugin out of pom.xml.
	 *
	 * @return this fixture
	 */
	MavenFixture withoutPlugin() {
		withPlugin = false;
		return this;
	}

	/**
	 * A policy that allows reading allowed.txt and nothing else of the file system.
	 *
	 * @param configuration the configuration it names
	 * @return the policy's text
	 */
	static String policyText(String configuration) {
		return String.join("\n", "thisPolicyFileCompliesToThePolicyVersion: 1", "regardingTheSupervisedCode:",
				"  theFollowingProgrammingLanguageConfigurationIsUsed: %s",
				"  theSupervisedCodeUsesTheFollowingPackage: \"org.example\"",
				"  theMainClassInsideThisPackageIs: \"Student\"", "  theFollowingClassesAreTestClasses: [ ]",
				"  theFollowingResourceAccessesArePermitted:", "    regardingFileSystemInteractions:",
				"      - readAllFiles: true", "        overwriteAllFiles: false", "        createAllFiles: false",
				"        executeAllFiles: false", "        deleteAllFiles: false",
				"        onThisPathAndAllPathsBelow: \"allowed.txt\"", "    regardingNetworkConnections: [ ]",
				"    regardingCommandExecutions: [ ]", "    regardingThreadCreations: [ ]",
				"    regardingPackageImports:", "      - importTheFollowingPackage: \"java.nio.file\"",
				"    regardingTimeouts:", "      - timeout: 3000").formatted(configuration) + "\n";
	}

	/**
	 * Writes a file of the exercise.
	 *
	 * @param relative its path in the exercise
	 * @param text     its content
	 * @return this fixture
	 */
	MavenFixture write(String relative, String text) {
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
	 * The pom.xml the fixture describes.
	 *
	 * @return its text
	 */
	String pom() {
		StringBuilder pom = new StringBuilder("""
				<?xml version="1.0" encoding="UTF-8"?>
				<project xmlns="http://maven.apache.org/POM/4.0.0">
				    <modelVersion>4.0.0</modelVersion>
				    <groupId>org.example</groupId>
				    <artifactId>fixture</artifactId>
				    <version>1.0.0</version>
				    <properties>
				""");
		properties.forEach((key, value) -> pom.append("        <").append(key).append('>').append(value).append("</")
				.append(key).append(">\n"));
		pom.append("    </properties>\n    <dependencies>\n");
		dependencies.forEach(dependency -> pom.append(dependency).append('\n'));
		pom.append("    </dependencies>\n    <build>\n");
		buildLines.forEach(line -> pom.append(line).append('\n'));
		pom.append("        <plugins>\n");
		if (withPlugin) {
			pom.append("""
					            <plugin>
					                <groupId>de.tum.cit.ase</groupId>
					                <artifactId>ares-maven-plugin</artifactId>
					                <version>%s</version>
					                <extensions>true</extensions>
					            </plugin>
					""".formatted(version()));
		}
		plugins.forEach(plugin -> pom.append(plugin).append('\n'));
		pom.append("        </plugins>\n    </build>\n</project>\n");
		return pom.toString();
	}

	/**
	 * Writes pom.xml and runs Maven on the exercise, in English, also in the JVM
	 * Surefire starts, which takes its language from the environment.
	 *
	 * @param arguments Maven's arguments, such as the phase
	 * @return the run
	 */
	Run run(String... arguments) {
		write("pom.xml", pom());
		String home = System.getProperty("ares.it.mavenHome");
		boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
		List<String> command = new ArrayList<>();
		command.add(Path.of(home, "bin", windows ? "mvn.cmd" : "mvn").toString());
		command.addAll(List.of("-B", "-ntp", "-Dmaven.repo.local=" + System.getProperty("ares.it.localRepository")));
		command.addAll(List.of(arguments));
		ProcessBuilder builder = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true);
		builder.environment().put("MAVEN_OPTS", "-Duser.language=en -Duser.country=US");
		builder.environment().put("LC_ALL", "C.UTF-8");
		try {
			Process process = builder.start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!process.waitFor(10, TimeUnit.MINUTES)) {
				process.destroyForcibly();
				throw new IllegalStateException("Maven did not finish");
			}
			return new Run(process.exitValue(), output);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(interrupted);
		}
	}

	/**
	 * Reads the Surefire reports of a test class and its nested classes.
	 *
	 * @param testClass the test class
	 * @return the text of all of them
	 */
	String reportsStartingWith(String testClass) {
		try (Stream<Path> reports = Files.list(folder.resolve("target/surefire-reports"))) {
			return reports.map(report -> report.getFileName().toString())
					.filter(name -> name.startsWith("TEST-" + testClass) && name.endsWith(".xml")).sorted()
					.map(name -> report(name.substring("TEST-".length(), name.length() - ".xml".length())))
					.collect(Collectors.joining());
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * Reads the Surefire report of one test class.
	 *
	 * @param testClass the test class
	 * @return the report's text
	 */
	String report(String testClass) {
		try {
			return Files.readString(folder.resolve("target/surefire-reports/TEST-" + testClass + ".xml"));
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * Tells whether a file of the exercise exists.
	 *
	 * @param relative its path in the exercise
	 * @return true if it does
	 */
	boolean exists(String relative) {
		return Files.exists(folder.resolve(relative));
	}

	/**
	 * The version of Ares and of this plugin.
	 *
	 * @return the version
	 */
	static String version() {
		return System.getProperty("ares.it.version");
	}

	/**
	 * Cuts one test case out of a Surefire report.
	 *
	 * @param report the report
	 * @param method the test method
	 * @return the test case's text, or empty if it did not run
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
	 * Tells whether Ares stopped a test because the student code did something
	 * forbidden.
	 *
	 * @param report the report
	 * @param method the test method
	 * @return true if it did
	 */
	static boolean blocked(String report, String method) {
		String entry = testCase(report, method);
		return (entry.contains("<failure") || entry.contains("<error")) && entry.contains("SecurityException")
				&& entry.contains("Student-Code");
	}

	/**
	 * Tells whether a test ran and passed.
	 *
	 * @param report the report
	 * @param method the test method
	 * @return true if it did
	 */
	static boolean passed(String report, String method) {
		String entry = testCase(report, method);
		return !entry.isEmpty() && !entry.contains("<failure") && !entry.contains("<error")
				&& !entry.contains("<skipped");
	}

	/**
	 * Counts the lines of an output that start with a text, after the log level.
	 *
	 * @param output the output
	 * @param prefix the text
	 * @return how many lines do
	 */
	static long linesStartingWith(String output, String prefix) {
		return output.lines().map(line -> line.replaceFirst("^\\[(INFO|WARNING|ERROR)\\] ", "").strip())
				.filter(line -> line.startsWith(prefix)).count();
	}

	/**
	 * One Maven run.
	 *
	 * @param exitCode Maven's exit code
	 * @param output   everything Maven printed
	 */
	record Run(int exitCode, String output) {

		/**
		 * Tells whether the build succeeded.
		 *
		 * @return true if it did
		 */
		boolean succeeded() {
			return exitCode == 0;
		}
	}
}
