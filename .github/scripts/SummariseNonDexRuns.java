import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Checks one NonDex invocation from its reports and writes a Markdown summary of it.
 *
 * <p>NonDex 2.2.5 runs the tests once unshuffled ("clean"), then once per seed, and drops a
 * clean-run failure from its own result. So this program reads every run's Surefire reports
 * itself and fails on any failing test, a missing, extra or repeated run, a run that executed
 * nothing, or runs whose tests or outcomes differ. A single-file Java program.
 */
public class SummariseNonDexRuns {

    /** File in which NonDex lists the run ids of its latest invocation. */
    private static final String MANIFEST = "LATEST";

    /** Prefix NonDex gives the id of the unshuffled run. */
    private static final String CLEAN_PREFIX = "clean_";

    /** Outcome of a test that passed. */
    private static final String PASSED = "passed";

    /** Outcome of a test that was skipped. */
    private static final String SKIPPED = "skipped";

    /** Outcome of a test whose assertion failed. */
    private static final String FAILURE = "failure";

    /** Outcome of a test that ended with an unexpected exception. */
    private static final String ERROR = "error";

    /**
     * One test as a run reports it.
     *
     * @param identity class and method, as {@code Class#method}
     * @param outcome  one of {@link #PASSED}, {@link #SKIPPED}, {@link #FAILURE}, {@link #ERROR}
     */
    record TestResult(String identity, String outcome) {
    }

    /**
     * One run of the invocation.
     *
     * @param id      the run id NonDex gave it
     * @param clean   whether it is the unshuffled run
     * @param seed    the seed it ran with, or an empty string if the reports do not say
     * @param results its tests in report order
     */
    record Run(String id, boolean clean, String seed, List<TestResult> results) {

        /**
         * Counts the tests of this run with one outcome.
         *
         * @param outcome the outcome
         * @return how many
         */
        long count(String outcome) {
            return results.stream().filter(r -> r.outcome().equals(outcome)).count();
        }

        /**
         * Counts the tests of this run that failed or ended with an error.
         *
         * @return how many
         */
        long broken() {
            return count(FAILURE) + count(ERROR);
        }
    }

    /**
     * Prints the summary and exits with 1 when the invocation does not hold up.
     *
     * @param args the NonDex folder, the number of seeds asked for, and a title
     * @throws Exception if a report cannot be parsed
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: SummariseNonDexRuns <.nondex dir> <seeds> <title>");
            System.exit(2);
        }
        List<String> problems = new ArrayList<>();
        List<Run> runs = readRuns(Path.of(args[0]), Integer.parseInt(args[1]), problems);
        problems.addAll(check(runs));
        System.out.print(summary(args[2], runs, problems));
        System.exit(problems.isEmpty() ? 0 : 1);
    }

    /**
     * Reads the runs the manifest names, and notes every gap in the bookkeeping.
     *
     * @param folder   the NonDex folder
     * @param seeds    the number of seeded runs asked for
     * @param problems where gaps are noted
     * @return the runs that could be read, each once
     * @throws Exception if a report cannot be parsed
     */
    static List<Run> readRuns(Path folder, int seeds, List<String> problems) throws Exception {
        Path manifest = folder.resolve(MANIFEST);
        if (!Files.isRegularFile(manifest)) {
            problems.add("NonDex wrote no " + MANIFEST + " file in " + folder + ", so no run can be attributed.");
            return List.of();
        }
        List<String> lines = Files.readAllLines(manifest).stream().map(String::strip).filter(s -> !s.isEmpty()).toList();
        Set<String> ids = new LinkedHashSet<>(lines);
        if (ids.size() != lines.size()) {
            problems.add(MANIFEST + " names a run more than once.");
        }
        long clean = ids.stream().filter(id -> id.startsWith(CLEAN_PREFIX)).count();
        if (clean != 1 || ids.size() - clean != seeds) {
            problems.add("Expected 1 clean run and " + seeds + " seeded runs, but " + MANIFEST + " names " + clean
                    + " clean and " + (ids.size() - clean) + " seeded.");
        }
        try (Stream<Path> entries = Files.list(folder)) {
            entries.filter(Files::isDirectory).map(p -> p.getFileName().toString()).filter(name -> !ids.contains(name))
                    .sorted().forEach(name -> problems.add("Run folder " + name + " belongs to no run of this invocation."));
        }
        List<Run> runs = new ArrayList<>();
        for (String id : ids) {
            List<Path> reports = reports(folder.resolve(id));
            if (reports.isEmpty()) {
                problems.add("Run " + id + " left no TEST-*.xml report.");
                continue;
            }
            runs.add(readRun(id, reports));
        }
        return runs;
    }

    /**
     * Lists the Surefire reports of one run.
     *
     * @param runFolder the run's folder
     * @return the reports, sorted, or an empty list when the folder is missing
     * @throws IOException if the folder cannot be listed
     */
    private static List<Path> reports(Path runFolder) throws IOException {
        if (!Files.isDirectory(runFolder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(runFolder)) {
            return files.filter(p -> {
                String name = p.getFileName().toString();
                return name.startsWith("TEST-") && name.endsWith(".xml");
            }).sorted().toList();
        }
    }

    /**
     * Reads the tests of one run from its reports.
     *
     * @param id      the run id
     * @param reports its Surefire reports
     * @return the run
     * @throws Exception if a report cannot be parsed
     */
    static Run readRun(String id, List<Path> reports) throws Exception {
        List<TestResult> results = new ArrayList<>();
        String seed = "";
        for (Path report : reports) {
            Document document = parse(report);
            NodeList properties = document.getElementsByTagName("property");
            for (int i = 0; i < properties.getLength(); i++) {
                Element property = (Element) properties.item(i);
                if ("nondexSeed".equals(property.getAttribute("name"))) {
                    seed = property.getAttribute("value");
                }
            }
            NodeList cases = document.getElementsByTagName("testcase");
            for (int i = 0; i < cases.getLength(); i++) {
                Element testCase = (Element) cases.item(i);
                results.add(new TestResult(testCase.getAttribute("classname") + "#" + testCase.getAttribute("name"),
                        outcome(testCase)));
            }
        }
        boolean clean = id.startsWith(CLEAN_PREFIX);
        return new Run(id, clean, clean ? "" : seed, results);
    }

    /**
     * Reads the outcome of one test case element.
     *
     * @param testCase the element
     * @return the outcome
     */
    private static String outcome(Element testCase) {
        if (testCase.getElementsByTagName("failure").getLength() > 0) {
            return FAILURE;
        }
        if (testCase.getElementsByTagName("error").getLength() > 0) {
            return ERROR;
        }
        return testCase.getElementsByTagName("skipped").getLength() > 0 ? SKIPPED : PASSED;
    }

    /**
     * Parses a report with external entities and doctypes switched off.
     *
     * @param file the report
     * @return the document
     * @throws Exception if the report is not well-formed or cannot be read
     */
    private static Document parse(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    /**
     * Finds failing tests, empty runs, and runs whose tests or outcomes differ from the clean run.
     *
     * @param runs the runs that could be read
     * @return one message per problem
     */
    static List<String> check(List<Run> runs) {
        List<String> problems = new ArrayList<>();
        Run reference = runs.stream().filter(Run::clean).findFirst().orElse(null);
        for (Run run : runs) {
            if (run.broken() > 0) {
                problems.add("Run " + run.id() + " has " + run.broken() + " failing tests.");
            }
            if (run.results().size() == run.count(SKIPPED)) {
                problems.add("Run " + run.id() + " executed no test.");
            }
            if (reference != null && run != reference && !multiset(run).equals(multiset(reference))) {
                problems.add("Run " + run.id() + " did not run the same tests with the same outcomes as the clean run.");
            }
        }
        return problems;
    }

    /**
     * Counts each pair of test and outcome in a run.
     *
     * @param run the run
     * @return how often each pair occurs, keyed by identity and outcome
     */
    static Map<String, Integer> multiset(Run run) {
        Map<String, Integer> counts = new TreeMap<>();
        run.results().forEach(r -> counts.merge(r.identity() + " (" + r.outcome() + ")", 1, Integer::sum));
        return counts;
    }

    /**
     * Lists the entries whose count differs between two runs.
     *
     * @param run       a run
     * @param reference the clean run
     * @return each differing test and outcome with both counts
     */
    static List<String> differences(Run run, Run reference) {
        Map<String, Integer> mine = multiset(run);
        Map<String, Integer> theirs = multiset(reference);
        Set<String> keys = new TreeSet<>(mine.keySet());
        keys.addAll(theirs.keySet());
        return keys.stream().filter(k -> !mine.getOrDefault(k, 0).equals(theirs.getOrDefault(k, 0)))
                .map(k -> k + ": " + theirs.getOrDefault(k, 0) + " in the clean run, " + mine.getOrDefault(k, 0) + " here")
                .toList();
    }

    /**
     * Builds the Markdown summary.
     *
     * @param title    the heading
     * @param runs     the runs that could be read
     * @param problems what does not hold up
     * @return the Markdown text
     */
    static String summary(String title, List<Run> runs, List<String> problems) {
        StringBuilder out = new StringBuilder("## ").append(title).append("\n\n");
        out.append(problems.isEmpty() ? "No problem found.\n\n" : "Problems:\n\n");
        problems.forEach(p -> out.append("- ").append(p).append('\n'));
        if (!problems.isEmpty()) {
            out.append('\n');
        }
        out.append("| Run | Kind | Seed | Tests | Executed | Skipped | Failures | Errors |\n")
                .append("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (Run run : runs) {
            out.append("| `").append(run.id()).append("` | ").append(run.clean() ? "clean" : "seeded").append(" | ")
                    .append(run.seed()).append(" | ").append(run.results().size()).append(" | ")
                    .append(run.results().size() - run.count(SKIPPED)).append(" | ").append(run.count(SKIPPED))
                    .append(" | ").append(run.count(FAILURE)).append(" | ").append(run.count(ERROR)).append(" |\n");
        }
        Set<String> shuffledFailures = new TreeSet<>();
        runs.stream().filter(r -> !r.clean()).forEach(r -> r.results().stream()
                .filter(t -> FAILURE.equals(t.outcome()) || ERROR.equals(t.outcome())).forEach(t -> shuffledFailures.add(t.identity())));
        list(out, "Failing in any shuffled run", List.copyOf(shuffledFailures));
        Run reference = runs.stream().filter(Run::clean).findFirst().orElse(null);
        if (reference != null) {
            list(out, "Failing in the clean run", reference.results().stream()
                    .filter(t -> FAILURE.equals(t.outcome()) || ERROR.equals(t.outcome())).map(TestResult::identity).toList());
            list(out, "Skipped in the clean run", reference.results().stream()
                    .filter(t -> SKIPPED.equals(t.outcome())).map(TestResult::identity).toList());
            runs.stream().filter(r -> r != reference)
                    .forEach(r -> list(out, "Differences from the clean run in " + r.id(), differences(r, reference)));
        }
        return out.toString();
    }

    /**
     * Appends every entry under a heading, if there are any.
     *
     * @param out     the summary so far
     * @param heading the heading
     * @param entries the entries
     */
    private static void list(StringBuilder out, String heading, List<String> entries) {
        if (entries.isEmpty()) {
            return;
        }
        out.append("\n### ").append(heading).append(" (").append(entries.size()).append(")\n\n");
        entries.forEach(e -> out.append("- `").append(e).append("`\n"));
    }
}
