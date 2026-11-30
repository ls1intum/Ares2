package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

/**
 * Asserts that the two core integration jobs in maven.yml split the profile
 * into parts that run every test class exactly once.
 * <p>
 * TestProfileCoverageTest does not read tag expressions, so it would count a
 * class filtered out of every part as run. This test requires the decision tree
 * over the shard tags in the sources, the same in both jobs, and no other
 * selection in the test command. A tag set through a constant or a
 * meta-annotation is not seen.
 */
@DisplayName("Core shard partition")
class CoreShardPartitionTest {

	/** The workflow that holds both core integration jobs. */
	private static final Path WORKFLOW = Path.of(".github", "workflows", "maven.yml");

	/** Where the shard tags are looked for. */
	private static final Path TEST_SOURCES = Path.of("src", "test", "java");

	/** The prefix every shard tag starts with, followed by its number. */
	private static final String SHARD_TAG = "core-shard-";

	/**
	 * A line holding nothing but a shard tag. Line comments and ordinary strings
	 * therefore do not count; the same line inside a block comment or a text block
	 * does, which can only make this test fail, never hide a class.
	 */
	private static final Pattern SHARD_TAG_LINE = Pattern.compile("^\\s*@Tag\\(\"" + SHARD_TAG + "(\\d+)\"\\)\\s*$",
			Pattern.MULTILINE);

	/** The Linux job, which also collects coverage. */
	private static final String LINUX_JOB = "core-integration-tests";

	/** The Windows job, which collects none. */
	private static final String WINDOWS_JOB = "windows-core-integration-tests";

	/** The name of the step that runs the tests in both jobs. */
	private static final String TEST_STEP = "Core integration tests";

	/** The part of the test command both jobs share after their profiles. */
	private static final String SELECTION = " -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true";

	/** The exact test command each job must run, with whitespace collapsed. */
	private static final Map<String, String> COMMANDS = Map.of(LINUX_JOB,
			"mvn test -Pintegration-core-tests,coverage" + SELECTION, WINDOWS_JOB,
			"mvn test -Pintegration-core-tests" + SELECTION);

	/** Reads the workflow and the fixtures below. */
	private static final YAMLMapper YAML = new YAMLMapper();

	/** The smallest workflow of the intended shape with two shard tags. */
	private static final String VALID_WORKFLOW = """
			jobs:
			  core-integration-tests:
			    strategy:
			      fail-fast: false
			      matrix:
			        include:
			          - groups: 'core-shard-1'
			          - groups: '!core-shard-1 & core-shard-2'
			          - groups: '!core-shard-1 & !core-shard-2'
			    steps:
			      - name: Core integration tests
			        run: mvn test -Pintegration-core-tests,coverage -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true
			  windows-core-integration-tests:
			    strategy:
			      fail-fast: false
			      matrix:
			        include:
			          - groups: 'core-shard-1'
			          - groups: '!core-shard-1 & core-shard-2'
			          - groups: '!core-shard-1 & !core-shard-2'
			    steps:
			      - name: Core integration tests
			        run: mvn test -Pintegration-core-tests -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true
			""";

	/**
	 * The real check: the shard tags in the sources are numbered without a gap, and
	 * maven.yml splits by exactly those tags.
	 */
	@Test
	@DisplayName("maven.yml splits the core integration tests into the parts the shard tags define")
	void theWorkflowMatchesTheShardTagsInTheSources() {
		SortedSet<Integer> shards = shardsOf(testSources());

		assertFalse(shards.isEmpty(), "No @Tag(\"" + SHARD_TAG + "<n>\") was found in " + TEST_SOURCES
				+ ". Either the core integration tests are no longer split, or this test reads the wrong place.");
		assertEquals(IntStream.rangeClosed(1, shards.size()).boxed().toList(), List.copyOf(shards),
				"The shard tags must be numbered from 1 without a gap.");
		assertEquals(List.of(), defectsOf(parse(read(WORKFLOW)), shards.size()));
	}

	/**
	 * Pins the expressions the generator produces for one and for two shard tags.
	 */
	@Test
	@DisplayName("The expressions form a decision tree over the shard tags")
	void buildsTheDecisionTree() {
		assertEquals(List.of("core-shard-1", "!core-shard-1"), decisionTree(1));
		assertEquals(List.of("core-shard-1", "!core-shard-1 & core-shard-2", "!core-shard-1 & !core-shard-2"),
				decisionTree(2));
	}

	/** A tag in a line comment or a string is not a shard tag. */
	@Test
	@DisplayName("Only a line holding nothing but a shard tag counts")
	void findsOnlyShardTagsOnALineOfTheirOwn() {
		String source = "\t@Tag(\"core-shard-2\")\n// @Tag(\"core-shard-3\")\nString s = \"@Tag(\\\"core-shard-4\\\")\";\n"
				+ "@Tag(\"core-shard-1\")\nclass A {}\n";

		assertEquals(new TreeSet<>(List.of(1, 2)), shardsOf(List.of(source)));
	}

	/**
	 * The fixture of the intended shape has no defect, so the rejections below are
	 * caused by their change alone.
	 */
	@Test
	@DisplayName("The intended shape is accepted")
	void acceptsTheIntendedShape() {
		assertEquals(List.of(), defectsOf(parse(VALID_WORKFLOW), 2));
	}

	/** A deleted part would leave its classes in no job. */
	@Test
	@DisplayName("A missing part is rejected")
	void rejectsAMissingPart() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		include(workflow, LINUX_JOB).remove(1);

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/**
	 * A positive expression without the negations before it would run a class
	 * carrying two tags twice.
	 */
	@Test
	@DisplayName("An expression that is not the decision tree is rejected")
	void rejectsAnOverlappingExpression() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		((ObjectNode) include(workflow, LINUX_JOB).get(1)).put("groups", "core-shard-2");

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/** Both operating systems must run the same parts. */
	@Test
	@DisplayName("A Windows matrix that differs from the Linux one is rejected")
	void rejectsDivergentMatrices() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		((ObjectNode) include(workflow, WINDOWS_JOB).get(0)).put("slug", "part-1");

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/**
	 * A further axis multiplies the rows, so the include rows alone would no longer
	 * describe the jobs.
	 */
	@Test
	@DisplayName("A further matrix axis is rejected")
	void rejectsAFurtherAxis() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		((ObjectNode) workflow.path("jobs").path(LINUX_JOB).path("strategy").path("matrix")).putArray("os")
				.add("ubuntu-26.04");

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/**
	 * A -Dtest replaces the profile's selection and would drop the classes it does
	 * not name.
	 */
	@Test
	@DisplayName("A test command with a further selection is rejected")
	void rejectsAFurtherSelection() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		replaceCommand(workflow, WINDOWS_JOB, COMMANDS.get(WINDOWS_JOB) + " -Dtest=JceGeneratedExerciseTest");

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/**
	 * Without failIfNoTests a part whose tag no class carries any more would pass
	 * empty.
	 */
	@Test
	@DisplayName("A test command that would pass with no tests is rejected")
	void rejectsACommandWithoutFailIfNoTests() {
		JsonNode workflow = parse(VALID_WORKFLOW);
		replaceCommand(workflow, LINUX_JOB, COMMANDS.get(LINUX_JOB).replace(" -DfailIfNoTests=true", ""));

		assertFalse(defectsOf(workflow, 2).isEmpty());
	}

	/**
	 * The tag expression of every part for the given number of shard tags: part i
	 * takes classes tagged i and none of the tags before, the last part takes
	 * classes with none of them. Each class matches exactly one expression.
	 */
	private static List<String> decisionTree(int shards) {
		List<String> expressions = new ArrayList<>();
		for (int part = 1; part <= shards + 1; part++) {
			List<String> terms = new ArrayList<>();
			for (int earlier = 1; earlier < part; earlier++) {
				terms.add("!" + SHARD_TAG + earlier);
			}
			if (part <= shards) {
				terms.add(SHARD_TAG + part);
			}
			expressions.add(String.join(" & ", terms));
		}
		return expressions;
	}

	/**
	 * The departures from the intended shape that this test inspects: each job's
	 * matrix, its test command and whether the two matrices are equal. Empty when
	 * there is none; collects all of them rather than stopping at the first.
	 */
	private static List<String> defectsOf(JsonNode workflow, int shards) {
		List<String> defects = new ArrayList<>();
		for (String job : List.of(LINUX_JOB, WINDOWS_JOB)) {
			defects.addAll(matrixDefectsOf(workflow, job, shards));
			defects.addAll(commandDefectsOf(workflow, job));
		}
		if (!include(workflow, LINUX_JOB).equals(include(workflow, WINDOWS_JOB))) {
			defects.add(WINDOWS_JOB + " has a different matrix than " + LINUX_JOB + ".");
		}
		return defects;
	}

	/**
	 * Departures of one job's matrix: an axis besides include, or expressions that
	 * are not the decision tree, row for row and in order.
	 */
	private static List<String> matrixDefectsOf(JsonNode workflow, String job, int shards) {
		List<String> defects = new ArrayList<>();
		JsonNode matrix = workflow.path("jobs").path(job).path("strategy").path("matrix");
		List<String> keys = new ArrayList<>();
		matrix.fieldNames().forEachRemaining(keys::add);
		if (!List.of("include").equals(keys)) {
			defects.add(job + ": the matrix must consist of include alone, but has " + keys + ".");
		}
		List<String> groups = new ArrayList<>();
		matrix.path("include").forEach(row -> groups.add(row.path("groups").asText(null)));
		if (!decisionTree(shards).equals(groups)) {
			defects.add(job + ": the groups are " + groups + " instead of " + decisionTree(shards) + ".");
		}
		return defects;
	}

	/**
	 * Departures of one job's test command: no step or several steps of that name,
	 * or a command other than the expected one once whitespace is collapsed.
	 */
	private static List<String> commandDefectsOf(JsonNode workflow, String job) {
		List<String> commands = new ArrayList<>();
		workflow.path("jobs").path(job).path("steps").forEach(step -> {
			if (TEST_STEP.equals(step.path("name").asText())) {
				commands.add(step.path("run").asText().trim().replaceAll("\\s+", " "));
			}
		});
		if (!List.of(COMMANDS.get(job)).equals(commands)) {
			return List.of(job + ": the step '" + TEST_STEP + "' must run exactly " + COMMANDS.get(job) + ", found "
					+ commands + ".");
		}
		return List.of();
	}

	/** The include rows of one job's matrix, or an empty array when it has none. */
	private static ArrayNode include(JsonNode workflow, String job) {
		JsonNode include = workflow.path("jobs").path(job).path("strategy").path("matrix").path("include");
		return include instanceof ArrayNode rows ? rows : YAML.createArrayNode();
	}

	/** Replaces the command of the test step of one job in a fixture. */
	private static void replaceCommand(JsonNode workflow, String job, String command) {
		workflow.path("jobs").path(job).path("steps").forEach(step -> {
			if (TEST_STEP.equals(step.path("name").asText())) {
				((ObjectNode) step).put("run", command);
			}
		});
	}

	/** The numbers of every shard tag written on a line of its own. */
	private static SortedSet<Integer> shardsOf(List<String> sources) {
		SortedSet<Integer> shards = new TreeSet<>();
		for (String source : sources) {
			Matcher tags = SHARD_TAG_LINE.matcher(source);
			while (tags.find()) {
				shards.add(Integer.valueOf(tags.group(1)));
			}
		}
		return shards;
	}

	/** The text of every Java file under the test sources. */
	private static List<String> testSources() {
		try (Stream<Path> entries = Files.walk(TEST_SOURCES)) {
			return entries.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".java"))
					.map(CoreShardPartitionTest::read).toList();
		} catch (IOException exception) {
			throw new UncheckedIOException("Could not walk " + TEST_SOURCES, exception);
		}
	}

	/** Parses a workflow, failing the test on text that is not YAML. */
	private static JsonNode parse(String workflow) {
		try {
			return YAML.readTree(workflow);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("Could not parse the workflow as YAML", exception);
		}
	}

	/** Reads a file as UTF-8. */
	private static String read(Path file) {
		try {
			return Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new UncheckedIOException("Could not read " + file, exception);
		}
	}
}
