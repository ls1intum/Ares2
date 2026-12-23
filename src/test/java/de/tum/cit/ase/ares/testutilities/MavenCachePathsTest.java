package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

/**
 * Asserts that every workflow restoring the Maven cache names it by the same
 * list of files as maven.yml, whose Build jobs save it, and that every Maven
 * cache step passes that list. A workflow listing other files can get another
 * cache name, find no saved cache and fetch everything from Maven Central.
 */
@DisplayName("Maven cache paths")
class MavenCachePathsTest {

	/** The folder holding every workflow. */
	private static final Path WORKFLOWS = Path.of(".github", "workflows");

	/** The workflow whose list every other one must repeat. */
	private static final String REFERENCE = "maven.yml";

	/** The workflow variable holding the list. */
	private static final String VARIABLE = "MAVEN_CACHE_PATHS";

	/** What every Maven cache step must pass as its list of files. */
	private static final String REFERENCE_EXPRESSION = "${{ env." + VARIABLE + " }}";

	/** The start of the action that restores and saves the Maven cache. */
	private static final String SETUP_JAVA = "actions/setup-java@";

	/** The glob prefix the listed files start with. */
	private static final String ANY_FOLDER = "**/";

	/** Reads the workflows and the fixtures below. */
	private static final YAMLMapper YAML = new YAMLMapper();

	/** The smallest valid workflow: one listed test that exists, one cache step. */
	private static final String VALID_WORKFLOW = """
			env:
			  MAVEN_CACHE_PATHS: |
			    **/pom.xml
			    **/src/test/java/de/tum/cit/ase/ares/testutilities/MavenCachePathsTest.java
			jobs:
			  build:
			    steps:
			      - uses: actions/setup-java@0000000000000000000000000000000000000000
			        with:
			          cache: 'maven'
			          cache-dependency-path: ${{ env.MAVEN_CACHE_PATHS }}
			""";

	/**
	 * The workflows in this repository share one list, used by every cache step.
	 */
	@Test
	void theWorkflowsShareOneList() {
		assertEquals(List.of(), defectsOf(repositoryWorkflows()));
	}

	/** The valid fixture passes, together with a copy of itself. */
	@Test
	void theValidFixturePasses() {
		assertEquals(List.of(),
				defectsOf(Map.of(REFERENCE, parse(VALID_WORKFLOW), "other.yml", parse(VALID_WORKFLOW))));
	}

	/** A cache step that does not pass the list is reported. */
	@Test
	void aStepWithoutTheListIsReported() {
		JsonNode other = parse(
				VALID_WORKFLOW.replace("          cache-dependency-path: ${{ env.MAVEN_CACHE_PATHS }}\n", ""));
		assertReported(Map.of(REFERENCE, parse(VALID_WORKFLOW), "other.yml", other), "other.yml job build");
	}

	/** A workflow whose list differs from maven.yml's is reported. */
	@Test
	void aDifferentListIsReported() {
		JsonNode other = parse(VALID_WORKFLOW.replace("    **/pom.xml\n", ""));
		assertReported(Map.of(REFERENCE, parse(VALID_WORKFLOW), "other.yml", other), "other.yml lists");
	}

	/** A job that sets the variable for itself is reported. */
	@Test
	void aJobOverrideIsReported() {
		JsonNode other = parse(
				VALID_WORKFLOW.replace("    steps:\n", "    env:\n      MAVEN_CACHE_PATHS: x\n    steps:\n"));
		assertReported(Map.of(REFERENCE, parse(VALID_WORKFLOW), "other.yml", other), "other.yml job build sets");
	}

	/** A step that sets the variable for itself is reported. */
	@Test
	void aStepOverrideIsReported() {
		JsonNode other = parse(VALID_WORKFLOW.replace("        with:\n",
				"        env:\n          MAVEN_CACHE_PATHS: x\n        with:\n"));
		assertReported(Map.of(REFERENCE, parse(VALID_WORKFLOW), "other.yml", other), "in a step");
	}

	/** A listed Java file that does not exist is reported. */
	@Test
	void aMissingListedFileIsReported() {
		JsonNode workflow = parse(VALID_WORKFLOW.replace("MavenCachePathsTest.java", "NoSuchTest.java"));
		assertReported(Map.of(REFERENCE, workflow), "NoSuchTest.java");
	}

	/**
	 * Requires one defect that contains the expected text, so a fixture that breaks
	 * for another reason does not pass.
	 */
	private static void assertReported(Map<String, JsonNode> workflows, String expected) {
		List<String> defects = defectsOf(workflows);
		assertEquals(1, defects.size(), defects::toString);
		assertTrue(defects.get(0).contains(expected), defects::toString);
	}

	/**
	 * The defects found in the workflows, keyed by file name: a listed Java file
	 * that does not exist, a list other than the reference, a cache step not
	 * passing the list, and a job or step setting it. A missing or empty reference
	 * list is the only defect reported, since nothing can be compared against it.
	 */
	private static List<String> defectsOf(Map<String, JsonNode> workflows) {
		List<String> defects = new ArrayList<>();
		List<String> reference = listOf(workflows.get(REFERENCE));
		if (reference.isEmpty()) {
			return List.of(REFERENCE + " sets no " + VARIABLE);
		}
		reference.stream().filter(file -> file.endsWith(".java"))
				.filter(file -> !Files.exists(Path.of(file.substring(ANY_FOLDER.length()))))
				.forEach(file -> defects.add(REFERENCE + " lists " + file + ", which does not exist"));
		new TreeMap<>(workflows).forEach((name, workflow) -> defects.addAll(defectsOf(name, workflow, reference)));
		return defects;
	}

	/**
	 * The defects of one workflow measured against the reference list. A workflow
	 * without a Maven cache step needs no list.
	 */
	private static List<String> defectsOf(String name, JsonNode workflow, List<String> reference) {
		List<String> defects = new ArrayList<>();
		List<String> steps = new ArrayList<>();
		workflow.path("jobs").properties().forEach(job -> {
			if (job.getValue().path("env").has(VARIABLE)) {
				defects.add(name + " job " + job.getKey() + " sets " + VARIABLE + " itself");
			}
			job.getValue().path("steps").forEach(step -> {
				if (step.path("env").has(VARIABLE)) {
					defects.add(name + " job " + job.getKey() + " sets " + VARIABLE + " in a step");
				}
				if (isMavenCacheStep(step)) {
					steps.add(job.getKey());
					if (!REFERENCE_EXPRESSION.equals(step.path("with").path("cache-dependency-path").asText())) {
						defects.add(name + " job " + job.getKey() + " restores the Maven cache without "
								+ REFERENCE_EXPRESSION);
					}
				}
			});
		});
		if (!steps.isEmpty() && !reference.equals(listOf(workflow))) {
			defects.add(name + " lists " + listOf(workflow) + " instead of " + reference);
		}
		return defects;
	}

	/** Whether a step restores the Maven cache through setup-java. */
	private static boolean isMavenCacheStep(JsonNode step) {
		return step.path("uses").asText().startsWith(SETUP_JAVA)
				&& "maven".equals(step.path("with").path("cache").asText());
	}

	/**
	 * The trimmed, non-empty lines of a workflow's list, empty when it has none.
	 */
	private static List<String> listOf(JsonNode workflow) {
		if (workflow == null) {
			return List.of();
		}
		return Arrays.stream(workflow.path("env").path(VARIABLE).asText().split("\\R")).map(String::trim)
				.filter(line -> !line.isEmpty()).toList();
	}

	/** Every workflow of this repository, keyed by file name. */
	private static Map<String, JsonNode> repositoryWorkflows() {
		Map<String, JsonNode> workflows = new TreeMap<>();
		try (Stream<Path> files = Files.list(WORKFLOWS)) {
			for (Path file : files.filter(file -> file.toString().endsWith(".yml") || file.toString().endsWith(".yaml"))
					.toList()) {
				workflows.put(file.getFileName().toString(), parse(Files.readString(file)));
			}
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		return workflows;
	}

	/** Parses one workflow, failing the test on malformed YAML. */
	private static JsonNode parse(String text) {
		try {
			return YAML.readTree(text);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
