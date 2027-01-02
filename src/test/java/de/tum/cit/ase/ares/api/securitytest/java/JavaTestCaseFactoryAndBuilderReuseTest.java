package de.tum.cit.ase.ares.api.securitytest.java;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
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
 * Checks that the factory runs the checks before arming once for a submission,
 * and that it hands the architecture rules and the settings on every time.
 */
class JavaTestCaseFactoryAndBuilderReuseTest {

	/** The creator, whose inputs the factory asks about. */
	private JavaCreator creator;

	/** The executer that arms the settings. */
	private JavaExecuter executer;

	/** The reader of the essential packages and classes. */
	private EssentialDataReader reader;

	/** The essential packages the reader answers. */
	private EssentialPackages packages;

	/** The architecture case the mocked creator adds. */
	private JavaArchitectureTestCase architectureCase;

	/** The AOP case the mocked creator adds. */
	private JavaAOPTestCase aopCase;

	/** Builds the mocks; the creator adds one architecture and one AOP case. */
	@BeforeEach
	void setUp() {
		creator = mock(JavaCreator.class);
		executer = mock(JavaExecuter.class);
		packages = mock(EssentialPackages.class);
		when(packages.getEssentialPackages()).thenReturn(List.of("java.lang"));
		EssentialClasses classes = mock(EssentialClasses.class);
		when(classes.getEssentialClasses()).thenReturn(List.of());
		reader = mock(EssentialDataReader.class);
		when(reader.readEssentialPackagesFrom(any())).thenReturn(packages);
		when(reader.readEssentialClassesFrom(any())).thenReturn(classes);
		when(creator.exemptedClassNames()).thenReturn(List.of());
		architectureCase = mock(JavaArchitectureTestCase.class);
		aopCase = mock(JavaAOPTestCase.class);
		addCreatedCases(architectureCase);
	}

	/**
	 * Lets the mocked creator add the given architecture case and the AOP case.
	 *
	 * @param createdArchitectureCase the architecture case to add
	 */
	private void addCreatedCases(JavaArchitectureTestCase createdArchitectureCase) {
		doAnswer(invocation -> {
			List<ArchitectureTestCase> architectureCases = invocation.getArgument(8);
			architectureCases.add(createdArchitectureCase);
			List<AOPTestCase> aopCases = invocation.getArgument(9);
			aopCases.add(aopCase);
			return null;
		}).when(creator).createTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(), anyList(),
				anyList(), anyList(), any(), any(), anyBoolean());
	}

	/**
	 * Builds a factory for a pinned package, or for a derived one without policy.
	 *
	 * @param architectureMode the architecture mode
	 * @param pinned           whether a policy pins the package
	 * @return the factory
	 */
	private JavaTestCaseFactoryAndBuilder factory(ArchitectureMode architectureMode, boolean pinned) {
		JavaProjectScanner scanner = mock(JavaProjectScanner.class);
		when(scanner.scanForPackageName()).thenReturn("example.task");
		when(scanner.scanForMainClassInPackage()).thenReturn("Main");
		when(scanner.scanForTestClasses()).thenReturn(new String[0]);
		SecurityPolicy policy = pinned
				? new SecurityPolicy(SecurityPolicy.CURRENT_POLICY_VERSION,
						new SupervisedCode(ProgrammingLanguageConfiguration.JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ,
								"example.task", "Main", List.of(), ResourceAccesses.createRestrictive()))
				: null;
		return new JavaTestCaseFactoryAndBuilder(creator, mock(JavaWriter.class), executer, reader, scanner,
				Path.of("packages.yaml"), Path.of("classes.yaml"), BuildMode.MAVEN, architectureMode, AOPMode.ASPECTJ,
				policy, null);
	}

	/**
	 * The first run makes every check in order, keeps that they passed, and hands
	 * the architecture and the AOP cases on.
	 */
	@Test
	void theFirstRunChecksAndArms() {
		factory(ArchitectureMode.ARCHUNIT, true).executeTestCases();

		InOrder order = inOrder(creator, executer);
		order.verify(creator).requireSupervisedClasses(BuildMode.MAVEN);
		order.verify(creator).requireScopeToMatchSupervisedPackage(BuildMode.MAVEN);
		order.verify(creator).requireNoProductionClassNamedLikeAnExemptedOne(BuildMode.MAVEN);
		order.verify(creator).requireNoAddressResolver();
		order.verify(creator).requireWovenSupervisedClasses(AOPMode.ASPECTJ);
		order.verify(creator).requireObservableUnderAspectJ(AOPMode.ASPECTJ);
		order.verify(creator).rememberPassedChecks(AOPMode.ASPECTJ);
		verifyArmed(order);
	}

	/**
	 * A submission that passed the checks before is armed without them, with the
	 * same architecture and AOP cases.
	 */
	@Test
	void aLaterRunArmsWithoutTheChecks() {
		when(creator.passedChecksBefore(AOPMode.ASPECTJ)).thenReturn(true);

		factory(ArchitectureMode.ARCHUNIT, true).executeTestCases();

		verify(creator, never()).requireWovenSupervisedClasses(any());
		verify(creator, never()).requireObservableUnderAspectJ(any());
		verifyArmed(inOrder(creator, executer));
	}

	/** A refused check stops arming and is not kept as passed. */
	@Test
	void aRefusedCheckStopsArming() {
		JavaTestCaseFactoryAndBuilder pinnedFactory = factory(ArchitectureMode.ARCHUNIT, true);
		doThrow(new SecurityException("not woven")).when(creator).requireWovenSupervisedClasses(AOPMode.ASPECTJ);

		assertThrows(SecurityException.class, pinnedFactory::executeTestCases);

		verify(creator, never()).rememberPassedChecks(any());
		verify(executer, never()).executeTestCases(any(), any(), any(), anyList(), anyList(), anyList(), any(), any(),
				anyList(), anyList());
	}

	/**
	 * Verifies that the executer got the architecture case and the AOP case.
	 *
	 * @param order the calls not yet verified
	 */
	private void verifyArmed(InOrder order) {
		order.verify(executer).executeTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ,
				List.of("java.lang"), List.of(), List.of(), "example.task", "Main", List.of(architectureCase),
				List.of(aopCase));
	}
}
