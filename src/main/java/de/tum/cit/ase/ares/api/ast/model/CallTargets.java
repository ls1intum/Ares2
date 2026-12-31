package de.tum.cit.ase.ares.api.ast.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.javaparser.ast.AccessSpecifier;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.AssignExpr;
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
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithArguments;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.YieldStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.ReferenceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.MethodUsage;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.declarations.ResolvedConstructorDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.logic.FunctionalInterfaceLogic;
import com.github.javaparser.resolution.model.typesystem.ReferenceTypeImpl;
import com.github.javaparser.resolution.types.ResolvedArrayType;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;

/**
 * Names the methods and constructors a call, a method reference or an object
 * creation may reach. Where the parser cannot pin one down, or runs into its
 * own endless recursion, it names every one that fits by name, number and,
 * where known, type of arguments, instead.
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
	 * For each primitive type, the primitive types it widens to without a cast.
	 */
	private static final Map<String, Set<String>> WIDENINGS = Map.of("byte", //$NON-NLS-1$
			Set.of("short", "int", "long", "float", "double"), "short", Set.of("int", "long", "float", "double"), //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$ //$NON-NLS-7$ //$NON-NLS-8$ //$NON-NLS-9$ //$NON-NLS-10$
			"char", Set.of("int", "long", "float", "double"), "int", Set.of("long", "float", "double"), "long", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$ //$NON-NLS-7$ //$NON-NLS-8$ //$NON-NLS-9$ //$NON-NLS-10$
			Set.of("float", "double"), "float", Set.of("double")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

	/**
	 * For each wrapper class, the primitive type it unboxes to.
	 */
	private static final Map<String, String> UNBOXED = Map.of("java.lang.Byte", "byte", "java.lang.Short", "short", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
			"java.lang.Character", "char", "java.lang.Integer", "int", "java.lang.Long", "long", "java.lang.Float", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$ //$NON-NLS-7$
			"float", "java.lang.Double", "double", "java.lang.Boolean", "boolean"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$

	/**
	 * For each primitive type, the wrapper class it boxes into.
	 */
	private static final Map<String, String> BOXED = UNBOXED.entrySet().stream()
			.collect(Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));

	/**
	 * Finds the JDK's wrapper classes, to box a primitive argument.
	 */
	private static final TypeSolver JDK_TYPES = new ReflectionTypeSolver();

	/**
	 * The last of Java's three phases of choosing a constructor, the one that
	 * expands varargs.
	 */
	private static final int VARARGS_PHASE = 3;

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
	 * The methods of the checked files a call may reach.
	 *
	 * @param call the call
	 * @return their declarations, empty if only library methods fit
	 */
	List<ResolvedMethodDeclaration> checkedMethods(MethodCallExpr call) {
		return sourceMethods.declarations(of(call));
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
		} catch (RuntimeException | StackOverflowError e) {
			return byName(call.getNameAsString(), call.getArguments().size(), call.getScope(), call);
		}
	}

	/**
	 * The method or constructors a method reference stands for. A reference to an
	 * array constructor reaches no source code. The parser reads the cast in
	 * {@code (T) this::f} as one of {@code this}, so it is taken off the receiver,
	 * and it takes a reference a lambda returns for one the method returns.
	 *
	 * @param reference the method reference
	 * @return the qualified signatures
	 */
	private List<String> ofMethodReference(MethodReferenceExpr reference) {
		if (CONSTRUCTOR_REFERENCE.equals(reference.getIdentifier())) {
			Expression scope = reference.getScope();
			if (!(scope instanceof TypeExpr typeExpr) || typeExpr.getType().isArrayType()) {
				return List.of();
			}
			List<Optional<ResolvedType>> arguments = argumentTypesOf(reference);
			return constructorsOf(typeExpr.getType(), arguments, new Site(reference, false));
		}
		try {
			if (lambdaReturning(reference).isPresent()) {
				throw new UnsolvedSymbolException(reference.getIdentifier());
			}
			return List.of(reference.resolve().getQualifiedSignature());
		} catch (RuntimeException | StackOverflowError e) {
			Expression receiver = reference.getScope() instanceof CastExpr cast ? cast.getExpression()
					: reference.getScope();
			List<String> named = byName(reference.getIdentifier(), -1, Optional.of(receiver), reference);
			List<Optional<ResolvedType>> arguments = argumentTypesOf(reference);
			List<ResolvedMethodDeclaration> methods = reachable(sourceMethods.declarations(named), reference, receiver);
			List<String> fitting = arguments == null ? named : methodsAccepting(methods, arguments, receiver);
			if (arguments != null && fitting.isEmpty()) {
				fitting = methodsAccepting(methods, Collections.nCopies(arguments.size(), Optional.empty()), receiver);
			}
			if (typesOf(receiver).isEmpty()) {
				return withoutTheEnclosingOnes(named, reference);
			}
			return fitting.isEmpty() ? named : fitting;
		}
	}

	/**
	 * The methods a reference may name under Java's access rules, so a private one
	 * of another class does not hide the one Java picks.
	 *
	 * @param methods   the methods of the name
	 * @param reference the method reference
	 * @param receiver  what stands before the {@code ::}
	 * @return the ones it may reach
	 */
	private static List<ResolvedMethodDeclaration> reachable(List<ResolvedMethodDeclaration> methods,
			MethodReferenceExpr reference, Expression receiver) {
		return methods.stream()
				.filter(method -> new Site(reference, inherits(method, reference, receiver)).reaches(method)).toList();
	}

	/**
	 * Whether a reference is written in a subclass that may use a protected method.
	 * Unless the method is static or named after {@code super}, the receiver has to
	 * be of that subclass too, which only {@code this} is for an anonymous class.
	 *
	 * @param method    the method
	 * @param reference the method reference
	 * @param receiver  what stands before the {@code ::}
	 * @return false only if Java surely forbids it
	 */
	private static boolean inherits(ResolvedMethodDeclaration method, MethodReferenceExpr reference,
			Expression receiver) {
		try {
			String declaring = method.declaringType().getQualifiedName();
			boolean anyReceiver = method.isStatic() || receiver.isSuperExpr();
			Optional<Set<String>> receivers = typesOf(receiver);
			Optional<Node> current = reference.getParentNode();
			while (current.isPresent()) {
				if (current.get() instanceof TypeDeclaration<?> type) {
					ResolvedReferenceTypeDeclaration around = type.resolve();
					if (around.getAllAncestors().stream()
							.anyMatch(ancestor -> declaring.equals(ancestor.getQualifiedName()))
							&& (anyReceiver || receivers.map(types -> types.contains(around.getQualifiedName()))
									.orElse(true))) {
						return true;
					}
				} else if (current.get() instanceof ObjectCreationExpr creation
						&& creation.getAnonymousClassBody().isPresent()
						&& (anyReceiver || receivers.isEmpty() || receiver.isThisExpr())
						&& namesOf(creation.getType().resolve()).contains(declaring)) {
					return true;
				}
				current = current.get().getParentNode();
			}
			return false;
		} catch (RuntimeException | StackOverflowError e) {
			return true;
		}
	}

	/**
	 * The methods a method reference may stand for when it is called with the given
	 * arguments. After a type name, as in {@code A::f}, a method that is not static
	 * takes the first argument as its receiver.
	 *
	 * @param methods   the methods of the name
	 * @param arguments the argument types, each empty if unknown
	 * @param scope     what stands before the {@code ::}
	 * @return the qualified signatures
	 */
	private static List<String> methodsAccepting(List<ResolvedMethodDeclaration> methods,
			List<Optional<ResolvedType>> arguments, Expression scope) {
		if (!(scope instanceof TypeExpr type) || !namesType(type)) {
			return accepting(candidates(methods, scope), arguments);
		}
		Map<Boolean, List<ResolvedMethodDeclaration>> byStatic = methods.stream()
				.collect(Collectors.partitioningBy(ResolvedMethodDeclaration::isStatic));
		List<String> targets = new ArrayList<>(accepting(candidates(byStatic.get(true), scope), arguments));
		if (!arguments.isEmpty() && arguments.get(0).map(first -> looseFit(type.getType().resolve(), first))
				.orElse(Fit.MAYBE) != Fit.NO) {
			targets.addAll(accepting(candidates(byStatic.get(false), scope), arguments.subList(1, arguments.size())));
		}
		return targets;
	}

	/**
	 * Methods with the type arguments the type of a receiver gives to the types
	 * that declare them.
	 *
	 * @param methods the methods
	 * @param scope   the receiver
	 * @return the methods, without type arguments if the parser cannot tell them
	 */
	private static List<Candidate> candidates(List<ResolvedMethodDeclaration> methods, Expression scope) {
		List<ResolvedReferenceType> types = new ArrayList<>();
		try {
			ResolvedReferenceType type = (scope instanceof TypeExpr typeExpr ? typeNamed(typeExpr)
					: scope.calculateResolvedType()).asReferenceType();
			types.add(type);
			types.addAll(type.getAllAncestors());
		} catch (RuntimeException | StackOverflowError e) {
			LOG.debug("No type arguments found for {}", scope, e); //$NON-NLS-1$
		}
		return methods.stream().map(method -> new Candidate(method, types.stream()
				.filter(type -> type.getQualifiedName().equals(method.declaringType().getQualifiedName())).findFirst()))
				.toList();
	}

	/**
	 * The methods of the name of a reference on an object of unknown type, without
	 * those that hold the reference. That object is rarely the one the method runs
	 * on, so counting them would report honest code as recursive.
	 *
	 * @param targets   the qualified signatures of the methods of the name
	 * @param reference the method reference
	 * @return the qualified signatures to count
	 */
	private static List<String> withoutTheEnclosingOnes(List<String> targets, MethodReferenceExpr reference) {
		Set<String> enclosing = enclosingSignatures(reference);
		return targets.stream().filter(target -> !enclosing.contains(target)).toList();
	}

	/**
	 * The methods and constructors around a node, those around an anonymous class
	 * included, since a call in it counts for them too. A field initialiser or an
	 * initialiser block stands for every constructor of its class, since each runs
	 * it.
	 *
	 * @param node the node
	 * @return the qualified signatures
	 */
	private static Set<String> enclosingSignatures(Node node) {
		Set<String> signatures = new LinkedHashSet<>();
		Optional<Node> current = node.getParentNode();
		while (current.isPresent()) {
			signatures.addAll(signaturesRunning(current.get()));
			current = current.get().getParentNode();
		}
		return signatures;
	}

	/**
	 * The methods or constructors that run the code of a class member.
	 *
	 * @param member the node, which may be no member at all
	 * @return the qualified signatures, empty if there are none or they are unknown
	 */
	private static List<String> signaturesRunning(Node member) {
		if (member instanceof ConstructorDeclaration constructor) {
			return List.of(signatureOf(constructor));
		}
		try {
			if (member instanceof MethodDeclaration method) {
				return List.of(method.resolve().getQualifiedSignature());
			}
			if ((member instanceof FieldDeclaration || member instanceof InitializerDeclaration)
					&& member.getParentNode().orElse(null) instanceof TypeDeclaration<?> type) {
				return signatures(type.resolve().getConstructors());
			}
		} catch (RuntimeException | StackOverflowError e) {
			LOG.debug("No enclosing method found for {}", member, e); //$NON-NLS-1$
		}
		return List.of();
	}

	/**
	 * The checked methods of a name that take the arguments: on the receiver's type
	 * and its supertypes, or for a call without a receiver on the enclosing types
	 * and theirs, both without overridden methods, and on every type if those have
	 * none or cannot be worked out.
	 *
	 * @param name      the method name
	 * @param arguments the number of arguments, or -1 for any number
	 * @param scope     the receiver, if written
	 * @param callSite  the call site
	 * @return the qualified signatures
	 */
	private List<String> byName(String name, int arguments, Optional<Expression> scope, Node callSite) {
		if (scope.isPresent()) {
			return typesOf(scope.get())
					.map(types -> members(sourceMethods.matching(name, arguments, types),
							types.stream().limit(1).collect(Collectors.toSet())))
					.orElseGet(() -> sourceMethods.matching(name, arguments, null));
		}
		List<String> enclosing = members(sourceMethods.matching(name, arguments, enclosingTypesOf(callSite)),
				typeVariableOwners(callSite));
		return enclosing.isEmpty() ? sourceMethods.matching(name, arguments, null) : enclosing;
	}

	/**
	 * Leaves out the methods that another one of them overrides or hides, and the
	 * static ones of interfaces, which Java does not inherit.
	 *
	 * @param signatures the qualified signatures of methods of one name, found on a
	 *                   type and its supertypes
	 * @param own        the full names of the types whose own methods all count
	 * @return the qualified signatures of the others
	 */
	private List<String> members(List<String> signatures, Set<String> own) {
		List<ResolvedMethodDeclaration> methods = sourceMethods.declarations(signatures).stream()
				.filter(method -> !method.isStatic() || !method.declaringType().isInterface()
						|| own.contains(method.declaringType().getQualifiedName()))
				.toList();
		return signatures(methods.stream()
				.filter(method -> methods.stream().noneMatch(other -> overrides(other, method))).toList());
	}

	/**
	 * Whether a method overrides or hides one of the same name of a supertype. One
	 * of an anonymous class does not count, since it does so for that object only.
	 *
	 * @param method    the method
	 * @param inherited the method that may be overridden
	 * @return true if it surely does
	 */
	private static boolean overrides(ResolvedMethodDeclaration method, ResolvedMethodDeclaration inherited) {
		try {
			String declaring = inherited.declaringType().getQualifiedName();
			boolean named = method.toAst().flatMap(Node::getParentNode).filter(TypeDeclaration.class::isInstance)
					.isPresent();
			return named && inherited.accessSpecifier() != AccessSpecifier.PRIVATE
					&& method.getNumberOfParams() == inherited.getNumberOfParams()
					&& method.declaringType().getAllAncestors().stream()
							.filter(ancestor -> declaring.equals(ancestor.getQualifiedName()))
							.anyMatch(ancestor -> IntStream.range(0, method.getNumberOfParams()).allMatch(
									index -> method.getParam(index).getType().erasure().describe().equals(ancestor
											.useThisTypeParametersOnTheGivenType(inherited.getParam(index).getType())
											.erasure().describe())));
		} catch (RuntimeException | StackOverflowError e) {
			return false;
		}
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
		} catch (RuntimeException | StackOverflowError e) {
			return constructorsOf(creation.getType(), argumentTypes(creation.getArguments()),
					new Site(creation, creation.getAnonymousClassBody().isPresent()));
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
		} catch (RuntimeException | StackOverflowError e) {
			Optional<ConstructorDeclaration> caller = invocation.findAncestor(ConstructorDeclaration.class);
			Optional<Node> type = caller.flatMap(Node::getParentNode);
			if (invocation.isThis()) {
				String self = caller.map(CallTargets::signatureOf).orElse("");
				return type.filter(TypeDeclaration.class::isInstance)
						.map(found -> constructorsOf((TypeDeclaration<?>) found,
								argumentTypes(invocation.getArguments()), new Site(invocation, false)))
						.orElse(List.of()).stream().filter(target -> !target.equals(self)).toList();
			}
			return type.filter(ClassOrInterfaceDeclaration.class::isInstance)
					.map(ClassOrInterfaceDeclaration.class::cast)
					.map(found -> superConstructors(found, invocation.getArguments(), invocation)).orElse(List.of());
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
		} catch (RuntimeException | StackOverflowError e) {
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
	 * @param callSite  where the call is written, or the class for the implicit one
	 * @return the qualified signatures
	 */
	List<String> superConstructors(ClassOrInterfaceDeclaration type, NodeList<Expression> arguments, Node callSite) {
		if (type.isInterface() || type.getExtendedTypes().isEmpty()) {
			return List.of();
		}
		try {
			ResolvedReferenceType written = type.getExtendedTypes().get(0).resolve().asReferenceType();
			ResolvedReferenceTypeDeclaration superclass = written.getTypeDeclaration().orElseThrow();
			return superclass.toAst().isPresent()
					? constructorsAccepting(superclass, Optional.of(written), argumentTypes(arguments),
							new Site(callSite, true))
					: List.of();
		} catch (RuntimeException | StackOverflowError e) {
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
			return constructorsAccepting(type.resolve(), Optional.empty(), List.of(), null).stream().findFirst();
		} catch (RuntimeException | StackOverflowError e) {
			return type.getFullyQualifiedName().map(name -> name + "." + type.getNameAsString() + "()"); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	/**
	 * The constructors of a written type that may take arguments of the given
	 * types.
	 *
	 * @param type      the type, as written at the call site
	 * @param arguments the argument types, each empty if unknown, or null for any
	 * @param site      where the call is written
	 * @return the qualified signatures, empty if the type cannot be found
	 */
	private static List<String> constructorsOf(Type type, List<Optional<ResolvedType>> arguments, Site site) {
		try {
			ResolvedReferenceType written = type.asClassOrInterfaceType().resolve().asReferenceType();
			boolean diamond = type.asClassOrInterfaceType().isUsingDiamondOperator();
			return constructorsAccepting(written.getTypeDeclaration().orElseThrow(),
					Optional.of(written).filter(found -> !diamond), arguments, site);
		} catch (RuntimeException | StackOverflowError e) {
			LOG.debug("No constructor found for {}", type, e); //$NON-NLS-1$
			return List.of();
		}
	}

	/**
	 * The constructors of a declared type that may take arguments of the given
	 * types.
	 *
	 * @param type      the declared type
	 * @param arguments the argument types, each empty if unknown
	 * @param site      where the call is written
	 * @return the qualified signatures, empty if the type cannot be resolved
	 */
	private static List<String> constructorsOf(TypeDeclaration<?> type, List<Optional<ResolvedType>> arguments,
			Site site) {
		try {
			return constructorsAccepting(type.resolve(), Optional.empty(), arguments, site);
		} catch (RuntimeException | StackOverflowError e) {
			LOG.debug("No constructor found for {}", type.getNameAsString(), e); //$NON-NLS-1$
			return List.of();
		}
	}

	/**
	 * The reachable constructors of a type, implicit ones included, that may take
	 * the arguments, as {@link #accepting} picks them.
	 *
	 * @param type      the resolved type
	 * @param written   the type with its type arguments, if written
	 * @param arguments the argument types, each empty if unknown, or null for any
	 * @param site      where the call is written, or null to skip the access check
	 * @return the qualified signatures
	 */
	private static List<String> constructorsAccepting(ResolvedReferenceTypeDeclaration type,
			Optional<ResolvedReferenceType> written, List<Optional<ResolvedType>> arguments, Site site) {
		List<ResolvedConstructorDeclaration> reachable = type.getConstructors().stream()
				.filter(constructor -> site == null || site.reaches(constructor)).toList();
		return arguments == null ? signatures(reachable)
				: accepting(reachable.stream().map(constructor -> new Candidate(constructor, written)).toList(),
						arguments);
	}

	/**
	 * The methods or constructors that may take the arguments. Java's phases are
	 * tried in turn; the first that surely takes some gives its most specific ones,
	 * but an unsure phase gives all that may.
	 *
	 * @param reachable the ones to choose from
	 * @param arguments the argument types, each empty if unknown
	 * @return the qualified signatures
	 */
	private static List<String> accepting(List<Candidate> reachable, List<Optional<ResolvedType>> arguments) {
		List<Candidate> candidates = reachable.stream().filter(
				constructor -> SourceMethods.takes(constructor.parameters(), constructor.varargs(), arguments.size()))
				.filter(constructor -> accepts(constructor, arguments)).toList();
		for (int phase = 1; phase <= VARARGS_PHASE; phase++) {
			int current = phase;
			List<Fit> fits = reachable.stream().map(constructor -> applicable(constructor, arguments, current))
					.toList();
			if (fits.contains(Fit.MAYBE)) {
				return signaturesOf(candidates);
			}
			List<Candidate> sure = IntStream.range(0, reachable.size()).filter(index -> fits.get(index) == Fit.YES)
					.mapToObj(reachable::get).toList();
			if (!sure.isEmpty()) {
				return signaturesOf(mostSpecific(sure, arguments.size(), phase == VARARGS_PHASE));
			}
		}
		return signaturesOf(candidates);
	}

	/**
	 * The qualified signatures of candidates.
	 *
	 * @param candidates the candidates
	 * @return their qualified signatures
	 */
	private static List<String> signaturesOf(List<Candidate> candidates) {
		return signatures(candidates.stream().map(Candidate::declaration).toList());
	}

	/**
	 * The qualified signatures of methods or constructors.
	 *
	 * @param constructors the methods or constructors
	 * @return their qualified signatures
	 */
	private static List<String> signatures(List<? extends ResolvedMethodLikeDeclaration> constructors) {
		return constructors.stream().map(ResolvedMethodLikeDeclaration::getQualifiedSignature).toList();
	}

	/**
	 * The methods or constructors no other one of the list is more specific than,
	 * as Java's choice among those that all take the arguments.
	 *
	 * @param constructors the ones that take the arguments
	 * @param arguments    the number of arguments
	 * @param expanded     whether they take them with varargs expanded
	 * @return the most specific ones
	 */
	private static List<Candidate> mostSpecific(List<Candidate> constructors, int arguments, boolean expanded) {
		return constructors.stream()
				.filter(constructor -> constructors.stream().noneMatch(
						other -> other != constructor && moreSpecific(other, constructor, arguments, expanded)
								&& !moreSpecific(constructor, other, arguments, expanded)))
				.toList();
	}

	/**
	 * Whether every parameter of one constructor surely fits the parameter of the
	 * other at the same place, a varargs parameter standing for as many of its
	 * elements as needed, so that Java prefers the first.
	 *
	 * @param first     the constructor that may be more specific
	 * @param second    the other constructor
	 * @param arguments the number of arguments
	 * @param expanded  whether both take the arguments with varargs expanded
	 * @return true if the first is at least as specific
	 */
	private static boolean moreSpecific(Candidate first, Candidate second, int arguments, boolean expanded) {
		int places = expanded ? Math.max(Math.max(first.parameters(), second.parameters()), arguments)
				: first.parameters();
		return (expanded || first.parameters() == second.parameters()) && IntStream.range(0, places).allMatch(index -> {
			try {
				return strictFit(parameterAt(second, index, expanded), parameterAt(first, index, expanded)) == Fit.YES;
			} catch (RuntimeException | StackOverflowError e) {
				return false;
			}
		});
	}

	/**
	 * The type of a constructor's parameter at a place; with varargs expanded, a
	 * place at or after the varargs parameter has the type of its elements.
	 *
	 * @param constructor the constructor
	 * @param index       the place
	 * @param expanded    whether varargs are expanded
	 * @return the parameter type
	 */
	private static ResolvedType parameterAt(Candidate constructor, int index, boolean expanded) {
		int last = constructor.parameters() - 1;
		if (expanded && index >= last) {
			return constructor.parameter(last).asArrayType().getComponentType();
		}
		return constructor.parameter(index);
	}

	/**
	 * Whether a constructor may accept the arguments: each known argument type of a
	 * reference type must fit its fixed parameter; an unknown type, a primitive
	 * type or a failed check counts as a fit.
	 *
	 * @param constructor the constructor
	 * @param arguments   the argument types, each empty if unknown
	 * @return whether the arguments may fit
	 */
	private static boolean accepts(Candidate constructor, List<Optional<ResolvedType>> arguments) {
		int fixed = constructor.varargs() ? constructor.parameters() - 1 : constructor.parameters();
		return IntStream.range(0, Math.min(fixed, arguments.size())).allMatch(index -> {
			try {
				return arguments.get(index)
						.map(argument -> argument.isPrimitive() || constructor.parameter(index).isPrimitive()
								|| constructor.parameter(index).isAssignableBy(argument))
						.orElse(true);
			} catch (RuntimeException | StackOverflowError e) {
				return true;
			}
		});
	}

	/**
	 * Whether a constructor surely, surely not or maybe takes the arguments in one
	 * of Java's three phases: without boxing, with boxing, and with varargs
	 * expanded, where each extra argument must fit the varargs element type.
	 *
	 * @param constructor the constructor
	 * @param arguments   the argument types, each empty if unknown
	 * @param phase       1, 2 or 3
	 * @return whether it takes them in that phase
	 */
	private static Fit applicable(Candidate constructor, List<Optional<ResolvedType>> arguments, int phase) {
		int parameters = constructor.parameters();
		boolean expanded = phase == VARARGS_PHASE;
		boolean arityFits = expanded ? constructor.varargs() && arguments.size() >= parameters - 1
				: arguments.size() == parameters;
		Fit fit = arityFits ? Fit.YES : Fit.NO;
		for (int index = 0; fit != Fit.NO && index < arguments.size(); index++) {
			fit = fit.and(argumentFit(constructor, arguments.get(index), index, phase));
		}
		return fit;
	}

	/**
	 * Whether one argument fits its parameter in a phase, maybe if its type is
	 * unknown or the check fails.
	 *
	 * @param constructor the constructor
	 * @param argument    the argument type, empty if unknown
	 * @param index       the argument's place
	 * @param phase       1, 2 or 3
	 * @return whether it fits
	 */
	private static Fit argumentFit(Candidate constructor, Optional<ResolvedType> argument, int index, int phase) {
		if (argument.isEmpty()) {
			return Fit.MAYBE;
		}
		try {
			ResolvedType parameter = parameterAt(constructor, index, phase == VARARGS_PHASE);
			return phase == 1 ? strictFit(parameter, argument.get()) : looseFit(parameter, argument.get());
		} catch (RuntimeException | StackOverflowError e) {
			return Fit.MAYBE;
		}
	}

	/**
	 * Whether an argument fits a parameter without boxing: the same or a widened
	 * primitive type, or a subtype.
	 *
	 * @param parameter the parameter type
	 * @param argument  the argument type
	 * @return whether it fits
	 */
	private static Fit strictFit(ResolvedType parameter, ResolvedType argument) {
		if (parameter.isPrimitive() && argument.isPrimitive()) {
			return widens(argument.describe(), parameter.describe()) ? Fit.YES : Fit.NO;
		}
		if (parameter.isPrimitive() || argument.isPrimitive()) {
			return Fit.NO;
		}
		return subtypeFit(parameter, argument);
	}

	/**
	 * Whether an argument fits a parameter with boxing allowed: a wrapper unboxes
	 * and may then widen, and a primitive boxes into its wrapper class, which must
	 * then be a subtype of the parameter.
	 *
	 * @param parameter the parameter type
	 * @param argument  the argument type
	 * @return whether it fits
	 */
	private static Fit looseFit(ResolvedType parameter, ResolvedType argument) {
		if (parameter.isPrimitive() && argument.isReferenceType()) {
			String unboxed = UNBOXED.get(argument.asReferenceType().getQualifiedName());
			return unboxed != null && widens(unboxed, parameter.describe()) ? Fit.YES : Fit.NO;
		}
		if (!parameter.isPrimitive() && argument.isPrimitive()) {
			return subtypeFit(parameter, new ReferenceTypeImpl(JDK_TYPES.solveType(BOXED.get(argument.describe()))));
		}
		if (parameter.isPrimitive() || argument.isPrimitive()) {
			return strictFit(parameter, argument);
		}
		return subtypeFit(parameter, argument);
	}

	/**
	 * Whether a reference type is a subtype of a parameter type. Where type
	 * variables or wildcards are involved, the parser does not always judge right,
	 * so the types without them must fit, and its negative answer means maybe.
	 *
	 * @param parameter the parameter type
	 * @param argument  the argument type
	 * @return whether it fits
	 */
	private static Fit subtypeFit(ResolvedType parameter, ResolvedType argument) {
		boolean generic = isGeneric(parameter) || isGeneric(argument);
		if (generic && !parameter.erasure().isAssignableBy(argument.erasure())) {
			return Fit.NO;
		}
		if (parameter.isAssignableBy(argument)) {
			return Fit.YES;
		}
		return generic ? Fit.MAYBE : Fit.NO;
	}

	/**
	 * Whether a type is or holds a type variable, a wildcard or type arguments.
	 *
	 * @param type the type
	 * @return true if it is generic in any of these ways
	 */
	private static boolean isGeneric(ResolvedType type) {
		if (type.isArray()) {
			return isGeneric(type.asArrayType().getComponentType());
		}
		return type.isTypeVariable() || type.isWildcard()
				|| type.isReferenceType() && !type.asReferenceType().typeParametersValues().isEmpty();
	}

	/**
	 * Whether a primitive type is the same as or widens to another without a cast.
	 *
	 * @param from the argument's primitive type
	 * @param to   the parameter's primitive type
	 * @return true for the same type or a widening primitive conversion
	 */
	private static boolean widens(String from, String to) {
		return from.equals(to) || WIDENINGS.getOrDefault(from, Set.of()).contains(to);
	}

	/**
	 * The types of the arguments of a call, each empty where the parser cannot work
	 * it out.
	 *
	 * @param arguments the arguments
	 * @return their types
	 */
	private static List<Optional<ResolvedType>> argumentTypes(NodeList<Expression> arguments) {
		return arguments.stream().map(argument -> {
			try {
				return Optional.of(argument.calculateResolvedType());
			} catch (RuntimeException | StackOverflowError e) {
				return Optional.<ResolvedType>empty();
			}
		}).toList();
	}

	/**
	 * The parameter types of the method of the interface a reference is turned
	 * into, such as none for a {@code Supplier}, or null if unknown.
	 *
	 * @param reference the method or constructor reference
	 * @return the argument types it is called with, or null for any
	 */
	private List<Optional<ResolvedType>> argumentTypesOf(MethodReferenceExpr reference) {
		Stream<Supplier<Optional<ResolvedType>>> targets = Stream.of(() -> writtenTarget(reference),
				() -> lambdaReturning(reference).isPresent() ? Optional.empty()
						: Optional.of(reference.calculateResolvedType()),
				() -> targetInConstructor(reference), () -> targetInContainer(reference),
				() -> targetInMethod(reference));
		Set<String> declaring = typeVariableOwners(reference);
		return targets.map(target -> argumentTypesOf(target, declaring)).filter(Objects::nonNull).findFirst()
				.orElse(null);
	}

	/**
	 * The classes, methods and constructors around a node, whose type variables are
	 * known there.
	 *
	 * @param node the node
	 * @return their qualified names or signatures
	 */
	private static Set<String> typeVariableOwners(Node node) {
		Set<String> owners = new LinkedHashSet<>();
		Optional<Node> current = node.getParentNode();
		while (current.isPresent()) {
			try {
				if (current.get() instanceof TypeDeclaration<?> type) {
					owners.add(type.resolve().getQualifiedName());
				} else if (current.get() instanceof MethodDeclaration method) {
					owners.add(method.resolve().getQualifiedSignature());
				} else if (current.get() instanceof ConstructorDeclaration constructor) {
					owners.add(constructor.resolve().getQualifiedSignature());
				}
			} catch (RuntimeException | StackOverflowError e) {
				LOG.debug("Left out the type variables of an unresolved declaration", e); //$NON-NLS-1$
			}
			current = current.get().getParentNode();
		}
		return owners;
	}

	/**
	 * The parameter types of the method of an interface.
	 *
	 * @param target finds the interface
	 * @param owners what declares the type variables known at the reference
	 * @return the parameter types, each empty if unknown, or null if there is no
	 *         such interface
	 */
	private static List<Optional<ResolvedType>> argumentTypesOf(Supplier<Optional<ResolvedType>> target,
			Set<String> owners) {
		try {
			ResolvedType found = target.get().orElseThrow();
			return functionalMethod(found).map(method -> method.getParamTypes().stream().map(
					type -> withoutWildcard(found.asReferenceType().useThisTypeParametersOnTheGivenType(type), owners))
					.toList()).orElse(null);
		} catch (RuntimeException | StackOverflowError e) {
			return null;
		}
	}

	/**
	 * The type the code around an expression turns it into, where it is written
	 * there: the type of the variable it is assigned to, of a cast, of the elements
	 * of an array or of what the method or lambda around it returns, also through
	 * brackets, {@code ? :} and {@code switch}.
	 *
	 * @param expression the expression, such as a method reference
	 * @return the type, or empty if it is not written there
	 */
	private static Optional<ResolvedType> writtenTarget(Expression expression) {
		if (expression instanceof MethodReferenceExpr reference && reference.getScope() instanceof CastExpr cast) {
			return castTarget(cast.getType());
		}
		Node around = aroundValue(expression);
		if (around instanceof AssignExpr assignment) {
			return Optional.of(assignment.getTarget().calculateResolvedType());
		}
		if (around instanceof CastExpr cast) {
			return castTarget(cast.getType());
		}
		if (around instanceof VariableDeclarator variable) {
			return variable.getType().isVarType() ? Optional.empty() : Optional.of(variable.getType().resolve());
		}
		if (around instanceof ArrayCreationExpr creation) {
			ResolvedType type = creation.getElementType().resolve();
			for (int level = 0; level < creation.getLevels().size(); level++) {
				type = new ResolvedArrayType(type);
			}
			return Optional.of(type);
		}
		if (around instanceof ArrayInitializerExpr array) {
			return writtenTarget(array).map(type -> type.asArrayType().getComponentType());
		}
		Optional<LambdaExpr> lambda = lambdaReturning(expression);
		if (lambda.isPresent()) {
			return writtenTarget(lambda.get()).flatMap(type -> functionalMethod(type)
					.map(method -> type.asReferenceType().useThisTypeParametersOnTheGivenType(method.returnType())));
		}
		return around instanceof ReturnStmt
				? around.findAncestor(MethodDeclaration.class).map(method -> method.getType().resolve())
				: Optional.empty();
	}

	/**
	 * The node that uses the value of an expression, past brackets, {@code ? :} and
	 * {@code switch}, which only hand it on.
	 *
	 * @param expression the expression
	 * @return the node, or null if there is none
	 */
	private static Node aroundValue(Expression expression) {
		Node around = expression.getParentNode().orElse(null);
		while (around != null) {
			Node parent = around.getParentNode().orElse(null);
			if (around instanceof YieldStmt) {
				around = around.findAncestor(SwitchExpr.class).orElse(null);
			} else if (around instanceof ExpressionStmt && parent instanceof SwitchEntry) {
				around = parent;
			} else if (!(around instanceof EnclosedExpr || around instanceof ConditionalExpr
					|| around instanceof SwitchEntry || around instanceof SwitchExpr)) {
				return around;
			} else {
				around = parent;
			}
		}
		return null;
	}

	/**
	 * The lambda an expression is the result of.
	 *
	 * @param expression the expression
	 * @return the lambda, or empty if the expression is no result of one
	 */
	private static Optional<LambdaExpr> lambdaReturning(Expression expression) {
		Node around = aroundValue(expression);
		if (around instanceof ExpressionStmt) {
			return around.getParentNode().filter(LambdaExpr.class::isInstance).map(LambdaExpr.class::cast);
		}
		if (!(around instanceof ReturnStmt)) {
			return Optional.empty();
		}
		Node returning = around;
		while (returning != null && !(returning instanceof LambdaExpr) && !(returning instanceof MethodDeclaration)) {
			returning = returning.getParentNode().orElse(null);
		}
		return Optional.ofNullable(returning).filter(LambdaExpr.class::isInstance).map(LambdaExpr.class::cast);
	}

	/**
	 * The interface a container is declared to hold, for an expression handed to a
	 * library method that builds it, as in {@code Map.of("f", this::f)} for a
	 * {@code Map<String, IntUnaryOperator>}, also inside
	 * {@code new TreeMap<>(...)}.
	 *
	 * @param expression the argument
	 * @return the only interface with one method among the type arguments of the
	 *         container, or empty
	 */
	private Optional<ResolvedType> targetInContainer(Expression expression) {
		Node around = aroundValue(expression);
		boolean builds = around instanceof MethodCallExpr method
				? sourceMethods.matching(method.getNameAsString(), -1, null).isEmpty()
				: around instanceof ObjectCreationExpr creation && creation.getType().isUsingDiamondOperator();
		if (!builds) {
			return Optional.empty();
		}
		Expression call = (Expression) around;
		Optional<ResolvedType> outer = targetInContainer(call);
		if (outer.isPresent()) {
			return outer;
		}
		List<ResolvedType> held = writtenTarget(call).filter(ResolvedType::isReferenceType)
				.filter(type -> functionalMethod(type).isEmpty())
				.map(type -> type.asReferenceType().typeParametersValues()).orElse(List.of()).stream()
				.filter(type -> functionalMethod(type).isPresent()).toList();
		return held.size() == 1 ? Optional.of(held.get(0)) : Optional.empty();
	}

	/**
	 * The interface a constructor takes, for an expression handed to it in
	 * {@code new}, {@code this(...)} or {@code super(...)}.
	 *
	 * @param expression the argument
	 * @return the only interface with one method the constructors with that many
	 *         parameters take there, or empty
	 */
	private static Optional<ResolvedType> targetInConstructor(Expression expression) {
		Node around = aroundValue(expression);
		if (!(around instanceof NodeWithArguments<?> call)) {
			return Optional.empty();
		}
		ResolvedReferenceType created;
		if (around instanceof ObjectCreationExpr creation) {
			created = creation.getType().resolve().asReferenceType();
		} else if (around instanceof ExplicitConstructorInvocationStmt invocation && !invocation.isThis()) {
			created = invocation.findAncestor(ClassOrInterfaceDeclaration.class).orElseThrow().getExtendedTypes().get(0)
					.resolve().asReferenceType();
		} else if (around instanceof ExplicitConstructorInvocationStmt invocation) {
			created = new ReferenceTypeImpl(
					((TypeDeclaration<?>) invocation.findAncestor(TypeDeclaration.class).orElseThrow()).resolve());
		} else {
			return Optional.empty();
		}
		return onlyInterface(created, created.getTypeDeclaration().orElseThrow().getConstructors(), call, expression);
	}

	/**
	 * The interface a method of an object takes, for an argument whose call the
	 * parser cannot work out, as on a {@code Collection<? extends E>}.
	 *
	 * @param expression the argument
	 * @return the only interface with one method the methods of that name and with
	 *         that many parameters take there, or empty
	 */
	private static Optional<ResolvedType> targetInMethod(Expression expression) {
		if (!(aroundValue(expression) instanceof MethodCallExpr call) || call.getScope().isEmpty()) {
			return Optional.empty();
		}
		ResolvedReferenceType receiver = call.getScope().get().calculateResolvedType().asReferenceType();
		return Stream.concat(Stream.of(receiver), receiver.getAllAncestors().stream())
				.map(type -> onlyInterface(type,
						type.getTypeDeclaration().orElseThrow().getDeclaredMethods().stream()
								.filter(method -> method.getName().equals(call.getNameAsString())).toList(),
						call, expression))
				.flatMap(Optional::stream).findFirst();
	}

	/**
	 * The interface with one method that constructors or methods take at the place
	 * of an argument.
	 *
	 * @param declaring  the type that declares them
	 * @param candidates the constructors or methods
	 * @param call       the call
	 * @param expression the argument, or a part of it
	 * @return the interface, or empty if there is none or more than one
	 */
	private static Optional<ResolvedType> onlyInterface(ResolvedReferenceType declaring,
			Collection<? extends ResolvedMethodLikeDeclaration> candidates, NodeWithArguments<?> call,
			Expression expression) {
		NodeList<Expression> arguments = call.getArguments();
		int place = IntStream.range(0, arguments.size())
				.filter(index -> arguments.get(index) == expression || arguments.get(index).isAncestorOf(expression))
				.findFirst().orElseThrow();
		Map<String, ResolvedType> interfaces = candidates.stream()
				.filter(candidate -> SourceMethods.takes(candidate.getNumberOfParams(),
						candidate.hasVariadicParameter(), arguments.size()))
				.map(candidate -> parameterAt(new Candidate(candidate, Optional.of(declaring)), place,
						candidate.hasVariadicParameter()))
				.filter(type -> functionalMethod(type).isPresent())
				.collect(Collectors.toMap(ResolvedType::describe, type -> type, (first, second) -> first));
		return interfaces.size() == 1 ? interfaces.values().stream().findFirst() : Optional.empty();
	}

	/**
	 * The method of a functional interface. For a type such as {@code List}, the
	 * parser gives none or throws, depending on the order it reads the methods in.
	 *
	 * @param type the type
	 * @return the method, or empty if the type is no functional interface
	 */
	private static Optional<MethodUsage> functionalMethod(ResolvedType type) {
		try {
			return FunctionalInterfaceLogic.getFunctionalMethod(type);
		} catch (UnsupportedOperationException e) {
			LOG.debug("No functional interface: {}", type, e); //$NON-NLS-1$
			return Optional.empty();
		}
	}

	/**
	 * The type a cast gives a reference; of several joined by {@code &}, the one
	 * with a method to call.
	 *
	 * @param type the type in the cast
	 * @return the type, or empty if none has such a method
	 */
	private static Optional<ResolvedType> castTarget(Type type) {
		if (!type.isIntersectionType()) {
			return Optional.of(type.resolve());
		}
		return type.asIntersectionType().getElements().stream().map(ReferenceType::resolve)
				.filter(element -> functionalMethod(element).isPresent()).findFirst();
	}

	/**
	 * A parameter type of a functional interface with a wildcard replaced by its
	 * bound, or empty for an unbounded wildcard or a type variable declared
	 * elsewhere, whose type is unknown.
	 *
	 * @param type   the parameter type
	 * @param owners what declares the type variables known at the reference
	 * @return the type to match arguments against, or empty
	 */
	private static Optional<ResolvedType> withoutWildcard(ResolvedType type, Set<String> owners) {
		if (type.isTypeVariable() && !owners.contains(type.asTypeParameter().getContainerQualifiedName())) {
			return Optional.empty();
		}
		if (!type.isWildcard()) {
			return Optional.of(type);
		}
		return type.asWildcard().isBounded() ? withoutWildcard(type.asWildcard().getBoundedType(), owners)
				: Optional.empty();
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
			return Optional.of(
					namesOf(scope instanceof TypeExpr typeExpr ? typeNamed(typeExpr) : scope.calculateResolvedType()));
		} catch (RuntimeException | StackOverflowError e) {
			return Optional.empty();
		}
	}

	/**
	 * The full names of a type and of all its supertypes. A type variable has those
	 * of its bounds.
	 *
	 * @param type the type
	 * @return the type names
	 */
	private static Set<String> namesOf(ResolvedType type) {
		Set<String> names = new LinkedHashSet<>();
		if (type.isTypeVariable()) {
			names.add(Object.class.getName());
			type.asTypeParameter().getBounds().forEach(bound -> names.addAll(namesOf(bound.getType())));
			return names;
		}
		names.add(type.asReferenceType().getQualifiedName());
		type.asReferenceType().getAllAncestors().forEach(ancestor -> names.add(ancestor.getQualifiedName()));
		return names;
	}

	/**
	 * Whether what stands before the {@code ::} names a type. The parser reads any
	 * name there as a type, but a variable of that name comes first in Java.
	 *
	 * @param scope the name
	 * @return true if there is such a type and no such variable
	 */
	private static boolean namesType(TypeExpr scope) {
		try {
			scope.getType().resolve();
		} catch (RuntimeException | StackOverflowError e) {
			return false;
		}
		if (!(scope.getType() instanceof ClassOrInterfaceType first)) {
			return true;
		}
		while (first.getScope().isPresent()) {
			first = first.getScope().get();
		}
		try {
			at(scope, new NameExpr(first.getNameAsString()), NameExpr::resolve);
			return false;
		} catch (RuntimeException | StackOverflowError e) {
			return true;
		}
	}

	/**
	 * The type a name before the {@code ::} stands for, or the type of the variable
	 * of that name if there is one.
	 *
	 * @param scope the name
	 * @return the type
	 */
	private static ResolvedType typeNamed(TypeExpr scope) {
		if (namesType(scope)) {
			return scope.getType().resolve();
		}
		return at(scope, variableNamed(scope.getType().asClassOrInterfaceType()), Expression::calculateResolvedType);
	}

	/**
	 * Looks up a name as if it stood at the place of another node.
	 *
	 * @param <E>    the kind of name
	 * @param <R>    what it is looked up as
	 * @param place  the node
	 * @param name   the name, not part of the source
	 * @param lookUp the look-up
	 * @return its result
	 */
	private static <E extends Expression, R> R at(Node place, E name, Function<E, R> lookUp) {
		name.setParentNode(place.getParentNode().orElse(null));
		try {
			return lookUp.apply(name);
		} finally {
			name.setParentNode(null);
		}
	}

	/**
	 * A name the parser read as a type, read as a variable or field instead.
	 *
	 * @param name the name, such as {@code System.out}
	 * @return the expression
	 */
	private static Expression variableNamed(ClassOrInterfaceType name) {
		return name.getScope()
				.<Expression>map(scope -> new FieldAccessExpr(variableNamed(scope), name.getNameAsString()))
				.orElseGet(() -> new NameExpr(name.getNameAsString()));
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
		} catch (RuntimeException | StackOverflowError e) {
			LOG.debug("No supertypes found for {}", type.getNameAsString(), e); //$NON-NLS-1$
		}
	}

	/**
	 * Whether a constructor takes the arguments: surely, surely not, or maybe.
	 */
	private enum Fit {
		/** It surely takes them. */
		YES,
		/** It surely does not. */
		NO,
		/** It cannot be told. */
		MAYBE;

		/**
		 * The fit of two parts together: no if either is no, else maybe if either is
		 * maybe.
		 *
		 * @param other the other part
		 * @return the combined fit
		 */
		Fit and(Fit other) {
			if (this == NO || other == NO) {
				return NO;
			}
			return this == MAYBE || other == MAYBE ? MAYBE : YES;
		}
	}

	/**
	 * A method or constructor to choose from.
	 *
	 * @param declaration the method or constructor
	 * @param declaring   the type that declares it with its type arguments, if
	 *                    known
	 */
	private record Candidate(ResolvedMethodLikeDeclaration declaration, Optional<ResolvedReferenceType> declaring) {

		/**
		 * How many parameters it has.
		 *
		 * @return the number of parameters
		 */
		int parameters() {
			return declaration.getNumberOfParams();
		}

		/**
		 * Whether its last parameter is varargs.
		 *
		 * @return true if it is
		 */
		boolean varargs() {
			return declaration.hasVariadicParameter();
		}

		/**
		 * The type of a parameter, with the type arguments in place of the type
		 * variables. A type variable stays for a raw type and for a wildcard.
		 *
		 * @param index the place
		 * @return the parameter type
		 */
		ResolvedType parameter(int index) {
			ResolvedType type = declaration.getParam(index).getType();
			return declaring.filter(found -> !found.isRawType())
					.map(found -> found.useThisTypeParametersOnTheGivenType(type)).filter(bound -> !bound.isWildcard())
					.orElse(type);
		}
	}

	/**
	 * Where a call is written, to tell which constructors and methods it may reach
	 * under Java's access rules.
	 *
	 * @param node     the call site
	 * @param viaSuper whether it may use inheritance, which reaches protected ones
	 *                 too, as super(...), an anonymous class or a method does
	 */
	private record Site(Node node, boolean viaSuper) {

		/**
		 * Whether the call site may reach a constructor or method: a public one and one
		 * of an interface always, unless private, one without modifier from the same
		 * package, a protected one from there or through a superclass call, a private
		 * one only within its own file's class.
		 *
		 * @param constructor the constructor or method
		 * @return false only if Java surely forbids the call
		 */
		boolean reaches(ResolvedMethodLikeDeclaration constructor) {
			try {
				AccessSpecifier access = constructor.accessSpecifier();
				if (access == AccessSpecifier.PUBLIC
						|| access != AccessSpecifier.PRIVATE && constructor.declaringType().isInterface()) {
					return true;
				}
				String callPackage = node.findCompilationUnit().flatMap(CompilationUnit::getPackageDeclaration)
						.map(declaration -> declaration.getNameAsString()).orElse("");
				boolean samePackage = constructor.declaringType().getPackageName().equals(callPackage);
				if (access == AccessSpecifier.NONE) {
					return samePackage;
				}
				if (access == AccessSpecifier.PROTECTED) {
					return samePackage || viaSuper;
				}
				Optional<String> declaringTop = constructor.declaringType().toAst().flatMap(Site::topLevelName);
				return declaringTop.isPresent() && declaringTop.equals(topLevelName(node));
			} catch (RuntimeException | StackOverflowError e) {
				return true;
			}
		}

		/**
		 * The full name of the top-level class a node is written in.
		 *
		 * @param node the node
		 * @return the full name, if there is one
		 */
		private static Optional<String> topLevelName(Node node) {
			Optional<Node> current = Optional.of(node);
			Optional<String> name = Optional.empty();
			while (current.isPresent()) {
				if (current.get() instanceof TypeDeclaration<?> type && type.isTopLevelType()) {
					name = type.getFullyQualifiedName();
				}
				current = current.get().getParentNode();
			}
			return name;
		}
	}
}
