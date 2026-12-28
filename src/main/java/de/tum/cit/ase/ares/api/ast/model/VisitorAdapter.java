package de.tum.cit.ase.ares.api.ast.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jgrapht.Graph;
import org.jgrapht.graph.DefaultEdge;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.github.javaparser.resolution.MethodAmbiguityException;
import com.github.javaparser.resolution.UnsolvedSymbolException;

/**
 * Adds a node to the call graph for each method and constructor of a file, and
 * an edge for each call, method reference and object creation in it. Field
 * initialisers and the implicit super() call count for the constructors.
 */
public class VisitorAdapter extends VoidVisitorAdapter<Void> {

	/**
	 * The call graph the nodes and edges are added to.
	 */
	private final Graph<String, DefaultEdge> graph;

	/**
	 * The methods whose calls are left out of the graph.
	 */
	private final Set<String> excludedMethodIdentifiers;

	/**
	 * Where each node of the graph was found, for the failure message.
	 */
	private final Map<String, NodePosition> methodInfoMap;

	/**
	 * Names the targets of calls the parser cannot pin down.
	 */
	private final CallTargets callTargets;

	/**
	 * Tells calls on the result of a library call from calls on checked objects.
	 */
	private final LibraryChains libraryChains;

	/**
	 * Creates the visitor without the methods of other files, so a call that cannot
	 * be resolved falls back to the methods of no file.
	 *
	 * @param graph                     the call graph to fill
	 * @param excludedMethodIdentifiers the methods whose calls are left out
	 * @param positonInfoMap            where each node was found
	 */
	public VisitorAdapter(Graph<String, DefaultEdge> graph, Set<String> excludedMethodIdentifiers,
			Map<String, NodePosition> positonInfoMap) {
		this(graph, excludedMethodIdentifiers, positonInfoMap, SourceMethods.of(List.of()));
	}

	/**
	 * Creates the visitor with the methods of every checked file, which a call that
	 * cannot be resolved falls back to.
	 *
	 * @param graph                     the call graph to fill
	 * @param excludedMethodIdentifiers the methods whose calls are left out
	 * @param positonInfoMap            where each node was found
	 * @param sourceMethods             the methods of every checked file
	 */
	VisitorAdapter(Graph<String, DefaultEdge> graph, Set<String> excludedMethodIdentifiers,
			Map<String, NodePosition> positonInfoMap, SourceMethods sourceMethods) {
		this.graph = graph;
		this.excludedMethodIdentifiers = excludedMethodIdentifiers;
		this.methodInfoMap = positonInfoMap;
		this.callTargets = new CallTargets(sourceMethods);
		this.libraryChains = new LibraryChains(callTargets);
	}

	/**
	 * Adds a method with an edge for each of its calls, which must resolve as
	 * before, and for each method reference and object creation in it.
	 *
	 * @param md  the method
	 * @param arg unused
	 */
	@Override
	public void visit(MethodDeclaration md, Void arg) {
		super.visit(md, arg);
		String vertexName = md.resolve().getQualifiedSignature();
		if (!addVertex(vertexName, md)) {
			return;
		}
		md.findAll(MethodCallExpr.class)
				.forEach(mce -> targetsOf(mce).forEach(target -> addEdge(vertexName, target, mce)));
		addEdges(vertexName, Stream.concat(md.findAll(MethodReferenceExpr.class).stream(),
				md.findAll(ObjectCreationExpr.class).stream()));
	}

	/**
	 * The method a call resolves to. Where several overloads fit and the parser
	 * cannot choose, for this call or for one it builds on, it is every checked
	 * method the call may reach; any other call that cannot be resolved stays an
	 * error.
	 *
	 * @param call the call
	 * @return the qualified signatures
	 */
	private List<String> targetsOf(MethodCallExpr call) {
		try {
			return List.of(call.resolve().getQualifiedSignature());
		} catch (@SuppressWarnings("unused") MethodAmbiguityException severalFit) {
			return callTargets.of(call);
		} catch (UnsolvedSymbolException unsolved) {
			if (!comesFromAnAmbiguousCall(unsolved)) {
				throw unsolved;
			}
			return libraryChains.leadTo(call) ? List.of() : callTargets.of(call);
		}
	}

	/**
	 * Whether a symbol is unsolved only because several overloads fit a call it
	 * builds on, as in {@code Arrays.stream(numbers).sum()}.
	 *
	 * @param unsolved why the symbol is unsolved
	 * @return true if an ambiguous call is among the causes
	 */
	private static boolean comesFromAnAmbiguousCall(UnsolvedSymbolException unsolved) {
		return Stream.<Throwable>iterate(unsolved, Objects::nonNull, Throwable::getCause)
				.anyMatch(MethodAmbiguityException.class::isInstance);
	}

	/**
	 * Adds a constructor with an edge for each call in it, for the field
	 * initialisers it runs and for the implicit super() call.
	 *
	 * @param cd  the constructor
	 * @param arg unused
	 */
	@Override
	public void visit(ConstructorDeclaration cd, Void arg) {
		super.visit(cd, arg);
		String vertexName = CallTargets.signatureOf(cd);
		if (!addVertex(vertexName, cd)) {
			return;
		}
		addEdges(vertexName, callSitesIn(cd));
		List<ExplicitConstructorInvocationStmt> invocations = cd.getBody().getStatements().stream()
				.filter(ExplicitConstructorInvocationStmt.class::isInstance)
				.map(ExplicitConstructorInvocationStmt.class::cast).toList();
		if (invocations.stream().noneMatch(ExplicitConstructorInvocationStmt::isThis)) {
			cd.getParentNode().filter(TypeDeclaration.class::isInstance)
					.ifPresent(type -> addEdges(vertexName, initialiserCallSites((TypeDeclaration<?>) type)));
		}
		if (invocations.isEmpty()) {
			addImplicitSuperEdges(vertexName, cd.getParentNode().orElse(null));
		}
	}

	/**
	 * Adds the canonical constructor of a record that is written in its compact
	 * form, with an edge for each call in it.
	 *
	 * @param ccd the compact constructor
	 * @param arg unused
	 */
	@Override
	public void visit(CompactConstructorDeclaration ccd, Void arg) {
		super.visit(ccd, arg);
		ccd.getParentNode().filter(RecordDeclaration.class::isInstance).map(RecordDeclaration.class::cast)
				.flatMap(VisitorAdapter::canonicalConstructorOf).filter(vertexName -> addVertex(vertexName, ccd))
				.ifPresent(vertexName -> addEdges(vertexName, callSitesIn(ccd)));
	}

	/**
	 * Adds the implicit constructor of a class without a written one, with the
	 * edges of its field initialisers and of its implicit super() call.
	 *
	 * @param cid the class or interface
	 * @param arg unused
	 */
	@Override
	public void visit(ClassOrInterfaceDeclaration cid, Void arg) {
		super.visit(cid, arg);
		if (!cid.isInterface()) {
			addImplicitConstructor(cid);
		}
	}

	/**
	 * Adds the implicit constructor of an enum without a written one, with the
	 * edges of its field initialisers.
	 *
	 * @param ed  the enum
	 * @param arg unused
	 */
	@Override
	public void visit(EnumDeclaration ed, Void arg) {
		super.visit(ed, arg);
		addImplicitConstructor(ed);
	}

	/**
	 * Adds the implicit constructor of a class or enum that declares none, if its
	 * field initialisers or its implicit super() call reach anything.
	 *
	 * @param type the class or enum
	 */
	private void addImplicitConstructor(TypeDeclaration<?> type) {
		if (!type.getConstructors().isEmpty()) {
			return;
		}
		List<Node> callSites = initialiserCallSites(type).toList();
		List<String> superConstructors = implicitSuperTargets(type);
		if (callSites.isEmpty() && superConstructors.isEmpty()) {
			return;
		}
		callTargets.implicitConstructor(type).filter(vertexName -> addVertex(vertexName, type))
				.ifPresent(vertexName -> {
					addEdges(vertexName, callSites.stream());
					superConstructors.forEach(target -> addEdge(vertexName, target, type));
				});
	}

	/**
	 * Adds the edges of the implicit super() call to the superclass's constructors
	 * without arguments, if the superclass is one of the checked files.
	 *
	 * @param vertexName the constructor
	 * @param type       the class declaring it, or null
	 */
	private void addImplicitSuperEdges(String vertexName, Node type) {
		implicitSuperTargets(type).forEach(target -> addEdge(vertexName, target, type));
	}

	/**
	 * The constructors without arguments of the superclass of a class, if the
	 * superclass is one of the checked files; empty for anything else.
	 *
	 * @param type the class, or any other node
	 * @return their qualified signatures
	 */
	private List<String> implicitSuperTargets(Node type) {
		return type instanceof ClassOrInterfaceDeclaration declaration
				? callTargets.superConstructors(declaration, new NodeList<>(), declaration)
				: List.of();
	}

	/**
	 * The name of the canonical constructor of a record, the one whose parameters
	 * are the record's components.
	 *
	 * @param record the record
	 * @return its qualified signature or, if it cannot be resolved, one built from
	 *         the record and its component types as written
	 */
	private static Optional<String> canonicalConstructorOf(RecordDeclaration record) {
		try {
			List<String> components = record.getParameters().stream().map(parameter -> parameter.getNameAsString())
					.toList();
			return record.resolve().getConstructors().stream()
					.filter(constructor -> constructor.getNumberOfParams() == components.size())
					.filter(constructor -> IntStream.range(0, components.size())
							.allMatch(index -> constructor.getParam(index).getName().equals(components.get(index))))
					.map(constructor -> constructor.getQualifiedSignature()).findFirst()
					.or(() -> writtenCanonicalConstructorOf(record));
		} catch (RuntimeException e) {
			return writtenCanonicalConstructorOf(record);
		}
	}

	/**
	 * The name of the canonical constructor of a record, built from the record and
	 * its component types as written.
	 *
	 * @param record the record
	 * @return the built name, if the record has a full name
	 */
	private static Optional<String> writtenCanonicalConstructorOf(RecordDeclaration record) {
		return record.getFullyQualifiedName()
				.map(name -> record.getParameters().stream().map(parameter -> parameter.getType().asString())
						.collect(Collectors.joining(", ", name + "." + record.getNameAsString() + "(", ")"))); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/**
	 * The calls, method references, object creations and this(...) or super(...)
	 * calls inside a node.
	 *
	 * @param node the node
	 * @return its call sites
	 */
	private static Stream<Node> callSitesIn(Node node) {
		return Stream.of(MethodCallExpr.class, MethodReferenceExpr.class, ObjectCreationExpr.class,
				ExplicitConstructorInvocationStmt.class).flatMap(kind -> node.findAll(kind).stream());
	}

	/**
	 * The call sites in the instance field initialisers and instance initialiser
	 * blocks of a type, which every constructor runs.
	 *
	 * @param type the type
	 * @return their call sites
	 */
	private static Stream<Node> initialiserCallSites(TypeDeclaration<?> type) {
		Stream<BodyDeclaration<?>> fields = type.getFields().stream().filter(field -> !field.isStatic())
				.map(field -> (BodyDeclaration<?>) field);
		Stream<BodyDeclaration<?>> blocks = type.getMembers().stream()
				.filter(member -> member instanceof InitializerDeclaration initializer && !initializer.isStatic());
		return Stream.concat(fields, blocks).flatMap(VisitorAdapter::callSitesIn);
	}

	/**
	 * Adds a node for a method or constructor unless it is left out.
	 *
	 * @param vertexName its qualified signature
	 * @param node       where it is declared
	 * @return false if its calls are left out of the graph
	 */
	private boolean addVertex(String vertexName, Node node) {
		if (excludedMethodIdentifiers.contains(vertexName)) {
			return false;
		}
		if (graph.addVertex(vertexName)) {
			methodInfoMap.put(vertexName, NodePosition.getPositionOf(node));
		}
		return true;
	}

	/**
	 * Adds an edge to every target of each call site.
	 *
	 * @param vertexName the caller
	 * @param callSites  the call sites
	 */
	private void addEdges(String vertexName, Stream<? extends Node> callSites) {
		callSites
				.forEach(callSite -> callTargets.of(callSite).forEach(target -> addEdge(vertexName, target, callSite)));
	}

	/**
	 * Adds an edge from a caller to a target, adding the target's node first.
	 *
	 * @param vertexName the caller
	 * @param target     the target's qualified signature
	 * @param callSite   where the call is, for the target's position
	 */
	private void addEdge(String vertexName, String target, Node callSite) {
		if (graph.addVertex(target)) {
			methodInfoMap.put(target, NodePosition.getPositionOf(callSite));
		}
		graph.addEdge(vertexName, target);
	}
}
