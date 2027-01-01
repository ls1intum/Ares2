package de.tum.cit.ase.ares.api.securitytest.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.JavaPhobosTestCase;
import de.tum.cit.ase.ares.api.phobos.PhobosTestCase;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.securitytest.java.creator.JavaCreator;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialClasses;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialDataReader;
import de.tum.cit.ase.ares.api.securitytest.java.essentialModel.EssentialPackages;
import de.tum.cit.ase.ares.api.securitytest.java.executer.JavaExecuter;
import de.tum.cit.ase.ares.api.securitytest.java.projectScanner.JavaProjectScanner;
import de.tum.cit.ase.ares.api.securitytest.java.writer.JavaWriter;

/**
 * Checks that the factory hands the creator's exempted names, nest members
 * included, to both the writer and the executer, and refuses a production class
 * named like one of them before the executer arms anything.
 */
class JavaTestCaseFactoryAndBuilderExemptionTest {

	/** The exempted names the creator works out. */
	private static final List<String> EXEMPTED = List.of("example.nest.NestHostFixture",
			"example.nest.NestHostFixture$Member");

	/** The creator, whose exempted names and collision check the factory uses. */
	private JavaCreator creator;

	/** The writer that receives the exempted names in Precompile. */
	private JavaWriter writer;

	/** The executer that receives them in Postcompile. */
	private JavaExecuter executer;

	/** The scanner, which answers a fixed package as if derived. */
	private JavaProjectScanner scanner;

	/** The reader of the essential packages and classes. */
	private EssentialDataReader reader;

	/** The factory under test. */
	private JavaTestCaseFactoryAndBuilder factory;

	/** Builds the factory around mocks, without a policy, as a derived scope. */
	@BeforeEach
	void setUp() {
		creator = mock(JavaCreator.class);
		writer = mock(JavaWriter.class);
		executer = mock(JavaExecuter.class);
		scanner = mock(JavaProjectScanner.class);
		when(scanner.scanForPackageName()).thenReturn("example.nest");
		when(scanner.scanForMainClassInPackage()).thenReturn("Main");
		when(scanner.scanForTestClasses()).thenReturn(new String[] { "example.nest.NestHostFixture" });
		when(creator.exemptedClassNames()).thenReturn(EXEMPTED);
		EssentialPackages packages = mock(EssentialPackages.class);
		when(packages.getEssentialPackages()).thenReturn(List.of());
		EssentialClasses classes = mock(EssentialClasses.class);
		when(classes.getEssentialClasses()).thenReturn(List.of());
		reader = mock(EssentialDataReader.class);
		when(reader.readEssentialPackagesFrom(any())).thenReturn(packages);
		when(reader.readEssentialClassesFrom(any())).thenReturn(classes);
		factory = new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader, scanner,
				Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN, ArchitectureMode.ARCHUNIT,
				AOPMode.ASPECTJ, null, null);
	}

	/**
	 * The collision check runs first, then the executer gets the exempted names.
	 */
	@Test
	void theExecuterGetsTheExemptedNamesAfterTheCollisionCheck() {
		factory.executeTestCases();
		InOrder order = inOrder(creator, executer);
		order.verify(creator).requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.MAVEN);
		order.verify(executer).executeTestCases(eq(BuildMode.MAVEN), eq(ArchitectureMode.ARCHUNIT), eq(AOPMode.ASPECTJ),
				anyList(), anyList(), eq(EXEMPTED), eq("example.nest"), eq("Main"), anyList(), anyList());
	}

	/**
	 * The writer gets the same exempted names. Precompile refuses a derived scope,
	 * so this factory pins the package in a policy.
	 */
	@Test
	void theWriterGetsTheExemptedNames() {
		SecurityPolicy pinned = new SecurityPolicy(SecurityPolicy.CURRENT_POLICY_VERSION,
				new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
						"example.nest", "Main", List.of("example.nest.NestHostFixture"),
						ResourceAccesses.createRestrictive()));
		JavaTestCaseFactoryAndBuilder pinnedFactory = new JavaTestCaseFactoryAndBuilder(creator, writer, executer,
				reader, scanner, Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN,
				ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, pinned, null);
		pinnedFactory.writeTestCases(Path.of("target/generated"));
		verify(writer).writeTestCases(eq(BuildMode.MAVEN), eq(ArchitectureMode.ARCHUNIT), eq(AOPMode.ASPECTJ),
				anyList(), anyList(), eq(EXEMPTED), eq("example.nest"), eq("Main"), anyList(), anyList(), anyList(),
				any(), eq(Optional.empty()), eq(SecurityPolicy.CURRENT_POLICY_VERSION), any());
	}

	/**
	 * An empty submission arms the settings but runs no architecture check, which
	 * would find nothing to judge; any other submission runs them.
	 */
	@Test
	void anEmptySubmissionIsArmedWithoutArchitectureChecks() {
		JavaArchitectureTestCase check = mock(JavaArchitectureTestCase.class);
		doAnswer(invocation -> {
			invocation.<List<ArchitectureTestCase>>getArgument(8).add(check);
			return null;
		}).when(creator).createTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(), anyList(),
				anyList(), anyList(), any(), any(), anyBoolean());
		JavaTestCaseFactoryAndBuilder checking = new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader,
				scanner, Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.GRADLE, ArchitectureMode.WALA,
				AOPMode.ASPECTJ, null, null);

		checking.executeTestCases();
		when(creator.submissionIsKnownToBeEmpty()).thenReturn(true);
		checking.executeTestCases();

		InOrder order = inOrder(executer);
		order.verify(executer).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				eq(List.of(check)), anyList());
		order.verify(executer).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				eq(List.of()), anyList());
	}

	/**
	 * Builds the factory for a Gradle project under WALA, with a real creator and
	 * no test class to exempt.
	 *
	 * @param project the project folder
	 * @param aopMode the runtime enforcement
	 * @return the factory
	 */
	private JavaTestCaseFactoryAndBuilder walaFactory(Path project, AOPMode aopMode) {
		when(scanner.scanForTestClasses()).thenReturn(new String[0]);
		JavaCreator real = new JavaCreator(new BuildToolConfiguration(BuildMode.GRADLE, project,
				List.of(project.resolve("src/main/java")), List.of(project.resolve("src/test/java")),
				project.resolve("build/classes/java/main"), project.resolve("build/classes/java/test"), true, true));
		return new JavaTestCaseFactoryAndBuilder(real, writer, executer, reader, scanner, Path.of("packages.yaml"),
				Path.of("classes.yaml"), BuildMode.GRADLE, ArchitectureMode.WALA, aopMode, null, null);
	}

	/**
	 * A template holding only files that are no source code is armed in both WALA
	 * modes, without an architecture check, which WALA would refuse.
	 */
	@ParameterizedTest
	@EnumSource(AOPMode.class)
	void aTemplateWithoutSourceCodeIsArmedUnderWala(AOPMode aopMode, @TempDir Path project) throws IOException {
		Path sources = Files.createDirectories(project.resolve("src/main/java"));
		Files.writeString(sources.resolve("README.md"), "Write your solution here.");
		Files.writeString(sources.resolve(".gitignore"), "*.class");

		walaFactory(project, aopMode).executeTestCases();

		verify(executer).executeTestCases(any(), any(), eq(aopMode), anyList(), anyList(), anyList(), any(), any(),
				eq(List.of()), anyList());
	}

	/**
	 * Without a Java source or output, a class in the output of another language
	 * stops the run in both WALA modes before anything is armed.
	 */
	@ParameterizedTest
	@EnumSource(AOPMode.class)
	void aClassOfAnotherLanguageIsNoEmptySubmissionUnderWala(AOPMode aopMode, @TempDir Path project)
			throws IOException {
		Path output = Files.createDirectories(project.resolve("build/classes/kotlin/main/example/nest"));
		Files.writeString(output.resolve("Main.class"), "content");

		JavaTestCaseFactoryAndBuilder checking = walaFactory(project, aopMode);
		SecurityException refused = assertThrows(SecurityException.class, checking::executeTestCases);

		assertEquals(
				Messages.localized("security.policy.exempted.class.output.unreadable",
						BuildToolConfiguration.canonicalise(project.resolve("build/classes/java/main"))),
				refused.getMessage());
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
	}

	/**
	 * A test class the build plugin found joins the scanned ones once, after them,
	 * so a name both list is not exempted twice.
	 */
	@Test
	void theTestClassesThePluginFoundJoinTheScannedOnesOnce() {
		JavaTestCaseFactoryAndBuilder withFound = new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader,
				scanner, Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN, ArchitectureMode.ARCHUNIT,
				AOPMode.ASPECTJ, null, null, List.of("example.nest.NestHostFixture", "example.nest.FoundTest"));
		assertEquals(List.of("example.nest.NestHostFixture", "example.nest.FoundTest"), withFound.testClasses());
	}

	/**
	 * Under a policy, a test class the build plugin found joins the ones the policy
	 * lists, and the creator receives both; the last call is this factory's.
	 */
	@SuppressWarnings("unchecked")
	@Test
	void theTestClassesThePluginFoundJoinThePolicyListedOnes() {
		SecurityPolicy pinned = new SecurityPolicy(SecurityPolicy.CURRENT_POLICY_VERSION,
				new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
						"example.nest", "Main", List.of("example.nest.NestHostFixture"),
						ResourceAccesses.createRestrictive()));
		JavaTestCaseFactoryAndBuilder withFound = new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader,
				scanner, Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN, ArchitectureMode.ARCHUNIT,
				AOPMode.ASPECTJ, pinned, null, List.of("example.nest.FoundTest"));
		List<String> expected = List.of("example.nest.NestHostFixture", "example.nest.FoundTest");
		assertEquals(expected, withFound.testClasses());
		ArgumentCaptor<List<String>> handed = ArgumentCaptor.forClass(List.class);
		verify(creator, atLeastOnce()).createTestCases(any(), any(), any(), anyList(), anyList(), handed.capture(),
				any(), any(), anyList(), anyList(), anyList(), any(), any(), anyBoolean());
		assertEquals(expected, handed.getValue());
	}

	/** A refused collision stops the run before the executer arms anything. */
	@Test
	void aRefusedCollisionStopsTheRunBeforeArming() {
		doThrow(new SecurityException("collision")).when(creator)
				.requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.MAVEN);
		assertThrows(SecurityException.class, factory::executeTestCases);
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
	}

	/**
	 * The weaving check runs on its own before anything is armed, so Ares can
	 * report unwoven classes before it says it is ready, and an unwoven class is
	 * refused there.
	 */
	@Test
	void theWeavingCheckRunsBeforeArming() {
		factory.requireEnforcementInPlace();
		verify(creator).requireNoAddressResolver();
		verify(creator).requireWovenSupervisedClasses(AOPMode.ASPECTJ);
		verify(creator).requireObservableUnderAspectJ(AOPMode.ASPECTJ);
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
		doThrow(new SecurityException("not woven")).when(creator).requireWovenSupervisedClasses(AOPMode.ASPECTJ);
		assertThrows(SecurityException.class, factory::requireEnforcementInPlace);
	}

	/**
	 * The checks of the compiled code run on their own before anything is armed, so
	 * Ares can report a scope that misses the compiled classes before it says it is
	 * ready, and such a scope is refused there.
	 */
	@Test
	void theCompiledCodeChecksRunBeforeArming() {
		factory.requireCompiledCodeToMatchThePolicy();
		verify(creator).requireSupervisedClasses(BuildMode.MAVEN);
		verify(creator).requireScopeToMatchSupervisedPackage(BuildMode.MAVEN);
		verify(creator).requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.MAVEN);
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
		doThrow(new SecurityException("no classes")).when(creator).requireSupervisedClasses(BuildMode.MAVEN);
		assertThrows(SecurityException.class, factory::requireCompiledCodeToMatchThePolicy);
	}

	/** A scope that missed the compiled classes stops the run before arming. */
	@Test
	void aScopeWithoutClassesStopsTheRunBeforeArming() {
		doThrow(new SecurityException("no classes")).when(creator).requireSupervisedClasses(BuildMode.MAVEN);
		assertThrows(SecurityException.class, factory::executeTestCases);
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
	}

	/**
	 * A policy that names a package above a library's is refused while the factory
	 * is built, before it creates or arms anything.
	 */
	@Test
	void aPolicyPackageAboveALibraryIsRefused() {
		SecurityPolicy aboveALibrary = new SecurityPolicy(SecurityPolicy.CURRENT_POLICY_VERSION,
				new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ, "org",
						"Main", List.of(), ResourceAccesses.createRestrictive()));

		SecurityException refusal = assertThrows(SecurityException.class,
				() -> new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader, scanner,
						Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN, ArchitectureMode.ARCHUNIT,
						AOPMode.ASPECTJ, aboveALibrary, null));

		assertTrue(refusal.getMessage().contains("org.aspectj"), refusal.getMessage());
	}

	/** The architecture case the mocked creator adds. */
	private JavaArchitectureTestCase architectureCase;

	/** The AOP case the mocked creator adds. */
	private JavaAOPTestCase aopCase;

	/** The Phobos case the mocked creator adds. */
	private JavaPhobosTestCase phobosCase;

	/**
	 * Builds a factory with a pinned package, whose creator adds one case of each
	 * kind to the lists it is given.
	 *
	 * @return the factory, with its scope not derived
	 */
	private JavaTestCaseFactoryAndBuilder pinnedFactoryWithCreatedCases() {
		architectureCase = mock(JavaArchitectureTestCase.class);
		aopCase = mock(JavaAOPTestCase.class);
		phobosCase = mock(JavaPhobosTestCase.class);
		doAnswer(invocation -> {
			List<ArchitectureTestCase> architectureCases = invocation.getArgument(8);
			architectureCases.add(architectureCase);
			List<AOPTestCase> aopCases = invocation.getArgument(9);
			aopCases.add(aopCase);
			List<PhobosTestCase> phobosCases = invocation.getArgument(10);
			phobosCases.add(phobosCase);
			return null;
		}).when(creator).createTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(), anyList(),
				anyList(), anyList(), any(), any(), anyBoolean());
		SecurityPolicy pinned = new SecurityPolicy(SecurityPolicy.CURRENT_POLICY_VERSION,
				new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
						"example.nest", "Main", List.of("example.nest.NestHostFixture"),
						ResourceAccesses.createRestrictive()));
		return new JavaTestCaseFactoryAndBuilder(creator, writer, executer, reader, scanner, Path.of("packages.yaml"),
				Path.of("classes.yaml"), BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, pinned, null);
	}

	/**
	 * The writer gets exactly the three created cases, and the factory answers the
	 * very list the writer returned.
	 */
	@Test
	void writesTheCreatedCasesAndReturnsTheWritersFiles() {
		JavaTestCaseFactoryAndBuilder pinnedFactory = pinnedFactoryWithCreatedCases();
		List<Path> writerFiles = List.of(Path.of("Sentinel.java"));
		when(writer.writeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(), anyList(),
				anyList(), anyList(), any(), any(), anyInt(), any())).thenReturn(writerFiles);

		List<Path> written = pinnedFactory.writeTestCases(Path.of("target/generated"));

		assertSame(writerFiles, written);
		ArgumentCaptor<List<JavaArchitectureTestCase>> architectureCases = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<JavaAOPTestCase>> aopCases = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<JavaPhobosTestCase>> phobosCases = ArgumentCaptor.forClass(List.class);
		verify(writer).writeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				architectureCases.capture(), aopCases.capture(), phobosCases.capture(), any(), any(), anyInt(), any());
		assertEquals(List.of(architectureCase), architectureCases.getValue());
		assertEquals(List.of(aopCase), aopCases.getValue());
		assertEquals(List.of(phobosCase), phobosCases.getValue());
	}

	/** The executer gets exactly the architecture and the AOP case. */
	@Test
	void executesTheCreatedCases() {
		JavaTestCaseFactoryAndBuilder pinnedFactory = pinnedFactoryWithCreatedCases();

		pinnedFactory.executeTestCases();

		ArgumentCaptor<List<JavaArchitectureTestCase>> architectureCases = ArgumentCaptor.forClass(List.class);
		ArgumentCaptor<List<JavaAOPTestCase>> aopCases = ArgumentCaptor.forClass(List.class);
		verify(executer).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				architectureCases.capture(), aopCases.capture());
		assertEquals(List.of(architectureCase), architectureCases.getValue());
		assertEquals(List.of(aopCase), aopCases.getValue());
	}
}
