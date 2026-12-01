package de.tum.cit.ase.ares.api.util;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Checks how the dependency manager adds and removes dependencies and plugins
 * in a Maven pom.xml or a Gradle build.gradle, which it edits in place.
 */
class DependencyManagerTest {

	/** A pom.xml with one dependency of the group org.example. */
	private static final String POM_WITH_ONE_DEPENDENCY = """
			<project><dependencies><dependency><groupId>org.example</groupId><artifactId>first</artifactId>\
			<version>1</version></dependency></dependencies></project>""";

	/** A build.gradle with a dependencies block. */
	private static final String GRADLE_WITH_DEPENDENCIES = """
			plugins {
			    id 'java'
			}
			dependencies {
			    implementation 'org.example:first:1'
			}
			""";

	/** The folder holding the build files. */
	@TempDir
	Path directory;

	// <editor-fold desc="Construction">

	/** A null path is refused with the Ares error template. */
	@Test
	void refusesANullPath() {
		SecurityException refused = assertThrows(SecurityException.class, () -> new DependencyManager(null));
		assertEquals(localized("security.dependency.manager.path.empty"), refused.getMessage());
	}

	/** An empty path is refused with the Ares error template. */
	@Test
	void refusesAnEmptyPath() {
		SecurityException refused = assertThrows(SecurityException.class, () -> new DependencyManager(""));
		assertEquals(localized("security.dependency.manager.path.empty"), refused.getMessage());
	}

	// </editor-fold>

	// <editor-fold desc="Maven dependencies">

	/**
	 * A new dependency is appended to the dependencies of a pom.xml, also when
	 * another one shares its group, and is not added twice.
	 *
	 * @throws Exception if the pom.xml cannot be read or written
	 */
	@Test
	void addsAMavenDependencyOnce() throws Exception {
		Path pom = Files.writeString(directory.resolve("pom.xml"), POM_WITH_ONE_DEPENDENCY);
		DependencyManager manager = new DependencyManager(pom.toString());

		manager.addDependency("org.example", "second", "2");
		manager.addDependency("org.other", "first", "3");
		manager.addDependency("org.example", "second", "4");

		assertEquals(List.of("org.example:first:1", "org.example:second:2", "org.other:first:3"),
				coordinatesOf(pom, "dependency"));
	}

	/**
	 * A pom.xml without a dependencies element is refused.
	 *
	 * @throws IOException if the pom.xml cannot be written
	 */
	@Test
	void refusesAMavenDependencyWithoutADependenciesElement() throws IOException {
		Path pom = Files.writeString(directory.resolve("pom.xml"), "<project/>");
		DependencyManager manager = new DependencyManager(pom.toString());

		assertThrows(IllegalStateException.class, () -> manager.addDependency("org.example", "x", "1"));
	}

	/**
	 * Only the dependency with both the group and the artifact given is removed.
	 *
	 * @throws Exception if the pom.xml cannot be read or written
	 */
	@Test
	void removesOnlyTheMatchingMavenDependency() throws Exception {
		Path pom = Files.writeString(directory.resolve("pom.xml"), POM_WITH_ONE_DEPENDENCY);
		DependencyManager manager = new DependencyManager(pom.toString());
		manager.addDependency("org.example", "second", "2");
		manager.addDependency("org.other", "second", "3");

		manager.removeDependency("org.example", "second");

		assertEquals(List.of("org.example:first:1", "org.other:second:3"), coordinatesOf(pom, "dependency"));
	}

	// </editor-fold>

	// <editor-fold desc="Gradle dependencies">

	/**
	 * A new dependency is written right below the opening of the dependencies
	 * block, and is not added twice.
	 *
	 * @throws Exception if the build.gradle cannot be read or written
	 */
	@Test
	void addsAGradleDependencyOnceBelowTheBlockOpening() throws Exception {
		Path gradle = Files.writeString(directory.resolve("build.gradle"), GRADLE_WITH_DEPENDENCIES);
		DependencyManager manager = new DependencyManager(gradle.toString());

		manager.addDependency("org.example", "second", "2");
		manager.addDependency("org.example", "second", "3");
		manager.addDependency("org.example", "first", "4");

		assertEquals(
				List.of("plugins {", "    id 'java'", "}", "dependencies {",
						"    implementation 'org.example:second:2'", "    implementation 'org.example:first:1'", "}"),
				Files.readAllLines(gradle));
	}

	/**
	 * A build.gradle without a dependencies block is refused and left unchanged.
	 *
	 * @throws IOException if the build.gradle cannot be written
	 */
	@Test
	void refusesAGradleDependencyWithoutADependenciesBlock() throws IOException {
		Path gradle = Files.writeString(directory.resolve("build.gradle"), "plugins {\n}\n");
		DependencyManager manager = new DependencyManager(gradle.toString());

		assertThrows(IOException.class, () -> manager.addDependency("org.example", "x", "1"));
		assertEquals("plugins {\n}\n", Files.readString(gradle));
	}

	/**
	 * Only the lines declaring the given dependency are removed.
	 *
	 * @throws Exception if the build.gradle cannot be read or written
	 */
	@Test
	void removesOnlyTheMatchingGradleDependency() throws Exception {
		Path gradle = Files.writeString(directory.resolve("build.gradle"), GRADLE_WITH_DEPENDENCIES);
		DependencyManager manager = new DependencyManager(gradle.toString());
		manager.addDependency("org.example", "second", "2");

		manager.removeDependency("org.example", "first");

		assertEquals(List.of("plugins {", "    id 'java'", "}", "dependencies {",
				"    implementation 'org.example:second:2'", "}"), Files.readAllLines(gradle));
	}

	/**
	 * A file that is neither a pom.xml nor a build.gradle is left alone.
	 *
	 * @throws Exception if the file cannot be read or written
	 */
	@Test
	void leavesOtherFilesAlone() throws Exception {
		Path other = Files.writeString(directory.resolve("settings.gradle"), GRADLE_WITH_DEPENDENCIES);
		DependencyManager manager = new DependencyManager(other.toString());

		manager.addDependency("org.example", "second", "2");
		manager.removeDependency("org.example", "first");

		assertEquals(GRADLE_WITH_DEPENDENCIES, Files.readString(other));
	}

	// </editor-fold>

	// <editor-fold desc="Maven plugins">

	/**
	 * A plugin is added to a new plugins element with its configuration and its
	 * executions, and is not added twice.
	 *
	 * @throws Exception if the pom.xml cannot be read or written
	 */
	@Test
	void addsAMavenPluginWithItsSettingsOnce() throws Exception {
		Path pom = Files.writeString(directory.resolve("pom.xml"), "<project/>");
		DependencyManager manager = new DependencyManager(pom.toString());
		Document elements = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
		Element level = elements.createElement("complianceLevel");
		level.setTextContent("17");
		Element execution = elements.createElement("execution");
		execution.setTextContent("compile");

		manager.addPlugin("org.example", "plugin", "1", List.of(level), List.of(execution));
		manager.addPlugin("org.example", "plugin", "2", List.of(), List.of());

		Document written = parse(pom);
		assertEquals(List.of("org.example:plugin:1"), coordinatesOf(pom, "plugin"));
		assertEquals(1, written.getElementsByTagName("plugins").getLength());
		assertEquals("17", written.getElementsByTagName("complianceLevel").item(0).getTextContent());
		assertEquals("configuration",
				written.getElementsByTagName("complianceLevel").item(0).getParentNode().getNodeName());
		assertEquals("compile", written.getElementsByTagName("execution").item(0).getTextContent());
		assertEquals("executions", written.getElementsByTagName("execution").item(0).getParentNode().getNodeName());
	}

	/**
	 * A plugin without settings is added to the existing plugins element, beside a
	 * plugin of the same group, without empty settings elements.
	 *
	 * @throws Exception if the pom.xml cannot be read or written
	 */
	@Test
	void addsAMavenPluginWithoutSettingsToTheExistingPlugins() throws Exception {
		Path pom = Files.writeString(directory.resolve("pom.xml"), """
				<project><build><plugins><plugin><groupId>org.example</groupId><artifactId>first</artifactId>\
				<version>1</version></plugin></plugins></build></project>""");
		DependencyManager manager = new DependencyManager(pom.toString());

		manager.addPlugin("org.example", "second", "2", null, null);
		manager.addPlugin("org.other", "first", "3", List.of(), List.of());

		Document written = parse(pom);
		assertEquals(List.of("org.example:first:1", "org.example:second:2", "org.other:first:3"),
				coordinatesOf(pom, "plugin"));
		assertEquals(1, written.getElementsByTagName("plugins").getLength());
		assertEquals(0, written.getElementsByTagName("configuration").getLength());
		assertEquals(0, written.getElementsByTagName("executions").getLength());
	}

	/**
	 * Plugins are refused for anything but a pom.xml.
	 *
	 * @throws IOException if the build.gradle cannot be written
	 */
	@Test
	void refusesAPluginOutsideAPom() throws IOException {
		Path gradle = Files.writeString(directory.resolve("build.gradle"), GRADLE_WITH_DEPENDENCIES);
		DependencyManager manager = new DependencyManager(gradle.toString());

		assertThrows(UnsupportedOperationException.class,
				() -> manager.addPlugin("org.example", "plugin", "1", List.of(), List.of()));
	}

	/**
	 * The AspectJ plugin is added with its two executions and its configuration.
	 *
	 * @throws Exception if the pom.xml cannot be read or written
	 */
	@Test
	void addsTheAspectJPluginForMaven() throws Exception {
		Path pom = Files.writeString(directory.resolve("pom.xml"), "<project/>");

		DependencyManager.addDependenciesAndPluginsForMaven(pom.toString());

		Document written = parse(pom);
		assertEquals(List.of("dev.aspectj:aspectj-maven-plugin:1.14"), coordinatesOf(pom, "plugin"));
		assertEquals("21", written.getElementsByTagName("complianceLevel").item(0).getTextContent());
		assertEquals("src/test/java", written.getElementsByTagName("aspectDirectory").item(0).getTextContent());
		assertEquals(2, written.getElementsByTagName("execution").getLength());
		assertEquals("process-test-classes", written.getElementsByTagName("phase").item(0).getTextContent());
	}

	/**
	 * A pom.xml that cannot be read is reported once in the log as an error, not
	 * thrown, and no file is created.
	 */
	@Test
	void logsAMissingPomInsteadOfThrowing() {
		Path pom = directory.resolve("pom.xml");
		Logger logger = (Logger) LoggerFactory.getLogger(DependencyManager.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			DependencyManager.addDependenciesAndPluginsForMaven(pom.toString());
		} finally {
			logger.detachAppender(appender);
			appender.stop();
		}

		assertFalse(Files.exists(pom));
		assertEquals(List.of(Level.ERROR), appender.list.stream().map(ILoggingEvent::getLevel).toList());
	}

	// </editor-fold>

	// <editor-fold desc="Helpers">

	/**
	 * Reads an XML file.
	 *
	 * @param file the file
	 * @return the document
	 * @throws Exception if the file cannot be read
	 */
	private static Document parse(Path file) throws Exception {
		return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile());
	}

	/**
	 * Lists the coordinates of every element of a name, in document order, as
	 * group, artifact and version joined by colons.
	 *
	 * @param file the pom.xml
	 * @param name the element name, such as dependency or plugin
	 * @return the coordinates
	 * @throws Exception if the file cannot be read
	 */
	private static List<String> coordinatesOf(Path file, String name) throws Exception {
		NodeList elements = parse(file).getElementsByTagName(name);
		List<String> coordinates = new ArrayList<>();
		for (int index = 0; index < elements.getLength(); index++) {
			Element element = (Element) elements.item(index);
			coordinates.add(textOf(element, "groupId") + ":" + textOf(element, "artifactId") + ":"
					+ textOf(element, "version"));
		}
		return coordinates;
	}

	/**
	 * The text of the first child element of a name.
	 *
	 * @param parent the parent element
	 * @param name   the child's name
	 * @return its text
	 */
	private static String textOf(Element parent, String name) {
		Node child = parent.getElementsByTagName(name).item(0);
		return child.getTextContent();
	}

	// </editor-fold>
}
