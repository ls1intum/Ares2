package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.ForeignCallBytecode;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.UsesManagement;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;

/**
 * Runs the WALA architecture test case against small fixtures and checks which
 * rule it runs, when it builds the call graph, how it caches a verdict, how it
 * reports a failure, and what it writes into a generated test. Every run of a
 * cached category carries a package permission no other test used, so no
 * verdict saved on disk by an earlier test run applies.
 */
class JavaWalaTestCaseExecutionTest {

	/** The scope every test case here is pinned to. */
	private static final String SCOPE = "student.pkg";

	/** The categories that delegate to ArchUnit and skip the verdict cache. */
	private static final Set<JavaArchitectureTestCaseSupported> DELEGATED = Set.of(
			JavaArchitectureTestCaseSupported.NATIVE_CODE, JavaArchitectureTestCaseSupported.AGENT_ATTACH,
			JavaArchitectureTestCaseSupported.ENVIRONMENT_ACCESS, JavaArchitectureTestCaseSupported.MODULE_SYSTEM,
			JavaArchitectureTestCaseSupported.JNDI_INJECTION);

	/** A folder for the files a test writes. */
	@TempDir
	Path temporaryDirectory;

	/** A class that touches nothing any rule forbids. */
	static class CleanFixture {

		/** Does nothing. */
		void idle() {
		}
	}

	/** A class that deletes a file, which the file-system rule forbids. */
	static class DeletingFixture {

		/**
		 * Deletes the given path.
		 *
		 * @param path the path to delete
		 * @throws IOException if the deletion fails
		 */
		void remove(Path path) throws IOException {
			Files.delete(path);
		}
	}

	/** A class that uses {@code java.util}, which is outside java.lang. */
	static class ListFixture {

		/**
		 * Returns an empty list.
		 *
		 * @return an empty list
		 */
		Object list() {
			return List.of();
		}
	}

	/** A class that loads a native library, which the native-code rule forbids. */
	static class LoadingFixture {

		/** Loads the library named x. */
		void load() {
			System.loadLibrary("x");
		}
	}

	/**
	 * Returns a package permission no other test case has used, so no cached
	 * verdict applies.
	 *
	 * @return a fresh permission
	 */
	private static PackagePermission uniquePermission() {
		return new PackagePermission("unique" + UUID.randomUUID().toString().replace("-", ""));
	}

	/**
	 * Builds a WALA test case pinned to {@link #SCOPE} that reads its call graph
	 * from the supplier. The names of the permitted packages are also exempted as
	 * classes, which do not exist, so a unique name keeps every category's verdict
	 * apart.
	 *
	 * @param supported the category
	 * @param classes   the classes to check
	 * @param supplier  the call graph supplier
	 * @param extra     the permitted packages
	 * @return the test case
	 */
	private static JavaWalaTestCase testCase(JavaArchitectureTestCaseSupported supported, JavaClasses classes,
			Supplier<CallGraph> supplier, PackagePermission... extra) {
		return new JavaWalaTestCase(supported, Set.of(extra), classes, supplier, exemptionsNamedLike(extra), Set.of(),
				SCOPE, false);
	}

	/**
	 * Returns an exemption for each given package name.
	 *
	 * @param permissions the package permissions
	 * @return the exemptions, which name no existing class
	 */
	private static Set<ClassPermission> exemptionsNamedLike(PackagePermission... permissions) {
		return Stream.of(permissions).map(PackagePermission::importTheFollowingPackage).map(ClassPermission::new)
				.collect(java.util.stream.Collectors.toSet());
	}

	/**
	 * Returns a supplier that counts its calls and hands out a mock call graph
	 * without entry points.
	 *
	 * @param calls the counter
	 * @return the supplier
	 */
	private static Supplier<CallGraph> countingSupplier(AtomicInteger calls) {
		CallGraph graph = Mockito.mock(CallGraph.class);
		return () -> {
			calls.incrementAndGet();
			return graph;
		};
	}

	/**
	 * Throws any throwable, a checked one too, without declaring it.
	 *
	 * @param <T>     the type the compiler takes the throwable for
	 * @param failure the throwable to throw
	 * @throws T always
	 */
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> void sneakyThrow(Throwable failure) throws T {
		throw (T) failure;
	}

	/**
	 * Returns the opening words of an Ares architecture violation, in the current
	 * language.
	 *
	 * @return the text before the first filled-in value
	 */
	private static String violationPrefix() {
		String marker = "@@marker@@";
		String filled = Messages.localized("security.archunit.violation.error", marker, marker, marker, marker);
		return filled.substring(0, filled.indexOf(marker));
	}

	/**
	 * Every call-graph category with the WALA rule it runs.
	 *
	 * @return rows of category and rule
	 */
	static Stream<Arguments> callGraphRules() {
		return Stream.of(
				Arguments.of(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_FILE_SYSTEM),
				Arguments.of(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_NETWORK),
				Arguments.of(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_EXECUTE_COMMANDS),
				Arguments.of(JavaArchitectureTestCaseSupported.THREAD_CREATION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS),
				Arguments.of(JavaArchitectureTestCaseSupported.REFLECTION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION),
				Arguments.of(JavaArchitectureTestCaseSupported.TERMINATE_JVM,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM),
				Arguments.of(JavaArchitectureTestCaseSupported.SERIALIZATION,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_SERIALIZE),
				Arguments.of(JavaArchitectureTestCaseSupported.CLASS_LOADING,
						JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_CLASSLOADERS));
	}

	/**
	 * The six categories that check classes or delegate to ArchUnit never build the
	 * call graph and pass a clean class; the other eight build it once and refuse
	 * the mock graph, which has no entry points.
	 *
	 * @param supported the category
	 */
	@ParameterizedTest
	@EnumSource(JavaArchitectureTestCaseSupported.class)
	void asksForTheCallGraphOnlyWhereARuleNeedsIt(JavaArchitectureTestCaseSupported supported) {
		boolean needsCallGraph = !(supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT
				|| DELEGATED.contains(supported));
		AtomicInteger calls = new AtomicInteger();
		JavaWalaTestCase testCase = testCase(supported, new ClassFileImporter().importClasses(CleanFixture.class),
				countingSupplier(calls), new PackagePermission("java.lang"), uniquePermission());
		Executable run = () -> testCase.executeArchitectureTestCase("WALA", "");

		if (needsCallGraph) {
			assertThrows(SecurityException.class, run);
		} else {
			assertDoesNotThrow(run);
		}

		assertEquals(needsCallGraph ? 1 : 0, calls.get());
	}

	/**
	 * Each call-graph category runs its own WALA rule, which names itself when it
	 * refuses a graph without entry points.
	 *
	 * @param supported the category
	 * @param rule      the rule the category runs
	 */
	@ParameterizedTest
	@MethodSource("callGraphRules")
	void runsTheCallGraphRuleOfEachCategory(JavaArchitectureTestCaseSupported supported, WalaRule rule) {
		JavaWalaTestCase testCase = testCase(supported, new ClassFileImporter().importClasses(CleanFixture.class),
				countingSupplier(new AtomicInteger()), uniquePermission());

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertEquals(Messages.localized("security.architecture.wala.entrypoints.empty", rule.ruleName),
				thrown.getMessage());
	}

	/**
	 * A forbidden call written directly in the class is reported before the call
	 * graph is walked, worded as an Ares violation that names the calling method
	 * and the action. The whole message is compared only in English, since the
	 * parser recognises only the English wording of a WALA violation.
	 */
	@Test
	void reportsADirectForbiddenCallBeforeTheGraph() {
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(DeletingFixture.class), countingSupplier(new AtomicInteger()),
				uniquePermission());
		String caller = DeletingFixture.class.getName() + ".remove(java.nio.file.Path)";
		String action = Messages.localized("security.archunit.action.file.system.access");

		String reported = assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""))
				.getMessage();

		assertNotEquals(Messages.localized("security.architecture.wala.entrypoints.empty",
				JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_FILE_SYSTEM.ruleName), reported);
		assertTrue(reported.startsWith(violationPrefix()), reported);
		assertTrue(reported.contains(caller), reported);
		assertTrue(reported.contains(action), reported);
		if (Locale.ENGLISH.getLanguage().equals(Locale.getDefault(Locale.Category.DISPLAY).getLanguage())) {
			assertEquals(
					Messages.localized("security.archunit.violation.error", caller, action,
							"java.nio.file.Files.delete(java.nio.file.Path)", DeletingFixture.class.getName()),
					reported);
		}
	}

	/**
	 * After one run, only the package-import category has filed a verdict; the five
	 * categories that delegate to ArchUnit have not.
	 *
	 * @param supported the category
	 * @throws ReflectiveOperationException if a private member is missing
	 */
	@ParameterizedTest
	@EnumSource(value = JavaArchitectureTestCaseSupported.class, names = { "PACKAGE_IMPORT", "NATIVE_CODE",
			"AGENT_ATTACH", "ENVIRONMENT_ACCESS", "MODULE_SYSTEM", "JNDI_INJECTION" })
	/** A violation found by a category that delegates to ArchUnit is thrown. */
	@Test
	void throwsADelegatedViolation() {
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.NATIVE_CODE,
				new ClassFileImporter().importClasses(LoadingFixture.class), countingSupplier(new AtomicInteger()),
				uniquePermission());

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertTrue(thrown.getMessage().contains(LoadingFixture.class.getName()), thrown.getMessage());
	}

	/**
	 * In WALA mode the native-code check refuses a call that reinterprets a memory
	 * segment, a raw memory access reachable below the java.lang baseline.
	 *
	 * @param folder where the calling class is written
	 * @throws IOException if the class cannot be written
	 */
	@Test
	void refusesAForeignMemoryReinterpretation(@TempDir Path folder) throws IOException {
		JavaClasses caller = ForeignCallBytecode.importCallTo(folder, "java/lang/foreign/MemorySegment", "reinterpret",
				"(J)Ljava/lang/foreign/MemorySegment;");
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.NATIVE_CODE, caller,
				countingSupplier(new AtomicInteger()), uniquePermission());

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertTrue(thrown.getMessage().contains(ForeignCallBytecode.CLASS_NAME), thrown.getMessage());
	}

	/**
	 * In WALA mode the environment check refuses reading the class path through
	 * java.lang.management, which lies below the java.lang baseline.
	 */
	@Test
	void refusesTheManagementRouteToTheClassPath() {
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.ENVIRONMENT_ACCESS,
				new ClassFileImporter().importClasses(UsesManagement.class), countingSupplier(new AtomicInteger()),
				uniquePermission());

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertTrue(thrown.getMessage().contains(UsesManagement.class.getName()), thrown.getMessage());
	}

	/**
	 * A second run with the same key is served the cached violation: the same
	 * message, and the call graph is built only once.
	 */
	@Test
	void servesTheSecondRunFromTheCache() {
		AtomicInteger calls = new AtomicInteger();
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), countingSupplier(calls), uniquePermission());

		String first = assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""))
				.getMessage();
		String second = assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""))
				.getMessage();

		assertFalse(first.isEmpty());
		assertEquals(first, second);
		assertEquals(1, calls.get());
	}

	/**
	 * A second policy that permits other packages asks the same of the file system
	 * rule, so it gets the first one's verdict without another call graph, while a
	 * policy that exempts another class gets a verdict of its own.
	 */
	@Test
	void policiesShareAVerdictUnlessTheRuleDependsOnTheirDifference() {
		AtomicInteger calls = new AtomicInteger();
		JavaClasses classes = new ClassFileImporter().importClasses(CleanFixture.class);
		for (String permitted : List.of("java.util", "java.time")) {
			JavaWalaTestCase testCase = new JavaWalaTestCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
					Set.of(new PackagePermission(permitted)), classes, countingSupplier(calls), Set.of(), Set.of(),
					SCOPE, false);
			assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""));
		}
		assertEquals(1, calls.get());

		JavaWalaTestCase otherExemption = new JavaWalaTestCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				Set.of(), classes, countingSupplier(calls), Set.of(new ClassPermission("x.Other")), Set.of(), SCOPE,
				false);
		assertThrows(SecurityException.class, () -> otherExemption.executeArchitectureTestCase("WALA", ""));
		assertEquals(2, calls.get());
	}

	/**
	 * A cached violation is thrown again and a cached pass passes again.
	 */
	@Test
	void throwsTheCachedViolationAndPassesTheCachedPass() {
		PackagePermission unique = uniquePermission();
		PackagePermission javaLang = new PackagePermission("java.lang");
		JavaWalaTestCase violating = testCase(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT,
				new ClassFileImporter().importClasses(ListFixture.class), countingSupplier(new AtomicInteger()),
				javaLang, unique);
		JavaWalaTestCase clean = testCase(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT,
				new ClassFileImporter().importClasses(CleanFixture.class), countingSupplier(new AtomicInteger()),
				javaLang, unique);

		assertThrows(SecurityException.class, () -> violating.executeArchitectureTestCase("WALA", ""));
		assertThrows(SecurityException.class, () -> violating.executeArchitectureTestCase("WALA", ""));
		assertDoesNotThrow(() -> clean.executeArchitectureTestCase("WALA", ""));
		assertDoesNotThrow(() -> clean.executeArchitectureTestCase("WALA", ""));
	}

	/**
	 * An unchecked exception or an error from building the call graph comes out as
	 * the same object; a checked exception comes out wrapped in an Ares refusal
	 * that keeps it among its causes.
	 */
	@Test
	void rethrowsAFailureOfTheGraphAsItIs() {
		PackagePermission unique = uniquePermission();
		JavaClasses classes = new ClassFileImporter().importClasses(CleanFixture.class);
		IllegalStateException unchecked = new IllegalStateException("graph");
		LinkageError error = new LinkageError("graph");
		IOException checked = new IOException("graph");
		JavaWalaTestCase uncheckedCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, classes,
				() -> {
					throw unchecked;
				}, unique);
		JavaWalaTestCase errorCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, classes, () -> {
			throw error;
		}, unique);
		JavaWalaTestCase checkedCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, classes,
				() -> {
					sneakyThrow(checked);
					return null;
				}, unique);

		assertSame(unchecked,
				assertThrows(IllegalStateException.class, () -> uncheckedCase.executeArchitectureTestCase("WALA", "")));
		assertSame(error, assertThrows(LinkageError.class, () -> errorCase.executeArchitectureTestCase("WALA", "")));
		SecurityException wrapped = assertThrows(SecurityException.class,
				() -> checkedCase.executeArchitectureTestCase("WALA", ""));
		assertEquals(Messages.localized("security.architecture.rule.evaluation.failed"), wrapped.getMessage());
		assertSame(checked, wrapped.getCause().getCause());
	}

	/** An evaluation that failed is not kept, so the next run tries again. */
	@Test
	void retriesAnEvaluationThatFailed() {
		AtomicInteger calls = new AtomicInteger();
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), () -> {
					calls.incrementAndGet();
					throw new IllegalStateException("graph");
				}, uniquePermission());

		assertThrows(IllegalStateException.class, () -> testCase.executeArchitectureTestCase("WALA", ""));
		assertThrows(IllegalStateException.class, () -> testCase.executeArchitectureTestCase("WALA", ""));

		assertEquals(2, calls.get());
	}

	/**
	 * A graph that cannot be built, which Ares reports as a SecurityException, is
	 * not kept as a verdict on the submission, so the next run tries again.
	 */
	@Test
	void retriesAGraphThatCouldNotBeBuilt() {
		AtomicInteger calls = new AtomicInteger();
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), () -> {
					calls.incrementAndGet();
					throw new SecurityException("graph");
				}, uniquePermission());

		assertEquals("graph",
				assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""))
						.getMessage());
		assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", ""));

		assertEquals(2, calls.get());
	}

	/**
	 * A rule violation without a message is thrown as it is rather than read as a
	 * pass, on the first run and again when the second run is served from the
	 * cache, which asks for the graph only once.
	 */
	@Test
	void refusesWithoutAViolationMessage() {
		AtomicInteger calls = new AtomicInteger();
		CallGraph refusingGraph = org.mockito.Mockito.mock(CallGraph.class, invocation -> {
			throw new SecurityException((String) null);
		});
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), () -> {
					calls.incrementAndGet();
					return refusingGraph;
				}, uniquePermission());

		SecurityException first = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));
		SecurityException second = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertSame(first, second);
		assertEquals(1, calls.get());
	}

	/**
	 * A graph failure without a message is never read as a pass: every run throws
	 * it as it is, and none is served from the cache.
	 */
	@Test
	void neverPassesAGraphFailureWithoutAMessage() {
		AtomicInteger calls = new AtomicInteger();
		SecurityException failure = new SecurityException((String) null);
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), () -> {
					calls.incrementAndGet();
					throw failure;
				}, uniquePermission());

		assertSame(failure,
				assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", "")));
		assertSame(failure,
				assertThrows(SecurityException.class, () -> testCase.executeArchitectureTestCase("WALA", "")));
		assertEquals(2, calls.get());
	}

	/**
	 * A refusal that is not a blocked action, such as an error in Ares itself,
	 * stays a plain {@link SecurityException} with its own text on the first run
	 * and when the second run is served from the cache, so no feedback level can
	 * shorten it like a student's blocked action. The rule raises it, since a
	 * failed call graph is never cached, and the call graph is built once.
	 */
	@Test
	void keepsAPlainRefusalPlainWhenServedFromTheCache() {
		AtomicInteger calls = new AtomicInteger();
		String text = "Ares Security Error (Reason: Ares-Code; Stage: Execution): broken setup";
		CallGraph refusingGraph = org.mockito.Mockito.mock(CallGraph.class, invocation -> {
			throw new SecurityException(text);
		});
		JavaWalaTestCase testCase = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				new ClassFileImporter().importClasses(CleanFixture.class), () -> {
					calls.incrementAndGet();
					return refusingGraph;
				}, uniquePermission());

		SecurityException first = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));
		SecurityException second = assertThrows(SecurityException.class,
				() -> testCase.executeArchitectureTestCase("WALA", ""));

		assertEquals(SecurityException.class, first.getClass());
		assertEquals(SecurityException.class, second.getClass());
		assertEquals(text, first.getMessage());
		assertEquals(text, second.getMessage());
		assertEquals(1, calls.get());
	}

	/**
	 * The two scope-aware constructors that take a ready call graph hand that graph
	 * to the rule, which refuses it for having no entry points. The classes are
	 * imported for this test alone, so no earlier verdict applies.
	 */
	@Test
	void usesTheGraphOfTheEagerConstructors() {
		JavaClasses classes = new ClassFileImporter().importClasses(CleanFixture.class);
		CallGraph graph = Mockito.mock(CallGraph.class);
		String expected = Messages.localized("security.architecture.wala.entrypoints.empty",
				JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_FILE_SYSTEM.ruleName);
		JavaWalaTestCase plain = new JavaWalaTestCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				Set.of(), classes, graph, SCOPE, false);
		JavaWalaTestCase withTestClasses = new JavaWalaTestCase(
				JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, Set.of(), classes, graph,
				exemptionsNamedLike(uniquePermission()), Set.of(), SCOPE, false);

		assertEquals(expected,
				assertThrows(SecurityException.class, () -> plain.executeArchitectureTestCase("WALA", ""))
						.getMessage());
		assertEquals(expected,
				assertThrows(SecurityException.class, () -> withTestClasses.executeArchitectureTestCase("WALA", ""))
						.getMessage());
	}

	/**
	 * A generated file-system test asks for the shared call graph of its scope; a
	 * test case without a scope refuses to write one.
	 */
	@Test
	void writesTheCallGraphBuilderIntoTheTest() {
		JavaClasses classes = new ClassFileImporter().importClasses(CleanFixture.class);
		Supplier<CallGraph> supplier = countingSupplier(new AtomicInteger());
		JavaWalaTestCase unscoped = new JavaWalaTestCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
				Set.of(), classes, supplier, null, false);

		String written = testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, classes, supplier)
				.writeArchitectureTestCase("WALA", "");
		SecurityException refused = assertThrows(SecurityException.class,
				() -> unscoped.writeArchitectureTestCase("WALA", ""));

		assertTrue(written.contains("callGraph = supervisedCallGraph(\"" + SCOPE + "\");"), written);
		assertEquals(Messages.localized("security.architecture.scope.missing"), refused.getMessage());
	}

	/**
	 * A generated test checks what Postcompile checks: a delegated category runs
	 * the ArchUnit rule over the classes, and a call-graph category checks the
	 * direct calls before the graph, so a call the graph leaves out is still seen.
	 *
	 * @param supported the category
	 */
	@ParameterizedTest
	@EnumSource(value = JavaArchitectureTestCaseSupported.class, names = "PACKAGE_IMPORT", mode = EnumSource.Mode.EXCLUDE)
	void writesTheChecksPostcompileRuns(JavaArchitectureTestCaseSupported supported) {
		String written = testCase(supported, new ClassFileImporter().importClasses(CleanFixture.class),
				countingSupplier(new AtomicInteger())).writeArchitectureTestCase("WALA", "");

		if (DELEGATED.contains(supported)) {
			assertTrue(written.contains("JavaArchunitTestCaseCollection.") && written.contains(".check(javaClasses);")
					&& !written.contains("callGraph"), written);
		} else {
			assertTrue(
					written.indexOf(".checkDirectAccesses(javaClasses, Set.of(), callGraph.getClassHierarchy());") >= 0
							&& written.indexOf(".checkDirectAccesses(") < written.indexOf(".check(callGraph);"),
					written);
		}
	}

	/** An interface that only declares a method. */
	interface DeclaringFixture {

		/** Declares a method without a body. */
		void declare();
	}

	/** An annotation without any code. */
	@interface AnnotationFixture {

		/**
		 * Declares a text.
		 *
		 * @return the text
		 */
		String value() default "";
	}

	/** An interface that deletes a file in a method with a body. */
	interface DefaultMethodFixture {

		/**
		 * Deletes the given path.
		 *
		 * @param path the path to delete
		 * @throws IOException if the deletion fails
		 */
		default void remove(Path path) throws IOException {
			Files.delete(path);
		}
	}

	/** An interface whose constant is worked out by code. */
	interface ConstantFixture {

		/** A value the class initialiser has to work out. */
		List<String> VALUES = List.of("a", "b");

		/** Declares a method, as the interface of a type does. */
		void declare();
	}

	/**
	 * Classes without any code pass every rule that follows calls, and no call
	 * graph is built for them.
	 *
	 * @param supported the category
	 */
	@ParameterizedTest
	@EnumSource(value = JavaArchitectureTestCaseSupported.class, names = { "FILESYSTEM_INTERACTION",
			"NETWORK_CONNECTION", "COMMAND_EXECUTION", "THREAD_CREATION", "REFLECTION", "TERMINATE_JVM",
			"SERIALIZATION", "CLASS_LOADING" })
	void classesWithoutCodePassWithoutACallGraph(JavaArchitectureTestCaseSupported supported) {
		AtomicInteger calls = new AtomicInteger();
		JavaWalaTestCase testCase = testCase(supported,
				new ClassFileImporter().importClasses(DeclaringFixture.class, AnnotationFixture.class),
				countingSupplier(calls), uniquePermission());

		assertDoesNotThrow(() -> testCase.executeArchitectureTestCase("WALA", ""));
		assertEquals(0, calls.get());
	}

	/**
	 * An interface with code in a method or in its initialiser is judged with a
	 * call graph, and one that deletes a file is refused.
	 */
	@Test
	void anInterfaceWithCodeIsJudged() {
		AtomicInteger calls = new AtomicInteger();
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
						new ClassFileImporter().importClasses(DeclaringFixture.class, DefaultMethodFixture.class),
						countingSupplier(calls), uniquePermission()).executeArchitectureTestCase("WALA", ""));
		assertTrue(refusal.getMessage().contains("java.nio.file.Files.delete"), refusal.getMessage());
		assertEquals(1, calls.get());

		assertThrows(SecurityException.class,
				() -> testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
						new ClassFileImporter().importClasses(ConstantFixture.class), countingSupplier(calls),
						uniquePermission()).executeArchitectureTestCase("WALA", ""));
		assertEquals(2, calls.get());
	}

	/**
	 * No class at all is still refused, since the analysis may have looked in the
	 * wrong place.
	 */
	@Test
	void noClassAtAllIsStillRefused() {
		AtomicInteger calls = new AtomicInteger();
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> testCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
						new ClassFileImporter().importClasses(), countingSupplier(calls), uniquePermission())
								.executeArchitectureTestCase("WALA", ""));
		assertEquals(1, calls.get());
		assertTrue(refusal.getMessage().contains(Messages.localized("security.architecture.file.system.access")),
				refusal.getMessage());
	}
}
