package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * Asserts that both core integration jobs in maven.yml split the profile into
 * parts that run every test exactly once, and that the Windows WALA +
 * instrumentation rows add up to the ArchUnit + AspectJ row.
 * <p>
 * TestProfileCoverageTest reads neither tag expressions nor matrix selectors.
 * This test requires the shard tags' decision tree, the same in both jobs, and
 * no other selection in the test command. A tag set through a constant or a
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
	 * does, which can only make this test fail, never hide a test.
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
			"mvn test -Pintegration-core-tests,coverage,use-compiled-classes" + SELECTION, WINDOWS_JOB,
			"mvn test '-Pintegration-core-tests,use-compiled-classes'" + SELECTION);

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
			        run: mvn test -Pintegration-core-tests,coverage,use-compiled-classes -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true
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
			        run: mvn test '-Pintegration-core-tests,use-compiled-classes' -f pom.xml '-Dgroups=${{ matrix.groups }}' -DfailIfNoTests=true
			""";

	/** The Windows job whose WALA + instrumentation rows divide one selection. */
	private static final String ENFORCEMENT_JOB = "windows-enforcement-integration-tests";

	/** The text in the method suffixes of the ArchUnit + AspectJ row. */
	private static final String REFERENCE_MODE = "ArchunitAspectJ";

	/** The text in the method suffixes of every WALA + instrumentation row. */
	private static final String SPLIT_MODE = "WalaInstrumentation";

	/** The suffix fields every WALA + instrumentation row must share. */
	private static final List<String> SUFFIX_FIELDS = List.of("method-suffixes", "architecture-method-suffixes");

	/** The marker that turns a selector entry into an exclusion. */
	private static final String EXCLUSION = "!";

	/**
	 * The only class pattern syntax this test reasons about: names, dots, $ and *.
	 * Surefire also knows ? and regular expressions, which would be misread; ** is
	 * read like *, which can only report an overlap that is not there.
	 */
	private static final Pattern SUPPORTED_PATTERN = Pattern.compile("[\\w.$*]+");

	/**
	 * The smallest Windows enforcement matrix of the intended shape: the row
	 * selecting f.*Test is split by f.FileSystem*Test, as in maven.yml.
	 */
	private static final String VALID_ENFORCEMENT_WORKFLOW = """
			jobs:
			  windows-enforcement-integration-tests:
			    strategy:
			      matrix:
			        include:
			          - method-suffixes: '*MavenArchunitAspectJ'
			            architecture-method-suffixes: '*MavenArchunitAspectJ_test'
			            selector: 'a.*Test#{0},f.*Test#{0},r.*Test#{1}'
			          - method-suffixes: '*MavenWalaInstrumentation'
			            architecture-method-suffixes: '*MavenWalaInstrumentation_test'
			            selector: 'a.*Test#{0},r.*Test#{1}'
			          - method-suffixes: '*MavenWalaInstrumentation'
			            architecture-method-suffixes: '*MavenWalaInstrumentation_test'
			            selector: 'f.FileSystem*Test#{0}'
			          - method-suffixes: '*MavenWalaInstrumentation'
			            architecture-method-suffixes: '*MavenWalaInstrumentation_test'
			            selector: 'f.*Test#{0},!f.FileSystem*Test'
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
	 * The real check for the Windows enforcement job: its WALA + instrumentation
	 * rows together select exactly what its ArchUnit + AspectJ row selects.
	 */
	@Test
	@DisplayName("The Windows WALA + instrumentation rows add up to the ArchUnit + AspectJ row")
	void theWindowsWalaRowsAddUpToTheReferenceRow() {
		assertEquals(List.of(), walaDefectsOf(parse(read(WORKFLOW))));
	}

	/**
	 * The enforcement fixture of the intended shape has no defect, so the
	 * rejections below are caused by their change alone.
	 */
	@Test
	@DisplayName("The intended split of the WALA + instrumentation rows is accepted")
	void acceptsTheIntendedWalaSplit() {
		assertEquals(List.of(), walaDefectsOf(parse(VALID_ENFORCEMENT_WORKFLOW)));
	}

	/**
	 * A row narrowed below the pattern another row excludes would drop the classes
	 * in between, and Surefire would not notice.
	 */
	@Test
	@DisplayName("An exclusion that no other row selects is rejected")
	void rejectsAnExclusionWithoutItsCounterpart() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 2).put("selector", "f.FileSystemRead*Test#{0}");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/** A pattern selected by two rows would run its classes twice. */
	@Test
	@DisplayName("Rows that do not add up to the ArchUnit + AspectJ row are rejected")
	void rejectsRowsThatDoNotAddUp() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 1).put("selector", "a.*Test#{0},r.*Test#{1},f.*Test#{0}");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/** A row with other suffixes would run other methods of the same classes. */
	@Test
	@DisplayName("WALA + instrumentation rows with different suffixes are rejected")
	void rejectsDifferentSuffixes() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 3).put("architecture-method-suffixes", "*MavenWalaInstrumentationOther_test");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * An excluded pattern taken up with another placeholder would run other methods
	 * than the row that excludes it would have.
	 */
	@Test
	@DisplayName("A counterpart with another placeholder is rejected")
	void rejectsACounterpartWithAnotherPlaceholder() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 2).put("selector", "f.FileSystem*Test#{1}");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * Renamed or merged rows must fail this check rather than leave it with nothing
	 * to compare.
	 */
	@Test
	@DisplayName("A matrix without the rows to compare is rejected")
	void rejectsAMatrixWithoutTheRowsToCompare() {
		JsonNode withoutReference = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(withoutReference, ENFORCEMENT_JOB).remove(0);
		JsonNode withOneSplitRow = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(withOneSplitRow, ENFORCEMENT_JOB).remove(3);
		include(withOneSplitRow, ENFORCEMENT_JOB).remove(2);

		assertFalse(walaDefectsOf(withoutReference).isEmpty());
		assertFalse(walaDefectsOf(withOneSplitRow).isEmpty());
	}

	/**
	 * Without an exclusion the split rows are no longer the shape this test pairs,
	 * so it fails rather than check less.
	 */
	@Test
	@DisplayName("WALA + instrumentation rows without an exclusion are rejected")
	void rejectsRowsWithoutAnExclusion() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(workflow, ENFORCEMENT_JOB).remove(3);
		enforcementRow(workflow, 2).put("selector", "f.*Test#{0}");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * Two rows covering the same classes would run them twice, even when an
	 * exclusion in a third row pairs each of them up.
	 */
	@Test
	@DisplayName("An exclusion that two other rows cover is rejected")
	void rejectsAnExclusionCoveredTwice() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 1).put("selector", "a.*Test#{0},r.*Test#{1},f.FileSystemReadTest#{0}");
		enforcementRow(workflow, 3).put("selector", "f.*Test#{0},!f.FileSystem*Test,!f.FileSystemReadTest");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * Two patterns in different rows that share classes without either covering the
	 * other would run those classes twice.
	 */
	@Test
	@DisplayName("Rows whose patterns partly overlap are rejected")
	void rejectsPartlyOverlappingRows() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 1).put("selector", "a.*Test#{0},r.*Test#{1},f.*ReadTest#{0}");
		enforcementRow(workflow, 3).put("selector", "f.*Test#{0},!f.FileSystem*Test,!f.*ReadTest");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * An empty selector is no selection to Surefire, so the row would run every
	 * test again.
	 */
	@Test
	@DisplayName("A row that selects nothing is rejected")
	void rejectsARowSelectingNothing() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(workflow, ENFORCEMENT_JOB).add(enforcementRow(workflow, 2).deepCopy().put("selector", ""));

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * A wildcard this test would read literally could let two rows share classes
	 * unnoticed, so it is refused rather than misread.
	 */
	@Test
	@DisplayName("Pattern syntax beyond names, dots, $ and * is rejected")
	void rejectsUnsupportedPatternSyntax() {
		JsonNode workflow = parse(VALID_ENFORCEMENT_WORKFLOW);
		enforcementRow(workflow, 1).put("selector", "a.*Test#{0},r.*Test#{1},f.?ileSystem*Test#{0}");
		enforcementRow(workflow, 3).put("selector", "f.*Test#{0},!f.FileSystem*Test,!f.?ileSystem*Test");

		assertFalse(walaDefectsOf(workflow).isEmpty());
	}

	/**
	 * Pins the overlap test of two class patterns on the cases the rows rely on.
	 */
	@Test
	@DisplayName("Class patterns overlap exactly when some class name matches both")
	void decidesWhetherTwoPatternsOverlap() {
		assertTrue(globsIntersect("f.*Test", "f.FileSystem*Test"));
		assertTrue(globsIntersect("f.*ReadTest", "f.FileSystem*Test"));
		assertTrue(globsIntersect("f.A*", "*B"));
		assertFalse(globsIntersect("a.*Test", "f.*Test"));
		assertFalse(globsIntersect("f.A*", "f.B*"));
		assertFalse(globsIntersect("f.ATest", "f.BTest"));
	}

	/**
	 * A WALA + instrumentation row written with the other suffix form must still be
	 * checked, and a row of no known mode must not be passed over.
	 */
	@Test
	@DisplayName("A further row is checked, or rejected when its mode is unknown")
	void rejectsAFurtherRow() {
		JsonNode otherSuffix = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(otherSuffix, ENFORCEMENT_JOB)
				.add(enforcementRow(otherSuffix, 2).deepCopy().put("method-suffixes", "*_wala_instrumentation"));
		JsonNode unknownMode = parse(VALID_ENFORCEMENT_WORKFLOW);
		include(unknownMode, ENFORCEMENT_JOB)
				.add(enforcementRow(unknownMode, 2).deepCopy().put("method-suffixes", "*MavenWalaAspectJ"));

		assertFalse(walaDefectsOf(otherSuffix).isEmpty());
		assertFalse(walaDefectsOf(unknownMode).isEmpty());
	}

	/**
	 * The tag expression of every part for the given number of shard tags: part i
	 * takes tests tagged i and none of the tags before, the last part takes tests
	 * with none of them. Each test matches exactly one expression.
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

	/**
	 * The departures of the Windows enforcement matrix: one ArchUnit + AspectJ row
	 * and at least two WALA + instrumentation rows with the same suffixes, no other
	 * row, only supported patterns, something selected in each row, at least one
	 * exclusion, each paired with one other row, no unexcluded overlap between
	 * rows, and the rows' entries without those pairs equal to the ArchUnit +
	 * AspectJ entries, as multisets.
	 */
	private static List<String> walaDefectsOf(JsonNode workflow) {
		List<JsonNode> references = rowsOf(workflow, REFERENCE_MODE);
		List<JsonNode> rows = rowsOf(workflow, SPLIT_MODE);
		int total = include(workflow, ENFORCEMENT_JOB).size();
		if (references.size() != 1 || rows.size() < 2 || references.size() + rows.size() != total) {
			return List.of(ENFORCEMENT_JOB + ": expected one " + REFERENCE_MODE + " row, at least two " + SPLIT_MODE
					+ " rows and no other, found " + references.size() + " and " + rows.size() + " of " + total + ".");
		}
		List<String> unsupported = Stream.concat(references.stream(), rows.stream())
				.flatMap(row -> entriesOf(row).stream())
				.filter(entry -> !SUPPORTED_PATTERN
						.matcher(classPatternOf(entry.substring(entry.startsWith(EXCLUSION) ? EXCLUSION.length() : 0)))
						.matches())
				.toList();
		if (!unsupported.isEmpty()) {
			return List.of(ENFORCEMENT_JOB + ": " + unsupported + " use pattern syntax this test cannot check.");
		}
		if (Stream.concat(references.stream(), rows.stream()).anyMatch(row -> positivesOf(row).isEmpty())) {
			return List.of(ENFORCEMENT_JOB + ": a row selects nothing, so Surefire would run its default selection.");
		}
		List<String> defects = new ArrayList<>(suffixDefectsOf(rows));
		defects.addAll(overlapDefectsOf(rows));
		List<String> selected = new ArrayList<>();
		rows.forEach(row -> selected.addAll(positivesOf(row)));
		for (JsonNode row : rows) {
			defects.addAll(exclusionDefectsOf(row, rows, selected));
		}
		if (rows.stream().allMatch(row -> exclusionsOf(row).isEmpty())) {
			defects.add(ENFORCEMENT_JOB + ": no " + SPLIT_MODE + " row excludes a pattern.");
		}
		List<String> expected = entriesOf(references.get(0)).stream().sorted().toList();
		if (!expected.equals(selected.stream().sorted().toList())) {
			defects.add(ENFORCEMENT_JOB + ": the " + SPLIT_MODE + " rows select " + selected + " instead of " + expected
					+ ".");
		}
		return defects;
	}

	/** Departures where the given rows differ in one of their suffix fields. */
	private static List<String> suffixDefectsOf(List<JsonNode> rows) {
		List<String> defects = new ArrayList<>();
		for (String field : SUFFIX_FIELDS) {
			if (rows.stream().map(row -> row.path(field).asText()).distinct().count() != 1) {
				defects.add(ENFORCEMENT_JOB + ": the " + SPLIT_MODE + " rows differ in " + field + ".");
			}
		}
		return defects;
	}

	/**
	 * Departures of one row's exclusions. In the other rows, exactly one entry may
	 * cover an excluded pattern, and it must name that pattern; its own row must
	 * cover it too, with the same placeholder. Removes each such entry from
	 * selected, so what remains there is the selection without the split.
	 */
	private static List<String> exclusionDefectsOf(JsonNode row, List<JsonNode> rows, List<String> selected) {
		List<String> defects = new ArrayList<>();
		for (String excluded : exclusionsOf(row)) {
			List<String> counterparts = rows.stream().filter(other -> other != row)
					.flatMap(other -> positivesOf(other).stream())
					.filter(entry -> globMatches(classPatternOf(entry), excluded)).toList();
			List<String> covering = positivesOf(row).stream()
					.filter(entry -> globMatches(classPatternOf(entry), excluded)).toList();
			if (counterparts.size() != 1 || !excluded.equals(classPatternOf(counterparts.get(0)))
					|| covering.isEmpty()) {
				defects.add(ENFORCEMENT_JOB + ": " + EXCLUSION + excluded + " is covered by " + counterparts
						+ " in other rows and by " + covering
						+ " in its own; expected exactly one naming it, and at least one.");
				continue;
			}
			selected.remove(counterparts.get(0));
			String placeholder = placeholderOf(counterparts.get(0));
			if (covering.stream().anyMatch(entry -> !placeholder.equals(placeholderOf(entry)))) {
				defects.add(ENFORCEMENT_JOB + ": " + counterparts.get(0) + " has another placeholder than " + covering
						+ ".");
			}
		}
		return defects;
	}

	/**
	 * Departures where entries of two rows can select the same class. That is
	 * allowed only when one of the two rows excludes exactly the other entry's
	 * class pattern, so the shared classes run in one row alone.
	 */
	private static List<String> overlapDefectsOf(List<JsonNode> rows) {
		List<String> defects = new ArrayList<>();
		for (int first = 0; first < rows.size(); first++) {
			for (int second = first + 1; second < rows.size(); second++) {
				defects.addAll(overlapDefectsOf(rows.get(first), rows.get(second)));
			}
		}
		return defects;
	}

	/** The departures of overlapDefectsOf(List) between two given rows. */
	private static List<String> overlapDefectsOf(JsonNode first, JsonNode second) {
		List<String> defects = new ArrayList<>();
		for (String one : positivesOf(first)) {
			for (String other : positivesOf(second)) {
				if (globsIntersect(classPatternOf(one), classPatternOf(other))
						&& !exclusionsOf(first).contains(classPatternOf(other))
						&& !exclusionsOf(second).contains(classPatternOf(one))) {
					defects.add(
							ENFORCEMENT_JOB + ": " + one + " and " + other + " can select the same class in two rows.");
				}
			}
		}
		return defects;
	}

	/**
	 * Whether some text matches both class patterns, reading * as any text. Since
	 * Surefire's * does not cross a dot, this may report an overlap that is not
	 * there, never miss one. Works back from the ends of both patterns.
	 */
	private static boolean globsIntersect(String first, String second) {
		boolean[][] matches = new boolean[first.length() + 1][second.length() + 1];
		matches[first.length()][second.length()] = true;
		for (int i = first.length(); i >= 0; i--) {
			for (int j = second.length(); j >= 0; j--) {
				if (i < first.length() && first.charAt(i) == '*') {
					matches[i][j] = matches[i + 1][j] || j < second.length() && matches[i][j + 1];
				} else if (j < second.length() && second.charAt(j) == '*') {
					matches[i][j] = matches[i][j + 1] || i < first.length() && matches[i + 1][j];
				} else if (i < first.length() && j < second.length()) {
					matches[i][j] = first.charAt(i) == second.charAt(j) && matches[i + 1][j + 1];
				}
			}
		}
		return matches[0][0];
	}

	/**
	 * The rows of the Windows enforcement matrix whose method suffixes name a mode,
	 * ignoring case and underscores, so that *_wala_instrumentation counts too.
	 */
	private static List<JsonNode> rowsOf(JsonNode workflow, String mode) {
		List<JsonNode> rows = new ArrayList<>();
		String wanted = mode.toLowerCase(Locale.ROOT);
		include(workflow, ENFORCEMENT_JOB).forEach(row -> {
			if (row.path("method-suffixes").asText().replace("_", "").toLowerCase(Locale.ROOT).contains(wanted)) {
				rows.add(row);
			}
		});
		return rows;
	}

	/** The comma-separated entries of a row's selector, trimmed. */
	private static List<String> entriesOf(JsonNode row) {
		return Stream.of(row.path("selector").asText().split(",")).map(String::trim).filter(entry -> !entry.isEmpty())
				.toList();
	}

	/** The entries of a row's selector that select rather than exclude. */
	private static List<String> positivesOf(JsonNode row) {
		return entriesOf(row).stream().filter(entry -> !entry.startsWith(EXCLUSION)).toList();
	}

	/** The patterns a row's selector excludes, without their marker. */
	private static List<String> exclusionsOf(JsonNode row) {
		return entriesOf(row).stream().filter(entry -> entry.startsWith(EXCLUSION))
				.map(entry -> entry.substring(EXCLUSION.length())).toList();
	}

	/** The class pattern of a selector entry, which is the part before its #. */
	private static String classPatternOf(String entry) {
		int hash = entry.indexOf('#');
		return hash < 0 ? entry : entry.substring(0, hash);
	}

	/**
	 * The method placeholder of a selector entry, or the empty string if it has
	 * none.
	 */
	private static String placeholderOf(String entry) {
		int hash = entry.indexOf('#');
		return hash < 0 ? "" : entry.substring(hash + 1);
	}

	/**
	 * Whether a class pattern, reading * as any text, matches the given text. A
	 * pattern matches an excluded pattern this way when it covers every class the
	 * excluded one names.
	 */
	private static boolean globMatches(String pattern, String text) {
		return Pattern.compile(String.join(".*", Stream.of(pattern.split("\\*", -1)).map(Pattern::quote).toList()))
				.matcher(text).matches();
	}

	/**
	 * Row index of the Windows enforcement matrix in a fixture, for changing it.
	 */
	private static ObjectNode enforcementRow(JsonNode workflow, int index) {
		return (ObjectNode) include(workflow, ENFORCEMENT_JOB).get(index);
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
