package de.tum.cit.ase.ares.api.ast.model;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apiguardian.api.API;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.declarations.ResolvedConstructorDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;

/**
 * Names the methods and constructors a call, a method reference or an object
 * creation may reach. Where the parser cannot pin one down, it names every one
 * that fits by name, number and, where known, type of arguments, instead.
 */
@API(status = API.Status.INTERNAL)
final class CallTargets {

	/**
	 * Logs call sites for which not even the fallback finds a target.
	 */
	private static final Logger LOG = LoggerFactory.getLogger(CallTargets.class);

	/**
	 * The name a method reference to a constructor uses.
	 */
	private static final String CONSTRUCTOR_REFERENCE = "new";

	/**
	 * The methods of the checked files, for the fallback by name.
	 */
	private final SourceMethods sourceMethods;

	/**
	 * Creates the resolver for calls into the given methods.
	 *
	 * @param sourceMethods the methods of the checked files
	 */
	CallTargets(SourceMethods sourceMethods) {
		this.sourceMethods = sourceMethods;
	}

	/**
	 * The targets of a method call, method reference, object creation or this(...)
	 * or super(...) call.
	 *
	 * @param callSite the call site
	 * @return the qualified signatures it may reach, empty for any other node
	 */
	List<String> of(Node callSite) {
		if (callSite instanceof MethodCallExpr call) {
			return ofMethodCall(call);
		}
		if (callSite instanceof MethodReferenceExpr reference) {
			return ofMethodReference(reference);
		}
		if (callSite instanceof ObjectCreationExpr creation) {
			return ofObjectCreation(creation);
		}
		if (callSite instanceof ExplicitConstructorInvocationStmt invocation) {
			return ofConstructorInvocation(invocation);
		}
		return List.of();
	}

	/**
	 * The method a call resolves to or, failing that, the checked methods of that
	 * name that take its arguments, as {@link #byName} picks them.
	 *
	 * @param call the call
	 * @return the qualified signatures
	 */
	private List<String> ofMethodCall(MethodCallExpr call) {
		try {
			return List.of(call.resolve().getQualifiedSignature());
		} catch (RuntimeException e) {
			return byName(call.getNameAsString(), call.getArguments().size(), call.getScope(), call);
		}
	}

	/**
	 * The method or constructors a method reference stands for. A reference to an
	 * array constructor reaches no source code.
	 *
	 * @param reference the method reference
	 * @return the qualified signatures
	 */
	private List<String> ofMethodReference(MethodReferenceExpr reference) {
		if (CONSTRUCTOR_REFERENCE.equals(reference.getIdentifier())) {
			Expression scope = reference.getScope();
			return scope instanceof TypeExpr typeExpr && !typeExpr.getType().isArrayType()
					? constructorsOf(typeExpr.getType(), null)
					: List.of();
		}
		try {
			return List.of(reference.resolve().getQualifiedSignature());
		} catch (RuntimeException e) {
			return byName(reference.getIdentifier(), -1, Optional.of(reference.getScope()), reference);
		}
	}

	/**
	 * The checked methods of a name that take the arguments: on the receiver's type
	 * and its supertypes, or for a call without a receiver on the enclosing types
	 * and theirs, and on every type if those have none or cannot be worked out.
	 *
	 * @param name      the method name
	 * @param arguments the number of arguments, or -1 for any number
	 * @param scope     the receiver, if written
	 * @param callSite  the call site
	 * @return the qualified signatures
	 */
	private List<String> byName(String name, int arguments, Optional<Expression> scope, Node callSite) {
		if (scope.isPresent()) {
			return typesOf(scope.get()).map(types -> sourceMethods.matching(name, arguments, types))
					.orElseGet(() -> sourceMethods.matching(name, arguments, null));
		}
		List<String> enclosing = sourceMethods.matching(name, arguments, enclosingTypesOf(callSite));
		return enclosing.isEmpty() ? sourceMethods.matching(name, arguments, null) : enclosing;
	}

	/**
	 * The constructor an object creation resolves to or, failing that, every
	 * constructor of the created type that may take its arguments.
	 *
	 * @param creation the object creation
	 * @return the qualified signatures
	 */
	private List<String> ofObjectCreation(ObjectCreationExpr creation) {
		try {
			return List.of(creation.resolve().getQualifiedSignature());
		} catch (RuntimeException e) {
			return constructorsOf(creation.getType(), creation.getArguments());
		}
	}

	/**
	 * The constructor a this(...) or super(...) call resolves to or, failing that,
	 * every constructor of that class that may take its arguments, except the
	 * calling one, since a constructor cannot call itself with this(...).
	 *
	 * @param invocation the call
	 * @return the qualified signatures
	 */
	private List<String> ofConstructorInvocation(ExplicitConstructorInvocationStmt invocation) {
		try {
			return List.of(invocation.resolve().getQualifiedSignature());
		} catch (RuntimeException e) {
			Optional<ConstructorDeclaration> caller = invocation.findAncestor(ConstructorDeclaration.class);
			Optional<Node> type = caller.flatMap(Node::getParentNode);
			if (invocation.isThis()) {
				String self = caller.map(CallTargets::signatureOf).orElse("");
				return type.filter(TypeDeclaration.class::isInstance)
						.map(found -> constructorsOf((TypeDeclaration<?>) found, invocation.getArguments()))
						.orElse(List.of()).stream().filter(target -> !target.equals(self)).toList();
			}
			return type.filter(ClassOrInterfaceDeclaration.class::isInstance)
					.map(ClassOrInterfaceDeclaration.class::cast)
					.map(found -> superConstructors(found, invocation.getArguments())).orElse(List.of());
		}
	}

	/**
	 * The qualified signature of a constructor or, if the parser cannot resolve it,
	 * one built from its class and its parameter types as written.
	 *
	 * @param constructor the constructor
	 * @return its qualified signature
	 */
	static String signatureOf(ConstructorDeclaration constructor) {
		try {
			return constructor.resolve().getQualifiedSignature();
		} catch (RuntimeException e) {
			String declaringType = constructor.findAncestor(TypeDeclaration.class)
					.flatMap(type -> ((TypeDeclaration<?>) type).getFullyQualifiedName())
					.orElse(constructor.getNameAsString());
			return constructor.getParameters().stream().map(parameter -> parameter.getType().asString())
					.collect(Collectors.joining(", ", declaringType + "." + constructor.getNameAsString() + "(", ")")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
	}

	/**
	 * The constructors of the direct superclass of a class that may take the given
	 * arguments, if that superclass is one of the checked files.
	 *
	 * @param type      the class
	 * @param arguments the arguments, an empty list for the implicit super() call
	 * @return the qualified signatures
	 */
	List<String> superConstructors(ClassOrInterfaceDeclaration type, NodeList<Expression> arguments) {
		if (type.isInterface() || type.getExtendedTypes().isEmpty()) {
			return List.of();
		}
		try {
			ResolvedReferenceTypeDeclaration superclass = type.getExtendedTypes().get(0).resolve().asReferenceType()
					.getTypeDeclaration().orElseThrow();
			return superclass.toAst().isPresent() ? constructorsAccepting(superclass, arguments) : List.of();
		} catch (RuntimeException e) {
			LOG.debug("No superclass constructor found for {}", type.getNameAsString(), e); //$NON-NLS-1$
			return List.of();
		}
	}

	/**
	 * The constructor every object of a type without a written constructor runs.
	 *
	 * @param type the class or enum
	 * @return its qualified signature, if it can be named
	 */
	Optional<String> implicitConstructor(TypeDeclaration<?> type) {
		try {
			return constructorsAccepting(type.resolve(), new NodeList<>()).stream().findFirst();
		} catch (RuntimeException e) {
			return type.getFullyQualifiedName().map(name -> name + "." + type.getNameAsString() + "()"); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	/**
	 * The constructors of a written type that may take the given arguments.
	 *
	 * @param type      the type, as written at the call site
	 * @param arguments the arguments, or null for any arguments
	 * @return the qualified signatures, empty if the type cannot be found
	 */
	private static List<String> constructorsOf(Type type, NodeList<Expression> arguments) {
		try {
			return constructorsAccepting(
					type.asClassOrInterfaceType().resolve().asReferenceType().getTypeDeclaration().orElseThrow(),
					arguments);
		} catch (RuntimeException e) {
			LOG.debug("No constructor found for {}", type, e); //$NON-NLS-1$
			return List.of();
		}
	}

	/**
	 * The constructors of a declared type that may take the given arguments.
	 *
	 * @param type      the declared type
	 * @param arguments the arguments
	 * @return the qualified signatures, empty if the type cannot be resolved
	 */
	private static List<String> constructorsOf(TypeDeclaration<?> type, NodeList<Expression> arguments) {
		try {
			return constructorsAccepting(type.resolve(), arguments);
		} catch (RuntimeException e) {
			LOG.debug("No constructor found for {}", type.getNameAsString(), e); //$NON-NLS-1$
			return List.of();
		}
	}

	/**
	 * The constructors of a resolved type, the implicit ones included, that take
	 * the number of arguments and whose parameters accept every argument whose type
	 * the parser can work out.
	 *
	 * @param type      the resolved type
	 * @param arguments the arguments, or null for any arguments
	 * @return the qualified signatures
	 */
	private static List<String> constructorsAccepting(ResolvedReferenceTypeDeclaration type,
			NodeList<Expression> arguments) {
		int count = arguments == null ? -1 : arguments.size();
		return type.getConstructors().stream()
				.filter(constructor -> SourceMethods.takes(constructor.getNumberOfParams(),
						constructor.hasVariadicParameter(), count))
				.filter(constructor -> arguments == null || accepts(constructor, arguments))
				.map(ResolvedConstructorDeclaration::getQualifiedSignature).toList();
	}

	/**
	 * Whether a constructor's fixed parameters accept the arguments whose types the
	 * parser can work out; an argument of unknown type is accepted.
	 *
	 * @param constructor the constructor
	 * @param arguments   the arguments
	 * @return false only if some argument certainly does not fit
	 */
	private static boolean accepts(ResolvedConstructorDeclaration constructor, NodeList<Expression> arguments) {
		int fixed = constructor.hasVariadicParameter() ? constructor.getNumberOfParams() - 1
				: constructor.getNumberOfParams();
		return IntStream.range(0, Math.min(fixed, arguments.size())).allMatch(index -> {
			try {
				return constructor.getParam(index).getType()
						.isAssignableBy(arguments.get(index).calculateResolvedType());
			} catch (RuntimeException e) {
				return true;
			}
		});
	}

	/**
	 * The full names of the type of a receiver and of all its supertypes, if the
	 * parser can work them out.
	 *
	 * @param scope the receiver
	 * @return the type names, or empty
	 */
	private static Optional<Set<String>> typesOf(Expression scope) {
		try {
			ResolvedReferenceType type = scope instanceof TypeExpr typeExpr
					? typeExpr.getType().resolve().asReferenceType()
					: scope.calculateResolvedType().asReferenceType();
			Set<String> names = new LinkedHashSet<>();
			names.add(type.getQualifiedName());
			type.getAllAncestors().forEach(ancestor -> names.add(ancestor.getQualifiedName()));
			return Optional.of(names);
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	/**
	 * The full names of the types around a call site and of their supertypes, where
	 * the parser can work them out; a local class adds the empty name, under which
	 * the methods of all local classes are indexed.
	 *
	 * @param callSite the call site
	 * @return the type names
	 */
	private static Set<String> enclosingTypesOf(Node callSite) {
		Set<String> names = new LinkedHashSet<>();
		Optional<Node> current = callSite.getParentNode();
		while (current.isPresent()) {
			if (current.get() instanceof TypeDeclaration<?> type) {
				names.add(type.getFullyQualifiedName().orElse(""));
				addAncestors(type, names);
			}
			current = current.get().getParentNode();
		}
		return names;
	}

	/**
	 * Adds the full names of the supertypes of a declared type, if the parser can
	 * resolve them.
	 *
	 * @param type  the declared type
	 * @param names the names to add to
	 */
	private static void addAncestors(TypeDeclaration<?> type, Set<String> names) {
		try {
			type.resolve().getAllAncestors().forEach(ancestor -> names.add(ancestor.getQualifiedName()));
		} catch (RuntimeException e) {
			LOG.debug("No supertypes found for {}", type.getNameAsString(), e); //$NON-NLS-1$
		}
	}
}
