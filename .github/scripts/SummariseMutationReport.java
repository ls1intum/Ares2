import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Turns the two PIT reports of the {@code mutation} profile into one Markdown table per folder
 * below {@code de.tum.cit.ase.ares.api}, for the summary of a manually started mutation workflow.
 *
 * <p>The profile runs PIT twice; a class the second run (without the agent) measures is counted
 * from that run only, every other class from the first. Works for PIT and Descartes alike.
 * A single-file Java program, run with the source-code launcher.
 */
public class SummariseMutationReport {

    /** Package whose sub-folders make up the rows. */
    private static final String API = "de.tum.cit.ase.ares.api.";

    /** Row name for classes that sit directly in {@link #API}. */
    private static final String API_ROOT = "(classes directly in api)";

    /** Namespace of every element in pom.xml. */
    private static final String POM_NS = "http://maven.apache.org/POM/4.0.0";

    /** Id of the second PIT run in pom.xml, whose class list decides which report owns a class. */
    private static final String WITHOUT_AGENT_EXECUTION = "mutation-report-without-agent";

    /** Statuses in the order their columns appear; any other status gets a column after these. */
    private static final List<String> STATUS_ORDER = List.of("KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT",
            "MEMORY_ERROR", "RUN_ERROR", "NON_VIABLE");

    /**
     * One mutant as the report states it.
     *
     * @param mutatedClass the class PIT changed, with {@code $} for nested classes
     * @param status       PIT's status, for example KILLED
     * @param detected     whether PIT counts the mutant as found by a test
     */
    record Mutant(String mutatedClass, String status, boolean detected) {
    }

    /**
     * Counts for one row of the table.
     *
     * @param statuses mutants per status
     * @param total    all mutants of the row
     * @param detected mutants PIT counts as found
     */
    record Row(Map<String, Integer> statuses, int total, int detected) {
    }

    /**
     * Prints the table, or names what is missing and exits with 1.
     *
     * @param args the agent report folder, the without-agent report folder, pom.xml, the target
     *             class pattern the run was started with, and a title
     * @throws Exception if a report or the pom cannot be parsed
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("Usage: SummariseMutationReport <agent report dir> <without-agent report dir> <pom.xml> <target classes> <title>");
            System.exit(2);
        }
        Path agentReport = Path.of(args[0], "mutations.xml");
        Path withoutAgentReport = Path.of(args[1], "mutations.xml");
        List<String> missing = new ArrayList<>();
        for (Path report : List.of(agentReport, withoutAgentReport)) {
            if (!Files.isRegularFile(report)) {
                missing.add(report.toString());
            }
        }
        if (!missing.isEmpty()) {
            System.out.println("## " + args[4]);
            System.out.println();
            System.out.println("No summary: these reports are missing: " + String.join(", ", missing));
            System.exit(1);
        }
        List<Pattern> ownedByWithoutAgent = withoutAgentPatterns(Path.of(args[2]));
        Pattern target = glob(args[3]);
        List<Mutant> mutants = owned(read(agentReport), read(withoutAgentReport), ownedByWithoutAgent);
        System.out.print(table(args[4], args[3], mutants.stream().filter(m -> target.matcher(m.mutatedClass()).matches()).toList()));
    }

    /**
     * Keeps each mutant from the report that owns its class, so no mutant counts twice.
     *
     * @param agent        mutants of the first run
     * @param withoutAgent mutants of the second run
     * @param owned        the class patterns of the second run
     * @return the mutants that count
     * @throws IllegalStateException if the second run reports a class outside its own list
     */
    static List<Mutant> owned(List<Mutant> agent, List<Mutant> withoutAgent, List<Pattern> owned) {
        List<Mutant> result = new ArrayList<>();
        for (Mutant mutant : withoutAgent) {
            if (!matchesAny(owned, mutant.mutatedClass())) {
                throw new IllegalStateException("The run without the agent reported " + mutant.mutatedClass()
                        + ", which is not in its class list in pom.xml.");
            }
            result.add(mutant);
        }
        agent.stream().filter(m -> !matchesAny(owned, m.mutatedClass())).forEach(result::add);
        return result;
    }

    /**
     * Tells whether a class name matches one of the patterns.
     *
     * @param patterns the patterns
     * @param name     the class name
     * @return true on the first match
     */
    static boolean matchesAny(List<Pattern> patterns, String name) {
        return patterns.stream().anyMatch(p -> p.matcher(name).matches());
    }

    /**
     * Converts a class pattern the way PIT 1.30.2 does ({@code org.pitest.util.Glob}): {@code *}
     * matches anything including dots, {@code ?} one character, {@code **.} zero or more package
     * names, and a leading {@code ~} makes the rest a regular expression. Keep it in step with PIT.
     *
     * @param pattern the pattern as passed to PIT
     * @return the compiled expression
     */
    static Pattern glob(String pattern) {
        String regex = pattern.startsWith("~") ? pattern.substring(1) : globToRegex(pattern);
        return Pattern.compile(regex.replace("+", "\\+"));
    }

    /**
     * Translates a PIT pattern without the {@code ~} prefix into a regular expression.
     *
     * @param pattern the pattern
     * @return the expression, anchored at both ends
     */
    private static String globToRegex(String pattern) {
        String marked = pattern.replace("**.", "#%#%#");
        StringBuilder out = new StringBuilder("^");
        for (char c : marked.toCharArray()) {
            out.append(switch (c) {
            case '$' -> "\\$";
            case '*' -> ".*";
            case '?' -> ".";
            case '.' -> "\\.";
            case '\\' -> "\\\\";
            case '(' -> "\\(";
            case ')' -> "\\)";
            case '[' -> "\\[";
            case ']' -> "\\]";
            default -> String.valueOf(c);
            });
        }
        return out.append('$').toString().replace("#%#%#", "(?:.*\\.)*");
    }

    /**
     * Reads the class list of the second PIT run from pom.xml.
     *
     * @param pom the pom
     * @return one pattern per listed class pattern
     * @throws IllegalStateException if the pom has no such run
     * @throws Exception             if the pom cannot be parsed
     */
    static List<Pattern> withoutAgentPatterns(Path pom) throws Exception {
        NodeList executions = parse(pom).getElementsByTagNameNS(POM_NS, "execution");
        for (int i = 0; i < executions.getLength(); i++) {
            Element execution = (Element) executions.item(i);
            if (WITHOUT_AGENT_EXECUTION.equals(childText(execution, "id"))) {
                Element targets = (Element) execution.getElementsByTagNameNS(POM_NS, "targetClasses").item(0);
                NodeList params = targets.getElementsByTagNameNS(POM_NS, "param");
                List<Pattern> patterns = new ArrayList<>();
                for (int j = 0; j < params.getLength(); j++) {
                    patterns.add(glob(params.item(j).getTextContent().trim()));
                }
                return patterns;
            }
        }
        throw new IllegalStateException("pom.xml has no execution " + WITHOUT_AGENT_EXECUTION + ".");
    }

    /**
     * Returns the text of the first direct child element with that name.
     *
     * @param parent the element
     * @param name   the child's local name
     * @return its trimmed text, or null if there is none
     */
    private static String childText(Element parent, String name) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && name.equals(element.getLocalName())) {
                return element.getTextContent().trim();
            }
        }
        return null;
    }

    /**
     * Reads every mutant of a mutations.xml.
     *
     * @param report the file
     * @return the mutants in file order
     * @throws IllegalStateException if a mutant lacks its class, status or detected flag
     * @throws Exception             if the file cannot be parsed
     */
    static List<Mutant> read(Path report) throws Exception {
        NodeList nodes = parse(report).getElementsByTagName("mutation");
        List<Mutant> mutants = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element mutation = (Element) nodes.item(i);
            String detected = mutation.getAttribute("detected");
            String status = mutation.getAttribute("status");
            String mutatedClass = childText(mutation, "mutatedClass");
            if (!("true".equals(detected) || "false".equals(detected)) || status.isEmpty() || mutatedClass == null) {
                throw new IllegalStateException("Mutant " + (i + 1) + " in " + report
                        + " lacks its class, its status or a true/false detected flag.");
            }
            mutants.add(new Mutant(mutatedClass, status, Boolean.parseBoolean(detected)));
        }
        return mutants;
    }

    /**
     * Parses an XML file with external entities and doctypes switched off.
     *
     * @param file the file
     * @return the document
     * @throws ParserConfigurationException if the parser refuses the settings
     * @throws SAXException                 if the file is not well-formed
     * @throws IOException                  if the file cannot be read
     */
    private static Document parse(Path file) throws ParserConfigurationException, SAXException, IOException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(file.toFile());
    }

    /**
     * Names the row a class belongs to: the first package below {@link #API}.
     *
     * @param mutatedClass the class name
     * @return the folder, or {@link #API_ROOT}
     * @throws IllegalStateException if the class lies outside {@link #API}
     */
    static String folderOf(String mutatedClass) {
        if (!mutatedClass.startsWith(API)) {
            throw new IllegalStateException(mutatedClass + " lies outside " + API);
        }
        String rest = mutatedClass.substring(API.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? API_ROOT : rest.substring(0, dot);
    }

    /**
     * Builds the Markdown summary.
     *
     * @param title   the heading
     * @param target  the target class pattern, shown so a narrowed run reads as one
     * @param mutants the mutants that count
     * @return the Markdown text
     */
    static String table(String title, String target, List<Mutant> mutants) {
        Map<String, Row> rows = new TreeMap<>();
        TreeSet<String> seen = new TreeSet<>();
        for (Mutant mutant : mutants) {
            seen.add(mutant.status());
            rows.merge(folderOf(mutant.mutatedClass()), single(mutant), SummariseMutationReport::add);
        }
        List<String> columns = new ArrayList<>(STATUS_ORDER.stream().filter(seen::contains).toList());
        seen.stream().filter(s -> !STATUS_ORDER.contains(s)).forEach(columns::add);
        StringBuilder out = new StringBuilder("## ").append(title).append("\n\n");
        out.append("Target classes: `").append(target).append("`. The run without the agent always measures its own fixed class list from pom.xml, filtered by this pattern.\n\n");
        out.append("Detected % = detected / all mutants. Strength = detected / (all mutants - NO_COVERAGE). Detected follows PIT's own flag, so TIMED_OUT, MEMORY_ERROR, RUN_ERROR and NON_VIABLE count as detected; their columns show how many.\n\n");
        if (mutants.isEmpty()) {
            return out.append("No mutants matched.\n").toString();
        }
        out.append("| Folder | Mutants | Detected | Detected % | Strength |");
        columns.forEach(c -> out.append(' ').append(c).append(" |"));
        out.append("\n| --- | ---: | ---: | ---: | ---: |");
        columns.forEach(c -> out.append(" ---: |"));
        out.append('\n');
        Row total = new Row(Map.of(), 0, 0);
        for (Map.Entry<String, Row> entry : rows.entrySet()) {
            out.append(line(entry.getKey(), entry.getValue(), columns));
            total = add(total, entry.getValue());
        }
        return out.append(line("**total**", total, columns)).toString();
    }

    /**
     * Makes a row holding one mutant.
     *
     * @param mutant the mutant
     * @return its row
     */
    private static Row single(Mutant mutant) {
        return new Row(Map.of(mutant.status(), 1), 1, mutant.detected() ? 1 : 0);
    }

    /**
     * Adds two rows.
     *
     * @param left  one row
     * @param right the other
     * @return their sum
     */
    private static Row add(Row left, Row right) {
        Map<String, Integer> statuses = new TreeMap<>(left.statuses());
        right.statuses().forEach((k, v) -> statuses.merge(k, v, Integer::sum));
        return new Row(statuses, left.total() + right.total(), left.detected() + right.detected());
    }

    /**
     * Formats one table line.
     *
     * @param name    the folder
     * @param row     its counts
     * @param columns the status columns
     * @return the Markdown line
     */
    private static String line(String name, Row row, List<String> columns) {
        int covered = row.total() - row.statuses().getOrDefault("NO_COVERAGE", 0);
        StringBuilder out = new StringBuilder("| ").append(name).append(" | ").append(row.total()).append(" | ")
                .append(row.detected()).append(" | ").append(percent(row.detected(), row.total())).append(" | ")
                .append(percent(row.detected(), covered)).append(" |");
        columns.forEach(c -> out.append(' ').append(row.statuses().getOrDefault(c, 0)).append(" |"));
        return out.append('\n').toString();
    }

    /**
     * Formats a share with one decimal, or n/a when there is nothing to divide by.
     *
     * @param part  the part
     * @param whole the whole
     * @return for example {@code 93.4 %}
     */
    static String percent(int part, int whole) {
        return whole == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f %%", 100.0 * part / whole);
    }
}
