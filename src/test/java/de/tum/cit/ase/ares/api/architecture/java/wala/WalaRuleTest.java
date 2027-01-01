package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import com.ibm.wala.classLoader.CallSiteReference;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IClassLoader;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.ShrikeClass;
import com.ibm.wala.core.util.strings.Atom;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.shrike.shrikeCT.ClassReader;
import com.ibm.wala.shrike.shrikeCT.InvalidClassFileException;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeName;
import com.ibm.wala.types.TypeReference;
import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.SourceCodeLocation;

import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;

class WalaRuleTest {

	private static Locale originalDefault;
	private static Locale originalDisplay;

	@BeforeAll
	static void pinEnglishLocale() {
		originalDefault = Locale.getDefault();
		originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		Locale.setDefault(Locale.ENGLISH);
		Locale.setDefault(Locale.Category.DISPLAY, Locale.ENGLISH);
	}

	@AfterAll
	static void restoreLocale() {
		Locale.setDefault(originalDefault);
		Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
	}

	// ----------------------------------------------------------------
	// Mock helpers
	// ----------------------------------------------------------------

	/**
	 * Creates a student-code CGNode classified as Application-loaded in the
	 * org.example.Student class. isInfraFrame returns false for this node.
	 */
	private static CGNode applicationNode(String signature, String walaType) {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		IClass cls = mock(IClass.class);
		IClassLoader loader = mock(IClassLoader.class);
		when(node.getMethod()).thenReturn(method);
		when(method.getSignature()).thenReturn(signature);
		when(method.getDeclaringClass()).thenReturn(cls);
		when(cls.getClassLoader()).thenReturn(loader);
		when(loader.getReference()).thenReturn(ClassLoaderReference.Application);
		when(cls.getReference()).thenReturn(
				TypeReference.findOrCreate(ClassLoaderReference.Application, TypeName.findOrCreate(walaType)));
		return node;
	}

	private static CGNode studentNode(String signature) {
		return applicationNode(signature, "Lorg/example/Student;");
	}

	/**
	 * Creates a JDK (Primordial-loaded) CGNode suitable as the forbidden sink.
	 * Provides enough mocking for both isInfraFrame and WalaRule.check's
	 * declaringClass/lineNumber extraction.
	 */
	private static CGNode jdkForbiddenNode(String signature, String simpleClassName) {
		CGNode node = mock(CGNode.class);
		IMethod method = mock(IMethod.class);
		IClass cls = mock(IClass.class);
		IClassLoader loader = mock(IClassLoader.class);
		com.ibm.wala.types.TypeName typeName = mock(com.ibm.wala.types.TypeName.class);
		Atom classAtom = Atom.findOrCreateAsciiAtom(simpleClassName);
		when(node.getMethod()).thenReturn(method);
		when(method.getSignature()).thenReturn(signature);
		when(method.getDeclaringClass()).thenReturn(cls);
		try {
			Mockito.doReturn(null).when(method).getSourcePosition(0);
		} catch (com.ibm.wala.shrike.shrikeCT.InvalidClassFileException ignored) {
			// never thrown by a mock; satisfies compiler
		}
		when(cls.getClassLoader()).thenReturn(loader);
		when(loader.getReference()).thenReturn(ClassLoaderReference.Primordial);
		when(cls.getName()).thenReturn(typeName);
		when(typeName.getClassName()).thenReturn(classAtom);
		return node;
	}

	/**
	 * Creates an Ares-infra CGNode (Application-loaded but in de.tum.cit.ase.ares
	 * package). isInfraFrame returns true via INFRA_PREFIXES check.
	 */
	private static CGNode aresInfraNode(String signature) {
		return applicationNode(signature, "Lde/tum/cit/ase/ares/api/Helper;");
	}

	/**
	 * A call graph without nodes that knows no call site, as WALA answers for two
	 * nodes no call connects.
	 *
	 * @return the call graph
	 */
	private static CallGraph emptyCallGraph() {
		CallGraph cg = mock(CallGraph.class);
		when(cg.getPossibleSites(any(), any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		return cg;
	}

	private static CallGraph buildMockCg(List<CGNode> path) {
		CallGraph cg = emptyCallGraph();
		final List<CGNode> nodes = new java.util.ArrayList<>(path);
		// WalaRule now iterates the call graph to find forbidden sinks and walks
		// predecessor edges for reverse reachability, so the mock must expose both the
		// node set and the reverse (predecessor) edges in addition to the successors.
		when(cg.iterator()).thenAnswer(inv -> nodes.iterator());
		when(cg.getSuccNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getPredNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		if (path.isEmpty()) {
			when(cg.getEntrypointNodes()).thenReturn(java.util.Collections.emptyList());
			return cg;
		}
		when(cg.getEntrypointNodes()).thenReturn(java.util.Collections.singletonList(path.get(0)));
		for (int i = 0; i < path.size() - 1; i++) {
			final CGNode child = path.get(i + 1);
			final CGNode parent = path.get(i);
			when(cg.getSuccNodes(parent)).thenAnswer(inv -> java.util.Collections.singletonList(child).iterator());
			when(cg.getPredNodes(child)).thenAnswer(inv -> java.util.Collections.singletonList(parent).iterator());
		}
		return cg;
	}

	// ----------------------------------------------------------------
	// A path through a helper class of the exercise.
	//
	// A helper class is code the student is examined with, whatever its package is
	// called, so it is judged like any other student frame. Only a path made of
	// JDK or framework frames alone is dropped silently, as the test below pins.
	// ----------------------------------------------------------------

	/**
	 * A helper class that calls the forbidden method itself is reported, and the
	 * report names the helper.
	 */
	@Test
	void aHelperThatCallsTheSinkItselfIsReported() {
		CGNode helper = applicationNode("org.example.helpers.Helper.run()V", "Lorg/example/helpers/Helper;");
		CGNode forbidden = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");

		AssertionError err = runAndExpectError(List.of(helper, forbidden),
				new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)")));

		assertThat(err).as("a helper class of the exercise must not hide its own forbidden call").isNotNull();
		assertThat(err.getMessage()).contains("Method <org.example.helpers.Helper.run()>");
	}

	@Test
	void allInfrastructurePathEnteredByLoaderIsStillDropped() {
		// Nothing here is application-loaded, so supervised code could not have put
		// itself on this path and there is nothing to refuse. This must stay a silent
		// drop, or every synthetic WALA root would become a failure.
		CGNode entry = jdkForbiddenNode("java.lang.Thread.run()V", "Thread");
		CGNode forbidden = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");
		WalaRule rule = new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)"));

		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> rule.check(buildMockCg(List.of(entry, forbidden))));
	}

	/**
	 * Two ways into one sink: a student call through Ares code, which is a harmless
	 * detour and reports nothing, and a helper class calling the sink itself. The
	 * harmless branch must not excuse the helper. The predecessors list the helper
	 * first, so the walk, a stack, evaluates the harmless branch before it.
	 */
	@Test
	void aHarmlessBranchDoesNotExcuseAHelperBranchIntoTheSameSink() {
		CGNode student = studentNode("org.example.Student.run()V");
		CGNode aresInfra = aresInfraNode("de.tum.cit.ase.ares.api.Helper.help()V");
		CGNode helper = applicationNode("org.example.helpers.Helper.run()V", "Lorg/example/helpers/Helper;");
		CGNode forbidden = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");

		java.util.Map<CGNode, List<CGNode>> successors = new java.util.HashMap<>();
		successors.put(student, List.of(aresInfra));
		successors.put(aresInfra, List.of(forbidden));
		successors.put(helper, List.of(forbidden));
		java.util.Map<CGNode, List<CGNode>> predecessors = new java.util.HashMap<>();
		predecessors.put(aresInfra, List.of(student));
		predecessors.put(forbidden, List.of(helper, aresInfra));

		CallGraph cg = buildBranchingCg(List.of(student, aresInfra, helper, forbidden), List.of(student, helper),
				successors, predecessors);
		WalaRule rule = new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)"));

		AssertionError reported = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> rule.check(cg), "a harmless branch must not excuse a parallel helper branch");

		assertThat(reported.getMessage()).contains("Method <org.example.helpers.Helper.run()>");
	}

	/**
	 * A call graph with more than one way into a node, which the linear
	 * {@link #buildMockCg(List)} cannot express.
	 */
	private static CallGraph buildBranchingCg(List<CGNode> allNodes, List<CGNode> entrypoints,
			java.util.Map<CGNode, List<CGNode>> successors, java.util.Map<CGNode, List<CGNode>> predecessors) {
		CallGraph cg = emptyCallGraph();
		when(cg.iterator()).thenAnswer(inv -> new java.util.ArrayList<>(allNodes).iterator());
		when(cg.getEntrypointNodes()).thenReturn(entrypoints);
		when(cg.getSuccNodes(any())).thenAnswer(
				inv -> new java.util.ArrayList<>(successors.getOrDefault(inv.getArgument(0), List.of())).iterator());
		when(cg.getPredNodes(any())).thenAnswer(
				inv -> new java.util.ArrayList<>(predecessors.getOrDefault(inv.getArgument(0), List.of())).iterator());
		return cg;
	}

	private static AssertionError runAndExpectError(List<CGNode> path, WalaRule rule) {
		AssertionError thrown = null;
		try {
			rule.check(buildMockCg(path));
		} catch (AssertionError ae) {
			thrown = ae;
		}
		return thrown;
	}

	private static void runAndExpectNoError(List<CGNode> path, WalaRule rule) {
		rule.check(buildMockCg(path));
	}

	/**
	 * Realistic full WALA method signatures for every formerly-suppressed API. Each
	 * value begins with the corresponding ALLOWED_HELPER_APIS prefix literal.
	 */
	private static final Map<String, String[]> REALISTIC_SIGNATURES = Map.ofEntries(
			Map.entry("java.lang.Thread.<init>",
					new String[] { "java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread" }),
			Map.entry("java.lang.Thread.interrupt", new String[] { "java.lang.Thread.interrupt()V", "Thread" }),
			Map.entry("java.lang.ClassLoader.getSystemClassLoader",
					new String[] { "java.lang.ClassLoader.getSystemClassLoader()Ljava/lang/ClassLoader;",
							"ClassLoader" }),
			Map.entry("java.lang.ClassLoader.loadLibrary",
					new String[] { "java.lang.ClassLoader.loadLibrary(Ljava/lang/String;)V", "ClassLoader" }),
			Map.entry("java.lang.Runtime.load",
					new String[] { "java.lang.Runtime.load(Ljava/lang/String;)V", "Runtime" }),
			Map.entry("java.lang.Runtime.loadLibrary",
					new String[] { "java.lang.Runtime.loadLibrary(Ljava/lang/String;)V", "Runtime" }),
			Map.entry("java.io.File.getName", new String[] { "java.io.File.getName()Ljava/lang/String;", "File" }),
			Map.entry("java.lang.Class.forName",
					new String[] { "java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;", "Class" }),
			Map.entry("java.net.InetAddress.getAllByName",
					new String[] { "java.net.InetAddress.getAllByName(Ljava/lang/String;)[Ljava/net/InetAddress;",
							"InetAddress" }),
			Map.entry("java.lang.Thread.contextClassLoader",
					new String[] { "java.lang.Thread.contextClassLoader()Ljava/lang/ClassLoader;", "Thread" }),
			Map.entry("java.lang.Class.getDeclaredField",
					new String[] { "java.lang.Class.getDeclaredField(Ljava/lang/String;)Ljava/lang/reflect/Field;",
							"Class" }),
			Map.entry("java.lang.reflect.Method.invoke",
					new String[] {
							"java.lang.reflect.Method.invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;",
							"Method" }),
			Map.entry("java.lang.Class.checkMemberAccess",
					new String[] { "java.lang.Class.checkMemberAccess(Ljava/lang/Class;I)V", "Class" }),
			Map.entry("java.lang.Thread.getContextClassLoader",
					new String[] { "java.lang.Thread.getContextClassLoader()Ljava/lang/ClassLoader;", "Thread" }),
			Map.entry("java.lang.Thread.getStackTrace",
					new String[] { "java.lang.Thread.getStackTrace()[Ljava/lang/StackTraceElement;", "Thread" }),
			Map.entry("java.io.File.<init>", new String[] { "java.io.File.<init>(Ljava/lang/String;)V", "File" }),
			Map.entry("java.lang.Class.getClassLoader",
					new String[] { "java.lang.Class.getClassLoader()Ljava/lang/ClassLoader;", "Class" }));

	// ----------------------------------------------------------------
	// Test 1: all-infra path does not fire
	// ----------------------------------------------------------------

	@Test
	void allInfraPathDoesNotThrow() {
		CGNode jdk1 = jdkForbiddenNode("java.io.RandomAccessFile.read([BII)I", "RandomAccessFile");
		CGNode jdk2 = jdkForbiddenNode("java.io.FileInputStream.read([BII)I", "FileInputStream");
		runAndExpectNoError(List.of(jdk1, jdk2),
				new WalaRule("Accesses file system", Set.of("java.io.RandomAccessFile.read")));
	}

	@Test
	void compilerGeneratedLambdaMetafactoryNodeIsNotReportedAsReflection() {
		CGNode student = studentNode("org.example.Student.lambda()V");
		CGNode bootstrap = jdkForbiddenNode(
				"java.lang.invoke.LambdaMetafactory.call$org$example$Student$0()Ljava/lang/Runnable;",
				"LambdaMetafactory");
		runAndExpectNoError(List.of(student, bootstrap), new WalaRule("Uses reflection", Set.of("java.lang.invoke")));
	}

	// ----------------------------------------------------------------
	// Test 2: student-rooted shallow path reports student caller
	// ----------------------------------------------------------------

	@Test
	void studentRootedShallowPathThrowsWithStudentCaller() {
		CGNode student = studentNode("org.example.Student.callForbidden()V");
		CGNode forbidden = jdkForbiddenNode("java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;", "Class");
		AssertionError err = runAndExpectError(List.of(student, forbidden),
				new WalaRule("Manipulates class loading", Set.of("java.lang.Class.forName(Ljava/lang/String;)")));
		assertThat(err).isNotNull();
		// WalaRule renders signatures in ArchUnit source-form, dropping the JVM
		// return-type descriptor, so the caller appears as callForbidden() not ()V.
		assertThat(err.getMessage()).contains("Method <org.example.Student.callForbidden()>");
	}

	// ----------------------------------------------------------------
	// Test 3: when two student frames are in the path, the one nearest to the
	// forbidden sink is reported (not the outer caller).
	// A student → JDK-intermediate → forbidden path is suppressed by
	// isFalsePositiveTransitivePath; to exercise nearestStudentFrame we use two
	// student nodes so the inner one is adjacent to the sink.
	// ----------------------------------------------------------------

	@Test
	void deepPathReportsNearestStudentFrameToForbiddenSink() {
		CGNode studentOuter = studentNode("org.example.Student.outerCall()V");
		CGNode studentInner = studentNode("org.example.Student.innerCall()V");
		CGNode forbidden = jdkForbiddenNode(
				"sun.nio.ch.DatagramChannelImpl.connect(Ljava/net/SocketAddress;Z)Ljava/nio/channels/DatagramChannel;",
				"DatagramChannelImpl");
		AssertionError err = runAndExpectError(List.of(studentOuter, studentInner, forbidden), new WalaRule(
				"Accesses network", Set.of("sun.nio.ch.DatagramChannelImpl.connect(Ljava/net/SocketAddress;Z)")));
		assertThat(err).isNotNull();
		// innerCall is the nearest student frame and must appear as the Method
		// <caller>,
		// rendered in ArchUnit source-form without the JVM return-type descriptor.
		assertThat(err.getMessage()).contains("Method <org.example.Student.innerCall()>");
	}

	// ----------------------------------------------------------------
	// Test 4: student → helper class of the exercise → forbidden JDK method.
	// The helper is a student frame like any other, so the violation is reported
	// and blamed on the helper, the frame closest to the forbidden call.
	// ----------------------------------------------------------------

	/**
	 * A student call that reaches the forbidden method through a helper class is
	 * reported, and the report names the helper as the caller.
	 */
	@Test
	void transitiveHelperPathToForbiddenFires() {
		CGNode studentA = studentNode("org.example.Student.runTask()V");
		CGNode toolHelper = applicationNode("org.example.helpers.TaskHelper.run()V",
				"Lorg/example/helpers/TaskHelper;");
		CGNode forbidden = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");

		AssertionError err = runAndExpectError(List.of(studentA, toolHelper, forbidden),
				new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)")));
		assertThat(err).as("path through a helper class into a forbidden API must fire").isNotNull();
		assertThat(err.getMessage()).contains("Method <org.example.helpers.TaskHelper.run()>");
	}

	/**
	 * A path through a helper class is judged from the helper on, exactly as if the
	 * helper had started it: a helper that reaches the forbidden method only
	 * through JDK code is the same harmless detour as a student class doing so.
	 */
	@Test
	void aPathThroughAHelperIsJudgedLikeOneStartingAtTheHelper() {
		CGNode student = studentNode("org.example.Student.runTask()V");
		CGNode helper = applicationNode("org.example.helpers.TaskHelper.run()V", "Lorg/example/helpers/TaskHelper;");
		CGNode executors = jdkForbiddenNode(
				"java.util.concurrent.Executors.newCachedThreadPool()Ljava/util/concurrent/ExecutorService;",
				"Executors");
		CGNode thread = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");
		WalaRule rule = new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)"));

		runAndExpectNoError(List.of(helper, executors, thread), rule);
		runAndExpectNoError(List.of(student, helper, executors, thread), rule);
	}

	// ----------------------------------------------------------------
	// Test 5: size==1 student-self path (callerIdx == size-1 fallback)
	// This pins the defensive branch: when the student frame IS the forbidden node,
	// we fall back to path[0] (entry == the same frame here), and the rule still
	// fires.
	// ----------------------------------------------------------------

	@Test
	void sizeOneSelfForbiddenStudentPathThrows() {
		// A student method is itself listed as forbidden. This is a theoretical edge
		// case
		// (production forbidden methods are always JDK), but we must pin the behaviour.
		CGNode selfForbidden = studentNode("org.example.Student.selfForbidden()V");
		// Override the mock to also supply getName() for WalaRule.check's
		// declaringClass line
		IMethod selfMethod = selfForbidden.getMethod();
		IClass cls = selfMethod.getDeclaringClass();
		com.ibm.wala.types.TypeName typeName = mock(com.ibm.wala.types.TypeName.class);
		try {
			Mockito.doReturn(null).when(selfMethod).getSourcePosition(0);
		} catch (com.ibm.wala.shrike.shrikeCT.InvalidClassFileException ignored) {
			// never thrown by a mock; satisfies compiler
		}
		when(cls.getName()).thenReturn(typeName);
		when(typeName.getClassName()).thenReturn(Atom.findOrCreateAsciiAtom("Student"));

		AssertionError err = runAndExpectError(List.of(selfForbidden),
				new WalaRule("Test rule", Set.of("org.example.Student.selfForbidden")));
		assertThat(err).as("size==1 student-self must fire AssertionError").isNotNull();
		// callerIdx == 0 == size-1: fallback uses path.get(0) which is the same frame.
		assertThat(err.getMessage()).contains("org.example.Student.selfForbidden");

		SecurityException parsed = null;
		try {
			JavaArchitectureTestCase.parseErrorMessage(err);
		} catch (SecurityException se) {
			parsed = se;
		}
		assertThat(parsed).as("parseErrorMessage must produce a SecurityException").isNotNull();
	}

	// ----------------------------------------------------------------
	// Test 6: size==1 JDK-only path does not fire
	// ----------------------------------------------------------------

	@Test
	void sizeOneJdkOnlyPathDoesNotThrow() {
		CGNode jdkNode = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");
		runAndExpectNoError(List.of(jdkNode),
				new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)")));
	}

	// ----------------------------------------------------------------
	// Test 7: student → JDK intermediate → Thread.<init>
	// isFalsePositiveTransitivePath suppresses this: Executors is Primordial
	// (infra), so every frame between student and Thread.<init> is infra.
	// In production, Executors itself would also be in the forbidden set, making
	// the 2-node [student, Executors] path fire directly without suppression.
	// This test pins the suppression behaviour for the 3-node path.
	// ----------------------------------------------------------------

	@Test
	void transitiveJdkExecutorToThreadIsSuppressed() {
		CGNode student = studentNode("org.example.Student.callForbidden()V");
		CGNode executors = jdkForbiddenNode(
				"java.util.concurrent.Executors.newCachedThreadPool()Ljava/util/concurrent/ExecutorService;",
				"Executors");
		CGNode thread = jdkForbiddenNode("java.lang.Thread.<init>(Ljava/lang/Runnable;)V", "Thread");
		runAndExpectNoError(List.of(student, executors, thread),
				new WalaRule("Manipulates threads", Set.of("java.lang.Thread.<init>(Ljava/lang/Runnable;)")));
	}

	// ----------------------------------------------------------------
	// Test 8: parameterised over all 17 formerly-suppressed APIs
	// Each variant uses a realistic full WALA signature beginning with the literal.
	// ----------------------------------------------------------------

	/**
	 * An API that student code once could call unreported now raises a violation,
	 * whose text names caller and target and opens with the Ares error template.
	 *
	 * @param apiPrefix the forbidden API
	 */
	@ParameterizedTest
	@ValueSource(strings = { "java.lang.Thread.<init>", "java.lang.Thread.interrupt",
			"java.lang.ClassLoader.getSystemClassLoader", "java.lang.ClassLoader.loadLibrary", "java.lang.Runtime.load",
			"java.lang.Runtime.loadLibrary", "java.io.File.getName", "java.lang.Class.forName",
			"java.net.InetAddress.getAllByName", "java.lang.Thread.contextClassLoader",
			"java.lang.Class.getDeclaredField", "java.lang.reflect.Method.invoke", "java.lang.Class.checkMemberAccess",
			"java.lang.Thread.getContextClassLoader", "java.lang.Thread.getStackTrace", "java.io.File.<init>",
			"java.lang.Class.getClassLoader" })
	void formerlyAllowedApiFromStudentCodeThrows(String apiPrefix) {
		String[] sigAndClass = REALISTIC_SIGNATURES.get(apiPrefix);
		String fullSig = sigAndClass[0];
		String simpleClass = sigAndClass[1];

		CGNode student = studentNode("org.example.Student.callApi()V");
		CGNode forbidden = jdkForbiddenNode(fullSig, simpleClass);

		AssertionError err = runAndExpectError(List.of(student, forbidden),
				new WalaRule("Test rule", Set.of(apiPrefix)));
		assertThat(err).as("formerly-suppressed API '%s' from student code must now fire", apiPrefix).isNotNull();
		// WalaRule renders signatures in ArchUnit source-form (no JVM descriptor /
		// return
		// type), so assert on the descriptor-free caller and the forbidden class+method
		// name rather than the raw WALA signature held in REALISTIC_SIGNATURES.
		String forbiddenName = fullSig.substring(0, fullSig.indexOf('('));
		assertThat(err.getMessage()).contains("Method <org.example.Student.callApi()>")
				.contains("calls method <" + forbiddenName + "(");
		assertThat(err.getMessage()).matches("(?s)(Ares Security Error \\(Reason: Student-Code; Stage: Execution\\)"
				+ "|Ares Sicherheitsfehler \\(Grund: Student-Code; Phase: Ausf\u00fchrung\\)): '.*");
	}

	// ----------------------------------------------------------------
	// Test 9: infra-only path to a formerly-suppressed API must NOT fire
	// Codifies that the new infra-frame filter replaces wrapIgnoringJdkHelpers.
	// ----------------------------------------------------------------

	@Test
	void infraOnlyPathToFormerlyAllowedApiDoesNotThrow() {
		CGNode aresHelper = aresInfraNode("de.tum.cit.ase.ares.api.SomeHelper.checkClass(Ljava/lang/Class;)V");
		CGNode forbidden = jdkForbiddenNode("java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;", "Class");
		runAndExpectNoError(List.of(aresHelper, forbidden),
				new WalaRule("Manipulates class loading", Set.of("java.lang.Class.forName")));
	}

	// ----------------------------------------------------------------
	// Test 10: callerIdx == size-1 fallback — student IS the forbidden node
	// ----------------------------------------------------------------

	@Test
	void callerIdxEqualsSizeMinus1FallbackTest() {
		// When nearestStudentFrame returns size-1 (student is the forbidden node),
		// WalaRule falls back to path[0] as callerSignature. For size==1 this is the
		// same frame, so callerSig == forbiddenSig == studentSig.
		CGNode selfForbidden = studentNode("org.example.Student.selfForbidden()V");
		IMethod selfMethod2 = selfForbidden.getMethod();
		IClass cls2 = selfMethod2.getDeclaringClass();
		com.ibm.wala.types.TypeName typeName2 = mock(com.ibm.wala.types.TypeName.class);
		try {
			Mockito.doReturn(null).when(selfMethod2).getSourcePosition(0);
		} catch (com.ibm.wala.shrike.shrikeCT.InvalidClassFileException ignored) {
			// never thrown by a mock; satisfies compiler
		}
		when(cls2.getName()).thenReturn(typeName2);
		when(typeName2.getClassName()).thenReturn(Atom.findOrCreateAsciiAtom("Student"));

		AssertionError err = runAndExpectError(List.of(selfForbidden),
				new WalaRule("Test rule", Set.of("org.example.Student.selfForbidden")));
		assertThat(err).isNotNull();
		assertThat(err.getMessage()).contains("org.example.Student.selfForbidden");
	}

	// ----------------------------------------------------------------
	// Test 11: de-masking — two student callers of ONE forbidden sink, one
	// allow-listed and one not. The previous global-visited DFS reported each sink
	// on a single path, so if the allow-listed caller was discovered first the real
	// violation by the non-allowed caller was silently masked. Reverse reachability
	// must examine both approaches and still report the non-allowed caller.
	// ----------------------------------------------------------------

	/**
	 * Student CGNode in an arbitrary declaring class (for distinct allow-list
	 * identities). {@code walaType} is the WALA class TypeName form WITHOUT a
	 * trailing {@code ';'} (e.g. {@code Lorg/example/Allowed}), matching what real
	 * {@code IClass.getName().toString()} returns.
	 */
	private static CGNode studentNodeInClass(String signature, String walaType) {
		CGNode node = applicationNode(signature, walaType);
		IClass cls = node.getMethod().getDeclaringClass();
		when(cls.getName()).thenReturn(TypeName.findOrCreate(walaType));
		return node;
	}

	@Test
	void allowListedCallerDoesNotMaskNonAllowedCallerOfSameSink() {
		CGNode allowedCaller = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode evilCaller = studentNodeInClass("org.example.Evil.attack()V", "Lorg/example/Evil");
		CGNode forbidden = jdkForbiddenNode("java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;", "Class");

		CallGraph cg = emptyCallGraph();
		List<CGNode> nodes = List.of(allowedCaller, evilCaller, forbidden);
		when(cg.iterator()).thenAnswer(inv -> nodes.iterator());
		when(cg.getEntrypointNodes()).thenReturn(List.of(allowedCaller, evilCaller));
		when(cg.getSuccNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getPredNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getSuccNodes(allowedCaller)).thenAnswer(inv -> List.of(forbidden).iterator());
		when(cg.getSuccNodes(evilCaller)).thenAnswer(inv -> List.of(forbidden).iterator());
		when(cg.getPredNodes(forbidden)).thenAnswer(inv -> List.of(allowedCaller, evilCaller).iterator());

		WalaRule rule = new WalaRule("Manipulates class loading",
				Set.of("java.lang.Class.forName(Ljava/lang/String;)"));

		AssertionError thrown = null;
		try {
			rule.check(cg, Set.of(new ClassPermission("org.example.Allowed")));
		} catch (AssertionError ae) {
			thrown = ae;
		}
		assertThat(thrown).as("non-allowed caller of a shared sink must not be masked by an allow-listed caller")
				.isNotNull();
		assertThat(thrown.getMessage()).contains("Method <org.example.Evil.attack()>");
	}

	// ----------------------------------------------------------------
	// Entry-set fail-closed: a forbidden sink with no entry points must not pass
	// ----------------------------------------------------------------

	@Test
	void emptyEntryPointsWithForbiddenSinkFailsClosed() {
		CGNode sink = jdkForbiddenNode("java.io.RandomAccessFile.read([BII)I", "RandomAccessFile");
		CallGraph cg = emptyCallGraph();
		final List<CGNode> nodes = List.of(sink);
		when(cg.iterator()).thenAnswer(inv -> nodes.iterator());
		when(cg.getEntrypointNodes()).thenReturn(java.util.Collections.emptyList());
		when(cg.getSuccNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getPredNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());

		WalaRule rule = new WalaRule("Accesses file system", Set.of("java.io.RandomAccessFile.read"));
		boolean failedClosed = false;
		try {
			rule.check(cg);
		} catch (SecurityException expected) {
			failedClosed = true;
		}
		assertThat(failedClosed).as("a forbidden sink with no entry points must fail closed, not silently pass")
				.isTrue();
	}

	@Test
	void emptyEntryPointsWithoutDiscoveredSinkStillFailClosed() {
		CallGraph cg = emptyCallGraph();
		when(cg.iterator()).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getEntrypointNodes()).thenReturn(java.util.Collections.emptyList());

		WalaRule rule = new WalaRule("Accesses file system", Set.of("java.io.RandomAccessFile.read"));
		org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> rule.check(cg));
	}

	@Test
	void approachSafetyLimitFailsClosed() {
		CGNode sink = jdkForbiddenNode("java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;", "Class");
		List<CGNode> callers = new java.util.ArrayList<>();
		Set<ClassPermission> allowedClasses = new java.util.HashSet<>();
		for (int i = 0; i < 64; i++) {
			String className = "org.example.Allowed" + i;
			callers.add(studentNodeInClass(className + ".help()V", "L" + className.replace('.', '/')));
			allowedClasses.add(new ClassPermission(className));
		}

		CallGraph cg = emptyCallGraph();
		List<CGNode> nodes = new java.util.ArrayList<>(callers);
		nodes.add(sink);
		when(cg.iterator()).thenAnswer(inv -> nodes.iterator());
		when(cg.getEntrypointNodes()).thenReturn(callers);
		when(cg.getSuccNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		when(cg.getPredNodes(any())).thenAnswer(inv -> java.util.Collections.emptyIterator());
		for (CGNode caller : callers) {
			when(cg.getSuccNodes(caller)).thenAnswer(inv -> List.of(sink).iterator());
		}
		when(cg.getPredNodes(sink)).thenAnswer(inv -> callers.iterator());

		WalaRule rule = new WalaRule("Manipulates class loading",
				Set.of("java.lang.Class.forName(Ljava/lang/String;)"));
		SecurityException exception = org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class,
				() -> rule.check(cg, allowedClasses));
		assertThat(exception.getMessage()).contains("safety limit");
	}

	@Test
	void inheritedTargetUsesOnlyImportedHierarchy() {
		JavaAccess<?> access = mock(JavaAccess.class);
		AccessTarget target = mock(AccessTarget.class);
		JavaClass targetOwner = mock(JavaClass.class);
		JavaClass collection = mock(JavaClass.class);
		when(target.getFullName()).thenReturn("example.CustomList.parallelStream()");
		Mockito.doReturn(target).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(targetOwner);
		when(targetOwner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(targetOwner, collection));
		when(targetOwner.isFullyImported()).thenReturn(true);
		when(collection.isFullyImported()).thenReturn(true);
		when(targetOwner.getFullName()).thenReturn("example.CustomList");
		when(collection.getFullName()).thenReturn("java.util.Collection");

		assertThat(WalaRule.matchesInheritedTarget(access, "java.util.Collection.parallelStream()")).isTrue();
	}

	@Test
	void incompleteInheritedTargetHierarchyFailsClosed() {
		JavaAccess<?> access = mock(JavaAccess.class);
		AccessTarget target = mock(AccessTarget.class);
		JavaClass targetOwner = mock(JavaClass.class);
		when(target.getFullName()).thenReturn("unresolved.CustomList.parallelStream()");
		Mockito.doReturn(target).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(targetOwner);
		when(targetOwner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(targetOwner));
		when(targetOwner.isFullyImported()).thenReturn(false);
		when(targetOwner.getFullName()).thenReturn("unresolved.CustomList");

		org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class,
				() -> WalaRule.matchesInheritedTarget(access, "java.util.Collection.parallelStream()"));
	}

	@Test
	void loadableUnrelatedRuntimeTypesDoNotRequireWalaHierarchy() {
		JavaAccess<?> access = mock(JavaAccess.class);
		AccessTarget target = mock(AccessTarget.class);
		JavaClass targetOwner = mock(JavaClass.class);
		when(target.getFullName()).thenReturn("java.util.Scanner.close()");
		Mockito.doReturn(target).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(targetOwner);
		when(targetOwner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(targetOwner));
		when(targetOwner.isFullyImported()).thenReturn(false);
		when(targetOwner.getFullName()).thenReturn("java.util.Scanner");

		assertThat(WalaRule.matchesInheritedTarget(access, "java.net.DatagramSocket.close()")).isFalse();
		assertThat(WalaRule.matchesInheritedTarget(access, "sun.net.httpserver.DelegatingHttpExchange.close()"))
				.isFalse();
	}

	@Test
	void incompleteArchUnitHierarchyUsesStaticWalaHierarchy() {
		JavaAccess<?> access = mock(JavaAccess.class);
		AccessTarget target = mock(AccessTarget.class);
		JavaClass targetOwner = mock(JavaClass.class);
		IClassHierarchy hierarchy = mock(IClassHierarchy.class);
		IClass targetClass = mock(IClass.class);
		IClass forbiddenClass = mock(IClass.class);
		when(target.getFullName()).thenReturn("example.CustomList.parallelStream()");
		Mockito.doReturn(target).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(targetOwner);
		when(targetOwner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(targetOwner));
		when(targetOwner.isFullyImported()).thenReturn(false);
		when(targetOwner.getFullName()).thenReturn("example.CustomList");
		when(hierarchy.lookupClass(any(TypeReference.class))).thenAnswer(invocation -> {
			String typeName = invocation.getArgument(0, TypeReference.class).getName().toString();
			if ("Lexample/CustomList".equals(typeName)) {
				return targetClass;
			}
			if ("Ljava/util/Collection".equals(typeName)) {
				return forbiddenClass;
			}
			return null;
		});
		when(hierarchy.isAssignableFrom(forbiddenClass, targetClass)).thenReturn(true);

		assertThat(WalaRule.matchesInheritedTarget(access, "java.util.Collection.parallelStream()", hierarchy))
				.isTrue();
	}

	// ----------------------------------------------------------------
	// Which sink, which caller, which line: the parts of the report
	// ----------------------------------------------------------------

	/** The forbidden method every allow-list test below calls. */
	private static final String FOR_NAME = "java.lang.Class.forName(Ljava/lang/String;)Ljava/lang/Class;";

	/** The policy entry that forbids {@link #FOR_NAME}. */
	private static final String FOR_NAME_FORBIDDEN = "java.lang.Class.forName(Ljava/lang/String;)";

	/**
	 * Creates a student node that is itself the forbidden method, with what the
	 * report reads from it: its class name and an unknown source line.
	 *
	 * @param signature the method signature
	 * @return the node
	 */
	private static CGNode studentSink(String signature) {
		CGNode node = studentNode(signature);
		IMethod method = node.getMethod();
		com.ibm.wala.types.TypeName typeName = mock(com.ibm.wala.types.TypeName.class);
		when(method.getDeclaringClass().getName()).thenReturn(typeName);
		when(typeName.getClassName()).thenReturn(Atom.findOrCreateAsciiAtom("Student"));
		try {
			Mockito.doReturn(null).when(method).getSourcePosition(0);
		} catch (InvalidClassFileException impossible) {
			throw new IllegalStateException(impossible);
		}
		return node;
	}

	/**
	 * Runs the rule and returns the violation it raises.
	 *
	 * @param rule    the rule
	 * @param cg      the call graph
	 * @param allowed the classes exempt from the rule
	 * @return the violation
	 */
	private static AssertionError violation(WalaRule rule, CallGraph cg, Set<ClassPermission> allowed) {
		return org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class, () -> rule.check(cg, allowed));
	}

	/**
	 * With two forbidden sinks the one whose signature sorts first is reported,
	 * whatever order the call graph lists them in.
	 */
	@Test
	void reportsTheSinkThatSortsFirst() {
		CGNode threadCaller = studentNode("org.example.Student.startThread()V");
		CGNode fileCaller = studentNode("org.example.Student.deleteFile()V");
		CGNode thread = jdkForbiddenNode("java.lang.Thread.start()V", "Thread");
		CGNode file = jdkForbiddenNode("java.io.File.delete()Z", "File");
		CallGraph cg = buildBranchingCg(List.of(threadCaller, thread, fileCaller, file),
				List.of(threadCaller, fileCaller), Map.of(threadCaller, List.of(thread), fileCaller, List.of(file)),
				Map.of(thread, List.of(threadCaller), file, List.of(fileCaller)));
		WalaRule rule = new WalaRule("Rule", Set.of("java.io.File.delete", "java.lang.Thread.start"));

		assertThat(violation(rule, cg, Set.of()).getMessage()).contains("calls method <java.io.File.delete()>");
	}

	/**
	 * A missing node among the graph's nodes, its entry points or a node's callees
	 * is skipped, and the violation behind it is still reported.
	 */
	@Test
	void skipsAMissingNodeInTheGraph() {
		CGNode student = studentNode("org.example.Student.callForbidden()V");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = buildBranchingCg(Arrays.asList(null, student, sink), Arrays.asList(null, student),
				Map.of(student, Arrays.asList(null, sink)), Map.of(sink, List.of(student)));

		assertThat(violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg, Set.of()).getMessage())
				.contains("Method <org.example.Student.callForbidden()>");
	}

	/**
	 * Creating a temporary file is allowed without a policy entry, even when its
	 * whole class is forbidden.
	 */
	@Test
	void doesNotReportTheTemporaryFileCall() {
		CGNode student = studentNode("org.example.Student.makeTemp()V");
		CGNode sink = jdkForbiddenNode(
				"java.io.File.createTempFile(Ljava/lang/String;Ljava/lang/String;)Ljava/io/File;", "File");

		runAndExpectNoError(List.of(student, sink), new WalaRule("Rule", Set.of("java.io.File")));
	}

	/**
	 * Only the generated lambda helpers of the lambda factory, whose names carry a
	 * {@code $}, are left out. A call to the factory itself is reported.
	 */
	@Test
	void reportsALambdaFactoryCallWithoutASyntheticSuffix() {
		CGNode student = studentNode("org.example.Student.buildLambda()V");
		CGNode factory = jdkForbiddenNode("java.lang.invoke.LambdaMetafactory.metafactory()V", "LambdaMetafactory");

		AssertionError err = runAndExpectError(List.of(student, factory),
				new WalaRule("Uses reflection", Set.of("java.lang.invoke")));

		assertThat(err).isNotNull();
		assertThat(err.getMessage()).contains("Method <org.example.Student.buildLambda()>");
	}

	/**
	 * When the student frame is the forbidden method itself, the report names the
	 * entry point that leads to it as the caller.
	 */
	@Test
	void blamesTheEntryWhenTheStudentFrameIsTheSink() {
		CGNode entry = studentNode("org.example.Student.main()V");
		CGNode sink = studentSink("org.example.Student.selfForbidden()V");

		AssertionError err = runAndExpectError(List.of(entry, sink),
				new WalaRule("Rule", Set.of("org.example.Student.selfForbidden")));

		assertThat(err).isNotNull();
		assertThat(err.getMessage()).contains("Method <org.example.Student.main()>")
				.contains("calls method <org.example.Student.selfForbidden()>");
	}

	/**
	 * A student method that is itself forbidden, in an allow-listed class and
	 * reached only from allow-listed code, is not reported; without the allow list
	 * it is.
	 */
	@Test
	void exemptsAnAllowedStudentSink() {
		CGNode entry = studentNodeInClass("org.example.Allowed.main()V", "Lorg/example/Allowed");
		CGNode sink = studentSink("org.example.Allowed.selfForbidden()V");
		when(sink.getMethod().getDeclaringClass().getName()).thenReturn(TypeName.findOrCreate("Lorg/example/Allowed"));
		WalaRule rule = new WalaRule("Rule", Set.of("org.example.Allowed.selfForbidden"));

		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> rule.check(buildMockCg(List.of(entry, sink)),
				Set.of(new ClassPermission("org.example.Allowed"))));
		org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> rule.check(buildMockCg(List.of(entry, sink)), Set.of()));
	}

	/**
	 * The report gives the line of the first of several calls in the student's
	 * method, whatever order WALA lists them in.
	 */
	@Test
	void reportsTheSourceLine() {
		CGNode student = studentNode("org.example.Student.callForbidden()V");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallSiteReference later = mock(CallSiteReference.class);
		CallSiteReference first = mock(CallSiteReference.class);
		when(later.getProgramCounter()).thenReturn(9);
		when(first.getProgramCounter()).thenReturn(3);
		IMethod studentMethod = student.getMethod();
		when(studentMethod.getLineNumber(9)).thenReturn(50);
		when(studentMethod.getLineNumber(3)).thenReturn(42);
		CallGraph cg = buildMockCg(List.of(student, sink));
		when(cg.getPossibleSites(student, sink)).thenAnswer(inv -> List.of(later, first).iterator());

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg, Set.of());

		assertThat(err.getMessage()).contains("(Student.java:42)");
	}

	/**
	 * A class file WALA cannot read stops the check with a security error rather
	 * than a report without a file.
	 */
	@Test
	void refusesAnUnreadableClassFile() {
		CGNode student = studentNode("org.example.Student.callForbidden()V");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		IMethod studentMethod = student.getMethod();
		IClass declared = studentMethod.getDeclaringClass();
		IClassLoader loader = declared.getClassLoader();
		TypeReference reference = declared.getReference();
		ClassReader reader = mock(ClassReader.class);
		Mockito.doAnswer(inv -> {
			throw new InvalidClassFileException(0, "broken");
		}).when(reader).initClassAttributeIterator(any());
		ShrikeClass unreadable = mock(ShrikeClass.class);
		when(unreadable.getReader()).thenReturn(reader);
		when(unreadable.getClassLoader()).thenReturn(loader);
		when(unreadable.getReference()).thenReturn(reference);
		when(studentMethod.getDeclaringClass()).thenReturn(unreadable);
		WalaRule rule = new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN));

		SecurityException refused = org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class,
				() -> rule.check(buildMockCg(List.of(student, sink))));

		assertThat(refused).hasMessage(Messages.localized("security.architecture.invalid.class.file"));
	}

	// ----------------------------------------------------------------
	// Allow-listed helpers: the violation is blamed on the frame that is not
	// allowed
	// ----------------------------------------------------------------

	/**
	 * Builds the call graph of the allow-list tests: the given entries, an
	 * allow-listed helper that calls the forbidden method, and the given callers of
	 * each node.
	 *
	 * @param entries      the entry points
	 * @param nodes        every node apart from the helper and the sink
	 * @param helper       the allow-listed helper
	 * @param sink         the forbidden method
	 * @param predecessors the callers of each node, in order
	 * @return the call graph
	 */
	private static CallGraph allowListGraph(List<CGNode> entries, List<CGNode> nodes, CGNode helper, CGNode sink,
			Map<CGNode, List<CGNode>> predecessors) {
		Map<CGNode, List<CGNode>> successors = new HashMap<>();
		predecessors.forEach((callee, callers) -> callers
				.forEach(caller -> successors.computeIfAbsent(caller, unused -> new ArrayList<>()).add(callee)));
		List<CGNode> all = new ArrayList<>(nodes);
		all.add(helper);
		all.add(sink);
		return buildBranchingCg(all, entries, successors, predecessors);
	}

	/**
	 * An allow-listed helper called by an allowed and by a non-allowed entry is
	 * reported against the non-allowed one, even when the allowed caller is listed
	 * first.
	 */
	@Test
	void blamesTheNonAllowedCallerOfAnAllowedHelper() {
		CGNode allowedEntry = studentNodeInClass("org.example.Allowed2.main()V", "Lorg/example/Allowed2");
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode helper = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = allowListGraph(List.of(allowedEntry, evilEntry), List.of(allowedEntry, evilEntry), helper, sink,
				Map.of(helper, List.of(allowedEntry, evilEntry), sink, List.of(helper)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed"), new ClassPermission("org.example.Allowed2")));

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>");
	}

	/**
	 * Between an allowed entry and an allowed helper, the one frame that is not
	 * allowed is the one reported.
	 */
	@Test
	void blamesTheNearestNonAllowedFrame() {
		CGNode allowedEntry = studentNodeInClass("org.example.Allowed2.main()V", "Lorg/example/Allowed2");
		CGNode middle = studentNodeInClass("org.example.Middle.run()V", "Lorg/example/Middle");
		CGNode helper = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = allowListGraph(List.of(allowedEntry), List.of(allowedEntry, middle), helper, sink,
				Map.of(helper, List.of(middle), middle, List.of(allowedEntry), sink, List.of(helper)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed"), new ClassPermission("org.example.Allowed2")));

		assertThat(err.getMessage()).contains("Method <org.example.Middle.run()>");
	}

	/**
	 * When the nearest non-allowed caller of an allowed helper cannot be reached
	 * from any entry point, the report falls back to a path from an entry point.
	 */
	@Test
	void fallsBackWhenTheNonAllowedCallerIsUnreachable() {
		CGNode orphan = studentNodeInClass("org.example.Orphan.run()V", "Lorg/example/Orphan");
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode helper = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = allowListGraph(List.of(evilEntry), List.of(orphan, evilEntry), helper, sink,
				Map.of(helper, Arrays.asList(null, orphan, evilEntry), sink, List.of(helper)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed")));

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>");
	}

	/**
	 * A frame whose class WALA cannot name counts as not allowed: the report blames
	 * it, and, with the callers in this order, shows the allowed entry point.
	 */
	@Test
	void treatsAnUnreadableFrameAsNotAllowed() {
		CGNode allowedEntry = studentNodeInClass("org.example.Allowed2.main()V", "Lorg/example/Allowed2");
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode unreadable = studentNode("org.example.Unreadable.run()V");
		when(unreadable.getMethod().getDeclaringClass().getName()).thenThrow(new IllegalStateException("unnamed"));
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		Map<CGNode, List<CGNode>> successors = Map.of(allowedEntry, List.of(unreadable), evilEntry, List.of(unreadable),
				unreadable, List.of(sink));
		Map<CGNode, List<CGNode>> predecessors = Map.of(unreadable, List.of(allowedEntry, evilEntry), sink,
				List.of(unreadable));
		CallGraph cg = buildBranchingCg(List.of(allowedEntry, evilEntry, unreadable, sink),
				List.of(allowedEntry, evilEntry), successors, predecessors);

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed2")));

		assertThat(err.getMessage()).contains("Method <org.example.Unreadable.run()>")
				.endsWith("accesses <org.example.Allowed2.main()>");
	}

	/**
	 * The way back to an entry point is found through a diamond of callers, where
	 * the search meets one caller twice, and the report names the nearest student
	 * frame and that entry point.
	 */
	@Test
	void findsTheEntryThroughADiamond() {
		CGNode entry = studentNodeInClass("org.example.Entry.main()V", "Lorg/example/Entry");
		CGNode top = studentNodeInClass("org.example.Top.run()V", "Lorg/example/Top");
		CGNode left = studentNodeInClass("org.example.Left.run()V", "Lorg/example/Left");
		CGNode right = studentNodeInClass("org.example.Right.run()V", "Lorg/example/Right");
		CGNode caller = studentNodeInClass("org.example.Caller.run()V", "Lorg/example/Caller");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		Map<CGNode, List<CGNode>> successors = Map.of(entry, List.of(top), top, List.of(left, right), left,
				List.of(caller), right, List.of(caller), caller, List.of(sink));
		Map<CGNode, List<CGNode>> predecessors = Map.of(top, List.of(entry), left, List.of(top), right, List.of(top),
				caller, List.of(left, right), sink, List.of(caller));
		CallGraph cg = buildBranchingCg(List.of(entry, top, left, right, caller, sink), List.of(entry), successors,
				predecessors);

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg, Set.of());

		assertThat(err.getMessage()).contains("Method <org.example.Caller.run()>")
				.endsWith("accesses <org.example.Entry.main()>");
	}

	// ----------------------------------------------------------------
	// Direct accesses read by ArchUnit
	// ----------------------------------------------------------------

	/**
	 * Builds an ArchUnit access from one method to another, as the direct check
	 * reads it.
	 *
	 * @param origin         the full name of the calling method
	 * @param originOwner    the full name of the calling class
	 * @param target         the full name of the called method
	 * @param targetOwner    the full name of the called class
	 * @param resolvedMember the full name of the method the call resolves to, if
	 *                       any
	 * @return the access
	 */
	private static JavaAccess<?> access(String origin, String originOwner, String target, String targetOwner,
			Optional<String> resolvedMember) {
		JavaAccess<?> access = mock(JavaAccess.class);
		JavaCodeUnit originUnit = mock(JavaCodeUnit.class);
		JavaClass originClass = mock(JavaClass.class);
		AccessTarget accessTarget = mock(AccessTarget.class);
		JavaClass ownerClass = mock(JavaClass.class);
		when(originUnit.getFullName()).thenReturn(origin);
		when(originClass.getFullName()).thenReturn(originOwner);
		when(accessTarget.getFullName()).thenReturn(target);
		Optional<JavaMember> member = resolvedMember.map(name -> {
			JavaMember resolved = mock(JavaMember.class);
			when(resolved.getFullName()).thenReturn(name);
			return resolved;
		});
		Mockito.doReturn(member).when(accessTarget).resolveMember();
		when(ownerClass.getFullName()).thenReturn(targetOwner);
		when(ownerClass.getSimpleName()).thenReturn(targetOwner.substring(targetOwner.lastIndexOf('.') + 1));
		when(ownerClass.isFullyImported()).thenReturn(true);
		when(ownerClass.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(ownerClass));
		Mockito.doReturn(originUnit).when(access).getOrigin();
		when(access.getOriginOwner()).thenReturn(originClass);
		Mockito.doReturn(accessTarget).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(ownerClass);
		when(access.getLineNumber()).thenReturn(7);
		SourceCodeLocation location = mock(SourceCodeLocation.class);
		when(location.getSourceFileName()).thenReturn("Student.java");
		when(access.getSourceCodeLocation()).thenReturn(location);
		return access;
	}

	/**
	 * Builds the imported classes of the direct check: one class making the given
	 * accesses in the given order. Every stream is new, so a test may check twice.
	 *
	 * @param accesses the accesses
	 * @return the imported classes
	 */
	private static JavaClasses classes(JavaAccess<?>... accesses) {
		JavaClasses javaClasses = mock(JavaClasses.class);
		JavaClass javaClass = mock(JavaClass.class);
		Set<JavaAccess<?>> ordered = new LinkedHashSet<>(Arrays.asList(accesses));
		when(javaClass.getAccessesFromSelf()).thenReturn(ordered);
		when(javaClasses.stream()).thenAnswer(invocation -> Stream.of(javaClass));
		return javaClasses;
	}

	/**
	 * Of two forbidden direct calls the one that sorts first is reported, whatever
	 * order ArchUnit lists them in.
	 */
	@Test
	void reportsTheDirectAccessThatSortsFirst() {
		JavaClasses javaClasses = classes(
				access("z.Z.run()", "z.Z", "java.io.File.delete()", "java.io.File", Optional.empty()),
				access("a.A.run()", "a.A", "java.io.File.delete()", "java.io.File", Optional.empty()));
		WalaRule rule = new WalaRule("Rule", Set.of("java.io.File.delete()"));

		AssertionError err = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> rule.checkDirectAccesses(javaClasses, Set.of()));

		assertThat(err.getMessage()).contains("Method <a.A.run()>");
	}

	/**
	 * A forbidden call AspectJ moved into a method of its own is reported in the
	 * method the student wrote.
	 */
	@Test
	void reportsAWovenDirectAccessInTheWrittenMethod() {
		JavaAccess<?> access = access("a.A.execute_aroundBody0()", "a.A", "java.io.File.delete()", "java.io.File",
				Optional.empty());
		JavaClass owner = access.getOriginOwner();
		JavaMethod woven = mock(JavaMethod.class);
		when(woven.getName()).thenReturn("execute_aroundBody0");
		when(woven.getOwner()).thenReturn(owner);
		JavaCodeUnit written = mock(JavaCodeUnit.class);
		when(written.getFullName()).thenReturn("a.A.feed()");
		when(written.getOwner()).thenReturn(owner);
		JavaMethodCall call = mock(JavaMethodCall.class);
		when(call.getOrigin()).thenReturn(written);
		when(woven.getCallsOfSelf()).thenReturn(Set.of(call));
		Mockito.doReturn(woven).when(access).getOrigin();
		JavaClasses javaClasses = classes(access);

		AssertionError err = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Rule", Set.of("java.io.File.delete()")).checkDirectAccesses(javaClasses, Set.of()));

		assertThat(err.getMessage()).contains("Method <a.A.feed()>").doesNotContain("_aroundBody");
	}

	/**
	 * A direct call to a method the called class inherits from a forbidden class is
	 * reported, although the call names the subclass.
	 */
	@Test
	void reportsADirectCallInheritedFromAForbiddenClass() {
		JavaAccess<?> access = access("a.A.run()", "a.A", "p.Sub.m()", "p.Sub", Optional.empty());
		JavaClass sub = access.getTargetOwner();
		JavaClass base = ownerClass("p.Base", true);
		when(sub.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(sub, base));
		JavaClasses javaClasses = classes(access);

		org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Rule", Set.of("p.Base.m()")).checkDirectAccesses(javaClasses, Set.of(), null));
	}

	/**
	 * A direct call from an allow-listed class is not reported.
	 */
	@Test
	void exemptsADirectAccessFromAnAllowedClass() {
		JavaClasses javaClasses = classes(
				access("a.A.run()", "a.A", "java.io.File.delete()", "java.io.File", Optional.empty()));
		WalaRule rule = new WalaRule("Rule", Set.of("java.io.File.delete()"));

		org.junit.jupiter.api.Assertions.assertDoesNotThrow(
				() -> rule.checkDirectAccesses(javaClasses, Set.of(new ClassPermission("a.A")), null));
	}

	/**
	 * A direct call that creates a temporary file is allowed, even when its whole
	 * class is forbidden.
	 */
	@Test
	void allowsTheTemporaryFileCallDirectly() {
		JavaClasses javaClasses = classes(access("a.A.run()", "a.A",
				"java.io.File.createTempFile(java.lang.String, java.lang.String)", "java.io.File", Optional.empty()));
		WalaRule rule = new WalaRule("Rule", Set.of("java.io.File"));

		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> rule.checkDirectAccesses(javaClasses, Set.of()));
	}

	/**
	 * A call written against a subclass is checked against the method it resolves
	 * to, so a policy naming that method reports it, while a policy naming another
	 * method does not.
	 */
	@Test
	void matchesTheResolvedMemberOfAnInheritedCall() {
		JavaClasses javaClasses = classes(access("a.A.run()", "a.A", "p.Sub.m()", "p.Sub", Optional.of("p.Base.m()")));

		org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Rule", Set.of("p.Base.m()")).checkDirectAccesses(javaClasses, Set.of(), null));
		org.junit.jupiter.api.Assertions.assertDoesNotThrow(
				() -> new WalaRule("Rule", Set.of("p.Other.m()")).checkDirectAccesses(javaClasses, Set.of(), null));
	}

	// ----------------------------------------------------------------
	// Inherited targets
	// ----------------------------------------------------------------

	/**
	 * Builds an access to the given method of the given class, for the inherited
	 * target check.
	 *
	 * @param target      the full name of the called method
	 * @param targetOwner the called class
	 * @return the access
	 */
	private static JavaAccess<?> inheritedAccess(String target, JavaClass targetOwner) {
		JavaAccess<?> access = mock(JavaAccess.class);
		AccessTarget accessTarget = mock(AccessTarget.class);
		when(accessTarget.getFullName()).thenReturn(target);
		Mockito.doReturn(accessTarget).when(access).getTarget();
		when(access.getTargetOwner()).thenReturn(targetOwner);
		return access;
	}

	/**
	 * Builds an imported class with the given name that ArchUnit did or did not
	 * import fully, assignable only to itself.
	 *
	 * @param fullName      the class name
	 * @param fullyImported whether ArchUnit imported it fully
	 * @return the class
	 */
	private static JavaClass ownerClass(String fullName, boolean fullyImported) {
		JavaClass owner = mock(JavaClass.class);
		when(owner.getFullName()).thenReturn(fullName);
		when(owner.isFullyImported()).thenReturn(fullyImported);
		when(owner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(owner));
		return owner;
	}

	/**
	 * A field access, or a method name without a class, never matches a forbidden
	 * method through inheritance.
	 */
	@Test
	void rejectsATargetWithoutParameters() {
		JavaClass owner = ownerClass("p.A", true);

		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("p.A.f", owner), "p.A.m()")).isFalse();
		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("m()", owner), "p.A.m()")).isFalse();
	}

	/**
	 * A call whose class is the forbidden method's class matches at once.
	 */
	@Test
	void matchesWhenTheTargetIsTheForbiddenOwner() {
		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("p.A.m()", ownerClass("p.A", true)), "p.A.m()"))
				.isTrue();
	}

	/**
	 * A class whose supertypes ArchUnit cannot list stops the check with a security
	 * error.
	 */
	@Test
	void refusesAHierarchyArchUnitCannotList() {
		JavaClass owner = ownerClass("p.B", true);
		when(owner.getAllClassesSelfIsAssignableTo()).thenThrow(new IllegalStateException("incomplete"));

		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(inheritedAccess("p.B.m()", owner), "p.A.m()"))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.architecture.wala.inherited.target.unclassifiable", "p.B"));
	}

	/**
	 * When ArchUnit imported the class and all its supertypes, its answer is final:
	 * no other hierarchy is asked, so a class neither the running Java nor any
	 * hierarchy could look up is still answered.
	 */
	@Test
	void trustsACompleteArchUnitHierarchy() {
		JavaClass owner = ownerClass("p.Plain", true);
		JavaClass unrelated = ownerClass("p.Unrelated", true);
		when(owner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(owner, unrelated));

		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("p.Plain.size()", owner),
				"java.util.Collection.size()")).isFalse();
	}

	/**
	 * A class the running Java knows is not a subclass of a forbidden class the
	 * running Java does not know.
	 */
	@Test
	void answersFalseForAForbiddenOwnerTheRuntimeLacks() {
		JavaClass owner = ownerClass("java.util.ArrayList", false);

		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("java.util.ArrayList.size()", owner),
				"no.such.Forbidden.size()")).isFalse();
	}

	/**
	 * When ArchUnit did not import the class fully, the running Java decides, and a
	 * class it knows to implement the forbidden interface matches.
	 */
	@Test
	void answersFromTheRuntimeHierarchy() {
		JavaClass owner = ownerClass("java.util.ArrayList", false);

		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("java.util.ArrayList.size()", owner),
				"java.util.Collection.size()")).isTrue();
	}

	/**
	 * Student callers found behind a framework frame count towards the limit of
	 * callers looked at per forbidden method, although each of those paths is a
	 * harmless detour. A missing caller, and the framework frame calling itself,
	 * are skipped on the way.
	 */
	@Test
	void countsTheCallersBehindAFrameworkFrameTowardsTheLimit() {
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CGNode framework = aresInfraNode("de.tum.cit.ase.ares.api.Helper.load()V");
		List<CGNode> callers = new ArrayList<>();
		for (int i = 0; i < 64; i++) {
			callers.add(studentNodeInClass("org.example.Caller" + i + ".run()V", "Lorg/example/Caller" + i));
		}
		Map<CGNode, List<CGNode>> successors = new HashMap<>();
		callers.forEach(caller -> successors.put(caller, List.of(framework)));
		successors.put(framework, List.of(framework, sink));
		List<CGNode> all = new ArrayList<>(callers);
		all.add(framework);
		all.add(sink);
		List<CGNode> callersOfFramework = new ArrayList<>(Arrays.asList(null, framework));
		callersOfFramework.addAll(callers);
		CallGraph cg = buildBranchingCg(all, callers, successors,
				Map.of(sink, List.of(framework), framework, callersOfFramework));
		WalaRule rule = new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN));

		assertThatThrownBy(() -> rule.check(cg)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.architecture.wala.approaches.limit", "Rule", 64, FOR_NAME));
	}

	/**
	 * Builds a WALA hierarchy that answers each looked-up class through the given
	 * function.
	 *
	 * @param lookup the answer for each type reference
	 * @return the hierarchy
	 */
	private static IClassHierarchy hierarchy(java.util.function.Function<TypeReference, IClass> lookup) {
		IClassHierarchy hierarchy = mock(IClassHierarchy.class);
		when(hierarchy.lookupClass(any(TypeReference.class)))
				.thenAnswer(invocation -> lookup.apply(invocation.getArgument(0, TypeReference.class)));
		return hierarchy;
	}

	/**
	 * For a class the running Java does not know, WALA's hierarchy decides: no
	 * forbidden class means no match, and so does a forbidden class that is not a
	 * supertype; a class found only by the application loader counts as found.
	 */
	@Test
	void answersFromTheWalaHierarchy() {
		JavaAccess<?> access = inheritedAccess("example.CustomList.parallelStream()",
				ownerClass("example.CustomList", false));
		String forbidden = "java.util.Collection.parallelStream()";
		IClass target = mock(IClass.class);
		IClass collection = mock(IClass.class);
		IClassHierarchy withoutForbidden = hierarchy(
				reference -> "Lexample/CustomList".equals(reference.getName().toString()) ? target : null);
		IClassHierarchy unrelated = hierarchy(
				reference -> "Lexample/CustomList".equals(reference.getName().toString()) ? target : collection);
		IClassHierarchy applicationOnly = hierarchy(reference -> {
			if ("Lexample/CustomList".equals(reference.getName().toString())) {
				return ClassLoaderReference.Application.equals(reference.getClassLoader()) ? target : null;
			}
			return collection;
		});
		when(applicationOnly.isAssignableFrom(collection, target)).thenReturn(true);

		assertThat(WalaRule.matchesInheritedTarget(access, forbidden, withoutForbidden)).isFalse();
		assertThat(WalaRule.matchesInheritedTarget(access, forbidden, unrelated)).isFalse();
		assertThat(WalaRule.matchesInheritedTarget(access, forbidden, applicationOnly)).isTrue();
	}

	/**
	 * When WALA's hierarchy lacks the called class, or fails while looking it up,
	 * the check stops with a security error, and a security error raised inside the
	 * lookup is passed on unchanged.
	 */
	@Test
	void refusesWhatTheWalaHierarchyCannotAnswer() {
		JavaAccess<?> access = inheritedAccess("example.CustomList.parallelStream()",
				ownerClass("example.CustomList", false));
		String forbidden = "java.util.Collection.parallelStream()";
		SecurityException raised = new SecurityException("raised inside the lookup");

		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(access, forbidden, hierarchy(reference -> null)))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.architecture.wala.inherited.target.hierarchy.incomplete",
						"example.CustomList", "java.util.Collection"));
		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(access, forbidden, hierarchy(reference -> {
			throw new IllegalStateException("broken");
		}))).isInstanceOf(SecurityException.class).hasMessage(
				Messages.localized("security.architecture.wala.inherited.target.unclassifiable", "example.CustomList"));
		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(access, forbidden, hierarchy(reference -> {
			throw raised;
		}))).isSameAs(raised);
	}

	/**
	 * A forbidden method written without its class never matches through
	 * inheritance, since there is no class to inherit from.
	 */
	@Test
	void rejectsAForbiddenMethodWithoutAClass() {
		assertThat(WalaRule.matchesInheritedTarget(inheritedAccess("p.A.m()", ownerClass("p.A", true)), "m()"))
				.isFalse();
	}

	/**
	 * When ArchUnit imported the class but not all of its supertypes, its answer is
	 * not final, and a class neither the running Java nor any hierarchy knows stops
	 * the check with a security error.
	 */
	@Test
	void refusesWhenASupertypeWasNotImportedFully() {
		JavaClass owner = ownerClass("p.Plain", true);
		JavaClass partial = ownerClass("p.Partial", false);
		when(owner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(owner, partial));

		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(inheritedAccess("p.Plain.size()", owner),
				"java.util.Collection.size()")).isInstanceOf(SecurityException.class).hasMessage(
						Messages.localized("security.architecture.wala.inherited.target.hierarchy.incomplete",
								"p.Plain", "java.util.Collection"));
	}

	/**
	 * A class only the import knows is judged by its supertypes: the running Java
	 * answers for one that was not imported fully, whichever listed class is asked
	 * about.
	 */
	@Test
	void answersForASupertypeTheRuntimeKnows() {
		JavaClass owner = ownerClass("p.Worker", true);
		JavaClass worker = ownerClass("java.util.concurrent.ForkJoinWorkerThread", false);
		when(owner.getAllClassesSelfIsAssignableTo()).thenReturn(Set.of(owner, worker));
		JavaAccess<?> access = inheritedAccess("p.Worker.start()", owner);

		assertThat(WalaRule.matchesInheritedTarget(access, "java.lang.Thread.start()")).isTrue();
		assertThat(WalaRule.matchesInheritedTarget(access, "com.sun.media.sound.SoftAudioPusher.start()")).isFalse();
	}

	/**
	 * A supertype nobody knows leaves the answer open, unless another supertype
	 * inherits from the forbidden class. The order of the supertypes plays no part.
	 *
	 * @param unknownFirst whether the unknown supertype comes first
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void anUnknownSupertypeCountsWhateverTheOrder(boolean unknownFirst) {
		JavaClass owner = ownerClass("p.Worker", true);
		JavaClass unknown = ownerClass("p.Unknown", false);
		JavaClass worker = ownerClass("java.util.concurrent.ForkJoinWorkerThread", false);
		when(owner.getAllClassesSelfIsAssignableTo()).thenReturn(new java.util.LinkedHashSet<>(
				unknownFirst ? List.of(owner, unknown, worker) : List.of(owner, worker, unknown)));
		JavaAccess<?> access = inheritedAccess("p.Worker.start()", owner);

		assertThat(WalaRule.matchesInheritedTarget(access, "java.lang.Thread.start()")).isTrue();
		assertThatThrownBy(() -> WalaRule.matchesInheritedTarget(access, "com.sun.media.sound.SoftAudioPusher.start()"))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * An entry point listed twice, and a missing one, change nothing: the
	 * non-allowed caller of the allowed helper is still the one reported.
	 */
	@Test
	void readsEveryEntryPointOnce() {
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode helper = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = allowListGraph(Arrays.asList(evilEntry, null, evilEntry), List.of(evilEntry), helper, sink,
				Map.of(helper, List.of(evilEntry), sink, List.of(helper)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed")));

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>");
	}

	/**
	 * The search for the non-allowed caller of an allowed helper skips a missing
	 * caller and an Ares frame it has already met, looks through the Ares frames
	 * between them and reports the student frame behind them.
	 */
	@Test
	void looksThroughAnAresFrameForTheNonAllowedCaller() {
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode infra = aresInfraNode("de.tum.cit.ase.ares.api.Helper.relay()V");
		CGNode otherInfra = aresInfraNode("de.tum.cit.ase.ares.api.Helper.pass()V");
		CGNode helper = studentNodeInClass("org.example.Allowed.help()V", "Lorg/example/Allowed");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = allowListGraph(List.of(evilEntry), List.of(evilEntry, infra, otherInfra), helper, sink,
				Map.of(helper, Arrays.asList(null, infra, otherInfra), infra, List.of(otherInfra), otherInfra,
						List.of(evilEntry), sink, List.of(helper)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed")));

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>");
	}

	/**
	 * A frame whose class has no name counts as not allowed, like one whose name
	 * cannot be read: the report blames it.
	 */
	@Test
	void treatsAFrameWithoutAClassNameAsNotAllowed() {
		CGNode allowedEntry = studentNodeInClass("org.example.Allowed2.main()V", "Lorg/example/Allowed2");
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode nameless = studentNode("org.example.Nameless.run()V");
		when(nameless.getMethod().getDeclaringClass().getName()).thenReturn(null);
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		Map<CGNode, List<CGNode>> successors = Map.of(allowedEntry, List.of(nameless), evilEntry, List.of(nameless),
				nameless, List.of(sink));
		Map<CGNode, List<CGNode>> predecessors = Map.of(nameless, List.of(allowedEntry, evilEntry), sink,
				List.of(nameless));
		CallGraph cg = buildBranchingCg(List.of(allowedEntry, evilEntry, nameless, sink),
				List.of(allowedEntry, evilEntry), successors, predecessors);

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg,
				Set.of(new ClassPermission("org.example.Allowed2")));

		assertThat(err.getMessage()).contains("Method <org.example.Nameless.run()>");
	}

	/**
	 * A student caller of the forbidden method that no entry point reaches is not
	 * reported, and the reachable one still is.
	 */
	@Test
	void reportsOnlyTheCallerAnEntryPointReaches() {
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode orphan = studentNodeInClass("org.example.Orphan.run()V", "Lorg/example/Orphan");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = buildBranchingCg(List.of(evilEntry, orphan, sink), List.of(evilEntry),
				Map.of(evilEntry, List.of(sink), orphan, List.of(sink)), Map.of(sink, List.of(orphan, evilEntry)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg, Set.of());

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>").doesNotContain("org.example.Orphan");
	}

	/**
	 * An Ares frame that calls the forbidden method but that no entry point reaches
	 * does not stop the check, so an allowed caller of that method passes.
	 */
	@Test
	void anUnreachableAresCallerDoesNotStopTheCheck() {
		CGNode allowedEntry = studentNodeInClass("org.example.Allowed.main()V", "Lorg/example/Allowed");
		CGNode infra = aresInfraNode("de.tum.cit.ase.ares.api.Helper.relay()V");
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = buildBranchingCg(List.of(allowedEntry, infra, sink), List.of(allowedEntry),
				Map.of(allowedEntry, List.of(sink), infra, List.of(sink)), Map.of(sink, List.of(infra, allowedEntry)));

		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN))
				.check(cg, Set.of(new ClassPermission("org.example.Allowed"))));
	}

	/**
	 * A node WALA gives no signature is never taken for the forbidden method, and
	 * the real violation beside it is still reported.
	 */
	@Test
	void aNodeWithoutASignatureIsNoForbiddenMethod() {
		CGNode evilEntry = studentNodeInClass("org.example.Evil.main()V", "Lorg/example/Evil");
		CGNode unnamed = studentNodeInClass("org.example.Unnamed.run()V", "Lorg/example/Unnamed");
		when(unnamed.getMethod().getSignature()).thenReturn(null);
		CGNode sink = jdkForbiddenNode(FOR_NAME, "Class");
		CallGraph cg = buildBranchingCg(List.of(unnamed, evilEntry, sink), List.of(evilEntry),
				Map.of(evilEntry, List.of(sink)), Map.of(sink, List.of(evilEntry)));

		AssertionError err = violation(new WalaRule("Rule", Set.of(FOR_NAME_FORBIDDEN)), cg, Set.of());

		assertThat(err.getMessage()).contains("Method <org.example.Evil.main()>");
	}
}
