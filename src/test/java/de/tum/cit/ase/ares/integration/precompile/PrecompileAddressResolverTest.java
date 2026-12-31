package de.tum.cit.ase.ares.integration.precompile;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.testutilities.StudentResolverFixture;

/**
 * Checks, each in a fresh JVM, that a generated exercise makes the JVM choose
 * the JDK's own resolver before it checks a host name, so an allowed connection
 * works even as the first lookup of the run, and that it never trusts another
 * resolver. Nothing listens on the port: a failed connection that is not an
 * Ares refusal shows Ares let it through.
 * <p>
 * Tagged so that the core integration test jobs in maven.yml run it in the part
 * this tag selects, on another runner than the untagged classes.
 */
@Tag("core-shard-2")
class PrecompileAddressResolverTest {

	/** The start of the line for a connection Ares let through. */
	private static final String BY_NAME_ALLOWED = "BY_NAME ALLOWED";

	/** The start of the line for a refused connection to an unlisted address. */
	private static final String UNLISTED_REFUSED = "UNLISTED REFUSED";

	/**
	 * The very first lookup of the JVM is the student's allowed connection to
	 * localhost, which passes; an address no rule covers stays refused.
	 *
	 * @param configuration the build tool and the two Ares modes
	 * @throws Exception if a file cannot be written or a child cannot be started
	 */
	@ParameterizedTest
	@EnumSource(names = { JceGeneratedExerciseTest.MAVEN,
			"JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION" }, mode = EnumSource.Mode.MATCH_ANY)
	void theFirstLookupOfTheRunMayBeAnAllowedConnection(ProgrammingLanguageConfiguration configuration)
			throws Exception {
		String output = launch(configuration, generate(configuration), "connect", null);
		assertTrue(output.contains(BY_NAME_ALLOWED), output);
		assertTrue(output.contains(UNLISTED_REFUSED), output);
	}

	/**
	 * A resolver registered on the class path is never chosen, since the generated
	 * code asks for the first name without showing it to the JVM.
	 *
	 * @param configuration the build tool and the two Ares modes
	 * @throws Exception if a file cannot be written or a child cannot be started
	 */
	@ParameterizedTest
	@EnumSource(names = { JceGeneratedExerciseTest.MAVEN,
			"JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION" }, mode = EnumSource.Mode.MATCH_ANY)
	void aRegisteredResolverIsNotChosen(ProgrammingLanguageConfiguration configuration) throws Exception {
		Path project = generate(configuration);
		Path resolver = StudentResolverFixture.compile(project);
		Assumptions.assumeTrue(resolver != null, "a resolver can only be supplied from Java 18 on");
		String output = launch(configuration, project, "connect", resolver);
		assertTrue(output.contains(BY_NAME_ALLOWED), output);
		assertTrue(output.contains(UNLISTED_REFUSED), output);
		assertTrue(output.contains("LOCALHOST localhost/127.0.0.1"), output);
	}

	/**
	 * A resolver the JVM chose before the generated code first ran is not trusted:
	 * AspectJ refuses the host name. With instrumentation the generated agent chose
	 * the JDK's resolver first, so the other one never took effect.
	 *
	 * @param configuration the build tool and the two Ares modes
	 * @throws Exception if a file cannot be written or a child cannot be started
	 */
	@ParameterizedTest
	@EnumSource(names = { JceGeneratedExerciseTest.MAVEN,
			"JAVA_USING_GRADLE_WALA_AND_ASPECTJ" }, mode = EnumSource.Mode.MATCH_ANY)
	void aResolverChosenEarlierIsNotTrusted(ProgrammingLanguageConfiguration configuration) throws Exception {
		Path project = generate(configuration);
		Path resolver = StudentResolverFixture.compile(project);
		Assumptions.assumeTrue(resolver != null, "a resolver can only be supplied from Java 18 on");
		String output = launch(configuration, project, "lookUpFirst", resolver);
		assertTrue(output.contains(UNLISTED_REFUSED), output);
		if (isAspectJ(configuration)) {
			assertTrue(output.contains("BY_NAME REFUSED"), output);
			assertTrue(output.contains("resolved by a resolver other than the one of the JDK"), output);
		} else {
			assertTrue(output.contains(BY_NAME_ALLOWED), output);
		}
	}

	/**
	 * Generates, compiles and, for instrumentation, packages the exercise.
	 *
	 * @param configuration the build tool and the two Ares modes
	 * @return the project folder
	 * @throws Exception if a file cannot be written or the compiler cannot be
	 *                   started; a failing compile fails an assertion instead
	 */
	private static Path generate(ProgrammingLanguageConfiguration configuration) throws Exception {
		Path project = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "resolver-generated-");
		Path testSources = Files.createDirectories(project.resolve("src/test/java"));
		Files.createDirectories(project.resolve("src/main/java"));
		boolean gradle = configuration.name().contains("GRADLE");
		Files.createDirectories(project.resolve(gradle ? "build/classes/java/main" : "target/classes"));
		Files.writeString(project.resolve(gradle ? "build.gradle" : "pom.xml"),
				gradle ? "plugins { id 'java' }" : "<project/>");
		Path policy = Files.writeString(project.resolve("policy.yaml"), policy(configuration));
		SecurityPolicyReaderAndDirector.builder().projectFolderPath(project).securityPolicyFilePath(policy).build()
				.createTestCases().writeTestCases(testSources);
		write(testSources.resolve("example/resolver/ConnectSubject.java"), subject());
		write(testSources.resolve("fixture/ResolverLauncher.java"), launcher());
		Path classes = Files.createDirectories(project.resolve("compiled"));
		JceGeneratedExerciseTest.compile(testSources, classes, project.resolve("compile.log"));
		if (!isAspectJ(configuration)) {
			JceGeneratedExerciseTest.createAgent(testSources.resolve("example/resolver/META-INF/MANIFEST.MF"), classes,
					project.resolve("agent.jar"));
		}
		return project;
	}

	/**
	 * Starts the exercise's launcher in a fresh JVM, with the generated agent for
	 * instrumentation only.
	 *
	 * @param configuration the build tool and the two Ares modes
	 * @param project       the project folder
	 * @param scenario      {@code connect}, or {@code lookUpFirst} to resolve a
	 *                      name before the student code runs
	 * @param resolver      the folder of a registered resolver, or {@code null}
	 * @return the output
	 * @throws Exception if the launcher cannot be started or its log read; a
	 *                   failing launch fails an assertion instead
	 */
	private static String launch(ProgrammingLanguageConfiguration configuration, Path project, String scenario,
			Path resolver) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(JceGeneratedExerciseTest.javaExecutable());
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
				.filter(argument -> argument.startsWith("-Xbootclasspath/a:") || argument.startsWith("--add-opens=")
						|| argument.startsWith("--add-exports="))
				.forEach(command::add);
		if (!isAspectJ(configuration)) {
			command.add("-javaagent:" + project.resolve("agent.jar"));
		}
		String classPath = project.resolve("compiled") + File.pathSeparator + project.resolve("src/test/resources")
				+ File.pathSeparator + JceGeneratedExerciseTest.classpath();
		command.addAll(List.of("-Duser.language=en", "-Duser.country=US", "-Djava.net.preferIPv4Stack=true", "-cp",
				resolver == null ? classPath : resolver + File.pathSeparator + classPath, "fixture.ResolverLauncher",
				scenario));
		Path log = project.resolve(scenario + ".log");
		JceGeneratedExerciseTest.requireSuccess(command, log);
		return Files.readString(log);
	}

	/**
	 * Writes a source file, creating its folder.
	 *
	 * @param file   the file
	 * @param source its text
	 * @throws Exception if it cannot be written
	 */
	private static void write(Path file, String source) throws Exception {
		Files.createDirectories(file.getParent());
		Files.writeString(file, source);
	}

	/**
	 * Whether the configuration enforces with AspectJ.
	 *
	 * @param configuration the configuration
	 * @return whether it ends in AspectJ
	 */
	private static boolean isAspectJ(ProgrammingLanguageConfiguration configuration) {
		return configuration.name().endsWith("ASPECTJ");
	}

	/**
	 * The policy: localhost by name on one port and nothing else.
	 *
	 * @param configuration the configuration
	 * @return the policy text
	 */
	private static String policy(ProgrammingLanguageConfiguration configuration) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: %s
				  theSupervisedCodeUsesTheFollowingPackage: "example.resolver"
				  theMainClassInsideThisPackageIs: "ConnectSubject"
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections:
				      - onTheHost: "localhost"
				        onThePort: 47123
				        openConnections: true
				        sendData: true
				        receiveData: true
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports:
				      - importTheFollowingPackage: "java.net"
				    regardingTimeouts: []
				""".formatted(configuration);
	}

	/**
	 * The student class: one connection by name and one to an unlisted address.
	 *
	 * @return the source
	 */
	private static String subject() {
		return """
				package example.resolver;
				public final class ConnectSubject {
				    private ConnectSubject() {
				    }
				    public static void byName() throws java.io.IOException {
				        new java.net.Socket("localhost", 47123).close();
				    }
				    public static void unlisted() throws java.io.IOException {
				        new java.net.Socket(java.net.InetAddress.getByAddress(new byte[] { 10, -1, -1, 1 }), 47123).close();
				    }
				}
				""";
	}

	/**
	 * The launcher outside the student package, printing one line per attempt and
	 * then the address localhost stands for. It resolves no name itself before the
	 * student code unless asked to.
	 *
	 * @return the source
	 */
	private static String launcher() {
		return """
				package fixture;
				public final class ResolverLauncher {
				    private ResolverLauncher() {
				    }
				    interface Attempt {
				        void run() throws Exception;
				    }
				    static void attempt(String label, Attempt attempt) {
				        String outcome = "ALLOWED";
				        try {
				            attempt.run();
				        } catch (Throwable failure) {
				            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
				                if (cause instanceof SecurityException) {
				                    outcome = "REFUSED " + cause.getMessage();
				                }
				            }
				        }
				        System.out.println(label + " " + outcome);
				    }
				    public static void main(String[] arguments) throws Exception {
				        if (arguments[0].equals("lookUpFirst")) {
				            java.net.InetAddress.class.getMethod("getByName", String.class).invoke(null, "localhost");
				        }
				        attempt("BY_NAME", example.resolver.ConnectSubject::byName);
				        attempt("UNLISTED", example.resolver.ConnectSubject::unlisted);
				        System.out.println("LOCALHOST " + java.net.InetAddress.getByName("localhost"));
				    }
				}
				""";
	}
}
