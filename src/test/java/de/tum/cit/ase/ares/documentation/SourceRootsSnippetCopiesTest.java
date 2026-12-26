package de.tum.cit.ase.ares.documentation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Checks that the Ares Gradle plugin's copy of the source-root report writes
 * what the shipped snippet writes: the same properties and the same problem
 * sentences, so Ares reads the plugin's report as it reads the snippet's.
 */
class SourceRootsSnippetCopiesTest {

	/** The repository root, since Maven runs the tests from there. */
	private static final Path REPOSITORY = Path.of("").toAbsolutePath().normalize();

	/** The snippet Ares ships. */
	private static final Path SHIPPED = REPOSITORY.resolve(Path.of("src", "main", "resources", "de", "tum", "cit",
			"ase", "ares", "api", "configuration", "sourceRoots", "GradleSourceRoots.gradle"));

	/** The plugin's copy of the report. */
	private static final Path PLUGIN_COPY = REPOSITORY.resolve(Path.of("plugins", "ares-gradle-plugin", "src", "main",
			"java", "de", "tum", "cit", "ase", "ares", "gradle", "AresSourceRootReport.java"));

	/** A property the snippet writes, without its prefix. */
	private static final Pattern SNIPPET_PROPERTY = Pattern.compile("'ares\\.gradle\\.([A-Za-z.]+=)");

	/** The fixed parts of every problem the snippet can report. */
	private static final List<String> PROBLEMS = List.of("not the Java output of exactly one source set",
			"this task runs the main output as tests", "this project has no main source set",
			" keeps classes outside its Java output", " is compiled into another folder than its Java output",
			" does not read exactly the Java files in its source folders",
			"the dependencies of the test set cannot be resolved",
			"nor a module the test set resolves from a repository");

	/**
	 * A file's text with line endings unified, which Git may change on checkout.
	 *
	 * @param file the file
	 * @return its text with LF line endings
	 * @throws IOException if it cannot be read
	 */
	private static String text(Path file) throws IOException {
		return Files.readString(file).replace("\r\n", "\n");
	}

	/**
	 * Every property the snippet writes, the plugin writes too.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	void thePluginWritesEveryPropertyOfTheSnippet() throws IOException {
		String copy = text(PLUGIN_COPY);
		Matcher properties = SNIPPET_PROPERTY.matcher(text(SHIPPED));
		List<String> missing = new ArrayList<>();
		int found = 0;
		while (properties.find()) {
			found++;
			if (!copy.contains("\"" + properties.group(1))) {
				missing.add(properties.group(1));
			}
		}
		assertTrue(found >= 8, "the snippet's properties were not found");
		assertTrue(missing.isEmpty(), () -> "the plugin does not write " + missing);
	}

	/**
	 * Both name every problem in the same words.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	void bothNameTheSameProblems() throws IOException {
		String snippet = text(SHIPPED);
		String copy = text(PLUGIN_COPY);
		for (String problem : PROBLEMS) {
			assertTrue(snippet.contains(problem), () -> "the snippet no longer says: " + problem);
			assertTrue(copy.contains(problem), () -> "the plugin does not say: " + problem);
		}
	}

	/**
	 * The Gradle example sets Ares up through the plugin, so it carries no copy.
	 *
	 * @throws IOException if the build file cannot be read
	 */
	@Test
	void theExampleAppliesThePluginInsteadOfACopy() throws IOException {
		Path example = REPOSITORY.resolve(Path.of("examples", "ares-exercise-gradle"));
		assertTrue(text(example.resolve("build.gradle")).contains("id 'de.tum.cit.ase.ares'"));
		assertFalse(Files.exists(example.resolve(Path.of("gradle", "AresSourceRoots.gradle"))));
	}
}
