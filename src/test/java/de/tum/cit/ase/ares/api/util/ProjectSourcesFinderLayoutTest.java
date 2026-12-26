package de.tum.cit.ase.ares.api.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks which production source roots discovery reads from Gradle descriptors
 * written in many shapes, how it treats the end of a descriptor, comments and
 * strings, and how it reports a Maven descriptor it must not or cannot read.
 */
class ProjectSourcesFinderLayoutTest {

	/** The conventional production root, which every project here has. */
	private static final String CONVENTION = "src/main/java";

	/** A Groovy descriptor. */
	private static final String GROOVY = "build.gradle";

	/** A Kotlin descriptor. */
	private static final String KOTLIN = "build.gradle.kts";

	/** A descriptor that replaces the main source set with the folder a. */
	private static final String MAIN_A = "sourceSets { main { java { srcDirs = ['a'] } } }";

	/** The opening of a descriptor whose java block replaces main with a. */
	private static final String JAVA_A = "sourceSets { main { java {\n  srcDirs = ['a']\n  ";

	/** The closing of {@link #JAVA_A}. */
	private static final String END = "\n} } }\n";

	/**
	 * A Kotlin block comment holding another one, a declaration on the line after
	 * the inner comment, and a declaration after the outer comment.
	 */
	private static final String NESTED_COMMENT = "sourceSets { main { java { srcDir(\"a\") } } }\n/* outer /* inner */\n"
			+ "sourceSets { main { java { srcDir(\"b\") } } }\n*/\nsourceSets { main { java { srcDir(\"c\") } } }";

	/** The start of the warning that the production roots are not complete. */
	private static final String PARTIAL = "The main source set in";

	/** The temporary project. */
	@TempDir
	Path projectRoot;

	/** The logger of the finder, to watch its warnings. */
	private Logger finderLogger;

	/** Collects what the finder logs. */
	private ListAppender<ILoggingEvent> appender;

	/** The Maven descriptor the legacy lookup reads, to put back afterwards. */
	private String originalPomPath;

	/**
	 * Creates the folders the descriptors name, the conventional ones included, and
	 * starts collecting the log.
	 *
	 * @throws IOException if a folder cannot be created
	 */
	@BeforeEach
	void createFoldersAndWatchTheLog() throws IOException {
		for (String folder : List.of("a", "b", "c", "$gen", CONVENTION, "src/test/java")) {
			Files.createDirectories(projectRoot.resolve(folder));
		}
		originalPomPath = ProjectSourcesFinder.getPomXmlPath();
		finderLogger = (Logger) LoggerFactory.getLogger(ProjectSourcesFinder.class);
		appender = new ListAppender<>();
		appender.start();
		finderLogger.addAppender(appender);
	}

	/** Stops collecting the log and restores the legacy Maven descriptor. */
	@AfterEach
	void restore() {
		finderLogger.detachAppender(appender);
		appender.stop();
		ProjectSourcesFinder.setPomXmlPath(originalPomPath);
	}

	// <editor-fold desc="Gradle layouts">

	/**
	 * Reads the production roots of a descriptor written exactly as given, with no
	 * line break added at its end.
	 *
	 * @param shape      what the case is about
	 * @param fileName   the descriptor's file name
	 * @param descriptor the descriptor
	 * @param expected   the production roots, relative to the project, in any order
	 * @param complete   whether they are known to be all of them
	 * @throws IOException if the descriptor cannot be written
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("gradleLayouts")
	void readsTheProductionRootsOfAGradleDescriptor(String shape, String fileName, String descriptor,
			List<String> expected, boolean complete) throws IOException {
		Files.writeString(projectRoot.resolve(fileName), descriptor);

		BuildToolConfiguration configuration = ProjectSourcesFinder.discover(projectRoot);

		List<Path> roots = new ArrayList<>();
		for (String folder : expected) {
			roots.add(projectRoot.resolve(folder).toRealPath());
		}
		assertEquals(roots.stream().sorted().toList(),
				configuration.productionSourceRoots().stream().sorted().toList());
		assertEquals(complete, configuration.productionRootsComplete());
	}

	/**
	 * Descriptors and the production roots each declares.
	 *
	 * @return the cases
	 */
	static Stream<Arguments> gradleLayouts() {
		List<String> a = List.of("a");
		List<String> conventionAndA = List.of(CONVENTION, "a");
		return Stream.of(Arguments.of("a name ends the file", GROOVY, MAIN_A + "\nversion", a, true),
				Arguments.of("srcDirs ends the file", GROOVY, MAIN_A + "\nsrcDirs", a, true),
				Arguments.of("srcDirs + ends the file", GROOVY, MAIN_A + "\nsrcDirs +", a, true),
				Arguments.of("srcDirs = ends the file", GROOVY, MAIN_A + "\nsrcDirs =", a, true),
				Arguments.of("an unclosed list ends the file", GROOVY, "sourceSets { main { java { srcDirs=['a'", a,
						false),
				Arguments.of("an unbracketed value ends the file", GROOVY, "sourceSets { main { java { srcDir 'a'",
						conventionAndA, true),
				Arguments.of("a closed list ends the file", GROOVY, "sourceSets { main { java { srcDirs = ['a']", a,
						true),
				Arguments.of("srcDir with a double-quoted value", GROOVY,
						"sourceSets { main { java { srcDir \"a\" } } }", conventionAndA, true),
				Arguments.of("srcDir with a property", GROOVY,
						"def generated = 'b'\n" + "sourceSets { main { java { srcDir generated } } }",
						List.of(CONVENTION, "b"), true),
				Arguments.of("srcDirs += without blanks", GROOVY, "sourceSets { main { java { srcDirs+=['a'] } } }",
						conventionAndA, true),
				Arguments.of("named source set", GROOVY, "sourceSets { named(\"main\") { java { srcDirs = ['a'] } } }",
						a, true),
				Arguments.of("named source set after a blank", GROOVY,
						"sourceSets { named (\"main\") { java { srcDirs = ['a'] } } }", a, true),
				Arguments.of("source set by an unquoted name", GROOVY,
						"sourceSets { getByName(main) { java { srcDirs = ['a'] } } }", a, true),
				Arguments.of("srcDir on a receiver", GROOVY, "sourceSets { main { java { it.srcDir 'a' } } }",
						conventionAndA, true),
				Arguments.of("srcDir inside parentheses", GROOVY,
						"sourceSets { main { java { (srcDir 'a').with { } } } }", conventionAndA, true),
				Arguments.of("java outside the source set", GROOVY, "sourceSets { java { main { srcDirs = ['a'] } } }",
						List.of(CONVENTION), true),
				Arguments.of("a source set other than main or test", GROOVY,
						"sourceSets { other { java { srcDirs = ['a'] } } }", List.of(CONVENTION), true),
				Arguments.of("a value with an interpolation", GROOVY,
						"sourceSets { main { java { srcDirs = [\"$gen\"] } } }", List.of(), false),
				Arguments.of("a value with a quotation mark", GROOVY,
						"sourceSets { main { java { srcDirs = [\"a\\\"b\"] } } }", List.of(), false),
				Arguments.of("a lone double quotation mark ends the file", GROOVY,
						"sourceSets { main { java { srcDir \"", List.of(CONVENTION), false),
				Arguments.of("a lone single quotation mark ends the file", GROOVY,
						"sourceSets { main { java { srcDir '", List.of(CONVENTION), false),
				Arguments.of("a line comment ends the file", GROOVY, MAIN_A + "\n// last words", a, true),
				Arguments.of("an unclosed block comment", GROOVY, MAIN_A + "\n/* never closed", a, true),
				Arguments.of("an unclosed block comment ending in a star", GROOVY, MAIN_A + "\n/* ends in *", a, true),
				Arguments.of("a nested Kotlin comment", KOTLIN, NESTED_COMMENT, List.of(CONVENTION, "a", "c"), true),
				Arguments.of("the same comment in Groovy, which does not nest", GROOVY, NESTED_COMMENT,
						List.of(CONVENTION, "a", "b", "c"), true),
				Arguments.of("an unclosed Kotlin comment ending in a slash", KOTLIN,
						"sourceSets { main { java { srcDir(\"a\") } } }\n/* never closed /", conventionAndA, true),
				Arguments.of("a triple single-quoted string", GROOVY,
						JAVA_A + "def doc = '''\nsrcDir 'b'\n'''\n  srcDir 'c'" + END, List.of("a", "c"), true),
				Arguments.of("a triple double-quoted string", GROOVY,
						JAVA_A + "def doc = \"\"\"\nsrcDir 'b'\n\"\"\"\n  srcDir 'c'" + END, List.of("a", "c"), true),
				Arguments.of("a star right after a slashy string", GROOVY,
						JAVA_A + "def x = /a/* srcDirs = ['b'] */" + END, List.of("b"), false),
				Arguments.of("an empty string ends the file", GROOVY, MAIN_A + "\ndef empty = ''", a, true),
				Arguments.of("an empty string before code", GROOVY,
						"sourceSets { main { java { def e = ''; srcDirs = ['a'] } } }", a, true),
				Arguments.of("an unclosed string ends the file", GROOVY, MAIN_A + "\ndef s = 'never closed", a, true),
				Arguments.of("an escaped quotation mark", GROOVY,
						JAVA_A + "println \"say \\\" srcDirs = ['b'] \\\" done\"" + END, a, true),
				Arguments.of("a backslash ends the file", GROOVY, MAIN_A + "\ndef s = 'ends in \\", a, true),
				Arguments.of("an unclosed slashy string ends the file", GROOVY, MAIN_A + "\ndef s = /never closed", a,
						true),
				Arguments.of("a slashy string with an escaped slash", GROOVY,
						JAVA_A + "println(/x\\/y srcDirs = ['b'] /)" + END, a, true),
				Arguments.of("a slashy string after a blank", GROOVY, JAVA_A + "println( /srcDirs = ['b']/ )" + END, a,
						true),
				Arguments.of("a slashy string after an equals sign", GROOVY,
						JAVA_A + "def doc = /srcDirs = ['b']/" + END, a, true),
				Arguments.of("a slashy string opening the file", GROOVY, "/\"\"\"/\n" + MAIN_A, a, true),
				Arguments.of("two divisions on one line", GROOVY, "6 / 3; " + MAIN_A + "; def r = 1 / 2", a, true),
				Arguments.of("a dollar-slashy string with a slash", GROOVY,
						JAVA_A + "def doc = $/ x/y srcDirs = ['b'] /$" + END, a, true),
				Arguments.of("a dollar-slashy string with a dollar", GROOVY,
						JAVA_A + "def doc = $/ x$y srcDirs = ['b'] /$" + END, a, true),
				Arguments.of("a dollar-slashy string right after a brace", GROOVY,
						"sourceSets { main { java {$/note/$\n srcDirs = ['a'] } } }", a, true),
				Arguments.of("an unclosed dollar-slashy string", GROOVY, MAIN_A + "\ndef doc = $/ never closed", a,
						true),
				Arguments.of("an unclosed dollar-slashy string ending in a slash", GROOVY,
						MAIN_A + "\ndef doc = $/ ends in /", a, true));
	}

	/**
	 * A value whose quotation marks do not simply enclose it is not taken
	 * literally, even where a folder with exactly that name exists.
	 *
	 * @throws IOException if a folder or a descriptor cannot be written
	 */
	@Test
	void doesNotTakeAValueWithInnerQuotationMarksLiterally() throws IOException {
		assertNotTakenLiterally("''a''", "['''a''']");
	}

	/**
	 * A double-quoted value made of quotation marks, and a single-quoted value
	 * starting with a backslash, are not taken literally either. Neither name can
	 * be a folder on Windows.
	 *
	 * @throws IOException if a folder or a descriptor cannot be written
	 */
	@Test
	void doesNotTakeAValueWithQuotationMarksOrABackslashLiterally() throws IOException {
		assumeTrue(File.separatorChar == '/', "these folder names are not allowed on this platform");
		assertNotTakenLiterally("\"\"a\"\"", "[\"\"\"a\"\"\"]");
		assertNotTakenLiterally("\\gen", "['\\gen']");
	}

	/**
	 * Checks that a declaration naming an existing folder in a form that is not a
	 * plain literal leaves the main source set empty and incomplete.
	 *
	 * @param folder the folder name, which is created
	 * @param value  the value declared for the main source set
	 * @throws IOException if the folder or the descriptor cannot be written
	 */
	private void assertNotTakenLiterally(String folder, String value) throws IOException {
		Path project = Files.createTempDirectory(projectRoot, "project");
		Files.createDirectories(project.resolve(folder));
		Files.writeString(project.resolve(GROOVY), "sourceSets { main { java { srcDirs = " + value + " } } }");

		BuildToolConfiguration configuration = ProjectSourcesFinder.discover(project);

		assertEquals(List.of(), configuration.productionSourceRoots(), value);
		assertFalse(configuration.productionRootsComplete(), value);
	}

	// </editor-fold>

	// <editor-fold desc="Warnings">

	/**
	 * Production roots that are not known to be complete are reported once, naming
	 * the descriptor, for Maven and for Gradle alike.
	 *
	 * @throws IOException if a descriptor cannot be written
	 */
	@Test
	void warnsWhenTheProductionRootsAreNotComplete() throws IOException {
		Path maven = Files.createDirectory(projectRoot.resolve("maven"));
		Files.writeString(maven.resolve("pom.xml"),
				"<project><build><sourceDirectory>absent</sourceDirectory></build></project>");
		Path gradle = Files.createDirectory(projectRoot.resolve("gradle"));
		Files.writeString(gradle.resolve(GROOVY), "sourceSets { main { java { srcDirs = [computed()] } } }");

		ProjectSourcesFinder.discover(maven);
		ProjectSourcesFinder.discover(gradle);

		List<String> partial = partialWarnings();
		assertEquals(2, partial.size(), partial::toString);
		assertTrue(partial.get(0).contains("pom.xml"), partial::toString);
		assertTrue(partial.get(1).contains(GROOVY), partial::toString);
	}

	/**
	 * Complete production roots are not reported.
	 *
	 * @throws IOException if a descriptor cannot be written
	 */
	@Test
	void staysQuietWhenTheProductionRootsAreComplete() throws IOException {
		Path maven = Files.createDirectory(projectRoot.resolve("maven"));
		Files.writeString(maven.resolve("pom.xml"), "<project/>");
		Files.writeString(projectRoot.resolve(GROOVY), MAIN_A);

		ProjectSourcesFinder.discover(maven);
		ProjectSourcesFinder.discover(projectRoot);

		assertEquals(List.of(), partialWarnings());
	}

	// </editor-fold>

	// <editor-fold desc="Maven descriptors">

	/**
	 * Without a declaration, the bytecode folders are Maven's defaults.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void keepsMavensDefaultOutputFolders() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"), "<project/>");

		BuildToolConfiguration configuration = ProjectSourcesFinder.discover(projectRoot);

		assertEquals(configuration.projectRoot().resolve("target/classes"), configuration.productionOutputRoot());
		assertEquals(configuration.projectRoot().resolve("target/test-classes"), configuration.testOutputRoot());
	}

	/**
	 * The folders {@code project/build} names count, through the build folder too,
	 * while a plugin's own {@code outputDirectory} does not.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void readsTheOutputFoldersThePomNames() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"),
				"<project><build><directory>out</directory>"
						+ "<testOutputDirectory>${project.build.directory}/other-test-classes</testOutputDirectory>"
						+ "<plugins><plugin><configuration><outputDirectory>elsewhere</outputDirectory></configuration>"
						+ "</plugin></plugins></build></project>");

		BuildToolConfiguration configuration = ProjectSourcesFinder.discover(projectRoot);

		assertEquals(configuration.projectRoot().resolve("out/classes"), configuration.productionOutputRoot());
		assertEquals(configuration.projectRoot().resolve("out/other-test-classes"), configuration.testOutputRoot());
	}

	/**
	 * A folder named through any other Maven property is refused, since Ares cannot
	 * tell which folder it means.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void refusesAnOutputFolderNamedByAnotherProperty() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"),
				"<project><build><testOutputDirectory>${custom.folder}</testOutputDirectory></build></project>");

		IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> ProjectSourcesFinder.discover(projectRoot));

		assertTrue(refused.getMessage().contains("name it without a property"), refused::getMessage);
	}

	/**
	 * A bytecode folder outside the project is refused.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void refusesAnOutputFolderOutsideTheProject() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"),
				"<project><build><outputDirectory>../outside</outputDirectory></build></project>");

		assertThrows(SecurityException.class, () -> ProjectSourcesFinder.discover(projectRoot));
	}

	/**
	 * A build tool that is named but has no descriptor is reported as such, rather
	 * than as a project without any descriptor.
	 *
	 * @throws IOException if the test folder has no real path
	 */
	@Test
	void reportsANamedBuildToolWithoutItsDescriptor() throws IOException {
		Path empty = projectRoot.resolve("a");

		IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> ProjectSourcesFinder.discover(empty, BuildMode.MAVEN));

		assertEquals(Messages.localized("security.writer.build.descriptor.missing", BuildMode.MAVEN,
				projectRoot.toRealPath().resolve("a")), refused.getMessage());
	}

	/**
	 * A Maven descriptor that points at a document type outside the project is not
	 * followed: discovery refuses it, the group is not read from it, and the legacy
	 * lookup finds nothing in it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void doesNotFollowAnOutsideDocumentType() throws IOException {
		Path definition = Files.writeString(projectRoot.resolve("project.dtd"), "<!ELEMENT project ANY>");
		Path maven = Files.createDirectory(projectRoot.resolve("maven"));
		Path pom = Files.writeString(maven.resolve("pom.xml"),
				"<!DOCTYPE project SYSTEM \"" + definition.toUri() + "\"><project><groupId>de.tum.cit.aet</groupId>"
						+ "<build><sourceDirectory>src</sourceDirectory></build></project>");
		ProjectSourcesFinder.setPomXmlPath(pom.toString());

		IllegalStateException refused = assertThrows(IllegalStateException.class,
				() -> ProjectSourcesFinder.discover(maven));

		assertTrue(refused.getMessage().startsWith("Cannot parse Maven source roots"), refused::getMessage);
		assertEquals(Optional.empty(), ProjectSourcesFinder.declaredGroup(maven, BuildMode.MAVEN));
		assertEquals(Optional.empty(), ProjectSourcesFinder.findProjectSourcesPath());
	}

	/**
	 * A Maven descriptor that cannot be parsed declares no group.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void readsNoGroupFromABrokenMavenDescriptor() throws IOException {
		Files.writeString(projectRoot.resolve("pom.xml"), "<project><groupId>de.tum.cit.aet</groupId>");

		assertEquals(Optional.empty(), ProjectSourcesFinder.declaredGroup(projectRoot, BuildMode.MAVEN));
	}

	/**
	 * The legacy lookup falls back to the conventional root when the build section
	 * declares no source directory, or a blank one.
	 *
	 * @throws IOException if the descriptor cannot be written
	 */
	@Test
	void legacyLookupFallsBackWithoutADeclaredSourceDirectory() throws IOException {
		assumeTrue(Files.isDirectory(Path.of(CONVENTION)), "the working folder has no conventional root");
		Path pom = projectRoot.resolve("pom.xml");
		ProjectSourcesFinder.setPomXmlPath(pom.toString());

		Files.writeString(pom, "<project><build><plugins/></build></project>");
		assertEquals(Optional.of(Path.of(CONVENTION)), ProjectSourcesFinder.findProjectSourcesPath());
		Files.writeString(pom, "<project><build><sourceDirectory> </sourceDirectory></build></project>");
		assertEquals(Optional.of(Path.of(CONVENTION)), ProjectSourcesFinder.findProjectSourcesPath());
	}

	// </editor-fold>

	/**
	 * The warnings that the production roots are not complete, in the order logged.
	 *
	 * @return their messages
	 */
	private List<String> partialWarnings() {
		return appender.list.stream().map(ILoggingEvent::getFormattedMessage)
				.filter(message -> message.startsWith(PARTIAL)).toList();
	}
}
