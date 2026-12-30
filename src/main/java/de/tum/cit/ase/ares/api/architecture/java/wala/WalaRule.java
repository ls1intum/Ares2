package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;

import com.ibm.wala.classLoader.BytecodeClass;
import com.ibm.wala.classLoader.CallSiteReference;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.ShrikeClass;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.shrike.shrikeCT.ClassReader;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.shrike.shrikeCT.SourceFileReader;
import com.ibm.wala.ssa.SSAAbstractInvokeInstruction;
import com.ibm.wala.ssa.SymbolTable;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeName;
import com.ibm.wala.types.TypeReference;
import com.ibm.wala.util.collections.Iterator2Iterable;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;

import de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher;
import de.tum.cit.ase.ares.api.architecture.java.archunit.CurrentThreadInterrupt;
import de.tum.cit.ase.ares.api.architecture.java.archunit.HarmlessCloseOperation;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;

public class WalaRule {

	/** The method that interrupts a thread. */
	private static final String INTERRUPT_METHOD = "java.lang.Thread.interrupt()";

	/** The method that returns the thread running it. */
	private static final String CURRENT_THREAD_METHOD = "java.lang.Thread.currentThread()";

	/** The method that sets what happens when the user closes a window. */
	private static final String CLOSE_OPERATION_METHOD = "javax.swing.JFrame.setDefaultCloseOperation(int)";

	/**
	 * The largest close operation that cannot end the program: 0 does nothing, 1
	 * hides the window and 2 closes it, while 3 ends the program.
	 */
	private static final int LARGEST_HARMLESS_CLOSE_OPERATION = 2;

	final String ruleName;
	final Set<String> forbiddenMethods;

	public WalaRule(String ruleName, Set<String> forbiddenMethods) {
		this.ruleName = ruleName;
		this.forbiddenMethods = forbiddenMethods;
	}

	public void check(CallGraph cg) {
		check(cg, Set.of());
	}

	/**
	 * Runs the rule, exempting the allow-listed classes: a violation is reported
	 * ONLY when some non-allowed student frame can reach the forbidden API directly
	 * (or through a project-helper frame that is not a transitive-JDK false
	 * positive). If every student frame that reaches the sink is allow-listed, the
	 * sink is exempt. An empty allow-list reproduces the original behaviour.
	 * <p>
	 * Implemented as reverse reachability per forbidden sink rather than a single
	 * forward DFS. The previous {@link CustomDFSPathFinder} marked nodes globally
	 * visited and therefore reported each sink on exactly one path, so an
	 * allow-listed or false-positive caller discovered first could permanently mask
	 * a genuine violation by a different caller of the same sink. By examining
	 * every forbidden sink and every distinct nearest-student approach to it, that
	 * masking cannot occur, while the per-path classification
	 * ({@link WalaPathClassification}) is preserved exactly.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param cg             the call graph to analyse, must not be null
	 * @param allowedClasses the classes exempt from the rule, must not be null
	 */
	public void check(CallGraph cg, Set<ClassPermission> allowedClasses) {
		Set<CGNode> entryReachable = forwardReachableFromEntrypoints(cg);
		if (entryReachable.isEmpty()) {
			throw new SecurityException(Messages.localized("security.architecture.wala.entrypoints.empty", ruleName));
		}
		// Collect every forbidden sink in the call graph. Sorting by signature keeps
		// the reported violation deterministic across JVM runs (WALA's node iteration
		// order depends on per-JVM identity hashes).
		List<CGNode> sinks = new ArrayList<>();
		for (CGNode node : cg) {
			if (node != null && isForbidden(node)) {
				sinks.add(node);
			}
		}
		if (sinks.isEmpty()) {
			return;
		}
		sinks.sort(Comparator.comparing(n -> n.getMethod().getSignature()));

		for (CGNode sink : sinks) {
			if (!entryReachable.contains(sink)) {
				continue;
			}
			// Evaluate each distinct nearest-student approach to this sink as it is
			// discovered and throw on the first genuine, non-exempt violation, so a real
			// violation among the explored approaches is never masked by an exempt one.
			evaluateSink(cg, sink, allowedClasses, entryReachable);
		}
	}

	/**
	 * Checks direct bytecode accesses before the transitive WALA walk. WALA may
	 * omit an interface call node when dispatch resolves to an internal JDK
	 * implementation, particularly for woven calls such as
	 * {@code Collection.parallelStream()}. ArchUnit's imported access model retains
	 * the API target written in the bytecode, so this complementary pass prevents a
	 * direct forbidden call from disappearing from the WALA result.
	 *
	 * @param javaClasses    imported classes under analysis
	 * @param allowedClasses classes exempted by the policy
	 */
	public void checkDirectAccesses(JavaClasses javaClasses, Set<ClassPermission> allowedClasses) {
		checkDirectAccesses(javaClasses, allowedClasses, null);
	}

	/**
	 * Checks direct calls, resolving missing targets through WALA and rejecting
	 * unresolved targets.
	 *
	 * @param javaClasses    imported classes under analysis
	 * @param allowedClasses classes exempted by the policy
	 * @param classHierarchy WALA's static class hierarchy, or {@code null} when no
	 *                       fallback is available
	 */
	public void checkDirectAccesses(JavaClasses javaClasses, Set<ClassPermission> allowedClasses,
			IClassHierarchy classHierarchy) {
		javaClasses.stream().flatMap(javaClass -> javaClass.getAccessesFromSelf().stream())
				.sorted(Comparator
						.<JavaAccess<?>, String>comparing(
								access -> access.getOrigin().getFullName() + "->" + access.getTarget().getFullName())
						.thenComparing(JavaAccess::getLineNumber))
				.filter(access -> !ClassPermission.isAllowedClass(access.getOriginOwner().getFullName(),
						allowedClasses))
				.filter(access -> isDirectlyForbidden(access, classHierarchy)).findFirst()
				.ifPresent(this::throwDirectAccessViolation);
	}

	private boolean isDirectlyForbidden(JavaAccess<?> access, IClassHierarchy classHierarchy) {
		if (ForbiddenMethodMatcher.isStandardAllowed(access.getTarget().getFullName())
				|| CurrentThreadInterrupt.isMadeBy(access) || HarmlessCloseOperation.isSetBy(access)) {
			return false;
		}
		Set<String> targets = new HashSet<>();
		targets.add(access.getTarget().getFullName());
		access.getTarget().resolveMember().ifPresent(member -> targets.add(member.getFullName()));
		if (forbiddenMethods.stream().anyMatch(
				forbidden -> targets.stream().anyMatch(target -> matchesForbiddenMethod(target, forbidden)))) {
			return true;
		}
		return forbiddenMethods.stream()
				.anyMatch(forbidden -> matchesInheritedTarget(access, forbidden, classHierarchy))
				|| matchesInheritedImplementation(access, classHierarchy);
	}

	/**
	 * Tells whether a call on a type the student wrote can run a forbidden method
	 * that a class behind that type inherits.
	 *
	 * @param access         the access to check
	 * @param classHierarchy WALA's class hierarchy, or {@code null} if there is
	 *                       none
	 * @return {@code true} if it can
	 * @throws SecurityException if a class hierarchy cannot be classified
	 */
	private boolean matchesInheritedImplementation(JavaAccess<?> access, IClassHierarchy classHierarchy) {
		return classHierarchy == null ? ForbiddenMethodMatcher.matchesInheritedImplementation(access, forbiddenMethods)
				: ForbiddenMethodMatcher.matchesInheritedImplementation(access, forbiddenMethods,
						new WalaClasses(classHierarchy));
	}

	/**
	 * Looks classes up in WALA's class hierarchy.
	 *
	 * @param classHierarchy WALA's class hierarchy
	 */
	private record WalaClasses(IClassHierarchy classHierarchy) implements ForbiddenMethodMatcher.UnknownClasses {

		/** Decides with the class and its superclasses, as WALA read them. */
		@Override
		public boolean inherits(String className, String forbiddenOwner) {
			return matchesUsingWalaHierarchy(className, forbiddenOwner, classHierarchy);
		}

		/** Goes up the superclasses until one has the method with a body. */
		@Override
		public Optional<String> implementingClass(String className, String method) {
			IClass current = lookupClass(classHierarchy, className);
			if (current == null || lacksASuperclass(current)) {
				throw new SecurityException(Messages.localized(
						"security.architecture.wala.inherited.target.hierarchy.incomplete", className, method));
			}
			while (current != null && inheritedMethodsOf(current, method).findAny().isEmpty()) {
				current = current.getSuperclass();
			}
			return Optional.ofNullable(current)
					.filter(type -> !inheritedMethodsOf(type, method).allMatch(IMethod::isAbstract))
					.map(WalaClasses::binaryName);
		}

		/**
		 * Lists the methods of a class that subclasses inherit, with or without a body.
		 *
		 * @param type   the class
		 * @param method the method name and its parameter types in parentheses
		 * @return the methods of that name and with these parameters
		 */
		private static Stream<? extends IMethod> inheritedMethodsOf(IClass type, String method) {
			String wanted = ForbiddenMethodMatcher.canonicalise(binaryName(type) + "." + method);
			return type.getDeclaredMethods().stream().filter(declared -> !declared.isStatic() && !declared.isPrivate())
					.filter(declared -> wanted.equals(ForbiddenMethodMatcher.canonicalise(declared.getSignature())));
		}

		/**
		 * Returns the name Java uses for a class.
		 *
		 * @param type the class as WALA read it
		 * @return its binary name
		 */
		private static String binaryName(IClass type) {
			return type.getName().toString().substring(1).replace('/', '.');
		}
	}

	static boolean matchesInheritedTarget(JavaAccess<?> access, String forbidden) {
		return matchesInheritedTarget(access, forbidden, null);
	}

	/**
	 * Tells whether an access reaches a forbidden method through a subclass or
	 * subinterface of the forbidden method's class.
	 *
	 * @param access         the access to check
	 * @param forbidden      the forbidden method's full name
	 * @param classHierarchy WALA's class hierarchy, or {@code null} if there is
	 *                       none
	 * @return {@code true} if the access reaches the forbidden method
	 * @throws SecurityException if the target's class hierarchy cannot be
	 *                           classified
	 */
	static boolean matchesInheritedTarget(JavaAccess<?> access, String forbidden, IClassHierarchy classHierarchy) {
		return classHierarchy == null ? ForbiddenMethodMatcher.matchesInheritedTarget(access, forbidden)
				: ForbiddenMethodMatcher.matchesInheritedTarget(access, forbidden, (targetOwner,
						forbiddenOwner) -> matchesUsingWalaHierarchy(targetOwner, forbiddenOwner, classHierarchy));
	}

	/**
	 * Decides inheritance with WALA's class hierarchy, for a target the runtime
	 * does not know.
	 *
	 * @param targetOwner    the class the access targets
	 * @param forbiddenOwner the class of the forbidden method
	 * @param classHierarchy WALA's class hierarchy
	 * @return {@code true} if the target class inherits from the forbidden one
	 * @throws SecurityException if the hierarchy cannot classify the target
	 */
	private static boolean matchesUsingWalaHierarchy(String targetOwner, String forbiddenOwner,
			IClassHierarchy classHierarchy) {
		try {
			IClass targetClass = lookupClass(classHierarchy, targetOwner);
			IClass forbiddenClass = lookupClass(classHierarchy, forbiddenOwner);
			if (targetClass == null || lacksASuperclass(targetClass)) {
				throw new SecurityException(
						Messages.localized("security.architecture.wala.inherited.target.hierarchy.incomplete",
								targetOwner, forbiddenOwner));
			}
			if (forbiddenClass == null) {
				// Versioned blocklists intentionally contain APIs from several supported JDKs.
				// A declaring class absent from the active JDK cannot be the supertype of a
				// resolved target and is therefore inapplicable, not an analysis failure.
				return false;
			}
			return classHierarchy.isAssignableFrom(forbiddenClass, targetClass);
		} catch (SecurityException exception) {
			throw exception;
		} catch (RuntimeException incompleteHierarchy) {
			throw new SecurityException(
					Messages.localized("security.architecture.wala.inherited.target.unclassifiable", targetOwner),
					incompleteHierarchy);
		}
	}

	/**
	 * Tells whether WALA replaced a superclass it does not know by {@code Object},
	 * for the class or for one of its superclasses. Such a hierarchy cannot prove
	 * that the class does not inherit a forbidden method. {@code Object} itself has
	 * no superclass, and asking WALA for its name fails, so the search ends there.
	 *
	 * @param target the class to look at
	 * @return whether a superclass named in a class file is missing
	 */
	private static boolean lacksASuperclass(IClass target) {
		IClass current = target;
		while (current instanceof BytecodeClass<?> written
				&& !TypeReference.JavaLangObject.getName().equals(current.getName())) {
			IClass superclass = current.getSuperclass();
			if (superclass == null || !written.getSuperName().equals(superclass.getName())) {
				return true;
			}
			current = superclass;
		}
		return false;
	}

	private static IClass lookupClass(IClassHierarchy classHierarchy, String className) {
		TypeName typeName = TypeName.findOrCreate("L" + className.replace('.', '/')); //$NON-NLS-1$
		for (ClassLoaderReference loader : List.of(ClassLoaderReference.Primordial, ClassLoaderReference.Extension,
				ClassLoaderReference.Application)) {
			IClass resolved = classHierarchy.lookupClass(TypeReference.findOrCreate(loader, typeName));
			if (resolved != null) {
				return resolved;
			}
		}
		return null;
	}

	/**
	 * Finds the method the student wrote. AspectJ moves a call with an around
	 * advice into methods of its own, which only that method calls, so the search
	 * goes from each of them to its caller.
	 *
	 * @param origin the method the call is in
	 * @return the method it was written in, or the last one found
	 */
	private static JavaCodeUnit writtenMethod(JavaCodeUnit origin) {
		Set<JavaCodeUnit> seen = new HashSet<>();
		JavaCodeUnit current = origin;
		while (current instanceof JavaMethod woven && woven.getName().contains("_aroundBody") && seen.add(woven)) { //$NON-NLS-1$
			current = woven.getCallsOfSelf().stream().map(JavaAccess::getOrigin)
					.filter(caller -> caller.getOwner().equals(woven.getOwner())).findFirst().orElse(woven);
		}
		return current;
	}

	private void throwDirectAccessViolation(JavaAccess<?> access) {
		String caller = writtenMethod(access.getOrigin()).getFullName();
		String target = access.getTarget().getFullName();
		throw new AssertionError(Messages.localized("security.architecture.method.call.message", ruleName, caller, //$NON-NLS-1$
				target, access.getSourceCodeLocation().getSourceFileName(), access.getLineNumber(), caller));
	}

	/**
	 * Returns {@code true} if the node's method matches a forbidden signature and
	 * is not one the secure baseline allows without a policy entry.
	 */
	private boolean isForbidden(CGNode node) {
		String signature = node.getMethod().getSignature();
		if (signature != null && signature.startsWith("java.lang.invoke.LambdaMetafactory.") //$NON-NLS-1$
				&& signature.indexOf('$', "java.lang.invoke.LambdaMetafactory.".length()) >= 0) { //$NON-NLS-1$
			// WALA materialises ordinary Java lambda bootstrap linkage as synthetic
			// LambdaMetafactory.call$... nodes. These are compiler plumbing, not an
			// explicit reflective call by supervised code.
			return false;
		}
		if (ForbiddenMethodMatcher.isStandardAllowed(signature)) {
			return false;
		}
		return forbiddenMethods.stream().anyMatch(m -> matchesForbiddenMethod(signature, m));
	}

	/**
	 * Classifies a single reconstructed path (entry &rarr; ... &rarr; forbidden
	 * sink) and returns the violation to raise, or empty when the path is an
	 * all-infra path, a transitive-JDK false positive, or fully allow-listed. The
	 * message format is identical to the previous inline reporting so both
	 * architecture backends keep producing matching expected-exception fixtures.
	 */
	private Optional<AssertionError> evaluatePath(CallGraph cg, List<CGNode> path,
			Set<ClassPermission> allowedClasses) {
		if (path.isEmpty()) {
			return Optional.empty();
		}
		OptionalInt studentIdx = WalaPathClassification.nearestStudentFrame(path);
		if (studentIdx.isEmpty()) {
			return Optional.empty();
		}
		int callerIdx = studentIdx.getAsInt();
		if (WalaPathClassification.isFalsePositiveTransitivePath(path, callerIdx)) {
			return Optional.empty();
		}
		int size = path.size();
		CGNode forbiddenNode = path.get(size - 1);
		// Exempt allow-listed (essential/test) classes. A path is exempt ONLY when
		// every
		// student frame on it is allow-listed: if a non-allowed student frame reaches
		// the
		// forbidden API by routing through an allow-listed helper, the violation must
		// still be reported (against that non-allowed frame).
		if (!allowedClasses.isEmpty()) {
			int nonAllowedStudentIdx = nearestNonAllowedStudentFrame(path, allowedClasses);
			if (nonAllowedStudentIdx < 0) {
				return Optional.empty();
			}
			callerIdx = nonAllowedStudentIdx;
		}
		int blamedIdx = callerIdx == size - 1 ? 0 : callerIdx;
		CGNode callerNode = path.get(blamedIdx);
		// Convert WALA's JVM-descriptor signatures to source-form so the resulting
		// SecurityException matches the format ArchUnit produces.
		String callerSignature = formatJvmSignature(callerNode.getMethod().getSignature());
		String forbiddenSignature = formatJvmSignature(forbiddenNode.getMethod().getSignature());
		String entrySignature = formatJvmSignature(path.get(0).getMethod().getSignature());
		int lineNumber = blamedIdx == size - 1 ? UNKNOWN_LINE : lineOfCall(cg, callerNode, path.get(blamedIdx + 1));
		return Optional.of(new AssertionError(
				Messages.localized("security.architecture.method.call.message", ruleName, callerSignature,
						forbiddenSignature, sourceFileOf(callerNode.getMethod()), lineNumber, entrySignature)));
	}

	/** The line reported when the class file names none. */
	private static final int UNKNOWN_LINE = -1;

	/**
	 * The line of the first call that leads from one node to the next, by its place
	 * in the bytecode.
	 *
	 * @param cg     the call graph
	 * @param caller the node that makes the call
	 * @param callee the called node
	 * @return the line, or {@link #UNKNOWN_LINE} if the class file names none
	 */
	private static int lineOfCall(CallGraph cg, CGNode caller, CGNode callee) {
		int first = Integer.MAX_VALUE;
		for (CallSiteReference site : Iterator2Iterable.make(cg.getPossibleSites(caller, callee))) {
			first = Math.min(first, site.getProgramCounter());
		}
		return first == Integer.MAX_VALUE ? UNKNOWN_LINE : caller.getMethod().getLineNumber(first);
	}

	/**
	 * The name of the file a method was written in, as its class file records it.
	 * Without that record it is guessed from the outermost class.
	 *
	 * @param method the method
	 * @return the file name
	 * @throws SecurityException if the class file cannot be read
	 */
	private static String sourceFileOf(IMethod method) {
		IClass owner = method.getDeclaringClass();
		if (owner instanceof ShrikeClass compiled) {
			try {
				ClassReader.AttrIterator attributes = new ClassReader.AttrIterator();
				compiled.getReader().initClassAttributeIterator(attributes);
				for (; attributes.isValid(); attributes.advance()) {
					if ("SourceFile".equals(attributes.getName())) { //$NON-NLS-1$
						return new SourceFileReader(attributes).getSourceFile();
					}
				}
			} catch (InvalidClassFileException unreadable) {
				throw new SecurityException(Messages.localized("security.architecture.invalid.class.file"), //$NON-NLS-1$
						unreadable);
			}
		}
		String signature = method.getSignature();
		String className = signature.substring(0, signature.lastIndexOf('.', signature.indexOf('(')));
		String simpleName = className.substring(className.lastIndexOf('.') + 1);
		int nested = simpleName.indexOf('$', 1);
		return (nested < 0 ? simpleName : simpleName.substring(0, nested)) + ".java"; //$NON-NLS-1$
	}

	/** Forward BFS over successor edges from the entry points. */
	private static Set<CGNode> forwardReachableFromEntrypoints(CallGraph cg) {
		Set<CGNode> visited = new HashSet<>();
		Deque<CGNode> queue = new ArrayDeque<>();
		for (CGNode entry : cg.getEntrypointNodes()) {
			if (entry != null && visited.add(entry)) {
				queue.add(entry);
			}
		}
		while (!queue.isEmpty()) {
			CGNode current = queue.poll();
			for (CGNode successor : Iterator2Iterable.make(cg.getSuccNodes(current))) {
				if (successor != null && visited.add(successor)) {
					queue.add(successor);
				}
			}
		}
		return visited;
	}

	/**
	 * Bounds the number of distinct nearest-student approaches evaluated per sink
	 * so a pathological call graph cannot cause an unbounded reverse walk. The
	 * bound is a backstop only: each approach is evaluated as it is discovered and
	 * a genuine violation throws immediately. Reaching the bound also fails closed,
	 * because passing after truncating unexplored approaches would make the result
	 * depend on traversal order.
	 */
	private static final int MAX_APPROACHES_PER_SINK = 64;

	/**
	 * Reverse-walks from the sink through infrastructure frames only and evaluates
	 * each nearest-student approach
	 * {@code [nearestStudentFrame, ...infra..., sink]} the moment it is found,
	 * throwing on the first genuine violation. If the sink is itself
	 * student-authored (a theoretical edge case, since production sinks are JDK
	 * methods) it is its own nearest student frame.
	 */
	private void evaluateSink(CallGraph cg, CGNode sink, Set<ClassPermission> allowedClasses,
			Set<CGNode> entryReachable) {
		if (!WalaPathClassification.isInfraFrame(sink)) {
			evaluateApproach(cg, List.of(sink), allowedClasses, entryReachable);
			return;
		}
		Deque<List<CGNode>> stack = new ArrayDeque<>();
		stack.push(List.of(sink));
		int evaluated = 0;
		while (!stack.isEmpty()) {
			List<CGNode> chain = stack.pop();
			CGNode frontier = chain.get(0);
			// Whether this branch continues anywhere. A branch that continues is
			// somebody else's problem: each extension is checked when it ends, and an
			// approach evaluated here has found its student frame already.
			boolean branchContinues = false;
			for (CGNode predecessor : Iterator2Iterable.make(cg.getPredNodes(frontier))) {
				if (predecessor == null || chain.contains(predecessor)) {
					continue;
				}
				branchContinues = true;
				List<CGNode> extended = new ArrayList<>();
				extended.add(predecessor);
				extended.addAll(chain);
				if (WalaPathClassification.isInfraFrame(predecessor)) {
					stack.push(extended);
				} else {
					// A nearest-student approach: evaluate it now; a real violation throws.
					evaluateApproach(cg, extended, allowedClasses, entryReachable);
					evaluated++;
					if (evaluated >= MAX_APPROACHES_PER_SINK) {
						throw new SecurityException(Messages.localized("security.architecture.wala.approaches.limit",
								ruleName, MAX_APPROACHES_PER_SINK, sink.getMethod().getSignature()));
					}
				}
			}
			if (!branchContinues) {
				refuseIfNothingCouldBeBlamed(chain, sink, entryReachable);
			}
		}
	}

	/**
	 * Refuses a branch that ran out of callers without ever reaching a frame the
	 * forbidden call could be attributed to, where supervised code was free to name
	 * itself into one of the frames the walk stepped over.
	 * <p>
	 * Decided per branch rather than per sink. A sink is commonly reached along
	 * several branches, and one of them ending in an ordinary caller says nothing
	 * about another: an approach that is exempt, or a false-positive transitive
	 * path, evaluates without reporting anything, and a sink-wide "did anything
	 * evaluate" test would let it mask a parallel branch composed entirely of
	 * nameable infrastructure. Each branch answers for itself.
	 * <p>
	 * Two ways lead to a branch ending with nothing to blame, and only one of them
	 * is ordinary. Frames skipped because of where they came from, the JDK and
	 * WALA's synthetic nodes, or because they lie in a namespace supervised code
	 * may not declare, say nothing about the submission, and such a branch is
	 * dropped as it always was. A frame skipped although supervised code was free
	 * to declare it is different: the walk stepped over something that may well be
	 * the submission, and dropping the branch would report success over a forbidden
	 * call that was found.
	 *
	 * @param chain          the branch, from its outermost caller to the sink
	 * @param sink           the forbidden node the branch reaches
	 * @param entryReachable the nodes reachable from the entry points
	 */
	private void refuseIfNothingCouldBeBlamed(List<CGNode> chain, CGNode sink, Set<CGNode> entryReachable) {
		for (CGNode frame : chain) {
			if (entryReachable.contains(frame) && WalaPathClassification.isUnreservedInfrastructureFrame(frame)) {
				throw new SecurityException(Messages.localized("security.architecture.scope.inside.infrastructure",
						formatJvmSignature(frame.getMethod().getSignature()),
						formatJvmSignature(sink.getMethod().getSignature())));
			}
		}
	}

	/**
	 * Builds the full witness path for one nearest-student approach (choosing a
	 * prefix that routes through a non-allowed student frame when the nearest one
	 * is allow-listed) and throws if it classifies as a genuine violation.
	 */
	private void evaluateApproach(CallGraph cg, List<CGNode> suffix, Set<ClassPermission> allowedClasses,
			Set<CGNode> entryReachable) {
		CGNode student = suffix.get(0);
		if (!entryReachable.contains(student)) {
			return;
		}
		if (suffix.size() > 1 && (interruptsOnlyTheCurrentThread(cg, student, suffix.get(1))
				|| setsOnlyHarmlessCloseOperations(cg, student, suffix.get(1)))) {
			return;
		}
		List<CGNode> prefix = prefixToEntry(cg, student, allowedClasses);
		if (prefix == null || prefix.isEmpty()) {
			return;
		}
		List<CGNode> full = new ArrayList<>(prefix);
		full.addAll(suffix.subList(1, suffix.size()));
		Optional<AssertionError> violation = evaluatePath(cg, full, allowedClasses);
		if (violation.isPresent()) {
			throw violation.get();
		}
	}

	/**
	 * Tells whether a call only interrupts the thread that runs it: every call that
	 * leads from the caller to {@code Thread.interrupt()} is made on the result of
	 * {@code Thread.currentThread()}.
	 *
	 * @param cg     the call graph
	 * @param caller the node that makes the call
	 * @param callee the called node
	 * @return {@code true} if no other thread can be interrupted
	 */
	private static boolean interruptsOnlyTheCurrentThread(CallGraph cg, CGNode caller, CGNode callee) {
		if (!isThreadMethod(callee.getMethod().getSignature(), INTERRUPT_METHOD) || caller.getIR() == null) {
			return false;
		}
		Iterator<CallSiteReference> sites = cg.getPossibleSites(caller, callee);
		boolean interrupts = false;
		while (sites.hasNext()) {
			for (SSAAbstractInvokeInstruction call : caller.getIR().getCalls(sites.next())) {
				interrupts = true;
				if (!(caller.getDU().getDef(call.getUse(0)) instanceof SSAAbstractInvokeInstruction receiver
						&& isThreadMethod(receiver.getDeclaredTarget().getSignature(), CURRENT_THREAD_METHOD))) {
					return false;
				}
			}
		}
		return interrupts;
	}

	/**
	 * Tells whether a call only tells a window to do nothing, to hide or to close
	 * itself: every call that leads from the caller to the window's method passes
	 * one of the three constants for that.
	 *
	 * @param cg     the call graph
	 * @param caller the node that makes the call
	 * @param callee the called node
	 * @return {@code true} if closing the window cannot end the program
	 */
	private static boolean setsOnlyHarmlessCloseOperations(CallGraph cg, CGNode caller, CGNode callee) {
		if (!CLOSE_OPERATION_METHOD.equals(ForbiddenMethodMatcher.canonicalise(callee.getMethod().getSignature()))
				|| caller.getIR() == null) {
			return false;
		}
		Iterator<CallSiteReference> sites = cg.getPossibleSites(caller, callee);
		boolean setsOne = false;
		while (sites.hasNext()) {
			for (SSAAbstractInvokeInstruction call : caller.getIR().getCalls(sites.next())) {
				setsOne = true;
				if (!isHarmlessCloseOperation(caller.getIR().getSymbolTable(), call.getUse(1))) {
					return false;
				}
			}
		}
		return setsOne;
	}

	/**
	 * Tells whether a value is a constant close operation that cannot end the
	 * program.
	 *
	 * @param values the values of the calling method
	 * @param value  the number of the value passed
	 * @return {@code true} for the constants 0, 1 and 2
	 */
	private static boolean isHarmlessCloseOperation(SymbolTable values, int value) {
		return values.isIntegerConstant(value) && values.getIntValue(value) >= 0
				&& values.getIntValue(value) <= LARGEST_HARMLESS_CLOSE_OPERATION;
	}

	/**
	 * Tells whether a signature in WALA's notation names the given method of
	 * {@link Thread}.
	 *
	 * @param signature the signature
	 * @param method    the method in ArchUnit's notation
	 * @return {@code true} if it does
	 */
	private static boolean isThreadMethod(String signature, String method) {
		return method.equals(ForbiddenMethodMatcher.canonicalise(signature));
	}

	/**
	 * Chooses an entry-to-student prefix. When the nearest student frame is itself
	 * allow-listed, it prefers a path that routes through a non-allowed student
	 * ancestor, so a violation hidden behind an allow-listed nearest frame is still
	 * attributed to the real caller. Falls back to any entry path.
	 */
	private List<CGNode> prefixToEntry(CallGraph cg, CGNode student, Set<ClassPermission> allowedClasses) {
		if (!allowedClasses.isEmpty() && isAllowedStudentFrame(student, allowedClasses)) {
			List<CGNode> viaNonAllowed = prefixThroughNonAllowed(cg, student, allowedClasses);
			if (viaNonAllowed != null) {
				return viaNonAllowed;
			}
		}
		return reversePathToEntry(cg, student);
	}

	/**
	 * Reverse BFS from {@code target} to any entry point; returns entry &rarr;
	 * target.
	 */
	private static List<CGNode> reversePathToEntry(CallGraph cg, CGNode target) {
		Set<CGNode> entries = new HashSet<>();
		for (CGNode entry : cg.getEntrypointNodes()) {
			if (entry != null) {
				entries.add(entry);
			}
		}
		if (entries.contains(target)) {
			List<CGNode> single = new ArrayList<>();
			single.add(target);
			return single;
		}
		Map<CGNode, CGNode> toward = new HashMap<>();
		Deque<CGNode> queue = new ArrayDeque<>();
		Set<CGNode> visited = new HashSet<>();
		visited.add(target);
		queue.add(target);
		while (!queue.isEmpty()) {
			CGNode current = queue.poll();
			for (CGNode predecessor : Iterator2Iterable.make(cg.getPredNodes(current))) {
				if (predecessor == null || !visited.add(predecessor)) {
					continue;
				}
				toward.put(predecessor, current);
				if (entries.contains(predecessor)) {
					return reconstruct(predecessor, toward, target);
				}
				queue.add(predecessor);
			}
		}
		return null;
	}

	/**
	 * Reverse BFS from {@code student} to the nearest non-allowed student ancestor,
	 * then prefixes that ancestor's own entry path, so the assembled path contains
	 * a non-allowed student frame whenever one can reach {@code student}.
	 */
	private List<CGNode> prefixThroughNonAllowed(CallGraph cg, CGNode student, Set<ClassPermission> allowedClasses) {
		Map<CGNode, CGNode> toward = new HashMap<>();
		Deque<CGNode> queue = new ArrayDeque<>();
		Set<CGNode> visited = new HashSet<>();
		visited.add(student);
		queue.add(student);
		CGNode found = null;
		while (!queue.isEmpty() && found == null) {
			CGNode current = queue.poll();
			for (CGNode predecessor : Iterator2Iterable.make(cg.getPredNodes(current))) {
				if (predecessor == null || !visited.add(predecessor)) {
					continue;
				}
				toward.put(predecessor, current);
				if (!WalaPathClassification.isInfraFrame(predecessor)
						&& !isAllowedStudentFrame(predecessor, allowedClasses)) {
					found = predecessor;
					break;
				}
				queue.add(predecessor);
			}
		}
		if (found == null) {
			return null;
		}
		List<CGNode> entryToFound = reversePathToEntry(cg, found);
		if (entryToFound == null) {
			return null;
		}
		List<CGNode> foundToStudent = reconstruct(found, toward, student);
		List<CGNode> prefix = new ArrayList<>(entryToFound);
		prefix.addAll(foundToStudent.subList(1, foundToStudent.size()));
		return prefix;
	}

	/**
	 * Follows {@code toward} pointers from {@code start} to {@code target},
	 * inclusive.
	 */
	private static List<CGNode> reconstruct(CGNode start, Map<CGNode, CGNode> toward, CGNode target) {
		List<CGNode> path = new ArrayList<>();
		CGNode current = start;
		path.add(current);
		while (current != target) {
			current = toward.get(current);
			if (current == null) {
				return path;
			}
			path.add(current);
		}
		return path;
	}

	/** Returns {@code true} when the node is a student frame on the allow-list. */
	private static boolean isAllowedStudentFrame(CGNode node, Set<ClassPermission> allowedClasses) {
		try {
			com.ibm.wala.types.TypeName typeName = node.getMethod().getDeclaringClass().getName();
			String fullyQualifiedName = typeName == null ? null : walaTypeToFullyQualifiedName(typeName.toString());
			return ClassPermission.isAllowedClass(fullyQualifiedName, allowedClasses);
		} catch (RuntimeException | com.ibm.wala.util.debug.UnimplementedError unclassifiable) {
			return false;
		}
	}

	/** Finds the nearest non-exempt student frame, or -1 when none exists. */
	private static int nearestNonAllowedStudentFrame(List<CGNode> path, Set<ClassPermission> allowedClasses) {
		for (int i = path.size() - 1; i >= 0; i--) {
			CGNode frame = path.get(i);
			if (WalaPathClassification.isInfraFrame(frame)) {
				continue;
			}
			String fullyQualifiedName;
			try {
				com.ibm.wala.types.TypeName typeName = frame.getMethod().getDeclaringClass().getName();
				fullyQualifiedName = typeName == null ? null : walaTypeToFullyQualifiedName(typeName.toString());
			} catch (RuntimeException | com.ibm.wala.util.debug.UnimplementedError unclassifiable) {
				return i;
			}
			if (!ClassPermission.isAllowedClass(fullyQualifiedName, allowedClasses)) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Converts a WALA {@code TypeName} string ({@code Lcom/foo/Bar} or
	 * {@code Lcom/foo/Bar$Inner}) to a dotted fully-qualified name
	 * ({@code com.foo.Bar} / {@code com.foo.Bar$Inner}) so it can be compared with
	 * the policy's {@link ClassPermission} names. The {@code '$'} nested-class
	 * separator is preserved for boundary-aware matching.
	 */
	private static String walaTypeToFullyQualifiedName(String walaTypeName) {
		if (walaTypeName == null) {
			return null;
		}
		String withoutPrefix = walaTypeName.startsWith("L") ? walaTypeName.substring(1) : walaTypeName;
		return withoutPrefix.replace('/', '.');
	}

	private static boolean matchesForbiddenMethod(String actualSignature, String forbiddenSignature) {
		return ForbiddenMethodMatcher.matches(actualSignature, forbiddenSignature);
	}

	/**
	 * Convert a WALA {@link IMethod#getSignature()} string from JVM-descriptor form
	 * to the source-code form that ArchUnit produces.
	 * <p>
	 * WALA's signature looks like
	 * {@code package.Class.method(Lpackage/Param;[I)Lreturn/Type;}. ArchUnit
	 * reports {@code package.Class.method(package.Param, int[])}. The return-type
	 * suffix is dropped to match ArchUnit's omission. Constructor names
	 * {@code <init>} stay as is.
	 * <p>
	 * Returns the original string unchanged when no parenthesised descriptor is
	 * found, so callers can pass any signature without first checking the format.
	 */
	static String formatJvmSignature(String walaSignature) {
		return ForbiddenMethodMatcher.canonicalise(walaSignature);
	}
}
