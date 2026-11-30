package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Predicate;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.util.graph.Graph;

import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;
import de.tum.cit.ase.ares.api.util.FileTools;

public class CustomDFSPathFinderTest {

	@Test
	void constructor_NullGraph_Throws() {
		Iterator<CGNode> roots = Collections.emptyIterator();
		Predicate<CGNode> pred = node -> false;
		Assertions.assertThrows(IllegalArgumentException.class, () -> {
			new CustomDFSPathFinder(null, roots, pred);
		});
	}

	@Test
	void constructor_NullRoots_Throws() {
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		Predicate<CGNode> pred = node -> false;
		Assertions.assertThrows(IllegalArgumentException.class, () -> {
			new CustomDFSPathFinder(graph, null, pred);
		});
	}

	@Test
	void constructor_NullPredicate_Throws() {
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		Iterator<CGNode> roots = Collections.emptyIterator();
		Assertions.assertThrows(IllegalArgumentException.class, () -> {
			new CustomDFSPathFinder(graph, roots, null);
		});
	}

	@Test
	void find_NoRoots_ReturnsNull() {
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		Iterator<CGNode> roots = Collections.emptyIterator();
		Predicate<CGNode> pred = node -> true; // Would match if node existed
		CustomDFSPathFinder finder = new CustomDFSPathFinder(graph, roots, pred);
		Assertions.assertNull(finder.find());
	}

	@Test
	void find_SimpleCase_WorksWithMocks() {
		// Create mock objects
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		CGNode rootNode = mock(CGNode.class);

		// Setup mock behavior
		when(graph.containsNode(rootNode)).thenReturn(true);
		when(graph.getSuccNodes(rootNode)).thenReturn(Collections.emptyIterator());

		Iterator<CGNode> roots = Collections.singletonList(rootNode).iterator();
		Predicate<CGNode> pred = node -> node == rootNode; // Match the root

		CustomDFSPathFinder finder = new CustomDFSPathFinder(graph, roots, pred);
		List<CGNode> path = finder.find();

		// Should find the root node since it matches the predicate
		Assertions.assertNotNull(path);
		Assertions.assertEquals(1, path.size());
		Assertions.assertSame(rootNode, path.get(0));
	}

	@Test
	void find_NoMatchInGraph_ReturnsNull() {
		// Create mock objects
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		CGNode rootNode = mock(CGNode.class);

		// Setup mock behavior
		when(graph.containsNode(rootNode)).thenReturn(true);
		when(graph.getSuccNodes(rootNode)).thenReturn(Collections.emptyIterator());

		Iterator<CGNode> roots = Collections.singletonList(rootNode).iterator();
		Predicate<CGNode> pred = node -> false; // Never match

		CustomDFSPathFinder finder = new CustomDFSPathFinder(graph, roots, pred);
		Assertions.assertNull(finder.find());
	}

	@Test
	void find_MultipleRoots_FindsFirst() {
		// Create mock objects
		@SuppressWarnings("unchecked")
		Graph<CGNode> graph = mock(Graph.class);
		CGNode root1 = mock(CGNode.class);
		CGNode root2 = mock(CGNode.class);

		// Setup mock behavior
		when(graph.containsNode(root1)).thenReturn(true);
		when(graph.containsNode(root2)).thenReturn(true);
		when(graph.getSuccNodes(root1)).thenReturn(Collections.emptyIterator());
		when(graph.getSuccNodes(root2)).thenReturn(Collections.emptyIterator());

		Iterator<CGNode> roots = Arrays.asList(root1, root2).iterator();
		Predicate<CGNode> pred = node -> true; // Match all

		CustomDFSPathFinder finder = new CustomDFSPathFinder(graph, roots, pred);
		List<CGNode> path1 = finder.find();

		Assertions.assertNotNull(path1);
		Assertions.assertEquals(1, path1.size());
		Assertions.assertSame(root1, path1.get(0));

		List<CGNode> path2 = finder.find();
		Assertions.assertNotNull(path2);
		Assertions.assertEquals(1, path2.size());
		Assertions.assertSame(root2, path2.get(0));

		// No more roots: next find() should return null
		Assertions.assertNull(finder.find());
	}

	/**
	 * Builds a call-graph node whose method has the given signature.
	 *
	 * @param signature the method signature the node reports
	 * @return the node
	 */
	private static CGNode node(String signature) {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		when(node.getMethod()).thenReturn(method);
		when(method.getSignature()).thenReturn(signature);
		return node;
	}

	/**
	 * Builds a graph whose successors are listed in the given order, handing out a
	 * fresh iterator on every call.
	 *
	 * @param successors the successors of each node, in the order the graph gives
	 *                   them
	 * @return the graph
	 */
	@SuppressWarnings("unchecked")
	private static Graph<CGNode> graph(Map<CGNode, List<CGNode>> successors) {
		Graph<CGNode> graph = mock(Graph.class);
		when(graph.getSuccNodes(any()))
				.thenAnswer(invocation -> new ArrayList<>(successors.getOrDefault(invocation.getArgument(0), List.of()))
						.iterator());
		return graph;
	}

	/**
	 * Wraps a predicate so that it counts how often it is asked about each node.
	 *
	 * @param accepted the nodes the predicate accepts
	 * @param asked    the counts, filled in while the search runs
	 * @return the counting predicate
	 */
	private static Predicate<CGNode> counting(Set<CGNode> accepted, Map<CGNode, Integer> asked) {
		return candidate -> {
			asked.merge(candidate, 1, Integer::sum);
			return accepted.contains(candidate);
		};
	}

	/**
	 * Children are searched in the order of their signatures, not in the order the
	 * graph lists them, and the path is returned from the root down.
	 */
	@Test
	void findsTheChildThatSortsFirst() {
		CGNode root = node("p.Root.run()V");
		CGNode b = node("p.B.b()V");
		CGNode a = node("p.A.a()V");
		Graph<CGNode> graph = graph(Map.of(root, List.of(b, a)));

		List<CGNode> path = new CustomDFSPathFinder(graph, List.of(root).iterator(), Set.of(a, b)::contains).find();

		Assertions.assertEquals(List.of(root, a), path);
	}

	/**
	 * A child whose method is on the false-positive list is not searched, while a
	 * child with any other method is.
	 *
	 * @throws IOException if the false-positive list cannot be read
	 */
	@Test
	void skipsAChildOnTheFalsePositiveList() throws IOException {
		String listed = Files
				.readAllLines(
						FileTools.readFile(FileHandlerConstants.FALSE_POSITIVES_FILE_SYSTEM_INTERACTIONS).toPath())
				.stream().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).findFirst()
				.orElseThrow();
		CGNode root = node("p.Root.run()V");
		CGNode excluded = node(listed + "(Ljava/lang/String;)V");
		CGNode ordinary = node("p.Other.run()V");

		Assertions.assertNull(new CustomDFSPathFinder(graph(Map.of(root, List.of(excluded))), List.of(root).iterator(),
				excluded::equals).find());
		Assertions.assertEquals(List.of(root, ordinary), new CustomDFSPathFinder(graph(Map.of(root, List.of(ordinary))),
				List.of(root).iterator(), ordinary::equals).find());
	}

	/**
	 * The search goes down through a child it has not seen before and returns the
	 * whole path to the match.
	 */
	@Test
	void descendsIntoAnUnvisitedChildOnce() {
		CGNode root = node("p.Root.run()V");
		CGNode first = node("p.First.run()V");
		CGNode second = node("p.Second.run()V");
		Graph<CGNode> graph = graph(Map.of(root, List.of(first), first, List.of(second)));

		List<CGNode> path = new CustomDFSPathFinder(graph, List.of(root).iterator(), second::equals).find();

		Assertions.assertEquals(List.of(root, first, second), path);
	}

	/**
	 * A node reached along two branches is examined only once.
	 */
	@Test
	void skipsAChildReachedTwice() {
		CGNode root = node("p.Root.run()V");
		CGNode a = node("p.A.a()V");
		CGNode b = node("p.B.b()V");
		CGNode shared = node("p.Shared.run()V");
		Graph<CGNode> graph = graph(Map.of(root, List.of(a, b), a, List.of(shared), b, List.of(shared)));
		Map<CGNode, Integer> asked = new HashMap<>();

		List<CGNode> path = new CustomDFSPathFinder(graph, List.of(root).iterator(), counting(Set.of(), asked)).find();

		Assertions.assertNull(path);
		Assertions.assertEquals(1, asked.get(shared));
	}

	/**
	 * After the first root's tree is exhausted the search starts at the next root,
	 * but skips a root it has already reached as a child.
	 */
	@Test
	void startsTheNextRootAndSkipsOneAlreadyVisited() {
		CGNode first = node("p.First.run()V");
		CGNode child = node("p.Child.run()V");
		CGNode third = node("p.Third.run()V");
		Graph<CGNode> graph = graph(Map.of(first, List.of(child)));
		Map<CGNode, Integer> asked = new HashMap<>();

		List<CGNode> path = new CustomDFSPathFinder(graph, List.of(first, child, third).iterator(),
				counting(Set.of(third), asked)).find();

		Assertions.assertEquals(List.of(third), path);
		Assertions.assertEquals(1, asked.get(child));
	}
}
