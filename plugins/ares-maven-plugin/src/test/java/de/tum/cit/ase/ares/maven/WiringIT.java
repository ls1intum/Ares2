package de.tum.cit.ase.ares.maven;

import static de.tum.cit.ase.ares.maven.MavenFixture.blocked;
import static de.tum.cit.ase.ares.maven.MavenFixture.passed;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests, through real Maven builds, that the plugin wires Ares into a plain
 * JUnit project.
 */
class WiringIT {

	/** The weaver switch. */
	private static final String WEAVER = "ares.aspectj.weaver-is-enabled-in-this-exercise";

	/** The agent switch. */
	private static final String AGENT = "ares.instrumentation.agent-is-enabled-in-this-exercise";

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/**
	 * A plain test reading a forbidden file fails, one reading the allowed file
	 * passes; the fixture defines no argLine property, so this also proves the late
	 * argLine placeholder never reaches the JVM unresolved, and that every setting
	 * the runtime requires arrives.
	 */
	@Test
	void forbiddenReadFailsAndAllowedPasses() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded(), run.output());
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
		assertFalse(run.output().contains("security.autoinjection.setting.missing"), run.output());
	}

	/** The agent is attached and, with the weaver off, blocks the read alone. */
	@Test
	void attachesAgent() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION")
				.property(WEAVER, "false");
		MavenFixture.Run run = fixture.run("test", "-X");
		assertTrue(Pattern.compile("\\(s\\) argLine = .*-javaagent:\\S*ares-\\S*-agent\\.jar").matcher(run.output())
				.find(), run.output());
		assertFalse(run.output().contains("ares-weave-main-classes"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/**
	 * With the agent off, the woven aspects alone block the read; the fixture has
	 * no Ares dependency of its own.
	 */
	@Test
	void weavesWithAresAspectLibrary() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").property(AGENT,
				"false");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.output().contains("(ares-weave-main-classes)"), run.output());
		assertFalse(run.output().contains("-javaagent"), run.output());
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
	}

	/**
	 * Lets the compiler plugin alone set the release, against a lower one in the
	 * properties.
	 *
	 * @param release the release
	 * @return the exercise
	 */
	private MavenFixture releaseOfTheCompilerPlugin(int release) {
		return new MavenFixture(folder).property("maven.compiler.release", "11").plugin("""
				            <plugin>
				                <artifactId>maven-compiler-plugin</artifactId>
				                <version>3.13.0</version>
				                <configuration><release>%d</release></configuration>
				            </plugin>
				""".formatted(release));
	}

	/**
	 * A Java level set only on the compiler plugin also applies to the woven code,
	 * so newer syntax in the student code and the tests compiles and the read is
	 * still blocked. A JDK older than 21 tries it with Java 17.
	 */
	@Test
	void weavesWithTheReleaseOfTheCompilerPlugin() {
		boolean java21 = Runtime.version().feature() >= 21;
		String code = java21
				? "package org.example;\n\nclass %s {\n    static int size(Object value) {\n"
						+ "        return switch (value) {\n            case String text -> text.length();\n"
						+ "            default -> 0;\n        };\n    }\n}\n"
				: "package org.example;\n\nrecord %s(String text) {\n}\n";
		MavenFixture fixture = releaseOfTheCompilerPlugin(java21 ? 21 : 17)
				.write("src/main/java/org/example/Modern.java", code.formatted("Modern"))
				.write("src/test/java/org/example/ModernHelper.java", code.formatted("ModernHelper"));
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.output().contains("(ares-weave-main-classes)"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"), run.output());
	}

	/**
	 * Student code using a Java command newer than the chosen release is refused,
	 * as plain Maven refuses it, although the JDK that builds has the command.
	 * {@code String.isBlank} came with Java 11.
	 */
	@Test
	void refusesACommandNewerThanTheRelease() {
		MavenFixture.Run run = new MavenFixture(folder).property("maven.compiler.release", "10")
				.write("src/main/java/org/example/Newer.java", """
						package org.example;

						class Newer {
						    static boolean blank(String text) {
						        return text.isBlank();
						    }
						}
						""").run("compile");
		assertFalse(run.succeeded(), run.output());
		assertTrue(run.output().contains("Newer.java:[5,") && run.output().contains("isBlank"), run.output());
	}

	/**
	 * With the agent off, the aspects block a read inside a switch over an enum,
	 * for which javac writes a class of its own, also in a second build that finds
	 * the classes already woven. A {@code maven.main.skip} left over from a manual
	 * setup does not keep the student code from being compiled.
	 */
	@Test
	void weavesWhatJavacCompiledInEveryBuild() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.property(AGENT, "false").property("maven.main.skip", "true")
				.write("src/main/java/org/example/Wanted.java",
						"package org.example;\n\nenum Wanted {\n    ALLOWED, SECRET\n}\n")
				.write("src/main/java/org/example/Student.java", """
						package org.example;

						import java.io.IOException;
						import java.nio.file.Files;
						import java.nio.file.Path;

						public final class Student {
						    public static String readAllowed() throws IOException {
						        return read(Wanted.ALLOWED);
						    }

						    public static String readForbidden() throws IOException {
						        return read(Wanted.SECRET);
						    }

						    private static String read(Wanted wanted) throws IOException {
						        switch (wanted) {
						            case ALLOWED:
						                return Files.readString(Path.of("allowed.txt")).trim();
						            default:
						                return Files.readString(Path.of("secret.txt")).trim();
						        }
						    }
						}
						""");
		for (int build = 1; build <= 2; build++) {
			MavenFixture.Run run = fixture.run("test");
			String report = fixture.report(MavenFixture.TEST_CLASS);
			assertTrue(blocked(report, "readsForbidden"), run.output());
			assertTrue(MavenFixture.testCase(report, "readsForbidden").contains("secret.txt"), report);
			assertTrue(passed(report, "readsAllowed"), report);
		}
		assertTrue(fixture.exists("target/classes/org/example/Student$1.class"));
	}

	/**
	 * Without a policy, Ares's most restrictive built-in policy still blocks the
	 * read.
	 */
	@Test
	void noPolicyStillWeaves() {
		MavenFixture fixture = new MavenFixture(folder);
		MavenFixture.Run run = fixture.run("test");
		assertTrue(run.output().contains("(ares-weave-main-classes)"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"), run.output());
	}

	/**
	 * With the Surefire of the Artemis template, which adds an empty JUnit 4 engine
	 * because Ares brings JUnit 4 along, the tests still run watched.
	 */
	@Test
	void surefireOfTheArtemisTemplateRunsWatched() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.plugin(surefire("").replace("3.7.0", "3.6.1"));
		MavenFixture.Run run = fixture.run("test");
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), run.output());
		assertTrue(passed(report, "readsAllowed"), report);
	}

	/** WALA with the agent blocks the read too. */
	@Test
	void walaInstrumentationPolicyBlocksForbiddenRead() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_WALA_AND_INSTRUMENTATION");
		fixture.run("test");
		String report = fixture.report(MavenFixture.TEST_CLASS);
		assertTrue(blocked(report, "readsForbidden"), report);
		assertTrue(passed(report, "readsAllowed"), report);
	}

	/**
	 * The project's own argLine and a late argLine property, as JaCoCo sets one,
	 * both reach the tests.
	 */
	@Test
	void keepsExistingArgLine() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.property("argLine", "-Dfixture.late=yes")
				.plugin(surefire("<argLine>@{argLine} -Dfixture.own=yes</argLine>"))
				.write("src/test/java/org/example/MarkerTest.java", """
						package org.example;

						import static org.junit.jupiter.api.Assertions.assertEquals;

						import org.junit.jupiter.api.Test;

						class MarkerTest {
						    @Test
						    void seesBothArguments() {
						        assertEquals("yes", System.getProperty("fixture.late"));
						        assertEquals("yes", System.getProperty("fixture.own"));
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(passed(fixture.report("org.example.MarkerTest"), "seesBothArguments"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/**
	 * JUnit settings of the project's own stay in force; one naming an Ares setting
	 * is refused. Surefire hands JUnit these settings only when the tests run, so
	 * the test uses one JUnit reads then: the default timeout.
	 */
	@Test
	void keepsExistingConfigurationParameters() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.plugin(surefire(parameters("junit.jupiter.execution.timeout.test.method.default=1 ms")))
				.write("src/test/java/org/example/SlowTest.java", """
						package org.example;

						import org.junit.jupiter.api.Test;

						class SlowTest {
						    @Test
						    void takesHalfASecond() throws Exception {
						        Thread.sleep(500);
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(fixture.report("org.example.SlowTest").contains("timed out after 1 millisecond"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
		MavenFixture refused = new MavenFixture(folder.resolve("refused"))
				.plugin(surefire(parameters("ares.is-enabled-for-this-exercise=false")));
		MavenFixture.Run refusal = refused.run("test");
		assertFalse(refusal.succeeded());
		assertTrue(refusal.output().contains("already set ares.is-enabled-for-this-exercise"), refusal.output());
	}

	/**
	 * JUnit settings and an argLine declared only at plugin level still reach the
	 * tests of a test execution that has a configuration of its own, as Maven hands
	 * the plugin level down to it. The time limit leaves a slow runner ample room.
	 */
	@Test
	void keepsPluginLevelSettingsOfAnExecutionWithItsOwnConfiguration() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").plugin("""
				            <plugin>
				                <groupId>org.apache.maven.plugins</groupId>
				                <artifactId>maven-surefire-plugin</artifactId>
				                <version>3.7.0</version>
				                <configuration>
				                    <argLine>-Dfixture.inherited=yes</argLine>
				                    %s
				                </configuration>
				                <executions>
				                    <execution>
				                        <id>default-test</id>
				                        <configuration>
				                            <trimStackTrace>false</trimStackTrace>
				                        </configuration>
				                    </execution>
				                </executions>
				            </plugin>
				""".formatted(parameters("junit.jupiter.execution.timeout.test.method.default=1500 ms")))
				.write("src/test/java/org/example/InheritedTest.java", """
						package org.example;

						import static org.junit.jupiter.api.Assertions.assertEquals;

						import org.junit.jupiter.api.Test;

						class InheritedTest {
						    @Test
						    void seesTheInheritedArgument() {
						        assertEquals("yes", System.getProperty("fixture.inherited"));
						    }

						    @Test
						    void takesThreeSeconds() throws Exception {
						        Thread.sleep(3000);
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		String report = fixture.report("org.example.InheritedTest");
		assertTrue(passed(report, "seesTheInheritedArgument"), run.output());
		assertTrue(report.contains("takesThreeSeconds() timed out after 1500 milliseconds"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/** forkCount 0, in pom.xml or on the command line, is refused. */
	@Test
	void refusesForkCountZero() {
		MavenFixture.Run inPom = new MavenFixture(folder).plugin(surefire("<forkCount>0</forkCount>")).run("test");
		assertFalse(inPom.succeeded());
		assertTrue(inPom.output().contains("runs the tests in its own JVM (forkCount 0)"), inPom.output());
		MavenFixture.Run onCommandLine = new MavenFixture(folder.resolve("cli")).run("test", "-DforkCount=0");
		assertFalse(onCommandLine.succeeded());
		assertTrue(onCommandLine.output().contains("(forkCount 0)"), onCommandLine.output());
	}

	/**
	 * With its own test output folder, the tests stay exempt: a test reading the
	 * forbidden file itself passes, while the student code reading it is blocked.
	 */
	@Test
	void customTestOutputDirectory() {
		MavenFixture fixture = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ")
				.buildLine("        <testOutputDirectory>target/other-test-classes</testOutputDirectory>")
				.write("src/test/java/org/example/TrustedReadTest.java", """
						package org.example;

						import static org.junit.jupiter.api.Assertions.assertEquals;

						import java.nio.file.Files;
						import java.nio.file.Path;

						import org.junit.jupiter.api.Test;

						class TrustedReadTest {
						    @Test
						    void testCodeMayRead() throws Exception {
						        assertEquals("secret", Files.readString(Path.of("secret.txt")).trim());
						    }
						}
						""");
		MavenFixture.Run run = fixture.run("test");
		assertTrue(fixture.exists("target/other-test-classes/org/example/TrustedReadTest.class"));
		assertTrue(passed(fixture.report("org.example.TrustedReadTest"), "testCodeMayRead"), run.output());
		assertTrue(blocked(fixture.report(MavenFixture.TEST_CLASS), "readsForbidden"));
	}

	/** The manual AspectJ block of the Artemis template is refused, naming it. */
	@Test
	void refusesDeclaredAspectjPlugin() {
		MavenFixture.Run run = new MavenFixture(folder).plugin("""
				            <plugin>
				                <groupId>org.codehaus.mojo</groupId>
				                <artifactId>aspectj-maven-plugin</artifactId>
				                <version>1.17.0</version>
				                <configuration>
				                    <aspectLibraries>
				                        <aspectLibrary>
				                            <groupId>de.tum.cit.ase</groupId>
				                            <artifactId>ares</artifactId>
				                        </aspectLibrary>
				                    </aspectLibraries>
				                </configuration>
				            </plugin>
				""").run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("declares org.codehaus.mojo:aspectj-maven-plugin itself"), run.output());
	}

	/**
	 * The template's agent in the Surefire argLine is refused, and so is Ares
	 * declared in another version.
	 */
	@Test
	void refusesManualAgentInArgLine() {
		MavenFixture.Run agent = new MavenFixture(folder).plugin(surefire("""
				<argLine>@{argLine} "-javaagent:${project.build.directory}/ares/ares-agent.jar"</argLine>"""))
				.run("test");
		assertFalse(agent.succeeded());
		assertTrue(agent.output().contains("attaches an Ares agent itself"), agent.output());
		MavenFixture.Run version = new MavenFixture(folder.resolve("version")).dependency("""
				<dependency>
				    <groupId>de.tum.cit.ase</groupId>
				    <artifactId>ares</artifactId>
				    <version>2.2.1</version>
				    <scope>provided</scope>
				</dependency>""").run("test");
		assertFalse(version.succeeded());
		assertTrue(
				version.output()
						.contains("declares Ares 2.2.1, but this plugin sets up Ares " + MavenFixture.version()),
				version.output());
	}

	/** A project declaring Failsafe is refused. */
	@Test
	void refusesFailsafe() {
		MavenFixture.Run run = new MavenFixture(folder).plugin("""
				            <plugin>
				                <groupId>org.apache.maven.plugins</groupId>
				                <artifactId>maven-failsafe-plugin</artifactId>
				                <version>3.7.0</version>
				            </plugin>
				""").run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("the build declares maven-failsafe-plugin"), run.output());
		assertEquals(0, MavenFixture.linesStartingWith(run.output(), MavenFixture.READINESS));
	}

	/**
	 * A Surefire block with the given configuration.
	 *
	 * @param configuration the configuration's content
	 * @return the block
	 */
	static String surefire(String configuration) {
		return """
				            <plugin>
				                <groupId>org.apache.maven.plugins</groupId>
				                <artifactId>maven-surefire-plugin</artifactId>
				                <version>3.7.0</version>
				                <configuration>%s</configuration>
				            </plugin>
				""".formatted(configuration);
	}

	/**
	 * Surefire's configuration handing JUnit the given settings.
	 *
	 * @param text the settings, in the properties format
	 * @return the configuration's content
	 */
	static String parameters(String text) {
		return "<properties><configurationParameters>" + text + "</configurationParameters></properties>";
	}
}
