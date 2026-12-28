package de.tum.cit.ase.ares.api.ast.model;

import java.util.List;
import java.util.Optional;

import org.apiguardian.api.API;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.resolution.MethodAmbiguityException;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;

/**
 * Recognises a call on the result of a library call the parser cannot choose an
 * overload for, as in {@code Arrays.stream(numbers).sum()}. Such a call reaches
 * no checked method, unless the chain before it was given a checked object.
 */
@API(status = API.Status.INTERNAL)
final class LibraryChains {

	/**
	 * What the start of a type's full name says about its origin.
	 */
	private static final String JDK_PACKAGES = "java."; //$NON-NLS-1$

	/**
	 * Expressions whose value is one of the values inside them, so only those are
	 * looked at.
	 */
	private static final List<Class<? extends Expression>> CONTAINERS = List.of(LambdaExpr.class, EnclosedExpr.class,
			ConditionalExpr.class, SwitchExpr.class, VariableDeclarationExpr.class);

	/**
	 * Names the checked methods a call may reach.
	 */
	private final CallTargets callTargets;

	/**
	 * Creates the check.
	 *
	 * @param callTargets names the checked methods a call may reach
	 */
	LibraryChains(CallTargets callTargets) {
		this.callTargets = callTargets;
	}

	/**
	 * Whether a call that cannot be resolved is made on the result of a library
	 * call, or further along such a chain, into which no checked object came.
	 *
	 * @param call the call
	 * @return false if the call may reach a checked method
	 */
	boolean leadTo(MethodCallExpr call) {
		return call.getScope().filter(MethodCallExpr.class::isInstance).map(MethodCallExpr.class::cast)
				.filter(this::givesALibraryResult).isPresent();
	}

	/**
	 * Whether a call in the chain is a library call that got no checked object.
	 *
	 * @param call the call
	 * @return false if it can be resolved or its result may be a checked object
	 */
	private boolean givesALibraryResult(MethodCallExpr call) {
		return isAnUnresolvedLibraryCall(call)
				&& call.getArguments().stream().noneMatch(argument -> bringsACheckedObject(argument, argument));
	}

	/**
	 * Whether a call has several fitting library overloads, or is made on the
	 * result of such a call.
	 *
	 * @param call the call
	 * @return false if it can be resolved or may reach a checked method
	 */
	private boolean isAnUnresolvedLibraryCall(MethodCallExpr call) {
		try {
			call.resolve();
			return false;
		} catch (@SuppressWarnings("unused") MethodAmbiguityException severalFit) {
			return callTargets.of(call).isEmpty()
					&& call.getScope().filter(scope -> !bringsACheckedObject(scope, scope)).isPresent();
		} catch (@SuppressWarnings("unused") UnsolvedSymbolException unsolved) {
			return leadTo(call);
		}
	}

	/**
	 * Whether a piece of code may hand a checked object to the chain. What cannot
	 * be told counts as a checked object.
	 *
	 * @param node the piece of code
	 * @param root the whole argument it belongs to
	 * @return false if it surely gives library objects and basic values only
	 */
	private boolean bringsACheckedObject(Node node, Node root) {
		if (!(node instanceof Expression expression) || CONTAINERS.stream().anyMatch(type -> type.isInstance(node))) {
			return anyChildBringsOne(node, root);
		}
		if (expression instanceof MethodReferenceExpr reference) {
			return mayReturnACheckedObject(reference);
		}
		Origin origin = originOf(expression);
		return origin == Origin.CHECKED || origin == Origin.OPEN && staysOpen(expression, root);
	}

	/**
	 * Whether one of the parts of a piece of code may hand over a checked object.
	 *
	 * @param node the piece of code
	 * @param root the whole argument it belongs to
	 * @return true if one part may
	 */
	private boolean anyChildBringsOne(Node node, Node root) {
		return node.getChildNodes().stream().anyMatch(child -> bringsACheckedObject(child, root));
	}

	/**
	 * Decides for an expression whose type does not tell: a parameter of a lambda
	 * in the argument only gets what the chain holds already, and a library call
	 * only gives what it was given.
	 *
	 * @param expression the expression
	 * @param root       the whole argument it belongs to
	 * @return true if it may give a checked object
	 */
	private boolean staysOpen(Expression expression, Node root) {
		if (expression instanceof NameExpr name) {
			return !isALambdaParameter(name, root) && !namesAType(name);
		}
		if (expression instanceof MethodCallExpr call) {
			return mayGiveACheckedObject(call, root);
		}
		if (expression instanceof FieldAccessExpr || expression instanceof ThisExpr || expression instanceof SuperExpr
				|| expression instanceof ObjectCreationExpr && typeOf(expression).isEmpty()
				|| expression instanceof CastExpr && typeOf(expression).isEmpty()) {
			return true;
		}
		return anyChildBringsOne(expression, root);
	}

	/**
	 * Whether a name is a parameter of a lambda inside the argument.
	 *
	 * @param name the name
	 * @param root the whole argument
	 * @return false for a name from outside the argument
	 */
	private static boolean isALambdaParameter(NameExpr name, Node root) {
		Node current = name;
		while (current != root) {
			current = current.getParentNode().orElse(root);
			if (current instanceof LambdaExpr lambda && lambda.getParameters().stream()
					.anyMatch(parameter -> parameter.getName().equals(name.getName()))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a name is that of a type, as {@code List} in {@code List.of(1)}, and
	 * not that of a variable.
	 *
	 * @param name the name
	 * @return false if it is a variable or unknown
	 */
	private static boolean namesAType(NameExpr name) {
		try {
			name.resolve();
			return false;
		} catch (@SuppressWarnings("unused") RuntimeException | StackOverflowError noVariable) {
			return typeOf(name).isPresent();
		}
	}

	/**
	 * Whether a call whose result type is unknown may give a checked object: a
	 * checked method says so by its declared result, a library method only gives
	 * what it was given.
	 *
	 * @param call the call
	 * @param root the whole argument it belongs to
	 * @return true if it may give a checked object
	 */
	private boolean mayGiveACheckedObject(MethodCallExpr call, Node root) {
		List<ResolvedMethodDeclaration> checked = callTargets.checkedMethods(call);
		if (checked.isEmpty()) {
			return call.getScope().isEmpty() || anyChildBringsOne(call, root);
		}
		return checked.stream().anyMatch(method -> originOf(method.getReturnType()) != Origin.LIBRARY);
	}

	/**
	 * Whether a method reference may give a checked object: a constructor of a
	 * checked type, or a method of the name whose result is not surely from the
	 * library.
	 *
	 * @param reference the method reference
	 * @return true if it may, or if its methods are unknown
	 */
	private static boolean mayReturnACheckedObject(MethodReferenceExpr reference) {
		try {
			Expression scope = reference.getScope();
			ResolvedType type = scope instanceof TypeExpr named ? named.getType().resolve()
					: scope.calculateResolvedType();
			if ("new".equals(reference.getIdentifier())) { //$NON-NLS-1$
				return originOf(type) == Origin.CHECKED;
			}
			List<ResolvedType> results = type.asReferenceType().getTypeDeclaration().orElseThrow().getAllMethods()
					.stream().filter(method -> method.getName().equals(reference.getIdentifier()))
					.map(method -> method.getDeclaration().getReturnType()).toList();
			return results.isEmpty() || results.stream().anyMatch(result -> originOf(result) != Origin.LIBRARY);
		} catch (@SuppressWarnings("unused") RuntimeException | StackOverflowError unknown) {
			return true;
		}
	}

	/**
	 * The type of an expression.
	 *
	 * @param expression the expression
	 * @return the type, or empty if the parser cannot tell it
	 */
	private static Optional<ResolvedType> typeOf(Expression expression) {
		try {
			return Optional.of(expression.calculateResolvedType());
		} catch (@SuppressWarnings("unused") RuntimeException | StackOverflowError unknown) {
			return Optional.empty();
		}
	}

	/**
	 * Where the type of an expression comes from.
	 *
	 * @param expression the expression
	 * @return the origin, open if the parser cannot tell the type
	 */
	private static Origin originOf(Expression expression) {
		return typeOf(expression).map(LibraryChains::originOf).orElse(Origin.OPEN);
	}

	/**
	 * Where a type comes from. A type argument counts too, since a list of checked
	 * objects gives such an object.
	 *
	 * @param type the type
	 * @return the origin
	 */
	private static Origin originOf(ResolvedType type) {
		if (type.isPrimitive() || type.isVoid() || type.isNull()) {
			return Origin.LIBRARY;
		}
		if (type.isArray()) {
			return originOf(type.asArrayType().getComponentType());
		}
		if (type.isWildcard() && type.asWildcard().isBounded()) {
			return originOf(type.asWildcard().getBoundedType()) == Origin.CHECKED ? Origin.CHECKED : Origin.OPEN;
		}
		return type.isReferenceType() ? originOf(type.asReferenceType()) : Origin.OPEN;
	}

	/**
	 * Where a class or interface comes from. A raw type and {@link Object} may hold
	 * anything.
	 *
	 * @param type the class or interface with its type arguments
	 * @return the origin
	 */
	private static Origin originOf(ResolvedReferenceType type) {
		if (!type.getQualifiedName().startsWith(JDK_PACKAGES)) {
			return Origin.CHECKED;
		}
		List<Origin> arguments = type.typeParametersValues().stream().map(LibraryChains::originOf).toList();
		if (arguments.contains(Origin.CHECKED)) {
			return Origin.CHECKED;
		}
		return type.isJavaLangObject() || type.isRawType() || arguments.contains(Origin.OPEN) ? Origin.OPEN
				: Origin.LIBRARY;
	}

	/**
	 * What a type says about the objects behind it.
	 */
	private enum Origin {

		/** Basic values and library objects without anything else in them. */
		LIBRARY,

		/** An object of a checked type, or a library object that holds one. */
		CHECKED,

		/** The type does not tell. */
		OPEN
	}
}
