package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apiguardian.api.API;
import org.jgrapht.Graph;
import org.jgrapht.alg.cycle.CycleDetector;
import org.jgrapht.graph.DefaultEdge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ClassLoaderTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;

@API(status = API.Status.INTERNAL)
public final class RecursionCheck {

	private static final String JAVA_FILE_EXTENSION = ".java";

	/**
	 * Finds a class name followed by a method or constructor name and an opening
	 * bracket in a qualified signature; the last match names the class.
	 */
	private static final String CLASS_PATTERN = "\\.(\\w+)\\.\\w+\\(";

	private static final Logger LOG = LoggerFactory.getLogger(RecursionCheck.class);

	/**
	 * Not instantiable: it only offers static methods.
	 *
	 * @throws SecurityException always
	 */
	private RecursionCheck() {
		throw new SecurityException(localized("ast.hide.implicit.constructor"));
	}

	/**
	 * Check if the startingNode has no recursive call
	 *
	 * @param pathToSrcRoot Path to the source root
	 * @param level         JavaParser Language Level
	 * @param startingNode  String to start the recursion check from, which may be
	 *                      {@code null}
	 * @return Optional.empty() if no recursive call is detected, otherwise an error
	 *         message with methods in the detected cycle
	 */
	public static Optional<String> hasNoCycle(Path pathToSrcRoot, ParserConfiguration.LanguageLevel level,
			String startingNode, Set<String> excludedMethods) {
		MethodCallGraph graph = createMethodCallGraph(pathToSrcRoot, level, excludedMethods);
		return checkCycle(graph, startingNode).stream()
				.map(vertex -> formatVertexInfoWithinCycle(vertex, graph, pathToSrcRoot)).reduce(String::concat);
	}

	/**
	 * Check if the graph has a cycle
	 *
	 * @param graph        String call graph
	 * @param startingNode String to start the recursion check from, which may be
	 *                     {@code null}
	 * @return Set of methods in the detected cycle
	 */
	private static Set<String> checkCycle(MethodCallGraph graph, String startingNode) {
		if (startingNode != null) {
			Graph<String, DefaultEdge> subgraph = graph.extractSubgraph(startingNode);
			return new CycleDetector<>(subgraph).findCycles();
		} else {
			return new CycleDetector<>(graph.getGraph()).findCycles();
		}
	}

	/**
	 * Create a method call graph from the source root
	 *
	 * @param pathToSrcRoot   Path to the source root
	 * @param level           JavaParser Language Level
	 * @param excludedMethods the methods whose calls are left out of the graph
	 * @return String call graph
	 * @throws SecurityException           if the source root cannot be read
	 * @throws SourceFileRejectedException if a file cannot be read the way the
	 *                                     compiler does
	 */
	public static MethodCallGraph createMethodCallGraph(Path pathToSrcRoot, ParserConfiguration.LanguageLevel level,
			Set<String> excludedMethods) {
		MethodCallGraph methodCallGraph = new MethodCallGraph(excludedMethods);
		methodCallGraph.createGraph(parseFromSourceRoot(pathToSrcRoot, level));
		return methodCallGraph;
	}

	/**
	 * Format the vertex information within a cycle
	 *
	 * @param vertexName       Vertex name
	 * @param graph            Method call graph
	 * @param pathOfSourceRoot Path to the source root
	 * @return Formatted vertex information
	 * @throws SecurityException if the graph knows no position for the vertex
	 */
	public static String formatVertexInfoWithinCycle(String vertexName, MethodCallGraph graph, Path pathOfSourceRoot) {
		NodePosition nodePosition = graph.getPositionMap().get(vertexName);
		if (nodePosition == null) {
			LOG.error("Error in MethodCallGraph: Vertex position not found for vertex: {}", vertexName);

			throw new SecurityException(localized("ast.node.position.not.determined"));
		}

		String className = Objects.requireNonNullElse(extractClassName(vertexName), vertexName);
		return localized("ast.method.get_formatted_file_string_prefix",
				pathOfSourceRoot.toString() + File.separator + className) + System.lineSeparator()
				+ localized("ast.method.get_formatted_unwanted_node_string_prefix", "Unwanted Recursion")
				+ System.lineSeparator() + localized("ast.check.begin_end_prefix", nodePosition.toString(), vertexName)
				+ System.lineSeparator();
	}

	/**
	 * Parse the Java files {@link JavaSourceFiles#below(Path)} finds. All are
	 * checked before any type is looked up, and types are looked up only in them
	 * and in compiled classes. The files are read in the encoding set in
	 * {@link StaticJavaParser}, as the check for unwanted statements reads them.
	 *
	 * @param pathToSourceRoot Path to the source root
	 * @param level            JavaParser Language Level
	 * @return the abstract syntax trees, one per file
	 * @throws SecurityException           if the source root cannot be read
	 * @throws SourceFileRejectedException if a file cannot be read like the
	 *                                     compiler, or two declare one type
	 */
	public static List<CompilationUnit> parseFromSourceRoot(Path pathToSourceRoot,
			ParserConfiguration.LanguageLevel level) {
		CheckedSourcesTypeSolver checkedSources = new CheckedSourcesTypeSolver();
		CombinedTypeSolver combinedTypeSolver = new CombinedTypeSolver(checkedSources, new ReflectionTypeSolver(),
				new ClassLoaderTypeSolver(MethodCallGraph.class.getClassLoader()));
		ParserConfiguration settings = new ParserConfiguration()
				.setSymbolResolver(new JavaSymbolSolver(combinedTypeSolver)).setLanguageLevel(level)
				.setCharacterEncoding(StaticJavaParser.getParserConfiguration().getCharacterEncoding());
		List<CompilationUnit> units = new ArrayList<>();
		try {
			for (Path file : JavaSourceFiles.below(pathToSourceRoot)) {
				units.add(JavaSourceReader.parse(file, settings));
			}
		} catch (IOException e) {
			throw new SecurityException(localized("security.ast.source.root.unreadable", pathToSourceRoot), e);
		}
		checkedSources.addAll(units);
		return units;
	}

	/**
	 * The name of the file a class is declared in, taken from a method's qualified
	 * signature, or the signature itself if no class name can be found in it.
	 *
	 * @param fullyQualifiedMethod the qualified signature of a method or
	 *                             constructor
	 * @return the file name
	 */
	public static String extractClassName(String fullyQualifiedMethod) {
		Pattern pattern = Pattern.compile(CLASS_PATTERN);
		Matcher matcher = pattern.matcher(fullyQualifiedMethod);
		String className = null;
		while (matcher.find()) {
			className = matcher.group(1) + JAVA_FILE_EXTENSION;
		}
		return className;
	}
}
