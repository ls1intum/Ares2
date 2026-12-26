package de.tum.cit.ase.ares.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Checks the actual Gradle and Maven artefacts: a failed hidden test shows only
 * its fixed text, while a public failure keeps its details.
 */
class HiddenFeedbackReportArtifactsTest {

	/** JUnit release used by the exercise report probes. */
	private static final String JUNIT_VERSION = "6.1.3";

	/** What Maven or Gradle prints when a download from a repository fails. */
	private static final List<String> DOWNLOAD_FAILURES = List.of("Could not transfer artifact", "Could not GET '",
			"Could not HEAD '");

	/** The causes of a failed download that mean the repository is unreachable. */
	private static final List<String> OUTAGE_CAUSES = List.of("timed out", "Connection refused", "Connection reset",
			"No route to host", "UnknownHostException", "terminated the handshake", "status code: 429",
			"status code 429", "status code: 5", "status code 5");

	/** The fixed text of a failed hidden test. */
	private static final String HIDDEN_FAILURE = "Ares Security Error (Reason: Student-Code; Stage: Execution): Hidden test failed.";

	/** A failed hidden result and a readable public control. */
	private static final String FIXTURE = """
			package org.example;
			import java.io.OutputStream;
			import java.io.PrintStream;
			import java.lang.reflect.Method;
			import org.junit.jupiter.api.Test;
			import org.junit.jupiter.api.extension.ExtendWith;
			import org.junit.jupiter.api.extension.ExtensionContext;
			import org.junit.jupiter.api.extension.InvocationInterceptor;
			import org.junit.jupiter.api.extension.ReflectiveInvocationContext;
			class HiddenFeedbackArtifactFixtureTest {
			    /** The fixed failure Ares reports for a hidden test, without a stack. */
			    static SecurityException hiddenFailure() {
			        SecurityException failure = new SecurityException("%s");
			        failure.setStackTrace(new StackTraceElement[0]);
			        return failure;
			    }
			    /** Reproduces hidden stream capture at the report boundary. */
			    static final class HiddenOutput implements InvocationInterceptor {
			        /** Discards test output while preserving the surrounding streams. */
			        @Override public void interceptTestMethod(Invocation<Void> invocation,
			                ReflectiveInvocationContext<Method> method, ExtensionContext context) throws Throwable {
			            PrintStream previousOut = System.out;
			            PrintStream previousErr = System.err;
			            try (PrintStream sink = new PrintStream(OutputStream.nullOutputStream())) {
			                System.setOut(sink);
			                System.setErr(sink);
			                invocation.proceed();
			            } finally {
			                System.setOut(previousOut);
			                System.setErr(previousErr);
			            }
			        }
			    }
			    /** Fails without publishing its streams. */
			    @ExtendWith(HiddenOutput.class) @Test void hidden() {
			        System.out.print("SECRET_HIDDEN_OUT");
			        System.err.print("SECRET_HIDDEN_ERR");
			        throw hiddenFailure();
			    }
			    /** Keeps a public failure and its streams readable. */
			    @Test void publicFailure() {
			        System.out.print("PUBLIC_STDOUT");
			        System.err.print("PUBLIC_STDERR");
			        throw new AssertionError("VISIBLE_PUBLIC_REPORT");
			    }
			}
			""".formatted(HIDDEN_FAILURE);

	/**
	 * Gradle's reports show a failed hidden test with its fixed text only, and its
	 * console log no secret.
	 */
	@Test
	void gradleReportHidesDiagnostics(@TempDir Path project) throws Exception {
		Path source = Files.createDirectories(project.resolve("src/test/java/org/example"));
		Files.writeString(source.resolve("HiddenFeedbackArtifactFixtureTest.java"), FIXTURE);
		Path script = Path.of("examples/ares-exercise-gradle/gradle/AresHiddenReports.gradle").toAbsolutePath();
		Files.writeString(project.resolve("build.gradle"),
				"""
						plugins { id 'java' }
						repositories { mavenCentral() }
						dependencies { testImplementation 'org.junit.jupiter:junit-jupiter:%s'; testRuntimeOnly 'org.junit.platform:junit-platform-launcher:%s' }
						test { useJUnitPlatform() }
						apply from: '%s'
						"""
						.formatted(JUNIT_VERSION, JUNIT_VERSION,
								script.toString().replace("\\", "/").replace("'", "\\'")));
		String output = run(List.of(Path.of("examples/ares-exercise-gradle", launcher("gradlew", "gradlew.bat"))
				.toAbsolutePath().toString(), "--no-daemon", "-p", project.toString(), "test"), project);
		Path xml = project.resolve("build/test-results/test/TEST-org.example.HiddenFeedbackArtifactFixtureTest.xml");
		requireReport(xml, output);
		assertOpaqueFailure(xml);
		assertThat(Files.readString(xml)).contains("VISIBLE_PUBLIC_REPORT", "PUBLIC_STDOUT", "PUBLIC_STDERR")
				.doesNotContain("SECRET_HIDDEN");
		assertThat(output).doesNotContain("SECRET_HIDDEN");
		assertThat(Files.readString(findHtml(project, "hidden().html"))).doesNotContain("SECRET_HIDDEN");
		assertThat(Files.readString(findHtml(project, "publicFailure().html"))).contains("VISIBLE_PUBLIC_REPORT");
	}

	/** Surefire shows a failed hidden test with its fixed text only. */
	@Test
	void mavenSurefireHidesDiagnostics(@TempDir Path project) throws Exception {
		Path source = Files.createDirectories(project.resolve("src/test/java/org/example"));
		Files.writeString(source.resolve("HiddenFeedbackArtifactFixtureTest.java"), FIXTURE);
		Files.writeString(project.resolve("pom.xml"),
				"""
						<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
						<modelVersion>4.0.0</modelVersion><groupId>org.example</groupId><artifactId>hidden-feedback-report</artifactId><version>1</version>
						<properties><maven.compiler.source>17</maven.compiler.source><maven.compiler.target>17</maven.compiler.target></properties>
						<dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>%s</version><scope>test</scope></dependency></dependencies>
						<build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-surefire-plugin</artifactId><version>3.6.0</version>
						<configuration><printSummary>false</printSummary><useFile>true</useFile></configuration></plugin></plugins></build>
						</project>
						"""
						.formatted(JUNIT_VERSION));
		String output = run(List.of(launcher("mvn", "mvn.cmd"), "-q", "test"), project);
		Path xml = project.resolve("target/surefire-reports/TEST-org.example.HiddenFeedbackArtifactFixtureTest.xml");
		requireReport(xml, output);
		assertOpaqueFailure(xml);
		assertThat(Files.readString(xml)).contains("VISIBLE_PUBLIC_REPORT", "PUBLIC_STDOUT", "PUBLIC_STDERR")
				.doesNotContain("SECRET_HIDDEN");
		assertThat(Files.readString(
				project.resolve("target/surefire-reports/org.example.HiddenFeedbackArtifactFixtureTest.txt")))
						.doesNotContain("SECRET_HIDDEN");
		assertThat(output).doesNotContain("SECRET_HIDDEN");
	}

	/**
	 * Picks the name of a build tool's start script for this operating system.
	 * Windows cannot start the shell script, so it gets the batch file named second
	 * instead.
	 */
	private static String launcher(String unixName, String windowsName) {
		return System.getProperty("os.name").startsWith("Windows") ? windowsName : unixName;
	}

	/**
	 * Runs a probe that must fail because both fixture tests fail. Its output goes
	 * to a file, so a full pipe cannot stop the build before the timeout. The file
	 * is read byte for byte as Latin-1, since a build on Windows writes its own
	 * code page rather than UTF-8 and the markers looked for are plain ASCII.
	 */
	private static String run(List<String> command, Path project) throws Exception {
		Path log = Files.createTempFile("ares-probe", ".log");
		try {
			Process process = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true)
					.redirectOutput(log.toFile()).start();
			boolean finished = process.waitFor(120, TimeUnit.SECONDS);
			if (!finished) {
				process.destroyForcibly();
			}
			assertThat(finished).isTrue();
			assertThat(process.exitValue()).isNotZero();
			return Files.readString(log, StandardCharsets.ISO_8859_1);
		} finally {
			Files.deleteIfExists(log);
		}
	}

	/**
	 * Requires the probe to have written its report. A probe that could not reach
	 * the repository skips the test, as a missing external service does; any other
	 * missing report fails it with the probe's output, which is otherwise lost with
	 * its log.
	 */
	private static void requireReport(Path xml, String output) {
		if (Files.exists(xml)) {
			return;
		}
		Assumptions.assumeFalse(repositoryWasUnreachable(output),
				() -> "The probe could not reach the repository:\n" + output);
		throw new AssertionError("The probe wrote no report " + xml + ":\n" + output);
	}

	/**
	 * Tells whether a build failed to download because the repository could not be
	 * reached or was overloaded, rather than for a cause that lasts, such as a
	 * missing artefact, a refused login or a wrong checksum. The cause stands on
	 * the line of the failure, or on the next one, where Gradle prints it.
	 */
	static boolean repositoryWasUnreachable(String output) {
		List<String> lines = output.lines().toList();
		return IntStream.range(0, lines.size())
				.anyMatch(index -> DOWNLOAD_FAILURES.stream().anyMatch(lines.get(index)::contains)
						&& OUTAGE_CAUSES.stream().anyMatch(
								String.join("\n", lines.subList(index, Math.min(index + 2, lines.size())))::contains));
	}

	/** Only an unreachable or overloaded repository counts as an outage. */
	@Test
	void onlyAnUnreachableRepositorySkipsTheProbe() {
		assertThat(repositoryWasUnreachable(
				"[ERROR] Could not transfer artifact a:b:pom:1 from/to central (https://repo.maven.apache.org/maven2): Connect to repo.maven.apache.org:443 failed: Connection refused"))
						.isTrue();
		assertThat(repositoryWasUnreachable(
				"   > Could not GET 'https://repo.maven.apache.org/maven2/a/b/1/b-1.pom'. Received status code 429 from server: Too Many Requests"))
						.isTrue();
		assertThat(repositoryWasUnreachable(
				"[ERROR] Could not transfer artifact a:b:pom:1 from/to central (https://repo.maven.apache.org/maven2): status code: 521, reason phrase: Web Server Is Down (521)"))
						.isTrue();
		assertThat(repositoryWasUnreachable(
				"   > Could not GET 'https://repo.maven.apache.org/maven2/a/b/1/b-1.pom'.\n      > Connect to repo.maven.apache.org:443 failed: Connect timed out"))
						.isTrue();
		assertThat(repositoryWasUnreachable(
				"[ERROR] Could not transfer artifact a:b:pom:1 from/to central (https://repo.maven.apache.org/maven2): status code: 401, reason phrase: Unauthorized (401)"))
						.isFalse();
		assertThat(repositoryWasUnreachable(
				"[ERROR] Could not transfer artifact a:b:jar:1 from/to central (https://repo.maven.apache.org/maven2): Checksum validation failed"))
						.isFalse();
		assertThat(repositoryWasUnreachable("   > Could not find a:b:1.")).isFalse();
		assertThat(repositoryWasUnreachable("[ERROR] Connection refused while compiling")).isFalse();
	}

	/** Finds a generated Gradle page for the named test. */
	private static Path findHtml(Path project, String name) throws IOException {
		try (Stream<Path> files = Files.walk(project.resolve("build/reports/tests/test"))) {
			return files.filter(path -> path.getFileName().toString().equals(name)).findFirst().orElseThrow();
		}
	}

	/**
	 * Asserts that the hidden test case has one failed result, which Gradle files
	 * as a failure and Surefire as an error, carrying the fixed text and no stack.
	 */
	private static void assertOpaqueFailure(Path xml) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		NodeList testcases = factory.newDocumentBuilder().parse(xml.toFile()).getElementsByTagName("testcase");
		for (int index = 0; index < testcases.getLength(); index++) {
			Element testcase = (Element) testcases.item(index);
			if (testcase.getAttribute("name").startsWith("hidden")) {
				NodeList failures = testcase.getElementsByTagName("failure");
				NodeList errors = testcase.getElementsByTagName("error");
				assertThat(failures.getLength() + errors.getLength()).isEqualTo(1);
				Element failure = (Element) (failures.getLength() == 1 ? failures.item(0) : errors.item(0));
				assertThat(failure.getAttribute("message")).endsWith(HIDDEN_FAILURE);
				assertThat(failure.getAttribute("type")).isEqualTo("java.lang.SecurityException");
				assertThat(failure.getTextContent().strip())
						.isEqualTo("java.lang.SecurityException: " + HIDDEN_FAILURE);
				return;
			}
		}
		throw new AssertionError("Hidden test case was missing from the report");
	}
}
