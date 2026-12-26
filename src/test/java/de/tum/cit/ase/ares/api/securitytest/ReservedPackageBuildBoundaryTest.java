package de.tum.cit.ase.ares.api.securitytest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.architecture.java.wala.WalaPathClassification;
import de.tum.cit.ase.ares.api.util.FileTools;

class ReservedPackageBuildBoundaryTest {
	private static final Path ROOT = FileTools.resolveFileOnSourceDirectory("configuration", "reservedPackages");

	/**
	 * Files a student must not put into the output, since a test framework reads
	 * them from the test class path before Ares is active. A pattern ending in a
	 * slash and two stars covers every file below that folder, one starting with
	 * two stars and a slash that file name in any folder.
	 */
	private static final List<String> RESERVED_RESOURCE_PATTERNS = List.of("META-INF/services/**",
			"archunit.properties", "archunit_ignore_patterns.txt", "junit-platform.properties", "logback.xml",
			"logback-test.xml", "logback.groovy", "logback.scmo", "logback-test.scmo", "mockito-extensions/**",
			"jacoco-agent.properties", "**/module-info.class");

	/**
	 * The fileset of the Maven snippet, whose filename selectors are the rejected
	 * package patterns followed by the reserved resources.
	 */
	private static final Pattern MAVEN_FILESET = Pattern.compile("<fileset[^>]*>(.*?)</fileset>", Pattern.DOTALL);

	/**
	 * One case-insensitive filename selector of that fileset, capturing its
	 * pattern.
	 */
	private static final Pattern MAVEN_FILENAME = Pattern
			.compile("<filename\\s+name\\s*=\\s*\"([^\"]*)\"\\s+casesensitive\\s*=\\s*\"false\"\\s*/>");

	/**
	 * An XML comment, which Maven ignores, so a pattern inside one rejects nothing.
	 */
	private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

	/** What may separate the entries of a list: whitespace and commas. */
	private static final Pattern SEPARATORS = Pattern.compile("[\\s,]+");

	/**
	 * The executions of the Maven snippet, capturing the id and the phase of each.
	 * An execution of its own configuration would not run the shared check.
	 */
	private static final Pattern MAVEN_EXECUTION = Pattern.compile(
			"<execution>\\s*<id>([^<]*)</id>\\s*<phase>([^<]*)</phase>\\s*<goals><goal>run</goal></goals>\\s*</execution>");

	/**
	 * The start of the Maven check, which creates the output folder first: a
	 * project without resources has none yet at process-resources, and a fileset on
	 * a missing folder fails the build.
	 */
	private static final Pattern MAVEN_OUTPUT_CREATED = Pattern
			.compile("<target>\\s*<mkdir dir=\"\\$\\{project\\.build\\.outputDirectory\\}\"/>\\s*<fileset ");

	/** The executions element of the Maven snippet. */
	private static final Pattern MAVEN_EXECUTIONS = Pattern.compile("<executions>(.*?)</executions>", Pattern.DOTALL);

	/** The pattern list of the Gradle snippet. */
	private static final Pattern GRADLE_LIST = Pattern.compile("def aresReservedPackagePatterns = \\[(.*?)\\]",
			Pattern.DOTALL);

	/** The reserved-resource list of the Gradle snippet. */
	private static final Pattern GRADLE_RESOURCE_LIST = Pattern
			.compile("def aresReservedResourcePatterns = \\[(.*?)\\]", Pattern.DOTALL);

	/** One quoted entry of that list, capturing its pattern. */
	private static final Pattern GRADLE_PATTERN = Pattern.compile("'([^']*)'");

	/** One output file of each reserved kind, with case variants. */
	private static final List<String> REJECTED_RESOURCES = List.of(
			"META-INF/services/org.junit.platform.launcher.TestExecutionListener",
			"META-INF/services/com.tngtech.archunit.lang.extension.ArchUnitExtension", "meta-inf/Services/x.Y",
			"archunit.properties", "archunit_ignore_patterns.txt", "junit-platform.properties",
			"JUnit-Platform.Properties", "logback.xml", "logback-test.xml", "logback.groovy", "logback.scmo",
			"logback-test.scmo", "LOGBACK.XML", "mockito-extensions/org.mockito.plugins.MockMaker",
			"Mockito-Extensions/x.Y", "jacoco-agent.properties", "JaCoCo-Agent.Properties", "module-info.class",
			"Module-Info.CLASS", "META-INF/versions/9/module-info.class", "org/example/module-info.class");

	/**
	 * The count and the failure condition of the Maven snippet, which fails on any
	 * file the one fileset selects, a reserved package or a reserved resource.
	 */
	private static final Pattern MAVEN_CONDITION = Pattern.compile(
			"<resourcecount property=\"ares\\.reserved\\.package\\.count\" refid=\"ares\\.reserved\\.files\"/>.*?"
					+ "<condition><not><equals arg1=\"\\$\\{ares\\.reserved\\.package\\.count\\}\" arg2=\"0\"/></not></condition>",
			Pattern.DOTALL);

	/**
	 * The decision of the Gradle snippet, which compares the case-folded path with
	 * the reserved packages and the reserved resources.
	 */
	private static final Pattern GRADLE_DECISION = Pattern
			.compile("if \\(reservedPrefixes\\.any \\{ lowered\\.startsWith\\(it\\) \\}\\s*"
					+ "\\|\\| reservedResourcePrefixes\\.any \\{ lowered\\.startsWith\\(it\\) \\}\\s*"
					+ "\\|\\| reservedResourceFiles\\.contains\\(lowered\\)\\s*"
					+ "\\|\\| reservedResourceNames\\.any \\{ lowered == it \\|\\| lowered\\.endsWith\\('/' \\+ it\\) \\}\\) \\{");

	/** How the Gradle snippet case-folds the reserved package prefixes. */
	private static final Pattern GRADLE_FOLDED_PREFIXES = Pattern.compile(
			"def reservedPrefixes = aresReservedPackagePatterns\\s*\\.collect \\{ it\\.substring\\(0, it\\.length\\(\\) - 2\\)"
					+ "\\.toUpperCase\\(Locale\\.ROOT\\)\\.toLowerCase\\(Locale\\.ROOT\\) \\}");

	/**
	 * Class files under a reserved package, in any case, since a case-insensitive
	 * file system lets the class loader find {@code ORG/junit/Evil.class} as
	 * {@code org/junit/Evil.class}.
	 */
	private static final List<String> REJECTED_PACKAGE_PATHS = List.of("org/junit/Evil.class", "ORG/junit/Evil.class",
			"Org/JUnit/jupiter/api/Evil.class", "Java/lang/Evil.class", "De/Tum/Cit/Ase/Ares/Api/Evil.class",
			"org/junit/CVS/Evil.class");

	/** Class files of ordinary student packages, which must still pass. */
	private static final List<String> ACCEPTED_PACKAGE_PATHS = List.of("org/example/Penguin.class",
			"Org/Example/Penguin.class", "de/tum/student/Penguin.class", "org/junitx/Penguin.class",
			"sunflower/Penguin.class", "javafx/Penguin.class", "de/tum/cit/ase/ares/integration/Penguin.class");

	/** Ordinary output files that must still pass the check. */
	private static final List<String> ACCEPTED_RESOURCES = List.of("allowed.txt", "data/x.txt", "META-INF/other.txt",
			"META-INF/MANIFEST.MF", "META-INF/servicesList.txt", "data/META-INF/services/x.Y",
			"data/archunit.properties", "config/junit-platform.properties", "logback.xml.txt", "my-logback.xml",
			"org/example/Penguin.class", "data/jacoco-agent.properties", "mockito-extensionsList.txt",
			"data/mockito-extensions/x.Y", "module-info.txt", "module-info.java", "my-module-info.class",
			"META-INF/versions/9/org/example/Penguin.class");

	/** The prefix version whose list {@link #PINNED_PREFIXES} records. */
	private static final String PINNED_PREFIX_VERSION = "4";

	/** The boundary version, which the snippets name, carrying that list. */
	private static final String PINNED_BOUNDARY_VERSION = "3";

	/** The reserved prefixes as of {@link #PINNED_PREFIX_VERSION}. */
	private static final List<String> PINNED_PREFIXES = List.of("java.", "javax.", "sun.", "jdk.", "com.sun.",
			"de.tum.cit.ase.ares.api.", "de.tum.cit.ase.ares.generated.", "net.bytebuddy.", "org.aspectj.",
			"com.ibm.wala.", "com.tngtech.archunit.", "junit.", "org.junit.", "org.opentest4j.", "org.assertj.",
			"org.mockito.", "ch.qos.logback.", "org.slf4j.", "com.github.javaparser.", "com.fasterxml.jackson.",
			"org.yaml.", "org.json.", "com.opencsv.", "org.jgrapht.", "org.apiguardian.", "org.apache.", "org.eclipse.",
			"org.gradle.", "org.jacoco.", "com.intellij.", "worker.org.gradle.", "de.tum.in.test.api.");

	/**
	 * A changed prefix list moves both versions. The snippets name only the
	 * boundary version, so a list changed without it lets an exercise with an
	 * outdated snippet look current. Changing the list means repinning it here with
	 * both new versions.
	 */
	@Test
	void aChangedPrefixListMovesBothVersions() {
		assertEquals(PINNED_PREFIXES, WalaPathClassification.RESERVED_PACKAGE_PREFIXES,
				"The prefix list changed: raise both versions, then pin the new list here");
		assertEquals(PINNED_PREFIX_VERSION, WalaPathClassification.RESERVED_PACKAGE_PREFIX_VERSION);
		assertEquals(PINNED_BOUNDARY_VERSION, WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION);
	}

	/**
	 * The prefix list, its versions and both build snippets agree with the code.
	 * The snippets must list exactly the reserved patterns, in order, since an
	 * extra pattern refuses student packages Ares does not reserve.
	 */
	@Test
	void versionedMavenAndGradleFixturesRejectEveryReservedPrefix() throws Exception {
		Path patternsFile = ROOT.resolve("ReservedPackagePrefixes.txt");
		List<String> lines = Files.readAllLines(patternsFile);
		assertTrue(lines.contains("# version=" + WalaPathClassification.RESERVED_PACKAGE_PREFIX_VERSION));
		assertTrue(
				lines.contains("# boundary-version=" + WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION));
		List<String> patterns = lines.stream().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
		List<String> expected = WalaPathClassification.RESERVED_PACKAGE_PREFIXES.stream()
				.map(prefix -> prefix.substring(0, prefix.length() - 1).replace('.', '/') + "/**").toList();
		assertEquals(expected, patterns);

		String maven = Files.readString(ROOT.resolve("MavenReservedPackages.xml"));
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		List<String> mavenExpected = new ArrayList<>(patterns);
		mavenExpected.addAll(RESERVED_RESOURCE_PATTERNS);
		assertEquals(mavenExpected,
				valuesIn(XML_COMMENT.matcher(onlyMatch(MAVEN_FILESET, maven)).replaceAll("").replace("<or>", "")
						.replace("</or>", ""), MAVEN_FILENAME),
				"Maven fixture must reject exactly the reserved prefixes");
		assertEquals(patterns, valuesIn(onlyMatch(GRADLE_LIST, gradle), GRADLE_PATTERN),
				"Gradle fixture must reject exactly the reserved prefixes");
		for (String pattern : patterns) {
			String syntheticClass = pattern.replace("/**", "/Student.class");
			assertTrue(matches(pattern, syntheticClass), () -> "Fixture does not reject " + syntheticClass);
		}
		assertTrue(maven.contains("No bypass flag is supported"));
		assertTrue(gradle.contains("No bypass flag is supported"));
	}

	@Test
	void gradleFixtureGatesEveryTestTaskAndNotOnlyCheck() throws Exception {
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		String task = "verifyAresReservedPackagesV" + WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION;
		assertTrue(gradle.contains("tasks.register('" + task + "')"), () -> "Gradle fixture does not declare " + task);
		// The defect boundary version 2 exists to fix: check.dependsOn test, not the
		// reverse, so hanging the validation off `check` alone left `gradlew test`
		// - which is what a grading run invokes - completely ungated.
		assertTrue(gradle.contains("tasks.withType(Test).configureEach { dependsOn tasks.named('" + task + "') }"),
				"Gradle fixture must gate every Test task, or `gradlew test` skips the boundary");
		assertTrue(gradle.contains("tasks.named('check') { dependsOn tasks.named('" + task + "') }"),
				"Gradle fixture must still gate `check`, which covers `gradlew build`");
		assertTrue(gradle.contains("import org.gradle.api.tasks.testing.Test"),
				"the snippet is copied into foreign builds, so the Test type must be imported explicitly");
	}

	/**
	 * Both snippets reject exactly the reserved resources, Maven in a fileset that
	 * ignores case and counted by the failure condition, Gradle over the whole main
	 * output, the processed resources included.
	 */
	@Test
	void bothFixturesRejectExactlyTheReservedResources() throws Exception {
		String maven = Files.readString(ROOT.resolve("MavenReservedPackages.xml"));
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		List<String> mavenSelectors = valuesIn(XML_COMMENT.matcher(onlyMatch(MAVEN_FILESET, maven)).replaceAll("")
				.replace("<or>", "").replace("</or>", ""), MAVEN_FILENAME);
		assertEquals(
				RESERVED_RESOURCE_PATTERNS, mavenSelectors
						.subList(mavenSelectors.size() - RESERVED_RESOURCE_PATTERNS.size(), mavenSelectors.size()),
				"Maven fixture must reject exactly the reserved resources");
		assertTrue(MAVEN_CONDITION.matcher(maven).find(),
				"the Maven failure condition must fail on a reserved package or a reserved resource");
		assertEquals(RESERVED_RESOURCE_PATTERNS, valuesIn(onlyMatch(GRADLE_RESOURCE_LIST, gradle), GRADLE_PATTERN),
				"Gradle fixture must reject exactly the reserved resources");
		assertTrue(gradle.contains("def studentOutput = sourceSets.main.output") && !gradle.contains("classesDirs"),
				"Gradle fixture must scan the whole main output, where the resources land");
		assertTrue(gradle.contains("def lowered = relative.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT)"),
				"Gradle fixture must compare resource names ignoring case");
		assertTrue(GRADLE_DECISION.matcher(gradle).find(),
				"Gradle fixture must reject a reserved package or a reserved resource");
		assertTrue(GRADLE_FOLDED_PREFIXES.matcher(gradle).find(),
				"Gradle fixture must compare package prefixes ignoring case");
	}

	/**
	 * The Maven snippet runs its one check twice: after the resources are copied,
	 * before javac or ajc can run an annotation processor that a copied service
	 * file names, and after compilation. The check sits on the plugin, so both
	 * executions run the same one.
	 */
	@Test
	void mavenFixtureChecksBeforeAndAfterCompilation() throws Exception {
		String maven = XML_COMMENT.matcher(Files.readString(ROOT.resolve("MavenReservedPackages.xml"))).replaceAll("");
		String version = WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION;
		String executions = onlyMatch(MAVEN_EXECUTIONS, maven);
		List<String> idsAndPhases = MAVEN_EXECUTION.matcher(executions).results()
				.map(result -> result.group(1) + "@" + result.group(2)).toList();
		assertEquals(
				List.of("verify-ares-reserved-resources-v" + version + "@process-resources",
						"verify-ares-reserved-packages-v" + version + "@process-classes"),
				idsAndPhases, "the Maven fixture must check before and after compilation");
		assertEquals("", MAVEN_EXECUTION.matcher(executions).replaceAll("").strip(),
				"no Maven execution may carry a configuration of its own");
		assertTrue(maven.indexOf("<configuration>") < maven.indexOf("<executions>"),
				"the check must be configured on the plugin, so that both executions run it");
		assertEquals(1, occurrences(maven, "<target>"), "the Maven fixture must hold exactly one check");
		assertTrue(MAVEN_OUTPUT_CREATED.matcher(maven).find(),
				"the Maven check must create the output folder before counting, or a project without resources fails");
	}

	/**
	 * Every reserved resource is rejected, in any case, and ordinary resources,
	 * including reserved names below another folder, still pass.
	 */
	@Test
	void reservedResourcesAreRejectedAndOrdinaryResourcesPass() {
		for (String rejected : REJECTED_RESOURCES) {
			assertTrue(rejectsResource(rejected), () -> "Fixtures do not reject " + rejected);
		}
		for (String accepted : ACCEPTED_RESOURCES) {
			assertFalse(rejectsResource(accepted), () -> "Fixtures reject the ordinary file " + accepted);
		}
	}

	/**
	 * A class file under a reserved package is rejected whatever the case of its
	 * folders, and ordinary student packages still pass.
	 */
	@Test
	void reservedPackagesAreRejectedInAnyCaseAndOrdinaryPackagesPass() {
		for (String rejected : REJECTED_PACKAGE_PATHS) {
			assertTrue(rejectsPackagePath(rejected), () -> "Fixtures do not reject " + rejected);
		}
		for (String accepted : ACCEPTED_PACKAGE_PATHS) {
			assertFalse(rejectsPackagePath(accepted), () -> "Fixtures reject the ordinary class " + accepted);
		}
	}

	/**
	 * The resource list shipped for the build plugins names exactly the reserved
	 * resources both snippets reject, in order, and the boundary version of the
	 * code.
	 *
	 * @throws Exception if the list cannot be read
	 */
	@Test
	void theShippedResourceListNamesExactlyTheReservedResources() throws Exception {
		List<String> lines = Files.readAllLines(ROOT.resolve("ReservedResourcePatterns.txt"));
		assertEquals(RESERVED_RESOURCE_PATTERNS,
				lines.stream().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList(),
				"ReservedResourcePatterns.txt must list exactly the reserved resources of both snippets");
		assertTrue(
				lines.contains("# boundary-version=" + WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION),
				"ReservedResourcePatterns.txt must name the boundary version of the code");
	}

	/**
	 * The boundary the build plugins read from the shipped lists rejects exactly
	 * what both snippets reject: every reserved package and resource in any case,
	 * and no ordinary file.
	 */
	@Test
	void thePluginsBoundaryRejectsWhatBothSnippetsReject() {
		ReservedBuildOutput boundary = ReservedBuildOutput.shipped();
		assertEquals(WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION, boundary.boundaryVersion());
		for (String rejected : concat(REJECTED_RESOURCES, REJECTED_PACKAGE_PATHS)) {
			assertTrue(boundary.rejects(rejected), () -> "The plugins do not reject " + rejected);
		}
		for (String accepted : concat(ACCEPTED_RESOURCES, ACCEPTED_PACKAGE_PATHS)) {
			assertFalse(boundary.rejects(accepted), () -> "The plugins reject the ordinary file " + accepted);
		}
	}

	/** Joins two lists. */
	private static List<String> concat(List<String> first, List<String> second) {
		List<String> joined = new ArrayList<>(first);
		joined.addAll(second);
		return joined;
	}

	@Test
	void bothFixturesNameTheSameBoundaryVersion() throws Exception {
		String version = WalaPathClassification.RESERVED_PACKAGE_BUILD_BOUNDARY_VERSION;
		String maven = Files.readString(ROOT.resolve("MavenReservedPackages.xml"));
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		assertTrue(maven.contains("verify-ares-reserved-packages-v" + version));
		assertTrue(maven.contains("Ares reserved-package validation " + version + " rejected"));
		assertTrue(gradle.contains("def aresReservedPackageBoundaryVersion = '" + version + "'"));
	}

	/**
	 * Both scripts reject the files that would plug student code into the test run:
	 * every service file, and JUnit's and ArchUnit's settings at the root.
	 *
	 * @throws Exception if a script cannot be read
	 */
	@Test
	void bothFixturesRejectServiceAndFrameworkConfigurationFiles() throws Exception {
		String maven = Files.readString(ROOT.resolve("MavenReservedPackages.xml"));
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		for (String file : List.of("META-INF/services/**", "junit-platform.properties", "archunit.properties")) {
			assertTrue(maven.contains("<filename name=\"" + file + "\" casesensitive=\"false\"/>"),
					() -> "Maven fixture misses " + file);
			assertTrue(gradle.contains("'" + file + "'"), () -> "Gradle fixture misses " + file);
		}
		assertTrue(maven.contains("${ares.reserved.package.files}"), "Maven fixture must name the rejected files");
	}

	/**
	 * Both fixtures match reserved files in any letter case. Maven needs filename
	 * selectors for that: an include follows its fixed leading folders in one
	 * spelling only, so {@code meta-inf/} beside {@code META-INF/} went unchecked.
	 *
	 * @throws Exception if a script cannot be read
	 */
	@Test
	void bothFixturesMatchReservedFilesInAnyLetterCase() throws Exception {
		String maven = Files.readString(ROOT.resolve("MavenReservedPackages.xml"));
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle")).replace("\r\n", "\n");
		assertTrue(maven.contains("dir=\"${project.build.outputDirectory}\" defaultexcludes=\"no\">"),
				"Maven fixture must not skip folders such as CVS or .git");
		assertFalse(maven.contains("<include "), "an include misses differently cased sibling folders");
		assertEquals(maven.split("<filename ", -1).length - 1, maven.split("casesensitive=\"false\"/>", -1).length - 1,
				"every Maven filename selector must ignore letter case");
		assertTrue(gradle.contains(".toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT) }"),
				"Gradle fixture must case-fold the reserved prefixes and resources");
		assertTrue(gradle.contains("def lowered = relative.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT)"),
				"Gradle fixture must case-fold the path it compares");
	}

	/**
	 * The Gradle script scans the whole student output, resources included, since
	 * service and configuration files are resources rather than classes.
	 *
	 * @throws Exception if the script cannot be read
	 */
	@Test
	void gradleFixtureScansTheWholeMainOutput() throws Exception {
		String gradle = Files.readString(ROOT.resolve("GradleReservedPackages.gradle"));
		assertTrue(
				gradle.contains("def studentOutput = sourceSets.main.output\n")
						|| gradle.contains("def studentOutput = sourceSets.main.output\r\n"),
				"Gradle fixture must scan sourceSets.main.output, not only its class directories");
		assertTrue(!gradle.contains("sourceSets.main.output.classesDirs"),
				"scanning only the class directories misses student resources");
	}

	/**
	 * Returns what the container pattern captures, failing when it matches nowhere
	 * or more than once, so a reshaped snippet cannot pass with an empty list.
	 */
	private static String onlyMatch(Pattern container, String text) {
		Matcher matcher = container.matcher(text);
		assertTrue(matcher.find(), () -> "No match for " + container);
		String region = matcher.group(1);
		assertFalse(matcher.find(), () -> "More than one match for " + container);
		return region;
	}

	/**
	 * Returns every value the pattern captures in the region, in order, failing
	 * when anything but those values and separators is left, so an entry written
	 * another way cannot hide from the comparison.
	 */
	private static List<String> valuesIn(String region, Pattern value) {
		String leftover = SEPARATORS.matcher(value.matcher(region).replaceAll("")).replaceAll("");
		assertTrue(leftover.isEmpty(), () -> "Unrecognised content in a pattern list: " + leftover);
		return value.matcher(region).results().map(result -> result.group(1)).toList();
	}

	/** How often the text holds the part. */
	private static int occurrences(String text, String part) {
		int count = 0;
		for (int index = text.indexOf(part); index >= 0; index = text.indexOf(part, index + part.length())) {
			count++;
		}
		return count;
	}

	private boolean matches(String pattern, String classFile) {
		return classFile.startsWith(pattern.substring(0, pattern.length() - 2));
	}

	/**
	 * Whether a reserved package covers the output path, as both snippets decide
	 * it: the case-folded path starts with a case-folded reserved folder.
	 */
	private static boolean rejectsPackagePath(String path) {
		String folded = path.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
		return WalaPathClassification.RESERVED_PACKAGE_PREFIXES.stream()
				.map(prefix -> prefix.replace('.', '/').toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT))
				.anyMatch(folded::startsWith);
	}

	/**
	 * Whether a reserved resource pattern covers the output path, as both snippets
	 * decide it: ignoring case, a folder pattern covers every file below the
	 * folder, a name pattern that name in any folder, and a file pattern only that
	 * file at the root of the output.
	 */
	private static boolean rejectsResource(String path) {
		String lowered = path.toLowerCase(Locale.ROOT);
		return RESERVED_RESOURCE_PATTERNS.stream().map(pattern -> pattern.toLowerCase(Locale.ROOT))
				.anyMatch(pattern -> coversResource(pattern, lowered));
	}

	/** Whether one lower-case pattern covers one lower-case output path. */
	private static boolean coversResource(String pattern, String lowered) {
		if (pattern.endsWith("/**")) {
			return lowered.startsWith(pattern.substring(0, pattern.length() - 2));
		}
		if (pattern.startsWith("**/")) {
			return lowered.equals(pattern.substring(3)) || lowered.endsWith(pattern.substring(2));
		}
		return lowered.equals(pattern);
	}
}
