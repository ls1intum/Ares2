package de.tum.cit.ase.ares.integration.testuser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import de.tum.cit.ase.ares.api.*;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.structural.*;
import de.tum.cit.ase.ares.api.structural.testutils.ClassNameScanner;
import de.tum.cit.ase.ares.api.util.ProjectSourcesFinder;

@Public
@UseLocale("en")
@StrictTimeout(10)
// Structural tests exercise ClassNameScanner correctness, not runtime security, so
// Ares enforcement is not activated for them (replaces the now-defunct @WhitelistPath).
@Policy(activated = false)
@SuppressWarnings("deprecation")
public class StructuralUser {

	/** The source folder both build files name, which holds every Ares test. */
	private static final String TEST_SOURCES = "src/test/java";

	/** The package of the classes the structure oracle describes. */
	private static final String SUBJECT_PACKAGE = "de/tum/cit/ase/ares/integration/testuser/subject/structural";

	/** The folder of the build files the small project is made from. */
	private static final Path BUILD_FILES = Path.of("src/test/resources/de/tum/cit/ase/ares/integration/testuser");

	/** The folder the small project is written to. */
	@TempDir(factory = InsideTarget.class)
	static Path project;

	/** The path of the small project's Maven build file. */
	private static String testuserPomXml;

	/** The path of the small project's Gradle build file. */
	private static String testuserBuildGradle;

	/**
	 * Writes a small project holding only the package the oracle describes.
	 * Scanning all Ares tests instead takes longer with every new test, until the
	 * time limit of this class is reached.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@BeforeAll
	static void writeSmallProject() throws IOException {
		var sources = project.resolve("src");
		var subjects = Files.createDirectories(sources.resolve(SUBJECT_PACKAGE));
		try (var files = Files.newDirectoryStream(Path.of(TEST_SOURCES, SUBJECT_PACKAGE), "*.java")) {
			for (var file : files) {
				Files.copy(file, subjects.resolve(file.getFileName()));
			}
		}
		testuserPomXml = writeBuildFile("pom.xml", sources);
		testuserBuildGradle = writeBuildFile("build.gradle", sources);
	}

	/**
	 * Copies a build file into the small project and lets it name the small source
	 * folder.
	 *
	 * @param name    the file name of the build file
	 * @param sources the source folder to name instead
	 * @return the path of the copy
	 * @throws IOException if the build file cannot be read or written
	 */
	private static String writeBuildFile(String name, Path sources) throws IOException {
		var original = Files.readString(BUILD_FILES.resolve(name));
		assertThat(original).contains(TEST_SOURCES);
		var newSource = sources.toString().replace('\\', '/');
		return Files.writeString(project.resolve(name), original.replace(TEST_SOURCES, newSource)).toString();
	}

	/**
	 * Creates the project's folder below {@code target}, with a relative path. The
	 * build files then never contain a part of the user's own path, such as an
	 * apostrophe in a user name.
	 */
	static class InsideTarget implements TempDirFactory {

		/** {@inheritDoc} */
		@Override
		public Path createTempDirectory(AnnotatedElementContext elementContext, ExtensionContext extensionContext)
				throws IOException {
			return Files.createTempDirectory(Path.of("target"), "structural-user");
		}
	}

	@Nested
	class Maven extends StructuralTestSet {

		/** Points Ares at the Maven build file only. */
		@BeforeEach
		void setupTest() {
			ClassNameScanner.setPomXmlPath(testuserPomXml);
			ClassNameScanner.setBuildGradlePath(null);
		}
	}

	@Nested
	class Gradle extends StructuralTestSet {

		/** Points Ares at the Gradle build file only. */
		@BeforeEach
		void setupTest() {
			ClassNameScanner.setPomXmlPath(null);
			ClassNameScanner.setBuildGradlePath(testuserBuildGradle);
		}
	}

	@Nested
	@Policy(activated = false)
	class InvalidConfigurations {

		private final List<Logger> loggers = List.of((Logger) LoggerFactory.getLogger(ProjectSourcesFinder.class),
				(Logger) LoggerFactory.getLogger(ClassNameScanner.class));
		private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

		/** Points Ares at the Maven build file and records what the scan logs. */
		@BeforeEach
		void addLoggers() {
			ClassNameScanner.setPomXmlPath(testuserPomXml);
			ClassNameScanner.setBuildGradlePath(null);
			loggers.forEach(logger -> logger.addAppender(logs));
			logs.start();
		}

		@AfterEach
		void removeLoggers() {
			loggers.forEach(logger -> logger.detachAppender(logs));
			ClassNameScanner.setPomXmlPath("pom.xml");
			ClassNameScanner.setBuildGradlePath("build.gradle");
		}

		/** With both build files present, the scan logs nothing. */
		@Test
		void bothValid() {
			ClassNameScanner.setPomXmlPath(testuserPomXml);
			ClassNameScanner.setBuildGradlePath(testuserBuildGradle);
			assertThat(ClassNameScanner.getPomXmlPath()).isEqualTo(testuserPomXml);
			assertThat(ClassNameScanner.getBuildGradlePath()).isEqualTo(testuserBuildGradle);
			checkScan();
		}

		/** A Gradle build file given as the Maven one makes the scan log errors. */
		@Test
		void invalidMaven() {
			ClassNameScanner.setPomXmlPath(testuserBuildGradle);
			ClassNameScanner.setBuildGradlePath(null);
			checkScan();
		}

		/** A Maven build file given as the Gradle one makes the scan log an error. */
		@Test
		void invalidGradle() {
			ClassNameScanner.setPomXmlPath(null);
			ClassNameScanner.setBuildGradlePath(testuserPomXml);
			checkScan();
		}

		@Test
		void noBuildToolFile() {
			ClassNameScanner.setPomXmlPath(null);
			ClassNameScanner.setBuildGradlePath(null);
			checkScan();
		}

		private void checkScan() {
			new ClassNameScanner("", "").getScanResult();
			logs.stop();
			if (!logs.list.isEmpty())
				fail(logs.list.toString());
		}
	}

	// Abstract because it exists only to be extended by the @Nested Maven/Gradle
	// containers below
	// (never instantiated on its own) — Surefire's stray-test-class heuristic flags
	// a class that
	// declares @Nested/@TestFactory members but is itself neither static, @Nested,
	// nor abstract,
	// so marking it abstract also silences that false-positive warning at the root.
	abstract class StructuralTestSet {

		@AfterEach
		void resetBuildToolConfiguration() {
			ClassNameScanner.setPomXmlPath("pom.xml");
			ClassNameScanner.setBuildGradlePath("build.gradle");
		}

		@Nested
		class AttributeTestUser extends AttributeTestProvider {

			@TestFactory
			DynamicContainer testAttributes() throws URISyntaxException {
				structureOracleJSON = retrieveStructureOracleJSON(getClass().getResource("test.json"));
				return generateTestsForAllClasses();
			}
		}

		@Nested
		class ClassTestUser extends ClassTestProvider {

			@TestFactory
			DynamicContainer testClasses() throws URISyntaxException {
				structureOracleJSON = retrieveStructureOracleJSON(getClass().getResource("test.json"));
				return generateTestsForAllClasses();
			}
		}

		@Nested
		class ConstructorTestUser extends ConstructorTestProvider {

			@TestFactory
			DynamicContainer testConstructors() throws URISyntaxException {
				structureOracleJSON = retrieveStructureOracleJSON(getClass().getResource("test.json"));
				return generateTestsForAllClasses();
			}
		}

		@Nested
		class MethodTestUser extends MethodTestProvider {

			@TestFactory
			DynamicContainer testMethods() throws URISyntaxException {
				structureOracleJSON = retrieveStructureOracleJSON(getClass().getResource("test.json"));
				return generateTestsForAllClasses();
			}
		}
	}
}
