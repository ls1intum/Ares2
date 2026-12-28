package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;

/**
 * Keeps the test selections of the NonDex workflow, in
 * .github/nondex/rows.json, equal to the ones maven.yml runs, so NonDex never
 * checks a different set of tests than CI does.
 */
@DisplayName("NonDex rows")
class NonDexRowsTest {

	/** The rows the NonDex workflow builds its jobs from. */
	private static final Path ROWS = Path.of(".github", "nondex", "rows.json");

	/** The workflow that runs the tests on every pull request. */
	private static final Path MAVEN = Path.of(".github", "workflows", "maven.yml");

	/** The NonDex workflow, whose boolean inputs name the groups. */
	private static final Path NONDEX = Path.of(".github", "workflows", "nondex.yml");

	/** The tests the NonDex workflow leaves out. */
	private static final Path EXCLUDED = Path.of(".github", "nondex", "excluded-tests.txt");

	/** The one test left out, and why is written in the file itself. */
	private static final String EXCLUDED_TEST = "de/tum/cit/ase/ares/api/architecture/java/wala/CustomCallgraphBuilderTest.java#fingerprintsTheReachableJarExactly";

	/**
	 * The test-class selector of maven.yml's enforcement step, between single
	 * quotes.
	 */
	private static final Pattern TEST_SELECTOR = Pattern.compile("-Dtest='([^']*)'");

	/** Reads YAML, and JSON as a subset of it. */
	private static final YAMLMapper YAML = new YAMLMapper();

	/**
	 * Each enforcement row selects the tests of maven.yml's job for the same mode.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	@DisplayName("The enforcement rows select what maven.yml's enforcement jobs select")
	void enforcementRowsMatchMavenYml() throws IOException {
		JsonNode job = jobs().get("enforcement-integration-tests");
		Matcher selector = TEST_SELECTOR.matcher(step(job, "Test mode combination"));
		assertTrue(selector.find(), "maven.yml's enforcement step no longer has a -Dtest='...' selector.");
		Map<String, List<String>> expected = new LinkedHashMap<>();
		for (JsonNode mode : job.at("/strategy/matrix/include")) {
			String test = selector.group(1)
					.replace("${{ matrix.method-suffixes }}", mode.get("method-suffixes").asText())
					.replace("${{ matrix.architecture-method-suffixes }}",
							mode.get("architecture-method-suffixes").asText());
			expected.put(mode.get("slug").asText(),
					List.of("-Dtest=" + test, "-Dsurefire-reuse-forks=" + mode.get("reuse-forks").asText()));
		}

		assertEquals(expected, argumentsOf("enforcement"));
	}

	/**
	 * Each core row selects one part of maven.yml's core integration job, in the
	 * same order.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	@DisplayName("The core rows select the parts of maven.yml's core integration job")
	void coreRowsMatchMavenYml() throws IOException {
		JsonNode job = jobs().get("core-integration-tests");
		assertTrue(step(job, "Core integration tests").contains(
				"-Pintegration-core-tests,coverage,use-compiled-classes -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true"),
				"maven.yml's core integration command changed; change the core rows with it.");
		List<List<String>> expected = new ArrayList<>();
		for (JsonNode part : job.at("/strategy/matrix/include")) {
			expected.add(List.of("-Pintegration-core-tests", "-Dgroups=" + part.get("groups").asText(),
					"-DfailIfNoTests=true"));
		}

		assertEquals(expected, List.copyOf(argumentsOf("core-integration").values()));
		for (JsonNode row : rows()) {
			assertEquals("core-integration".equals(row.get("group").asText()), row.get("gradle").asBoolean(),
					"Only the core rows run Gradle builds and restore the wrapper: " + row.get("slug").asText());
		}
	}

	/**
	 * The unit rows use maven.yml's unit profiles, and only the architecture row
	 * leaves a test out.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	@DisplayName("The unit rows use maven.yml's unit profiles")
	void unitRowsMatchMavenYml() throws IOException {
		JsonNode job = jobs().get("unit-tests");
		assertTrue(step(job, "Unit tests").contains("-Punit-core-tests,coverage"),
				"maven.yml's unit test profile changed.");
		assertTrue(step(job, "Architecture unit tests").contains("-Punit-architecture-tests,coverage"),
				"maven.yml's architecture unit test profile changed.");

		assertEquals(Map.of("unit-core", List.of("-Punit-core-tests")), argumentsOf("unit-core"));
		assertEquals(
				Map.of("unit-architecture",
						List.of("-Punit-architecture-tests",
								"-Dsurefire.excludesFile=" + EXCLUDED.toString().replace('\\', '/'))),
				argumentsOf("unit-architecture"));
	}

	/**
	 * The file of left-out tests names exactly the one test, and that test still
	 * exists.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	@DisplayName("Exactly one test is left out, and it exists")
	void leavesOutExactlyOneExistingTest() throws IOException {
		List<String> patterns = Files.readAllLines(EXCLUDED).stream().map(String::strip)
				.filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
		assertEquals(List.of(EXCLUDED_TEST), patterns);

		String[] parts = EXCLUDED_TEST.split("#");
		assertTrue(Files.readString(Path.of("src", "test", "java", parts[0])).contains("void " + parts[1] + "("),
				"The left-out test no longer exists; remove it from " + EXCLUDED + ".");
	}

	/**
	 * Every group in the rows has a tick box in the workflow and the other way
	 * round, and no two rows share a slug, which names their report.
	 *
	 * @throws IOException if a file cannot be read
	 */
	@Test
	@DisplayName("The groups match the workflow's tick boxes, and the slugs are unique")
	void groupsMatchTheWorkflowInputs() throws IOException {
		Set<String> groups = new TreeSet<>();
		Set<String> slugs = new TreeSet<>();
		for (JsonNode row : rows()) {
			groups.add(row.get("group").asText());
			assertTrue(slugs.add(row.get("slug").asText()), "Two rows share the slug " + row.get("slug").asText());
		}
		Set<String> boxes = new TreeSet<>();
		JsonNode workflow = YAML.readTree(Files.readString(NONDEX));
		JsonNode triggers = workflow.has("on") ? workflow.get("on") : workflow.get("true");
		triggers.at("/workflow_dispatch/inputs").properties().forEach(input -> {
			if ("boolean".equals(input.getValue().get("type").asText())) {
				boxes.add(input.getKey());
			}
		});

		assertEquals(groups, boxes);
	}

	/**
	 * Reads the jobs of maven.yml.
	 *
	 * @return the jobs node
	 * @throws IOException if the file cannot be read
	 */
	private static JsonNode jobs() throws IOException {
		return YAML.readTree(Files.readString(MAVEN)).get("jobs");
	}

	/**
	 * Reads the rows of the NonDex workflow.
	 *
	 * @return the array of rows
	 * @throws IOException if the file cannot be read
	 */
	private static JsonNode rows() throws IOException {
		return YAML.readTree(Files.readString(ROWS));
	}

	/**
	 * Collects the Maven arguments of every row of one group, by slug, in file
	 * order.
	 *
	 * @param group the group
	 * @return the arguments per slug
	 * @throws IOException if the file cannot be read
	 */
	private static Map<String, List<String>> argumentsOf(String group) throws IOException {
		Map<String, List<String>> result = new LinkedHashMap<>();
		for (JsonNode row : rows()) {
			if (group.equals(row.get("group").asText())) {
				List<String> arguments = new ArrayList<>();
				row.get("args").forEach(a -> arguments.add(a.asText()));
				result.put(row.get("slug").asText(), arguments);
			}
		}
		return result;
	}

	/**
	 * Returns the command of one named step of a job.
	 *
	 * @param job  the job
	 * @param name the step's name
	 * @return its run text
	 * @throws IllegalStateException if the job has no such step
	 */
	private static String step(JsonNode job, String name) {
		for (JsonNode step : job.get("steps")) {
			if (name.equals(step.path("name").asText())) {
				return step.get("run").asText();
			}
		}
		throw new IllegalStateException("maven.yml has no step named " + name);
	}
}
