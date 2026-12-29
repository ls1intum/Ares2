package de.tum.cit.ase.ares.api.securitytest.java.creator;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.AncestorPackageExercise;
import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.aop.AOPTestCaseSupported;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.PhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.CommandPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ThreadPermission;
import de.tum.cit.ase.ares.api.securitytest.ReservedPackageGuard;
import de.tum.cit.ase.ares.api.util.ProjectSourcesFinder;
import de.tum.cit.ase.ares.api.util.StartUpProperties;
import de.tum.cit.ase.ares.integration.ConventionalGradleReport;
import de.tum.cit.ase.ares.testutilities.StudentResolverFixture;

/**
 * Test suite for the JavaCreator class.
 * <p>
 * Description: This class contains unit tests that verify the creation of Java
 * security test cases based on security policies. It tests the interaction with
 * build modes, architecture modes, and AOP modes, as well as the preparation of
 * allowed packages and classes.
 * <p>
 * Design Rationale: Tests the Creator pattern implementation for Java projects,
 * ensuring proper delegation to specialized components and correct handling of
 * security policies.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class JavaCreatorTest {

	@Mock
	private BuildMode buildMode;

	@Mock
	private ArchitectureMode architectureMode;

	@Mock
	private AOPMode aopMode;

	@Mock
	private ResourceAccesses resourceAccesses;

	@Mock
	private JavaClasses javaClasses;

	@Mock
	private CallGraph callGraph;

	@TempDir
	Path tempDir;

	private JavaCreator javaCreator;

	@BeforeEach
	void setUp() {
		MockitoAnnotations.openMocks(this);
		when(buildMode.getTestBuildDirectory()).thenReturn(tempDir.resolve("test-classes").toString());
		when(buildMode.getBuildDirectory()).thenReturn(tempDir.resolve("classes").toString());
		javaCreator = new JavaCreator();
	}

	@Nested
	@DisplayName("CacheResult Tests")
	class CacheResultTests {

		@Test
		@DisplayName("Should cache supplier result and avoid recomputation")
		void shouldCacheSupplierResult() {
			// Arrange
			@SuppressWarnings("unchecked")
			Supplier<String> mockSupplier = mock(Supplier.class);
			when(mockSupplier.get()).thenReturn("cached_value");

			// Act
			Supplier<String> cachedSupplier = javaCreator.cacheResult("cached_value", mockSupplier);
			String firstCall = cachedSupplier.get();
			String secondCall = cachedSupplier.get();

			// Assert
			assertEquals("cached_value", firstCall);
			assertEquals("cached_value", secondCall);
			verify(mockSupplier, times(1)).get(); // Should only be called once
		}

		@Test
		@DisplayName("Should handle null values in cache")
		@SuppressWarnings("unchecked")
		void shouldHandleNullValuesInCache() {
			// Arrange
			Supplier<String> mockSupplier = mock(Supplier.class);
			when(mockSupplier.get()).thenReturn(null);

			// Act - the cache is per-JavaCreator instance (fresh each @BeforeEach), so keys
			// no longer collide across tests
			Supplier<String> cachedSupplier = javaCreator.cacheResult("null_test_unique_key_abc123", mockSupplier);
			String result = cachedSupplier.get();

			// Assert
			assertNull(result);
			verify(mockSupplier, times(1)).get();
		}
	}

	@Nested
	@DisplayName("CreateTestCases Tests")
	class CreateTestCasesTests {

		/** A compiled fixture without nested classes, standing in for a test class. */
		private static final String TEST_CLASS = "example.nest.NestHostFixture$Evil";

		private String packageName;
		private String mainClassName;
		private String classpath;
		private List<ArchitectureTestCase> architectureTestCases;
		private List<AOPTestCase> aopTestCases;
		private List<PhobosTestCase> phobosTestCases;

		@BeforeEach
		void arrangeCommonScenario() throws IOException {
			packageName = "com.example";
			mainClassName = "Main";
			classpath = "/test/classpath";
			architectureTestCases = new ArrayList<>();
			aopTestCases = new ArrayList<>();
			phobosTestCases = new ArrayList<>();
			Path compiled = tempDir.resolve("test-classes/example/nest/NestHostFixture$Evil.class");
			Files.createDirectories(compiled.getParent());
			try (InputStream input = JavaCreatorTest.class.getClassLoader()
					.getResourceAsStream("example/nest/NestHostFixture$Evil.class")) {
				Files.write(compiled, Objects.requireNonNull(input, "the fixture is compiled").readAllBytes());
			}
		}

		private void stubClasspathAndArchitecture() {
			when(buildMode.getClasspath(tempDir, packageName)).thenReturn(classpath);
			when(architectureMode.getJavaClasses(classpath)).thenReturn(javaClasses);
			when(architectureMode.getCallGraph(classpath)).thenReturn(callGraph);
		}

		@Test
		@DisplayName("Should create test cases with valid parameters")
		void shouldCreateTestCasesWithValidParameters() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang", "java.util");
			List<String> essentialClasses = List.of("String", "Object");
			List<String> testClasses = List.of(TEST_CLASS);
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports())
					.thenReturn(List.of(new PackagePermission("allowed.example")));

			// Act
			assertDoesNotThrow(() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode,
					essentialPackages, essentialClasses, testClasses, packageName, mainClassName, architectureTestCases,
					aopTestCases, phobosTestCases, resourceAccesses, tempDir, true));

			// Assert
			verify(buildMode).getClasspath(tempDir, packageName);
			verify(architectureMode).getJavaClasses(classpath);
			// The call graph is built lazily through a cached Supplier and is not resolved
			// during createTestCases, so getCallGraph is never invoked here.
			verify(architectureMode, never()).getCallGraph(classpath);
			verify(resourceAccesses).regardingPackageImports();
		}

		@Test
		@DisplayName("Should handle empty essential packages")
		void shouldHandleEmptyEssentialPackages() {
			// Arrange
			List<String> essentialPackages = List.of();
			List<String> essentialClasses = List.of("TestClass");
			List<String> testClasses = List.of(TEST_CLASS);
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());

			// Act & Assert
			assertDoesNotThrow(() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode,
					essentialPackages, essentialClasses, testClasses, packageName, mainClassName, architectureTestCases,
					aopTestCases, phobosTestCases, resourceAccesses, tempDir, true));
		}

		@Test
		@DisplayName("Should handle empty essential classes")
		void shouldHandleEmptyEssentialClasses() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang");
			List<String> essentialClasses = List.of();
			List<String> testClasses = List.of();
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());

			// Act & Assert
			assertDoesNotThrow(() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode,
					essentialPackages, essentialClasses, testClasses, packageName, mainClassName, architectureTestCases,
					aopTestCases, phobosTestCases, resourceAccesses, tempDir, true));
		}

		@Test
		@DisplayName("Should use cached results for JavaClasses and CallGraph")
		void shouldUseCachedResultsForJavaClassesAndCallGraph() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang");
			List<String> essentialClasses = List.of("String");
			List<String> testClasses = List.of(TEST_CLASS);
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());

			// Act - Call twice to test caching
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
					testClasses, packageName, mainClassName, architectureTestCases, aopTestCases, phobosTestCases,
					resourceAccesses, tempDir, true);

			javaCreator.createTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
					testClasses, packageName, mainClassName, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
					resourceAccesses, tempDir, true);

			// Assert - Each method should only be called once due to static cache reuse
			verify(buildMode, times(1)).getClasspath(tempDir, packageName);
			verify(architectureMode, times(1)).getJavaClasses(classpath);
			// The call graph is built lazily through a cached Supplier; it is not resolved
			// during createTestCases, so getCallGraph is never invoked across both calls.
			verify(architectureMode, never()).getCallGraph(classpath);
		}

		@Test
		@DisplayName("Should populate architecture and AOP test case lists")
		void shouldPopulateArchitectureAndAOPTestCaseLists() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang");
			List<String> essentialClasses = List.of("String");
			List<String> testClasses = List.of(TEST_CLASS);
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());

			// Act
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
					testClasses, packageName, mainClassName, architectureTestCases, aopTestCases, phobosTestCases,
					resourceAccesses, tempDir, true);

			// Assert - The lists should be modified (exact contents depend on
			// implementation details)
			// We verify that the method completed successfully and the parameters were used
			verify(resourceAccesses).regardingPackageImports();
		}

		/**
		 * Student code declared in {@code de.tum.cit.ase}, above Ares' own API, is not
		 * refused. Its own package is not granted here; the rule adds it, with the
		 * packages below it, when it runs.
		 *
		 * @throws IOException if the fixture cannot be copied
		 */
		@Test
		@DisplayName("Should permit a supervised package that lies above a trusted namespace")
		void shouldPermitASupervisedPackageAboveATrustedNamespace() throws IOException {
			Path output = Files.createDirectories(tempDir.resolve("classes/de/tum/cit/ase"));
			try (InputStream bytecode = AncestorPackageExercise.class
					.getResourceAsStream(AncestorPackageExercise.class.getSimpleName() + ".class")) {
				Files.copy(bytecode, output.resolve(AncestorPackageExercise.class.getSimpleName() + ".class"));
			}
			String ancestorPackage = AncestorPackageExercise.class.getPackageName();
			String ancestorClasspath = tempDir.resolve("classes").toString();
			when(buildMode.getClasspath(tempDir, ancestorPackage)).thenReturn(ancestorClasspath);
			when(architectureMode.getJavaClasses(ancestorClasspath)).thenReturn(javaClasses);
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());

			assertDoesNotThrow(() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of("java"),
					List.of(), List.of(), ancestorPackage, mainClassName, architectureTestCases, aopTestCases,
					phobosTestCases, resourceAccesses, tempDir, false));

			assertFalse(architectureTestCases.isEmpty());
			assertTrue(architectureTestCases.get(0).getAllowedPackages().stream()
					.noneMatch(permission -> permission.importTheFollowingPackage().equals(ancestorPackage)));
		}

		/** The file permissions the stubbed policy grants. */
		private final List<FilePermission> fileAccesses = List.of(FilePermission.createRestrictive("src"));

		/** The network permissions the stubbed policy grants. */
		private final List<NetworkPermission> networkAccesses = List
				.of(new NetworkPermission("localhost", 8080, true, false, false));

		/** The command permissions the stubbed policy grants. */
		private final List<CommandPermission> commandAccesses = List
				.of(new CommandPermission("git", List.of("status")));

		/** The thread permissions the stubbed policy grants. */
		private final List<ThreadPermission> threadAccesses = List.of(new ThreadPermission(2, "java.lang.Thread"));

		/** The time limits the stubbed policy grants. */
		private final List<ResourceLimitsPermission> timeoutAccesses = List.of(new ResourceLimitsPermission(5L));

		/**
		 * Returns no permissions when the category is unpermitted, else the given ones.
		 *
		 * @param unpermitted whether the category gets no permission
		 * @param permissions the permissions of a permitted category
		 * @return the permissions the stubbed policy returns
		 */
		private <T> List<T> permissionsUnless(boolean unpermitted, List<T> permissions) {
			return unpermitted ? List.of() : permissions;
		}

		/**
		 * Stubs the policy: every category holds its own distinct permission, except
		 * the unpermitted ones, which hold none.
		 *
		 * @param unpermitted the categories without a permission
		 */
		private void stubAccesses(Set<JavaAOPTestCaseSupported> unpermitted) {
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			when(resourceAccesses.regardingFileSystemInteractions()).thenReturn(permissionsUnless(
					unpermitted.contains(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION), fileAccesses));
			when(resourceAccesses.everyNetworkPermission())
					.thenReturn(permissionsUnless(unpermitted.contains(JavaAOPTestCaseSupported.NETWORK_CONNECTION),
							List.<Record>copyOf(networkAccesses)));
			when(resourceAccesses.regardingCommandExecutions()).thenReturn(permissionsUnless(
					unpermitted.contains(JavaAOPTestCaseSupported.COMMAND_EXECUTION), commandAccesses));
			when(resourceAccesses.regardingThreadCreations()).thenReturn(
					permissionsUnless(unpermitted.contains(JavaAOPTestCaseSupported.THREAD_CREATION), threadAccesses));
			when(resourceAccesses.regardingTimeouts()).thenReturn(timeoutAccesses);
		}

		/**
		 * Returns what the stubbed policy holds for an AOP category.
		 *
		 * @param category    the category
		 * @param unpermitted the categories without a permission
		 * @return the permissions the category's supplier should return
		 */
		private List<?> expectedAccesses(JavaAOPTestCaseSupported category, Set<JavaAOPTestCaseSupported> unpermitted) {
			if (unpermitted.contains(category)) {
				return List.of();
			}
			return switch (category) {
			case FILESYSTEM_INTERACTION -> fileAccesses;
			case NETWORK_CONNECTION -> networkAccesses;
			case COMMAND_EXECUTION -> commandAccesses;
			case THREAD_CREATION -> threadAccesses;
			};
		}

		/**
		 * Creates the test cases over the stubbed policy, with no test classes.
		 */
		private void createCasesOverStubbedPolicy() {
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of("java.lang"), List.of(),
					List.of(), packageName, mainClassName, architectureTestCases, aopTestCases, phobosTestCases,
					resourceAccesses, tempDir, true);
		}

		/**
		 * Returns the architecture categories expected: the priority ones, then one
		 * counterpart per unpermitted AOP category in order, then the static ones.
		 *
		 * @param unpermitted the categories without a permission
		 * @return the expected architecture categories in order
		 */
		private List<ArchitectureTestCaseSupported> expectedArchitectureCategories(
				Set<JavaAOPTestCaseSupported> unpermitted) {
			List<ArchitectureTestCaseSupported> expected = new ArrayList<>(
					JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority());
			for (AOPTestCaseSupported category : JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION.getDynamic()) {
				if (unpermitted.contains(category)) {
					expected.add(
							JavaArchitectureTestCaseSupported.valueOf(((JavaAOPTestCaseSupported) category).name()));
				}
			}
			expected.addAll(JavaArchitectureTestCaseSupported.TERMINATE_JVM.getStatic());
			return expected;
		}

		/**
		 * Returns the permissions a Phobos case of the given category must carry, taken
		 * from that category alone and not from its position in the list.
		 *
		 * @param category    the Phobos category of the case
		 * @param unpermitted the categories without a permission
		 * @return the permissions expected for that category
		 */
		private List<?> expectedPhobosAccesses(JavaPhobosTestCaseSupported category,
				Set<JavaAOPTestCaseSupported> unpermitted) {
			return switch (category) {
			case FILESYSTEM_INTERACTION -> expectedAccesses(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION,
					unpermitted);
			case NETWORK_CONNECTION -> expectedAccesses(JavaAOPTestCaseSupported.NETWORK_CONNECTION, unpermitted);
			case TIMEOUT -> timeoutAccesses;
			};
		}

		/**
		 * Checks the three generated lists against the stubbed policy: each AOP and
		 * Phobos case in order with its own category's permissions, and the
		 * architecture cases in order.
		 *
		 * @param unpermitted the categories without a permission
		 */
		private void assertGeneratedCases(Set<JavaAOPTestCaseSupported> unpermitted) {
			List<AOPTestCaseSupported> aopCategories = JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION.getDynamic();
			assertFalse(aopTestCases.isEmpty());
			assertEquals(aopCategories, aopTestCases.stream().map(AOPTestCase::getAopTestCaseSupported).toList());
			for (int index = 0; index < aopCategories.size(); index++) {
				JavaAOPTestCase aopCase = (JavaAOPTestCase) aopTestCases.get(index);
				assertEquals(expectedAccesses((JavaAOPTestCaseSupported) aopCategories.get(index), unpermitted),
						aopCase.getResourceAccessSupplier().get());
			}
			assertFalse(phobosTestCases.isEmpty());
			assertEquals(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION.getPhobosTestCases(),
					phobosTestCases.stream().map(PhobosTestCase::getPhobosTestCaseSupported).toList());
			for (PhobosTestCase generated : phobosTestCases) {
				JavaPhobosTestCase phobosCase = (JavaPhobosTestCase) generated;
				assertEquals(
						expectedPhobosAccesses((JavaPhobosTestCaseSupported) phobosCase.getPhobosTestCaseSupported(),
								unpermitted),
						phobosCase.getResourceAccessSupplier().get());
			}
			assertFalse(architectureTestCases.isEmpty());
			assertEquals(expectedArchitectureCategories(unpermitted), architectureTestCases.stream()
					.map(ArchitectureTestCase::getArchitectureTestCaseSupported).toList());
			assertFalse(aopTestCases.contains(null));
			assertFalse(phobosTestCases.contains(null));
			assertFalse(architectureTestCases.contains(null));
		}

		/**
		 * With every category permitted, the cases come in order and each holds its own
		 * permissions, and the architecture cases are the priority and static ones.
		 */
		@Test
		@DisplayName("Creates every category in its order with its own permissions")
		void createsEveryCategoryInItsOrder() {
			stubAccesses(Set.of());
			createCasesOverStubbedPolicy();
			assertGeneratedCases(Set.of());
		}

		/**
		 * One unpermitted AOP category adds exactly its own architecture case between
		 * the priority and the static ones.
		 *
		 * @param unpermitted the category without a permission
		 */
		@ParameterizedTest
		@EnumSource(JavaAOPTestCaseSupported.class)
		@DisplayName("An unpermitted category gets its architecture case")
		void anUnpermittedCategoryGetsItsArchitectureCase(JavaAOPTestCaseSupported unpermitted) {
			Set<JavaAOPTestCaseSupported> none = Set.of(unpermitted);
			stubAccesses(none);
			createCasesOverStubbedPolicy();
			assertGeneratedCases(none);
			assertEquals(
					JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority().size() + 1
							+ JavaArchitectureTestCaseSupported.TERMINATE_JVM.getStatic().size(),
					architectureTestCases.size());
		}

		/**
		 * With every AOP category unpermitted, the four counterparts follow the
		 * priority cases in the order of the AOP categories.
		 */
		@Test
		@DisplayName("Every unpermitted category gets its architecture case in order")
		void everyUnpermittedCategoryGetsItsArchitectureCaseInOrder() {
			Set<JavaAOPTestCaseSupported> all = Set.of(JavaAOPTestCaseSupported.values());
			stubAccesses(all);
			createCasesOverStubbedPolicy();
			assertGeneratedCases(all);
			assertEquals(
					List.of(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
							JavaArchitectureTestCaseSupported.NETWORK_CONNECTION,
							JavaArchitectureTestCaseSupported.COMMAND_EXECUTION,
							JavaArchitectureTestCaseSupported.THREAD_CREATION),
					architectureTestCases
							.subList(JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority().size(),
									JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority().size() + 4)
							.stream().map(ArchitectureTestCase::getArchitectureTestCaseSupported).toList());
		}

		/**
		 * The call graph is not built while the cases are created. It is built once
		 * when a case first asks, and the other cases share it.
		 */
		@Test
		@DisplayName("Builds the call graph once when a case asks for it")
		void buildsTheCallGraphOnceWhenACaseAsksForIt() {
			stubAccesses(Set.of());
			createCasesOverStubbedPolicy();
			verify(architectureMode, never()).getCallGraph(classpath);
			assertTrue(architectureTestCases.size() > 1);
			JavaArchitectureTestCase first = (JavaArchitectureTestCase) architectureTestCases.get(0);
			JavaArchitectureTestCase last = (JavaArchitectureTestCase) architectureTestCases
					.get(architectureTestCases.size() - 1);
			assertSame(callGraph, first.getCallGraphSupplier().get());
			assertSame(callGraph, last.getCallGraphSupplier().get());
			verify(architectureMode, times(1)).getCallGraph(classpath);
		}

		/**
		 * A compiled class in a reserved package on the supervised class path is
		 * refused with the message that names the package and its reserved prefix.
		 *
		 * @throws IOException if the fixture cannot be copied
		 */
		@Test
		@DisplayName("Refuses a reserved class on the supervised class path")
		void refusesAReservedClassOnTheSupervisedClassPath() throws IOException {
			String reservedPackage = ReservedPackageGuard.class.getPackageName();
			String fileName = ReservedPackageGuard.class.getSimpleName() + ".class";
			Path reservedRoot = tempDir.resolve("reserved");
			Path reservedFolder = Files.createDirectories(reservedRoot.resolve(reservedPackage.replace('.', '/')));
			try (InputStream bytecode = ReservedPackageGuard.class.getResourceAsStream(fileName)) {
				Files.copy(Objects.requireNonNull(bytecode, "the class is compiled"), reservedFolder.resolve(fileName));
			}
			when(buildMode.getClasspath(tempDir, packageName)).thenReturn(reservedRoot.toString());
			String reservedPrefix = ReservedPackageGuard.reservedPrefixOf(reservedPackage);
			assertNotNull(reservedPrefix);
			SecurityException refused = assertThrows(SecurityException.class, this::createCasesOverStubbedPolicy);
			assertEquals(Messages.localized("security.policy.reserved.package", reservedPackage, reservedPrefix),
					refused.getMessage());
		}

		/**
		 * The overload without the derived flag reports the scope as derived on every
		 * architecture case, which holds the priority and the static categories.
		 */
		@Test
		@DisplayName("The overload without the flag reports the scope as derived")
		void theOverloadWithoutTheFlagReportsTheScopeAsDerived() {
			stubClasspathAndArchitecture();
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of("java.lang"), List.of(),
					List.of(), packageName, mainClassName, architectureTestCases, aopTestCases, phobosTestCases,
					resourceAccesses, tempDir);
			List<ArchitectureTestCaseSupported> categories = architectureTestCases.stream()
					.map(ArchitectureTestCase::getArchitectureTestCaseSupported).toList();
			assertFalse(architectureTestCases.isEmpty());
			assertTrue(categories.containsAll(JavaArchitectureTestCaseSupported.NATIVE_CODE.getPriority()));
			assertTrue(categories.containsAll(JavaArchitectureTestCaseSupported.TERMINATE_JVM.getStatic()));
			assertTrue(architectureTestCases.stream().allMatch(
					architectureCase -> ((JavaArchitectureTestCase) architectureCase).isSupervisedScopeWasDerived()));
		}
	}

	@Nested
	@DisplayName("Implementation Tests")
	class ImplementationTests {

		@Test
		@DisplayName("Should implement Creator interface")
		void shouldImplementCreatorInterface() {
			// Assert
			assertTrue(javaCreator instanceof Creator);
		}

		@Test
		@DisplayName("Should have public constructor")
		void shouldHavePublicConstructor() {
			// Act & Assert
			assertDoesNotThrow(() -> new JavaCreator());
		}
	}

	@Nested
	@DisplayName("Error Handling Tests")
	class ErrorHandlingTests {

		@Test
		@DisplayName("Should handle null parameters gracefully")
		void shouldHandleNullParametersGracefully() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang");
			List<String> essentialClasses = List.of("String");
			List<String> testClasses = List.of("TestClass");
			String packageName = "com.example";
			String mainClassName = "Main";
			List<ArchitectureTestCase> architectureTestCases = new ArrayList<>();
			List<AOPTestCase> aopTestCases = new ArrayList<>();
			List<PhobosTestCase> phobosTestCases = new ArrayList<>();

			// Mock buildMode to throw exception to test error handling
			when(buildMode.getClasspath(tempDir, packageName)).thenThrow(new IllegalArgumentException("Invalid path"));

			// Act & Assert - Should propagate exceptions properly
			assertThrows(IllegalArgumentException.class,
					() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassName, architectureTestCases,
							aopTestCases, phobosTestCases, resourceAccesses, tempDir, true));
		}

		@Test
		@DisplayName("Should handle buildMode exceptions")
		void shouldHandleBuildModeExceptions() {
			// Arrange
			List<String> essentialPackages = List.of("java.lang");
			List<String> essentialClasses = List.of("String");
			List<String> testClasses = List.of("TestClass");
			String packageName = "com.example";
			String mainClassName = "Main";
			List<ArchitectureTestCase> architectureTestCases = new ArrayList<>();
			List<AOPTestCase> aopTestCases = new ArrayList<>();
			List<PhobosTestCase> phobosTestCases = new ArrayList<>();

			when(buildMode.getClasspath(tempDir, packageName)).thenThrow(new RuntimeException("Build error"));

			// Act & Assert
			assertThrows(RuntimeException.class,
					() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassName, architectureTestCases,
							aopTestCases, phobosTestCases, resourceAccesses, tempDir, true));
		}
	}

	/**
	 * Checks that a malformed essential package is refused while a valid one in the
	 * JDK namespace is kept, with the packages below it. The pinned package and the
	 * test class names are checked elsewhere, and the supervised code's own
	 * packages are read from the compiled classes when the rule runs.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void prepareAllowedPackagesRejectsAMalformedEssentialPackage() throws Exception {
		Method prepare = JavaCreator.class.getDeclaredMethod("prepareAllowedPackages", List.class,
				ResourceAccesses.class);
		prepare.setAccessible(true);
		ResourceAccesses restrictive = ResourceAccesses.createRestrictive();
		assertInvocationCause(IllegalArgumentException.class,
				() -> prepare.invoke(null, List.of("com..essential"), restrictive));
		Set<PackagePermission> valid = (Set<PackagePermission>) prepare.invoke(null, List.of("java.lang"), restrictive);
		assertEquals(Set.of(new PackagePermission("java.lang")), valid);
	}

	/** Checks that a wildcard package declared in the policy is kept unchanged. */
	@Test
	@SuppressWarnings("unchecked")
	void prepareAllowedPackagesPassesAPolicyDeclaredWildcardThrough() throws Exception {
		Method prepare = JavaCreator.class.getDeclaredMethod("prepareAllowedPackages", List.class,
				ResourceAccesses.class);
		prepare.setAccessible(true);
		when(resourceAccesses.regardingPackageImports()).thenReturn(List.of(new PackagePermission("*")));
		Set<PackagePermission> result = (Set<PackagePermission>) prepare.invoke(null, List.of(), resourceAccesses);
		assertEquals(Set.of(new PackagePermission("*")), result);
	}

	/**
	 * Checks that a null entry and a blank entry are skipped, and a valid one kept.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void prepareAllowedPackagesSkipsNullAndBlankEntries() throws Exception {
		Method prepare = JavaCreator.class.getDeclaredMethod("prepareAllowedPackages", List.class,
				ResourceAccesses.class);
		prepare.setAccessible(true);
		when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
		Set<PackagePermission> result = (Set<PackagePermission>) prepare.invoke(null,
				Arrays.asList(null, " ", "java.lang"), resourceAccesses);
		assertEquals(Set.of(new PackagePermission("java.lang")), result);
	}

	/**
	 * Checks that blank entries are dropped and a malformed class name is refused
	 * before any class is exempted.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void usableClassNamesFiltersBlanksThenValidates() throws Exception {
		Method usable = JavaCreator.class.getDeclaredMethod("usableClassNames", List.class);
		usable.setAccessible(true);
		List<String> result = (List<String>) usable.invoke(null,
				Arrays.asList("com.example.Foo", "   ", null, "com.example.BarTest", ""));
		assertEquals(List.of("com.example.Foo", "com.example.BarTest"), result);
		assertInvocationCause(IllegalArgumentException.class, () -> usable.invoke(null, List.of("com..example.Foo")));
	}

	/**
	 * Asserts a reflective call fails with the given cause, unwrapping the
	 * {@link InvocationTargetException} that reflection wraps a thrown exception
	 * in.
	 *
	 * @param expected   the exception type the underlying call should raise
	 * @param invocation the reflective call under test
	 * @return the unwrapped cause, for any further assertion
	 */
	private static <T extends Throwable> T assertInvocationCause(Class<T> expected, Executable invocation) {
		InvocationTargetException wrapper = assertThrows(InvocationTargetException.class, invocation);
		return assertInstanceOf(expected, wrapper.getCause());
	}

	/**
	 * Checks that the creator reads nest members from the trusted test output and
	 * scans the whole production output for a class named like one of them.
	 */
	@Nested
	@DisplayName("Exempted nest tests")
	class ExemptedNestTests {

		/** The fixture whose nest members are exempted with it. */
		private static final String HOST = "example.nest.NestHostFixture";

		/** The fixture's package, supervised in these tests. */
		private static final String PACKAGE = "example.nest";

		/**
		 * Lays out a test output holding the fixture and an empty production output.
		 */
		@BeforeEach
		void arrangeOutputs() throws IOException {
			Path testOutput = tempDir.resolve("test-classes");
			Path productionOutput = tempDir.resolve("classes");
			Files.createDirectories(testOutput.resolve("example/nest"));
			Files.createDirectories(productionOutput.resolve("example/nest"));
			Files.write(testOutput.resolve("example/nest/NestHostFixture.class"), fixtureBytes());
			when(buildMode.getTestBuildDirectory()).thenReturn(testOutput.toString());
			when(buildMode.getBuildDirectory()).thenReturn(productionOutput.toString());
			when(buildMode.getClasspath(tempDir, PACKAGE)).thenReturn("/narrow/classpath");
			when(architectureMode.getJavaClasses("/narrow/classpath")).thenReturn(javaClasses);
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
		}

		/** Reads the compiled fixture through the test class loader. */
		private byte[] fixtureBytes() throws IOException {
			try (InputStream input = JavaCreatorTest.class.getClassLoader()
					.getResourceAsStream("example/nest/NestHostFixture.class")) {
				return Objects.requireNonNull(input, "the fixture is compiled").readAllBytes();
			}
		}

		/** Runs createTestCases with the fixture as the only test class. */
		private void createTestCases() {
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(), List.of(HOST),
					PACKAGE, "Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses, tempDir,
					true);
		}

		/**
		 * The nest members listed in the test output are exempted, without collision.
		 */
		@Test
		@DisplayName("Exempts the nest members the test output lists")
		void exemptsTheNestMembersTheTestOutputLists() {
			createTestCases();
			assertTrue(javaCreator.exemptedClassNames().containsAll(
					List.of(HOST, HOST + "$Member", HOST + "$Member$Deeper", HOST + "$1", HOST + "$Pair")));
			assertDoesNotThrow(() -> javaCreator.requireNoProductionClassNamedLikeAnExemptedOne(buildMode));
		}

		/**
		 * A production class named like a nest member is refused, although the narrower
		 * analysis classpath does not contain it.
		 */
		@Test
		@DisplayName("Refuses a production class named like a nest member outside the classpath")
		void refusesAProductionClassNamedLikeANestMember() throws IOException {
			Files.write(tempDir.resolve("classes/example/nest/NestHostFixture$Member.class"), new byte[] { 0 });
			createTestCases();
			assertThrows(SecurityException.class,
					() -> javaCreator.requireNoProductionClassNamedLikeAnExemptedOne(buildMode));
		}

		/**
		 * A declared test class the test output does not hold is refused while the test
		 * cases are created, so its bare name never becomes an exemption a student
		 * class could take over.
		 */
		@Test
		@DisplayName("Refuses a declared test class that was never compiled")
		void refusesADeclaredTestClassThatWasNeverCompiled() {
			SecurityException refused = assertThrows(SecurityException.class,
					() -> javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(),
							List.of(HOST, "example.nest.GhostTest"), PACKAGE, "Main", new ArrayList<>(),
							new ArrayList<>(), new ArrayList<>(), resourceAccesses, tempDir, true));
			assertTrue(refused.getMessage().contains("example.nest.GhostTest"), refused.getMessage());
		}
	}

	/**
	 * Checks that a run is refused when the classes the rules analyse are none
	 * while the production output holds some, and let through otherwise.
	 */
	@Nested
	@DisplayName("Supervised classes tests")
	class SupervisedClassesTests {

		/** The package supervised in these tests. */
		private static final String PACKAGE = "example.nest";

		/** Copies the compiled fixture into the given folder. */
		private void compileFixtureInto(Path folder) throws IOException {
			Files.createDirectories(folder);
			try (InputStream input = JavaCreatorTest.class.getClassLoader()
					.getResourceAsStream("example/nest/NestHostFixture.class")) {
				Files.copy(Objects.requireNonNull(input, "the fixture is compiled"),
						folder.resolve("NestHostFixture.class"));
			}
		}

		/** Creates the test cases with the given folder as the analysed one. */
		private void createTestCasesFor(Path supervisedFolder) {
			createTestCasesFor(supervisedFolder, new ClassFileImporter().importPath(supervisedFolder));
		}

		/** Creates the test cases with the given folder and analysed classes. */
		private void createTestCasesFor(Path supervisedFolder, JavaClasses analysedClasses) {
			String classPath = supervisedFolder.toString();
			when(buildMode.getClasspath(tempDir, PACKAGE)).thenReturn(classPath);
			when(architectureMode.getJavaClasses(classPath)).thenReturn(analysedClasses);
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(), List.of(), PACKAGE,
					"Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses, tempDir, true);
		}

		/** A scope holding a compiled class is accepted. */
		@Test
		@DisplayName("Accepts a scope holding a compiled class")
		void acceptsAScopeHoldingACompiledClass() throws IOException {
			Path scope = tempDir.resolve("classes/example/nest");
			compileFixtureInto(scope);
			createTestCasesFor(scope);
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/** An empty scope is refused while the output holds a class elsewhere. */
		@Test
		@DisplayName("Refuses an empty scope while classes are compiled elsewhere")
		void refusesAnEmptyScopeWhileClassesAreCompiledElsewhere() throws IOException {
			compileFixtureInto(tempDir.resolve("classes/example/other"));
			createTestCasesFor(Files.createDirectories(tempDir.resolve("classes/example/nest")));
			assertThrows(SecurityException.class, () -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * A missing scope is refused while the output holds a class. The path is the
		 * one a withinPath with "\" separators used to resolve to on Windows.
		 */
		@Test
		@DisplayName("Refuses a missing scope while classes are compiled")
		void refusesAMissingScopeWhileClassesAreCompiled() throws IOException {
			compileFixtureInto(tempDir.resolve("classes/example/nest"));
			createTestCasesFor(tempDir.resolve("classes/classes/java/main/example/nest"));
			assertThrows(SecurityException.class, () -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * A missing test-output scope is refused while the test output holds a class,
		 * although the production output is empty.
		 */
		@Test
		@DisplayName("Refuses a missing test scope while test classes are compiled")
		void refusesAMissingTestScopeWhileTestClassesAreCompiled() throws IOException {
			Files.createDirectories(tempDir.resolve("classes"));
			compileFixtureInto(tempDir.resolve("test-classes/example/nest"));
			Path scope = tempDir.resolve("test-classes/example/typo");
			createTestCasesFor(scope);
			SecurityException refused = assertThrows(SecurityException.class,
					() -> javaCreator.requireSupervisedClasses(buildMode));
			assertEquals(Messages.localized("security.policy.supervised.classes.missing", scope.toString(),
					tempDir.resolve("test-classes")), refused.getMessage());
		}

		/**
		 * A missing test-output scope is refused while the production output holds a
		 * class, although the test output is empty.
		 */
		@Test
		@DisplayName("Refuses a missing test scope while production classes are compiled")
		void refusesAMissingTestScopeWhileProductionClassesAreCompiled() throws IOException {
			compileFixtureInto(tempDir.resolve("classes/example/nest"));
			createTestCasesFor(tempDir.resolve("test-classes/example/typo"));
			assertThrows(SecurityException.class, () -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * The rules' own classes decide, not the folder: a scope whose classes the
		 * analysis left out is refused.
		 */
		@Test
		@DisplayName("Refuses a scope whose classes the analysis left out")
		void refusesAScopeWhoseClassesTheAnalysisLeftOut() throws IOException {
			Path scope = tempDir.resolve("classes/example/nest");
			compileFixtureInto(scope);
			createTestCasesFor(scope, new ClassFileImporter().importClasses());
			assertThrows(SecurityException.class, () -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * A creator reused after compiling still analyses its first, empty import, so
		 * it is refused.
		 */
		@Test
		@DisplayName("Refuses a reused creator whose cached import was empty")
		void refusesAReusedCreatorWhoseCachedImportWasEmpty() throws IOException {
			Path scope = Files.createDirectories(tempDir.resolve("classes/example/nest"));
			createTestCasesFor(scope);
			compileFixtureInto(scope);
			createTestCasesFor(scope);
			assertThrows(SecurityException.class, () -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * A directory named like a class file is not a compiled class, so an output
		 * holding only that is still an exercise with nothing compiled.
		 */
		@Test
		@DisplayName("Ignores a directory named like a class file")
		void ignoresADirectoryNamedLikeAClassFile() throws IOException {
			Files.createDirectories(tempDir.resolve("classes/assets/cache.class"));
			createTestCasesFor(tempDir.resolve("classes/example/nest"));
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * Nothing compiled at all is an exercise the student has yet to fill, and is
		 * let through rather than turned into an Ares error.
		 */
		@Test
		@DisplayName("Accepts an exercise with nothing compiled yet")
		void acceptsAnExerciseWithNothingCompiledYet() throws IOException {
			Files.createDirectories(tempDir.resolve("classes"));
			createTestCasesFor(tempDir.resolve("classes/example/nest"));
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * A production scope never looks at the test output: an empty production output
		 * is accepted although the test output holds the instructor's compiled tests.
		 * The same outputs under a test scope are refused, which the missing test scope
		 * case above checks.
		 */
		@Test
		@DisplayName("Ignores the test output for a production scope")
		void ignoresTheTestOutputForAProductionScope() throws IOException {
			Files.createDirectories(tempDir.resolve("classes"));
			compileFixtureInto(tempDir.resolve("test-classes/example/nest"));
			createTestCasesFor(tempDir.resolve("classes/example/nest"));
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * Compiles a package descriptor and a module descriptor into the folder.
		 *
		 * @param classes the folder to compile into
		 */
		private void compileDescriptorsInto(Path classes) throws IOException {
			Path sources = Files.createDirectories(tempDir.resolve("descriptor-src/example/nest"));
			Path moduleInfo = Files.writeString(tempDir.resolve("descriptor-src/module-info.java"),
					"module fixture { }");
			Path packageInfo = Files.writeString(sources.resolve("package-info.java"), "package example.nest;");
			Files.createDirectories(classes);
			assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-Xpkginfo:always",
					"-d", classes.toString(), moduleInfo.toString(), packageInfo.toString()));
			assertTrue(Files.isRegularFile(classes.resolve("module-info.class")));
			assertTrue(Files.isRegularFile(classes.resolve("example/nest/package-info.class")));
		}

		/** An output with no production folder at all holds nothing and is accepted. */
		@Test
		@DisplayName("Accepts a project without a production output")
		void acceptsAProjectWithoutAProductionOutput() {
			assertFalse(Files.exists(tempDir.resolve("classes")));
			createTestCasesFor(tempDir.resolve("classes/example/nest"));
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * An output holding only package and module descriptors and a resource file is
		 * not compiled code, so a missing scope is accepted.
		 */
		@Test
		@DisplayName("Ignores descriptors and resources")
		void ignoresDescriptorsAndResources() throws IOException {
			Path classes = tempDir.resolve("classes");
			compileDescriptorsInto(classes);
			Files.writeString(classes.resolve("app.properties"), "key=value");
			createTestCasesFor(classes.resolve("example/missing"));
			assertDoesNotThrow(() -> javaCreator.requireSupervisedClasses(buildMode));
		}

		/**
		 * An output folder Ares cannot read is refused, not trusted. The test is
		 * skipped where the file system has no permissions or ignores them, as for an
		 * administrator.
		 */
		@Test
		@DisplayName("Refuses an output it cannot read")
		void refusesAnOutputItCannotRead() throws IOException {
			assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
					"needs a POSIX file system");
			Path unreadable = Files.createDirectories(tempDir.resolve("classes/hidden"));
			Set<PosixFilePermission> original = Files.getPosixFilePermissions(unreadable);
			try {
				Files.setPosixFilePermissions(unreadable, Set.of());
				assumeFalse(Files.isReadable(unreadable), "the file system ignores permissions");
				Path scope = tempDir.resolve("classes/example/nest");
				createTestCasesFor(scope);
				SecurityException refused = assertThrows(SecurityException.class,
						() -> javaCreator.requireSupervisedClasses(buildMode));
				assertEquals(Messages.localized("security.policy.supervised.classes.missing", scope.toString(),
						tempDir.resolve("classes")), refused.getMessage());
			} finally {
				Files.setPosixFilePermissions(unreadable, original);
			}
		}

		/**
		 * A creator bound to a build configuration measures the configuration's
		 * production output, not the build mode's: it refuses while a class lies there
		 * and accepts once the folder is empty.
		 */
		@Test
		@DisplayName("Checks the configured production output")
		void checksTheConfiguredProductionOutput() throws IOException {
			Path configuredOutput = Files.createDirectories(tempDir.resolve("configured-classes"));
			compileFixtureInto(configuredOutput.resolve("example/nest"));
			BuildToolConfiguration configuration = new BuildToolConfiguration(buildMode, tempDir, List.of(), List.of(),
					configuredOutput, tempDir.resolve("configured-test-classes"));
			Path scope = tempDir.resolve("missing/example/nest");
			JavaCreator bound = new JavaCreator(configuration);
			when(architectureMode.getJavaClasses(anyString())).thenReturn(javaClasses);
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			bound.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(), List.of(), PACKAGE,
					"Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses, scope, true);
			SecurityException refused = assertThrows(SecurityException.class,
					() -> bound.requireSupervisedClasses(buildMode));
			assertEquals(
					Messages.localized("security.policy.supervised.classes.missing",
							configuration.classpath(scope, PACKAGE), configuration.productionOutputRoot()),
					refused.getMessage());
			Files.delete(configuredOutput.resolve("example/nest/NestHostFixture.class"));
			assertDoesNotThrow(() -> bound.requireSupervisedClasses(buildMode));
		}
	}

	/**
	 * Checks that an AspectJ run is refused when a supervised class was built
	 * without the Ares aspects, while instrumentation, which needs no weaving, is
	 * not.
	 */
	@Nested
	@DisplayName("Weaving tests")
	class WeavingTests {

		/** The package supervised in these tests. */
		private static final String PACKAGE = "example.nest";

		/** The folder the supervised classes are compiled into. */
		private Path scope;

		/** Compiles a class with plain javac, so it carries no Ares aspect. */
		private void compileUnwovenClass() throws IOException {
			Path source = Files.createDirectories(tempDir.resolve("src/example/nest")).resolve("Plain.java");
			Files.writeString(source, "package example.nest; public class Plain { }");
			Path classes = Files.createDirectories(tempDir.resolve("classes"));
			assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d",
					classes.toString(), source.toString()));
		}

		/** Copies the fixture this build wove with the Ares aspects into the scope. */
		private void copyWovenFixture() throws IOException {
			Files.createDirectories(scope);
			try (InputStream input = JavaCreatorTest.class.getClassLoader()
					.getResourceAsStream("example/nest/NestHostFixture.class")) {
				Files.copy(Objects.requireNonNull(input, "the fixture is compiled"),
						scope.resolve("NestHostFixture.class"));
			}
		}

		/** Creates the test cases over the scope, with no test classes exempted. */
		private void createTestCases() {
			String classPath = scope.toString();
			when(buildMode.getClasspath(tempDir, PACKAGE)).thenReturn(classPath);
			when(architectureMode.getJavaClasses(classPath)).thenReturn(new ClassFileImporter().importPath(scope));
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(), List.of(), PACKAGE,
					"Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses, tempDir, true);
		}

		/** Resolves the scope below the temporary project. */
		@BeforeEach
		void resolveScope() {
			scope = tempDir.resolve("classes/example/nest");
		}

		/** An AspectJ run over a class built without the aspects is refused. */
		@Test
		@DisplayName("Refuses an unwoven class under AspectJ")
		void refusesAnUnwovenClassUnderAspectJ() throws IOException {
			compileUnwovenClass();
			createTestCases();
			SecurityException refusal = assertThrows(SecurityException.class,
					() -> javaCreator.requireWovenSupervisedClasses(AOPMode.ASPECTJ));
			assertTrue(refusal.getMessage().contains("example.nest.Plain"), refusal.getMessage());
		}

		/**
		 * The same class is not refused under instrumentation, which needs no weaving.
		 */
		@Test
		@DisplayName("Accepts an unwoven class under instrumentation")
		void acceptsAnUnwovenClassUnderInstrumentation() throws IOException {
			compileUnwovenClass();
			createTestCases();
			assertDoesNotThrow(() -> javaCreator.requireWovenSupervisedClasses(AOPMode.INSTRUMENTATION));
		}

		/** A class this build wove with the Ares aspects passes under AspectJ. */
		@Test
		@DisplayName("Accepts a woven class under AspectJ")
		void acceptsAWovenClassUnderAspectJ() throws IOException {
			copyWovenFixture();
			createTestCases();
			assertDoesNotThrow(() -> javaCreator.requireWovenSupervisedClasses(AOPMode.ASPECTJ));
		}

		/** A creator that has read no classes yet has nothing to refuse. */
		@Test
		@DisplayName("Accepts a creator that has read no classes")
		void acceptsACreatorThatHasReadNoClasses() {
			assertDoesNotThrow(() -> javaCreator.requireWovenSupervisedClasses(AOPMode.ASPECTJ));
		}
	}

	/** Checks that supervised code may not supply its own address resolver. */
	@Nested
	@DisplayName("Address resolver tests")
	class AddressResolverTests {

		/**
		 * Reads classes as the supervised ones of a run.
		 *
		 * @param classes the folder holding them
		 */
		private void superviseClassesIn(Path classes) {
			String classPath = classes.toString();
			when(buildMode.getClasspath(tempDir, "example")).thenReturn(classPath);
			when(architectureMode.getJavaClasses(classPath)).thenReturn(new ClassFileImporter().importPath(classes));
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			javaCreator.createTestCases(buildMode, architectureMode, aopMode, List.of(), List.of(), List.of(),
					"example", "Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses,
					tempDir, true);
		}

		/** A supervised class that supplies a resolver is refused by its name. */
		@Test
		@DisplayName("Refuses a supervised address resolver")
		void refusesASupervisedAddressResolver() throws IOException {
			Path resolver = StudentResolverFixture.compile(tempDir);
			assumeTrue(resolver != null, "a resolver can only be supplied from Java 18 on");
			superviseClassesIn(resolver);
			SecurityException refusal = assertThrows(SecurityException.class,
					() -> javaCreator.requireNoAddressResolver());
			assertTrue(refusal.getMessage().contains("StudentResolverProvider"), refusal.getMessage());
		}

		/** Ordinary supervised classes, or none read yet, are not refused. */
		@Test
		@DisplayName("Accepts classes that supply no address resolver")
		void acceptsClassesWithoutAnAddressResolver() throws IOException {
			assertDoesNotThrow(() -> javaCreator.requireNoAddressResolver());
			Path source = Files.writeString(tempDir.resolve("Plain.java"), "public class Plain { }");
			Path classes = Files.createDirectories(tempDir.resolve("plain"));
			assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d",
					classes.toString(), source.toString()));
			superviseClassesIn(classes);
			assertDoesNotThrow(() -> javaCreator.requireNoAddressResolver());
		}
	}

	/**
	 * Checks when a project without a production output counts as an empty
	 * submission, as Gradle leaves one that has no source file.
	 */
	@Nested
	@DisplayName("Empty submission tests")
	class EmptySubmissionTests {

		/** The package supervised in these tests. */
		private static final String PACKAGE = "example.nest";

		/**
		 * Creates the test cases of a Gradle project that compiled nothing.
		 *
		 * @param rootsComplete whether every production source root is known
		 * @param withinPath    the part of the project to analyse
		 * @return the creator
		 */
		private JavaCreator createTestCases(boolean rootsComplete, Path withinPath) {
			return createTestCases(
					new BuildToolConfiguration(BuildMode.GRADLE, tempDir, List.of(tempDir.resolve("src/main/java")),
							List.of(tempDir.resolve("src/test/java")), tempDir.resolve("build/classes/java/main"),
							tempDir.resolve("build/classes/java/test"), rootsComplete, true),
					withinPath);
		}

		/**
		 * Creates the test cases of a project that compiled no Java.
		 *
		 * @param configuration the build of the project
		 * @param withinPath    the part of the project to analyse
		 * @return the creator
		 */
		private JavaCreator createTestCases(BuildToolConfiguration configuration, Path withinPath) {
			JavaCreator bound = new JavaCreator(configuration);
			when(architectureMode.getJavaClasses(anyString())).thenReturn(new ClassFileImporter().importClasses());
			when(resourceAccesses.regardingPackageImports()).thenReturn(List.of());
			bound.createTestCases(BuildMode.GRADLE, architectureMode, aopMode, List.of(), List.of(), List.of(), PACKAGE,
					"Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), resourceAccesses, withinPath,
					false);
			return bound;
		}

		/** Creates the test cases for the whole production output. */
		private JavaCreator createTestCases(boolean rootsComplete) {
			return createTestCases(rootsComplete, Path.of("classes/java/main"));
		}

		/** Expects the missing output to be refused and nothing to count as empty. */
		private void assertRefused(JavaCreator bound) {
			SecurityException refused = assertThrows(SecurityException.class,
					() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertEquals(
					Messages.localized("security.policy.exempted.class.output.unreadable",
							BuildToolConfiguration.canonicalise(tempDir.resolve("build/classes/java/main"))),
					refused.getMessage());
			assertFalse(bound.submissionIsKnownToBeEmpty());
		}

		/** A missing source folder is an empty submission. */
		@Test
		@DisplayName("Accepts a missing source folder")
		void acceptsAMissingSourceFolder() {
			JavaCreator bound = createTestCases(true);
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** So is one holding only folders and the file that keeps them in Git. */
		@Test
		@DisplayName("Accepts folders and .gitkeep")
		void acceptsFoldersAndGitkeep() throws IOException {
			Path folder = Files.createDirectories(tempDir.resolve("src/main/java/example/nest"));
			Files.writeString(folder.resolve(".gitkeep"), "");
			JavaCreator bound = createTestCases(true);
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** A source file without an output means the output is looked for wrongly. */
		@Test
		@DisplayName("Refuses a source file without an output")
		void refusesASourceFileWithoutAnOutput() throws IOException {
			Path folder = Files.createDirectories(tempDir.resolve("src/main/java/example/nest"));
			Files.writeString(folder.resolve("Main.java"), "package example.nest; class Main { }");
			assertRefused(createTestCases(true));
		}

		/**
		 * A file that is no source code does not make a submission, whatever its name.
		 */
		@ParameterizedTest
		@DisplayName("Accepts files that hold no source code")
		@ValueSource(strings = { "README.md", ".gitignore", "example/nest/notes.txt", "example/nest/java",
				"example/nest/package-info.java" })
		void acceptsFilesThatHoldNoSourceCode(String file) throws IOException {
			write("src/main/java/" + file);
			JavaCreator bound = createTestCases(true);
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** Source code of any language of the JVM counts, in either letter case. */
		@ParameterizedTest
		@DisplayName("Refuses source code of every language")
		@ValueSource(strings = { "Main.java", "Main.JAVA", "Main.kt", "main.kts", "Main.groovy", "Main.scala",
				"Main.aj", "main.clj" })
		void refusesSourceCodeOfEveryLanguage(String file) throws IOException {
			write("src/main/java/example/nest/" + file);
			assertRefused(createTestCases(true));
		}

		/** A link may lead to source code, so it counts as some. */
		@Test
		@DisplayName("Refuses a link among the sources")
		void refusesALinkAmongTheSources() throws IOException {
			assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
			Files.createDirectories(tempDir.resolve("src/main/java"));
			Files.createSymbolicLink(tempDir.resolve("src/main/java/example"),
					Files.createDirectories(tempDir.resolve("elsewhere")));
			assertRefused(createTestCases(true));
		}

		/** A class in any further output of the build is a submission. */
		@ParameterizedTest
		@DisplayName("Refuses a class in a further output")
		@ValueSource(strings = { "build/classes/kotlin/main/example/nest/Main.class",
				"build/classes/groovy/main/Main.class", "build/resources/main/example/nest/Main.class" })
		void refusesAClassInAFurtherOutput(String file) throws IOException {
			write(file);
			assertRefused(createTestCases(true));
		}

		/** With an empty output of Java too, such a class keeps every rule running. */
		@Test
		@DisplayName("Keeps the rules for a class beside an empty output")
		void keepsTheRulesForAClassBesideAnEmptyOutput() throws IOException {
			Files.createDirectories(tempDir.resolve("build/classes/java/main"));
			write("build/classes/kotlin/main/example/nest/Main.class");
			assertFalse(createTestCases(true).submissionIsKnownToBeEmpty());
		}

		/** A class declared in a package-info.java keeps every rule running. */
		@Test
		@DisplayName("Keeps the rules for a class from a package-info.java")
		void keepsTheRulesForAClassFromAPackageInfo() throws IOException {
			write("src/main/java/example/nest/package-info.java");
			write("build/classes/java/main/example/nest/Hidden.class");
			assertFalse(createTestCases(true).submissionIsKnownToBeEmpty());
		}

		/** A link among the outputs may lead to classes, so it is refused. */
		@Test
		@DisplayName("Refuses a link among the outputs")
		void refusesALinkAmongTheOutputs() throws IOException {
			assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
			Files.createDirectories(tempDir.resolve("build/classes/kotlin"));
			Files.createSymbolicLink(tempDir.resolve("build/classes/kotlin/main"),
					Files.createDirectories(tempDir.resolve("elsewhere")));
			assertRefused(createTestCases(true));
		}

		/** A folder Ares cannot read may hold a class. */
		@Test
		@DisplayName("Refuses an unreadable further output")
		void refusesAnUnreadableFurtherOutput() throws IOException {
			assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
			Path hidden = Files.createDirectories(tempDir.resolve("build/classes/kotlin/main/example"));
			Files.setPosixFilePermissions(hidden, Set.of());
			try {
				assumeFalse(Files.isReadable(hidden));
				assertRefused(createTestCases(true));
			} finally {
				Files.setPosixFilePermissions(hidden, Set.of(PosixFilePermission.values()));
			}
		}

		/** Resources that are no classes, and the tests, are no submission. */
		@Test
		@DisplayName("Accepts resources and compiled tests")
		void acceptsResourcesAndCompiledTests() throws IOException {
			write("build/resources/main/settings.properties");
			write("build/classes/java/test/example/nest/MainTest.class");
			JavaCreator bound = createTestCases(true);
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** Where Gradle puts further outputs is unknown for any other folder. */
		@Test
		@DisplayName("Refuses an output in an unknown place")
		void refusesAnOutputInAnUnknownPlace() {
			JavaCreator bound = createTestCases(new BuildToolConfiguration(BuildMode.GRADLE, tempDir,
					List.of(tempDir.resolve("src/main/java")), List.of(tempDir.resolve("src/test/java")),
					tempDir.resolve("out/main"), tempDir.resolve("out/test"), true, true), Path.of("main"));
			assertThrows(SecurityException.class,
					() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertFalse(bound.submissionIsKnownToBeEmpty());
		}

		/**
		 * Creates the test cases of a Gradle project as Ares discovers it, for these
		 * JVM start-up values.
		 *
		 * @param buildFile the lines of the build file after the Java plugin
		 * @param startUp   the start-up values, with the report if there is one
		 * @return the creator
		 */
		private JavaCreator createDiscovered(String buildFile, Map<String, String> startUp) throws IOException {
			Files.writeString(tempDir.resolve("build.gradle"), "plugins { id 'java' }\n" + buildFile);
			try (MockedStatic<StartUpProperties> values = mockStatic(StartUpProperties.class)) {
				values.when(StartUpProperties::snapshot).thenReturn(new StartUpProperties.Snapshot(startUp, null));
				return createTestCases(ProjectSourcesFinder.discover(tempDir, BuildMode.GRADLE),
						Path.of("classes/java/main"));
			}
		}

		/** The start-up values of a valid report for the conventional folders. */
		private Map<String, String> report() {
			Map<String, String> values = new HashMap<>();
			ConventionalGradleReport.arguments(BuildToolConfiguration.canonicalise(tempDir)).stream()
					.map(argument -> argument.substring("-D".length()).split("=", 2))
					.forEach(entry -> values.put(entry[0], entry[1]));
			return values;
		}

		/** A report in which Gradle says it cannot name every folder. */
		private Map<String, String> problem() {
			Map<String, String> values = report();
			values.put("ares.gradle.sourceRoots.problem", "other+classes");
			return values;
		}

		/** The start-up values of runs without a valid report. */
		private List<Map<String, String>> unusableReports() {
			Map<String, String> malformed = report();
			malformed.remove("ares.gradle.mainOutputRoot");
			return List.of(Map.of(), problem(), malformed);
		}

		/**
		 * With a valid report, a template without source code is an empty submission.
		 */
		@Test
		@DisplayName("Accepts an empty template with a valid report")
		void acceptsAnEmptyTemplateWithAValidReport() throws IOException {
			write("src/main/java/README.md");
			write("build/classes/.DS_Store");
			JavaCreator bound = createDiscovered("", report());
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** Without one, Ares cannot know every output, so it refuses even that. */
		@Test
		@DisplayName("Refuses an empty template without a valid report")
		void refusesAnEmptyTemplateWithoutAValidReport() throws IOException {
			write("src/main/java/README.md");
			for (Map<String, String> startUp : unusableReports()) {
				assertRefused(createDiscovered("", startUp));
			}
		}

		/** Maven names no outputs, so a missing one is refused there too. */
		@Test
		@DisplayName("Refuses an empty template built with Maven")
		void refusesAnEmptyTemplateBuiltWithMaven() throws IOException {
			write("src/main/java/README.md");
			Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
			JavaCreator bound = createTestCases(ProjectSourcesFinder.discover(tempDir, BuildMode.MAVEN),
					Path.of("classes"));
			assertThrows(SecurityException.class,
					() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.MAVEN));
			assertFalse(bound.submissionIsKnownToBeEmpty());
		}

		/** A class in a folder only the build file names is not overlooked. */
		@ParameterizedTest
		@DisplayName("Refuses a class where only the build file puts it")
		@CsvSource(delimiter = '|', value = {
				"layout.buildDirectory = file('out') | out/classes/kotlin/main/example/nest/Main.class",
				"sourceSets.main.output.resourcesDir = file('build/res') | build/res/example/nest/Main.class",
				"sourceSets { model } | build/classes/java/model/example/nest/Main.class" })
		void refusesAClassWhereOnlyTheBuildFilePutsIt(String buildFile, String compiled) throws IOException {
			write(compiled);
			for (Map<String, String> startUp : unusableReports()) {
				assertRefused(createDiscovered(buildFile, startUp));
			}
		}

		/** Some file systems find a class whatever the letter case of its ending. */
		@Test
		@DisplayName("Refuses a class with an ending in capitals")
		void refusesAClassWithAnEndingInCapitals() throws IOException {
			write("build/resources/main/example/nest/Main.CLASS");
			assertRefused(createDiscovered("", report()));
		}

		/** Writes a small file, with its folders. */
		private void write(String file) throws IOException {
			Path target = tempDir.resolve(file);
			Files.createDirectories(target.getParent());
			Files.writeString(target, "content");
		}

		/** Source folders Ares may not know prove nothing. */
		@Test
		@DisplayName("Refuses incompletely known source folders")
		void refusesIncompletelyKnownSourceFolders() {
			assertRefused(createTestCases(false));
		}

		/**
		 * An existing output is scanned as before, and an empty submission is still
		 * known to be one.
		 */
		@Test
		@DisplayName("Scans an existing output")
		void scansAnExistingOutput() throws IOException {
			Files.createDirectories(tempDir.resolve("build/classes/java/main"));
			JavaCreator bound = createTestCases(true);
			assertDoesNotThrow(() -> bound.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.GRADLE));
			assertTrue(bound.submissionIsKnownToBeEmpty());
		}

		/** An empty scope in the test output says nothing about the submission. */
		@Test
		@DisplayName("Does not judge a scope in the test output")
		void doesNotJudgeAScopeInTheTestOutput() {
			assertFalse(createTestCases(true, Path.of("test-classes/java/test/example")).submissionIsKnownToBeEmpty());
		}

		/** Without a discovered build nothing is known, and an output must exist. */
		@Test
		@DisplayName("Refuses a missing output without a discovered build")
		void refusesAMissingOutputWithoutADiscoveredBuild() {
			when(buildMode.getBuildDirectory()).thenReturn(tempDir.resolve("absent").toString());
			assertThrows(SecurityException.class,
					() -> javaCreator.requireNoProductionClassNamedLikeAnExemptedOne(buildMode));
			assertFalse(javaCreator.submissionIsKnownToBeEmpty());
		}
	}
}
