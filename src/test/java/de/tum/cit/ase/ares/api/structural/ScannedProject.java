package de.tum.cit.ase.ares.api.structural;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;

import de.tum.cit.ase.ares.api.AresConfiguration;
import de.tum.cit.ase.ares.api.ast.AstSourceFiles;

/**
 * A small project on disk that the class name scanner of the structural check
 * searches while this object is open. It writes the sources and a pom that
 * names their folder, points Ares at that pom, and on {@link #close()} restores
 * the build files Ares used before.
 */
public final class ScannedProject implements AutoCloseable {

	/** The pom path Ares used before this project was opened. */
	private final String savedPomXmlPath;

	/** The Gradle build file path Ares used before this project was opened. */
	private final String savedBuildGradlePath;

	/**
	 * Saves the build file paths Ares uses, then points Ares at this project.
	 *
	 * @param pom          the pom naming the source folder
	 * @param absentGradle a Gradle build file path where no file exists
	 */
	private ScannedProject(Path pom, Path absentGradle) {
		this.savedPomXmlPath = AresConfiguration.getPomXmlPath();
		this.savedBuildGradlePath = AresConfiguration.getBuildGradlePath();
		AresConfiguration.setPomXmlPath(pom.toString());
		AresConfiguration.setBuildGradlePath(absentGradle.toString());
	}

	/**
	 * Writes the source files below {@code root/src} and a pom naming that folder,
	 * and only then points Ares at the project.
	 *
	 * @param root  an empty folder for the project
	 * @param files the files to write, by path below the source folder
	 * @return the open project
	 * @throws IOException if a file cannot be written
	 */
	public static ScannedProject open(Path root, Map<String, String> files) throws IOException {
		Path sources = Files.createDirectories(root.resolve("src"));
		for (Map.Entry<String, String> file : files.entrySet()) {
			AstSourceFiles.write(sources, file.getKey(), file.getValue());
		}
		Path pom = AstSourceFiles.writePomWithSourceDirectory(root, sources);
		return new ScannedProject(pom, root.resolve("absent.gradle"));
	}

	/**
	 * Gives a provider the structure oracle, the JSON in which the instructor
	 * describes the expected classes.
	 *
	 * @param <P>      the provider type
	 * @param provider the provider
	 * @param json     the oracle as JSON text, or null for a missing oracle
	 * @return the provider
	 */
	public static <P extends StructuralTestProvider> P withOracle(P provider, String json) {
		provider.structureOracleJSON = json == null ? null : StructuralTestProvider.parseJsonArray(json);
		return provider;
	}

	/**
	 * Runs every test a provider generated, stopping at the first failure. The
	 * tests can be read only once, so this also returns their names.
	 *
	 * @param container the generated tests
	 * @return the display names of the tests, in order
	 * @throws Throwable the first failure
	 */
	public static List<String> runAll(DynamicContainer container) throws Throwable {
		List<? extends DynamicNode> nodes = container.getChildren().toList();
		for (DynamicNode node : nodes) {
			((DynamicTest) node).getExecutable().execute();
		}
		return nodes.stream().map(DynamicNode::getDisplayName).toList();
	}

	/** Restores the build file paths Ares used before this project was opened. */
	@Override
	public void close() {
		AresConfiguration.setPomXmlPath(savedPomXmlPath);
		AresConfiguration.setBuildGradlePath(savedBuildGradlePath);
	}
}
