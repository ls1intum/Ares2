package de.tum.cit.ase.ares.api.ast.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.resolution.UnsolvedSymbolException;

import de.tum.cit.ase.ares.api.ast.AstSourceFiles;

/**
 * Checks which methods and calls {@link VisitorAdapter} puts into the call
 * graph, read through {@link RecursionCheck#createMethodCallGraph}.
 */
class VisitorAdapterTest {

	/**
	 * A fresh folder for the files of one test.
	 */
	@TempDir
	Path directory;

	/**
	 * Writes class {@code p.A} with the given members and reads its call graph.
	 */
	private MethodCallGraph graphOf(String members, Set<String> excludedMethods) throws IOException {
		AstSourceFiles.write(directory, "p/A.java", "package p;\nclass A {\n" + members + "\n}\n");
		return RecursionCheck.createMethodCallGraph(directory, ParserConfiguration.LanguageLevel.JAVA_17,
				excludedMethods);
	}

	/**
	 * The calls inside an excluded method are left out, while the call to it stays.
	 */
	@Test
	void doesNotFollowCallsOutOfAnExcludedMethod() throws IOException {
		String members = "void a() { b(); }\nvoid b() { c(); }\nvoid c() { }";

		MethodCallGraph excluded = graphOf(members, Set.of("p.A.b()"));

		assertThat(excluded.getGraph().containsEdge("p.A.a()", "p.A.b()")).isTrue();
		assertThat(excluded.getGraph().containsEdge("p.A.b()", "p.A.c()")).isFalse();
		assertThat(graphOf(members, Set.of()).getGraph().containsEdge("p.A.b()", "p.A.c()")).isTrue();
	}

	/**
	 * Methods that are called before and after their declaration all get a
	 * position.
	 */
	@Test
	void recordsAPositionForEveryMethod() throws IOException {
		MethodCallGraph methodCallGraph = graphOf("void a() { b(); }\nvoid b() { }\nvoid c() { }\nvoid d() { c(); }",
				Set.of());

		assertThat(methodCallGraph.getGraph().vertexSet()).hasSize(4);
		assertThat(methodCallGraph.getPositionMap().keySet())
				.containsExactlyInAnyOrderElementsOf(methodCallGraph.getGraph().vertexSet());
	}

	/**
	 * Methods of a class declared inside another method are found too.
	 */
	@Test
	void visitsMethodsNestedInsideOtherMethods() throws IOException {
		MethodCallGraph methodCallGraph = graphOf(
				"void outer() { new Runnable() { public void run() { inner(); } void inner() { } }; }", Set.of());

		assertThat(methodCallGraph.getGraph().vertexSet()).anyMatch(vertex -> vertex.endsWith(".inner()"));
		assertThat(methodCallGraph.getGraph().vertexSet()).anyMatch(vertex -> vertex.endsWith(".run()"));
	}

	/**
	 * Each call in a method becomes one edge.
	 */
	@Test
	void addsAnEdgeForEveryCall() throws IOException {
		MethodCallGraph methodCallGraph = graphOf("void a() { b(); c(); }\nvoid b() { }\nvoid c() { }", Set.of());

		assertThat(methodCallGraph.getGraph().edgeSet()).hasSize(2);
		assertThat(methodCallGraph.getGraph().containsEdge("p.A.a()", "p.A.b()")).isTrue();
		assertThat(methodCallGraph.getGraph().containsEdge("p.A.a()", "p.A.c()")).isTrue();
	}

	/**
	 * A call to a library method with several overloads for basic types, which the
	 * parser cannot choose between, adds no edge and does not stop the reading.
	 */
	@Test
	void acceptsLibraryCallsWithSeveralFittingOverloads() throws IOException {
		MethodCallGraph methodCallGraph = graphOf(
				"int[] a(int[] n) { java.util.Arrays.sort(n); b(); return java.util.Arrays.copyOfRange(n, 0, 1); }\n"
						+ "void b() { }",
				Set.of());

		assertThat(methodCallGraph.getGraph().edgeSet()).hasSize(1);
		assertThat(methodCallGraph.getGraph().containsEdge("p.A.a(int[])", "p.A.b()")).isTrue();
	}

	/**
	 * A call made on the result of such a library call does not stop the reading
	 * either, and is not taken for a checked method of the same name.
	 */
	@Test
	void acceptsCallsOnTheResultOfAnAmbiguousLibraryCall() throws IOException {
		MethodCallGraph methodCallGraph = graphOf(
				"int[] n;\nint sum() { b(); return java.util.Arrays.stream(n).map(x -> x + 1).sum(); }\nvoid b() { }",
				Set.of());

		assertThat(methodCallGraph.getGraph().edgeSet()).hasSize(1);
		assertThat(methodCallGraph.getGraph().containsEdge("p.A.sum()", "p.A.b()")).isTrue();
	}

	/**
	 * A call made on the result of a checked method, or on what a list of checked
	 * objects gives, counts as a call to the checked method of that name, also when
	 * the argument before it is an ambiguous call.
	 */
	@Test
	void followsCallsOnTheResultOfACheckedMethod() throws IOException {
		MethodCallGraph methodCallGraph = graphOf("int[] n;\nA with(int[] m) { return this; }\n"
				+ "int size() { return with(java.util.Arrays.copyOf(n, 1)).size(); }", Set.of());

		assertThat(methodCallGraph.getGraph().containsEdge("p.A.size()", "p.A.with(int[])")).isTrue();
		assertThat(methodCallGraph.getGraph().containsEdge("p.A.size()", "p.A.size()")).isTrue();

		methodCallGraph = graphOf("int[] n;\njava.util.List<A> all;\n"
				+ "int size() { return all.get(java.util.Arrays.stream(n).sum()).size(); }", Set.of());

		assertThat(methodCallGraph.getGraph().containsEdge("p.A.size()", "p.A.size()")).isTrue();
	}

	/**
	 * A chain of library calls that only gets numbers stays a library chain, also
	 * when a checked object gives the numbers.
	 *
	 * @param result what the method {@code sum()} returns
	 */
	@ParameterizedTest
	@ValueSource(strings = { "Arrays.stream(n).sum()", "Arrays.stream(this.n).sum()",
			"Arrays.stream(n).filter(x -> x > 0).sum()", "Arrays.stream(n).filter(x -> x > this.limit).sum()",
			"Arrays.stream(n).map(x -> Math.abs(x)).sum()", "Arrays.stream(n).map(x -> { return x * 2; }).sum()",
			"Arrays.stream(n).filter(this::fits).sum()", "Arrays.stream(n).filter(x -> fits(x)).sum()",
			"Arrays.stream(n).map(Math::abs).sum()", "Arrays.stream(other.n).sum()",
			"Arrays.stream(n).boxed().mapToInt(Integer::intValue).sum()",
			"Arrays.stream(n).boxed().collect(Collectors.toList()).stream().mapToInt(x -> x).sum()" })
	void aChainOfNumbersReachesNoCheckedMethod(String result) throws IOException {
		assertThat(sumCallsItself(result)).isFalse();
	}

	/**
	 * A chain of library calls that is given a checked object may give it back, so
	 * a call on its result counts as a call to the checked method.
	 *
	 * @param result what the method {@code sum()} returns
	 */
	@ParameterizedTest
	@ValueSource(strings = { "Arrays.stream(n).mapToObj(i -> this).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> { return other; }).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> (Object) this).map(A.class::cast).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> i > 0 ? null : other).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> new A()).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(all::get).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> all.get(i)).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(this::next).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> next(i)).findFirst().get().sum()",
			"Arrays.stream(n).boxed().map(A::new).findFirst().get().sum()",
			"Arrays.stream(n).mapToObj(i -> List.of(this)).findFirst().get().get(0).sum()",
			"Arrays.stream(n).mapToObj(i -> anything).map(x -> (A) x).findFirst().get().sum()" })
	void aChainGivenACheckedObjectReachesItsMethod(String result) throws IOException {
		assertThat(sumCallsItself(result)).isTrue();
	}

	/**
	 * Whether the graph of a class shows its method {@code sum()} calling itself.
	 *
	 * @param result what the method returns
	 * @return true if it does
	 */
	private boolean sumCallsItself(String result) throws IOException {
		String chain = result.replaceAll("\\b(Arrays|List|Collectors)\\b(?=\\.)", "java.util.$1")
				.replace("util.Collectors", "util.stream.Collectors");
		MethodCallGraph methodCallGraph = graphOf("""
				int[] n;
				int limit;
				A other;
				Object anything;
				java.util.List<A> all;
				A() { }
				A(int i) { }
				A next(int i) { return this; }
				boolean fits(int i) { return i > 0; }
				int sum() { return %s; }
				""".formatted(chain), Set.of());
		return methodCallGraph.getGraph().containsEdge("p.A.sum()", "p.A.sum()");
	}

	/** A call to a method that does not exist is still an error. */
	@Test
	void stillRefusesACallToAnUnknownMethod() {
		assertThatThrownBy(() -> graphOf("void a() { missing(); }", Set.of()))
				.isInstanceOf(UnsolvedSymbolException.class);
	}
}
