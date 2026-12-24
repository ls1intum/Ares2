package de.tum.cit.ase.ares.integration.jce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.integration.ConventionalGradleReport;

/**
 * Runs prerequisite proofs in fresh JVMs with the real agent and woven subject.
 * <p>
 * Tagged so that the core integration test jobs in maven.yml run it in the part
 * this tag selects. That part holds tests that never activate a policy in their
 * own JVM, since an active one slows down every class loader opened later.
 */
@Tag("core-shard-4")
class JceCryptoPolicyReadTest {

	/**
	 * Extra options of a child that runs a first library use: the JVM's log of
	 * every library it loads, no display, and an English locale so the messages
	 * read the same everywhere.
	 */
	private static final List<String> LIBRARY_PROBE_OPTIONS = List.of("-Xlog:library=info", "-Djava.awt.headless=true",
			"-Duser.language=en", "-Duser.country=US");

	/**
	 * Selects the Maven configurations, one for each of the four modes. Every test
	 * adds one Gradle configuration, since the build tool only moves the class
	 * folder here; together the tests cover all four Gradle configurations.
	 */
	private static final String MAVEN = "JAVA_USING_MAVEN_.*";

	/**
	 * Distinguishes restrictive discovery before crypto from an active runtime
	 * verdict.
	 */
	@Test
	void restrictiveDefaultStopsBeforeColdCryptoEntry(@TempDir Path directory) throws Exception {
		String output = runProbe(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ, "default",
				directory);
		assertTrue(output.contains("JCE_RESTRICTIVE_DEFAULT_DENIED_BEFORE_CRYPTO"), summary(output));
		assertEquals(-1, initialisationIndex(output, "javax/crypto/JceSecurity"), summary(output));
		assertTrue(!output.contains("JCE_DEFAULT_CRYPTO_ENTRY"), summary(output));
	}

	/**
	 * Proves the production startup captured its home before the first student
	 * read.
	 */
	@ParameterizedTest
	@EnumSource(names = { MAVEN, "JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION" }, mode = EnumSource.Mode.MATCH_ANY)
	void javaHomeChangeBeforeFirstAdviceDoesNotAuthoriseStudentRead(ProgrammingLanguageConfiguration configuration,
			@TempDir Path directory) throws Exception {
		String output = runProbe(configuration, "snapshot", directory);
		String aspect = configuration.name().endsWith("ASPECTJ") ? "JavaAspectJFileSystemAdviceDefinitions"
				: "JavaInstrumentationAdviceFileSystemToolbox";
		assertTrue(initialisationBefore(output, aspect, "JCE_PROBE_PROPERTY_CHANGE"), summary(output));
		assertTrue(output.contains("JCE_PROBE_READ_DENIED"), summary(output));
	}

	/**
	 * Requires jurisdiction-policy initialisation after enforcement becomes active.
	 */
	@ParameterizedTest
	@EnumSource(names = { MAVEN, "JAVA_USING_GRADLE_WALA_AND_ASPECTJ" }, mode = EnumSource.Mode.MATCH_ANY)
	void firstCryptoUseAfterEnforcementSucceeds(ProgrammingLanguageConfiguration configuration, @TempDir Path directory)
			throws Exception {
		String output = runProbe(configuration, "crypto", directory);
		int initialisation = initialisationIndex(output, "javax/crypto/JceSecurity");
		assertTrue(initialisation > output.indexOf("JCE_PROBE_FIRST_CRYPTO"), summary(output));
		String backend = configuration.name().endsWith("ASPECTJ") ? "JavaAspectJFileSystemAdviceDefinitions"
				: "JavaInstrumentationAdviceFileSystemToolbox";
		assertTrue(output.contains(backend + " STUDENT"), summary(output));
		assertEquals(configuration.name().endsWith("INSTRUMENTATION"), output.contains(backend + " JDK_JCE"),
				summary(output));
		assertTrue(output.contains("JCE_PROBE_READ_DENIED"), summary(output));
	}

	/**
	 * Runs real read, glob, mutation, provider and class-identity controls in each
	 * configuration.
	 */
	@ParameterizedTest
	@EnumSource(names = { MAVEN, "JAVA_USING_GRADLE_WALA_AND_INSTRUMENTATION" }, mode = EnumSource.Mode.MATCH_ANY)
	void studentOperationsRetainTheirFilePermissions(ProgrammingLanguageConfiguration configuration,
			@TempDir Path directory) throws Exception {
		String output = runProbe(configuration, "boundary", directory);
		assertTrue(output.contains("JCE_BOUNDARY_PASSED"), summary(output));
		assertTrue(output.contains("JCE_PROVIDER_CALLBACK_DENIED_AND_PERMITTED"), summary(output));
		assertTrue(output.contains("JCE_CLASS_IDENTITY_DENIED_AND_PERMITTED"), summary(output));
	}

	/**
	 * Runs Jupiter's actual activation, restrictive discovery and failure cleanup
	 * in each configuration.
	 */
	@ParameterizedTest
	@EnumSource(names = { MAVEN, "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ" }, mode = EnumSource.Mode.MATCH_ANY)
	void policyLifecycleRestoresTheBoundary(ProgrammingLanguageConfiguration configuration, @TempDir Path directory)
			throws Exception {
		String output = runProbe(configuration, "lifecycle", directory);
		assertTrue(output.contains("JCE_LIFECYCLE_PASSED"), summary(output));
		assertTrue(
				initialisationIndex(output, "javax/crypto/JceSecurity") > output.indexOf("JCE_LIFECYCLE_FIRST_CRYPTO"),
				summary(output));
	}

	/**
	 * Proves that student property changes still trigger the static environment
	 * ban.
	 */
	@ParameterizedTest
	@EnumSource(names = { MAVEN, "JAVA_USING_GRADLE_WALA_AND_ASPECTJ" }, mode = EnumSource.Mode.MATCH_ANY)
	void studentJavaHomeChangeRemainsForbidden(ProgrammingLanguageConfiguration configuration, @TempDir Path directory)
			throws Exception {
		String output = runProbe(configuration, "environment", directory);
		assertTrue(output.contains("JCE_ENVIRONMENT_ACCESS_DENIED"), summary(output));
	}

	/**
	 * Writes fixtures in the parent, then launches the child with the current test
	 * JVM's agent.
	 */
	static String runProbe(ProgrammingLanguageConfiguration configuration, String operation, Path directory)
			throws Exception {
		String subjectPackage = subjectPackage(operation);
		Path compiled = prepareProject(configuration, directory, subjectPackage);
		Path file = directory.resolve("default_local.policy");
		Files.writeString(file, "protected fixture");
		Path policy = directory.resolve("policy.yaml");
		String policyContents = policy(configuration, directory.resolve("allowed.txt"), "preferences".equals(operation))
				.replace("example.jce", "example." + subjectPackage)
				.replace("JceCryptoSubject", subjects(subjectPackage)[0].getSimpleName());
		Files.writeString(policy, policyContents);
		Files.writeString(directory.resolve("allowed.txt"), "permitted fixture");
		Path log = directory.resolve(operation + ".log");
		List<String> command = command(operation, policy, file, directory, compiled);
		if (configuration.name().contains("GRADLE")) {
			command.addAll(1, ConventionalGradleReport.arguments(directory));
		}
		Process child = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true)
				.redirectOutput(log.toFile()).start();
		try {
			assertTrue(child.waitFor(90, TimeUnit.SECONDS), "The isolated JCE proof timed out: " + log);
			String output = Files.readString(log);
			Path evidence = Path.of("target", "jce-proofs", configuration + "-" + operation + ".log");
			Files.createDirectories(evidence.getParent());
			Files.writeString(evidence, output);
			assertEquals(0, child.exitValue(), summary(output));
			assertTrue(output.contains("JCE_PROBE_PASSED"), summary(output));
			return output;
		} finally {
			child.destroyForcibly();
		}
	}

	/**
	 * Preserves the actual agent, bootstrap runtime and module access from the
	 * parent.
	 */
	private static List<String> command(String operation, Path policy, Path file, Path project, Path compiled)
			throws Exception {
		List<String> command = new ArrayList<>();
		command.add(System.getProperty("ares.jce.java",
				Path.of(System.getProperty("java.home"), "bin", "java").toString()));
		ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
				.filter(argument -> argument.startsWith("-javaagent:") || argument.startsWith("-Xbootclasspath/a:")
						|| argument.startsWith("--add-opens=") || argument.startsWith("--add-exports="))
				.forEach(command::add);
		command.add("-Djava.io.tmpdir=" + Files.createDirectories(project.resolve("tmp")));
		command.add("-javaagent:" + JceTraceAgent.packageAgent());
		command.add("-Xlog:class+init=info");
		boolean libraryProbe = "nativelibrary".equals(subjectPackage(operation));
		if (libraryProbe) {
			command.addAll(LIBRARY_PROBE_OPTIONS);
		}
		command.add("-cp");
		command.add(compiled + java.io.File.pathSeparator
				+ System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
		command.add(libraryProbe ? NativeLibraryForkProbe.class.getName() : JceForkProbe.class.getName());
		command.add(operation);
		command.add(policy.toAbsolutePath().toString());
		command.add(file.toAbsolutePath().toString());
		command.add(project.toAbsolutePath().toString());
		command.add(compiled.resolve("example/" + subjectPackage(operation)).toAbsolutePath().toString());
		return command;
	}

	/**
	 * Names the package below {@code example} that holds the student fixture of an
	 * operation.
	 */
	private static String subjectPackage(String operation) {
		return switch (operation) {
		case "environment" -> "environment";
		case "image", "preferences" -> "nativelibrary";
		default -> "jce";
		};
	}

	/**
	 * Lists the student classes of a fixture package, the policy's main class
	 * first.
	 */
	private static Class<?>[] subjects(String subjectPackage) {
		return switch (subjectPackage) {
		case "environment" -> new Class<?>[] { example.environment.JceEnvironmentSubject.class };
		case "nativelibrary" -> new Class<?>[] { example.nativelibrary.NativeLibraryFirstUser.class };
		default -> new Class<?>[] { example.jce.JceCryptoSubject.class, example.jce.JceProviderService.class };
		};
	}

	/**
	 * Prepares the selected build layout with the real compiled student fixture.
	 */
	private static Path prepareProject(ProgrammingLanguageConfiguration configuration, Path project,
			String subjectPackage) throws Exception {
		boolean gradle = configuration.name().contains("GRADLE");
		Files.writeString(project.resolve(gradle ? "build.gradle" : "pom.xml"),
				gradle ? "plugins { id 'java' }" : "<project/>");
		if (gradle) {
			Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'jce-proof'");
		}
		Path sources = Files.createDirectories(project.resolve("src/main/java/example/" + subjectPackage));
		Path classes = Files.createDirectories(project.resolve(gradle ? "build/classes/java/main" : "target/classes"));
		for (Class<?> subject : subjects(subjectPackage)) {
			String name = subject.getSimpleName();
			Files.writeString(sources.resolve(name + ".java"),
					Files.readString(Path.of("src/test/java/example", subjectPackage, name + ".java")));
			Path destination = classes.resolve("example/" + subjectPackage + "/" + name + ".class");
			Files.createDirectories(destination.getParent());
			try (var input = subject.getResourceAsStream(name + ".class")) {
				Files.copy(java.util.Objects.requireNonNull(input), destination);
			}
		}
		return classes;
	}

	/**
	 * Produces a real policy whose unrelated allowance leaves filesystem checks to
	 * AOP. It allows reading the fixture file, or, for a probe that opens the
	 * preferences, reading and creating on every path ({@code *}), the only rule
	 * under which Ares lets student code open them.
	 */
	private static String policy(ProgrammingLanguageConfiguration configuration, Path allowed,
			boolean opensPreferences) {
		return """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: %s
				  theSupervisedCodeUsesTheFollowingPackage: "example.jce"
				  theMainClassInsideThisPackageIs: "JceCryptoSubject"
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions:
				      - readAllFiles: true
				        overwriteAllFiles: false
				        createAllFiles: %s
				        executeAllFiles: false
				        deleteAllFiles: false
				        onThisPathAndAllPathsBelow: "%s"
				    regardingNetworkConnections:
				      - onTheHost: "localhost"
				        onThePort: 1
				        openConnections: false
				        sendData: false
				        receiveData: false
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports:
				      - importTheFollowingPackage: "javax.crypto"
				      - importTheFollowingPackage: "javax.net.ssl"
				      - importTheFollowingPackage: "java.awt.image"
				      - importTheFollowingPackage: "java.nio.file"
				      - importTheFollowingPackage: "java.security"
				      - importTheFollowingPackage: "java.util"
				    regardingTimeouts: []
				""".formatted(configuration, opensPreferences,
				opensPreferences ? "*" : allowed.toAbsolutePath().toString().replace("\\", "/"));
	}

	/**
	 * Finds a class-init event rather than the JVM's earlier verification event.
	 */
	private static int initialisationIndex(String output, String className) {
		return output.indexOf("Initializing '" + className + "'");
	}

	/**
	 * Keeps failures readable while full JVM evidence remains under
	 * target/jce-proofs.
	 */
	static String summary(String output) {
		return output.lines().filter(line -> line.contains("JCE_") || line.contains("NATIVE_LIBRARY_")
				|| line.contains("JceSecurity") || line.contains("FileSystemAdviceDefinitions")
				|| line.contains("AdviceFileSystemToolbox") || line.contains("Exception") || line.startsWith("\tat "))
				.collect(java.util.stream.Collectors.joining(System.lineSeparator()));
	}

	/**
	 * Requires a recorded class initialisation strictly before the trusted marker.
	 */
	private static boolean initialisationBefore(String output, String className, String marker) {
		int initialisation = output.lines().filter(line -> line.contains("Initializing '") && line.contains(className))
				.mapToInt(output::indexOf).findFirst().orElse(-1);
		return initialisation >= 0 && initialisation < output.indexOf(marker);
	}
}
