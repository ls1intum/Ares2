package de.tum.cit.ase.ares.api.securitytest.java.executer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;

@DisplayName("JavaExecuter Tests")
public class JavaExecuterTest {

	private JavaExecuter javaExecuter;
	private BuildMode buildMode;
	private ArchitectureMode architectureMode;
	private AOPMode aopMode;
	private List<String> essentialPackages;
	private List<String> essentialClasses;
	private List<String> testClasses;
	private String packageName;
	private String mainClassInPackageName;
	private List<JavaArchitectureTestCase> javaArchitectureTestCases;
	private List<JavaAOPTestCase> javaAOPTestCases;

	@BeforeEach
	void setUp() {
		javaExecuter = new JavaExecuter();
		buildMode = BuildMode.MAVEN;
		architectureMode = ArchitectureMode.ARCHUNIT;
		aopMode = AOPMode.INSTRUMENTATION;
		essentialPackages = List.of("java.lang", "java.util");
		essentialClasses = List.of("java.lang.String", "java.util.List");
		testClasses = List.of("TestClass1", "TestClass2");
		packageName = "com.example";
		mainClassInPackageName = "MainClass";
		javaArchitectureTestCases = List.of(mock(JavaArchitectureTestCase.class), mock(JavaArchitectureTestCase.class));
		javaAOPTestCases = List.of(mock(JavaAOPTestCase.class), mock(JavaAOPTestCase.class));
	}

	@Test
	void instrumentationMonitorRegistrationOccursAfterAopSettingsAreApplied() {
		try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class);
				MockedStatic<JavaInstrumentationAgent> mockedAgent = mockStatic(JavaInstrumentationAgent.class)) {
			AtomicInteger appliedSettings = new AtomicInteger();
			AtomicInteger executedAopCases = new AtomicInteger();
			AtomicInteger executedArchitectureCases = new AtomicInteger();
			AtomicBoolean restrictedPackagePublished = new AtomicBoolean();
			mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
					any(String.class), any(String.class))).thenAnswer(invocation -> {
						appliedSettings.incrementAndGet();
						if ("restrictedPackage".equals(invocation.getArgument(0))) {
							restrictedPackagePublished.set(true);
						}
						return null;
					});
			javaAOPTestCases.forEach(testCase -> doAnswer(invocation -> {
				executedAopCases.incrementAndGet();
				return null;
			}).when(testCase).executeAOPTestCase("ARCHUNIT", "INSTRUMENTATION"));
			javaArchitectureTestCases.forEach(testCase -> doAnswer(invocation -> {
				assertFalse(restrictedPackagePublished.get());
				executedArchitectureCases.incrementAndGet();
				return null;
			}).when(testCase).executeArchitectureTestCase("ARCHUNIT", "INSTRUMENTATION"));
			mockedAgent.when(() -> JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(packageName))
					.thenAnswer(invocation -> {
						assertEquals(7, appliedSettings.get());
						assertEquals(javaAOPTestCases.size(), executedAopCases.get());
						assertEquals(javaArchitectureTestCases.size(), executedArchitectureCases.get());
						assertTrue(restrictedPackagePublished.get());
						return null;
					});

			javaExecuter.executeTestCases(buildMode, architectureMode, AOPMode.INSTRUMENTATION, essentialPackages,
					essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
					javaAOPTestCases);

			mockedAgent.verify(() -> JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(packageName));
			assertEquals(javaArchitectureTestCases.size(), executedArchitectureCases.get());
		}
	}

	/**
	 * The instrumentation agent is activated after the AOP cases published their
	 * settings and before the restricted package arms the advice, so no supervised
	 * code can run before the transformers are installed.
	 */
	@Test
	void instrumentationActivationPrecedesArmingTheRestrictedPackage() {
		try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class);
				MockedStatic<JavaInstrumentationAgent> mockedAgent = mockStatic(JavaInstrumentationAgent.class)) {
			List<String> events = new java.util.ArrayList<>();
			mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("restrictedPackage"), any(),
					any(String.class), any(String.class))).thenAnswer(invocation -> events.add("arm"));
			javaAOPTestCases.forEach(testCase -> doAnswer(invocation -> events.add("aop")).when(testCase)
					.executeAOPTestCase("ARCHUNIT", "INSTRUMENTATION"));
			mockedAgent.when(JavaInstrumentationAgent::activate).thenAnswer(invocation -> events.add("activate"));
			mockedAgent.when(() -> JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(packageName))
					.thenAnswer(invocation -> events.add("monitor"));

			javaExecuter.executeTestCases(buildMode, architectureMode, AOPMode.INSTRUMENTATION, essentialPackages,
					essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
					javaAOPTestCases);

			assertEquals(List.of("aop", "aop", "activate", "arm", "monitor"), events);
		}
	}

	/**
	 * A failed activation stops the preparation before the restricted package arms
	 * the advice, so the test fails instead of running unguarded.
	 */
	@Test
	void failedInstrumentationActivationLeavesPolicyUnarmed() {
		try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class);
				MockedStatic<JavaInstrumentationAgent> mockedAgent = mockStatic(JavaInstrumentationAgent.class)) {
			mockedAgent.when(JavaInstrumentationAgent::activate).thenThrow(new SecurityException("not installed"));

			assertThrows(SecurityException.class,
					() -> javaExecuter.executeTestCases(buildMode, architectureMode, AOPMode.INSTRUMENTATION,
							essentialPackages, essentialClasses, testClasses, packageName, mainClassInPackageName,
							javaArchitectureTestCases, javaAOPTestCases));

			mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("restrictedPackage"), any(),
					any(String.class), any(String.class)), never());
			mockedAgent.verify(() -> JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage(any()), never());
		}
	}

	// See the note above: a MockedStatic resource scopes the mock, it is not meant
	// to be read.
	@SuppressWarnings("PMD.UnusedLocalVariable")
	@Test
	void aspectJDoesNotRegisterInstrumentationMonitorTransformer() {
		try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class);
				MockedStatic<JavaInstrumentationAgent> mockedAgent = mockStatic(JavaInstrumentationAgent.class)) {
			javaExecuter.executeTestCases(buildMode, architectureMode, AOPMode.ASPECTJ, essentialPackages,
					essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
					javaAOPTestCases);

			mockedAgent.verify(JavaInstrumentationAgent::pinBuiltInResolver);
			mockedAgent.verifyNoMoreInteractions();
		}
	}

	@Nested
	@DisplayName("executeTestCases() Tests")
	class ExecuteTestCasesTests {

		@Test
		@DisplayName("Should execute test cases and set Java advice settings")
		void shouldExecuteTestCasesAndSetJavaAdviceSettings() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// Act
				javaExecuter.executeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
						testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases);

				// Assert - verify JavaAOPTestCase.setJavaAdviceSettingValue was called with
				// correct parameters
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("buildMode"),
						eq("MAVEN"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("architectureMode"),
						eq("ARCHUNIT"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("aopMode"),
						eq("INSTRUMENTATION"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase
						.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("allowedListedPackages"),
								eq(essentialPackages.toArray(String[]::new)), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("restrictedPackage"),
						eq("com.example"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("mainClass"),
						eq("MainClass"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));

				// Verify architecture test cases were executed
				for (JavaArchitectureTestCase testCase : javaArchitectureTestCases) {
					verify(testCase).executeArchitectureTestCase("ARCHUNIT", "INSTRUMENTATION");
				}

				// Verify AOP test cases were executed
				for (JavaAOPTestCase testCase : javaAOPTestCases) {
					verify(testCase).executeAOPTestCase("ARCHUNIT", "INSTRUMENTATION");
				}
			}
		}

		@Test
		@DisplayName("Should handle different BuildMode values")
		void shouldHandleDifferentBuildModeValues() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// Test with GRADLE
				javaExecuter.executeTestCases(BuildMode.GRADLE, architectureMode, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases);

				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("buildMode"),
						eq("GRADLE"), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
			}
		}

		@Test
		@DisplayName("Should handle different ArchitectureMode values")
		void shouldHandleDifferentArchitectureModeValues() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// Test with WALA
				javaExecuter.executeTestCases(buildMode, ArchitectureMode.WALA, aopMode, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases);

				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("architectureMode"),
						eq("WALA"), eq("WALA"), eq("INSTRUMENTATION")));
			}
		}

		@Test
		@DisplayName("Should handle different AOPMode values")
		void shouldHandleDifferentAOPModeValues() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// Test with ASPECTJ
				javaExecuter.executeTestCases(buildMode, architectureMode, AOPMode.ASPECTJ, essentialPackages,
						essentialClasses, testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases,
						javaAOPTestCases);

				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("aopMode"),
						eq("ASPECTJ"), eq("ARCHUNIT"), eq("ASPECTJ")));
			}
		}

		@Test
		@DisplayName("Should merge essential classes and test classes correctly")
		void shouldMergeEssentialClassesAndTestClassesCorrectly() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// Act
				javaExecuter.executeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
						testClasses, packageName, mainClassInPackageName, javaArchitectureTestCases, javaAOPTestCases);

				// Assert - verify allowedListedClasses contains both essential and test classes
				String[] expectedClasses = { "java.lang.String", "java.util.List", "TestClass1", "TestClass2" };
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("allowedListedClasses"),
						eq(expectedClasses), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
			}
		}

		@Test
		@DisplayName("Should handle empty lists")
		void shouldHandleEmptyLists() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				List<String> emptyPackages = List.of();
				List<String> emptyClasses = List.of();
				List<String> emptyTestClasses = List.of();
				List<JavaArchitectureTestCase> emptyArchTestCases = List.of();
				List<JavaAOPTestCase> emptyAOPTestCases = List.of();

				// Act
				javaExecuter.executeTestCases(buildMode, architectureMode, aopMode, emptyPackages, emptyClasses,
						emptyTestClasses, packageName, mainClassInPackageName, emptyArchTestCases, emptyAOPTestCases);

				// Assert - verify empty arrays were passed
				mockedJavaAOPTestCase
						.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("allowedListedPackages"),
								eq(new String[0]), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
				mockedJavaAOPTestCase.verify(() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("allowedListedClasses"),
						eq(new String[0]), eq("ARCHUNIT"), eq("INSTRUMENTATION")));
			}
		}

		@Test
		@DisplayName("Should not execute test cases when lists are empty")
		void shouldNotExecuteTestCasesWhenListsAreEmpty() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				List<JavaArchitectureTestCase> emptyArchTestCases = List.of();
				List<JavaAOPTestCase> emptyAOPTestCases = List.of();

				// Act
				javaExecuter.executeTestCases(buildMode, architectureMode, aopMode, essentialPackages, essentialClasses,
						testClasses, packageName, mainClassInPackageName, emptyArchTestCases, emptyAOPTestCases);

				// Assert - no test case executions should occur
				verifyNoInteractions(javaArchitectureTestCases.toArray());
				verifyNoInteractions(javaAOPTestCases.toArray());
			}
		}
	}

	@Nested
	@DisplayName("Interface Implementation Tests")
	class InterfaceImplementationTests {

		@Test
		@DisplayName("Should implement Executer interface")
		void shouldImplementExecuterInterface() {
			// Assert
			assertTrue(javaExecuter instanceof Executer);
		}

		@Test
		@DisplayName("Should override executeTestCases method from Executer interface")
		void shouldOverrideExecuteTestCasesMethodFromExecuterInterface() {
			try (MockedStatic<JavaAOPTestCase> mockedJavaAOPTestCase = mockStatic(JavaAOPTestCase.class)) {
				// Arrange - mock setJavaAdviceSettingValue to do nothing
				mockedJavaAOPTestCase.when(() -> JavaAOPTestCase.setJavaAdviceSettingValue(any(String.class), any(),
						any(String.class), any(String.class))).thenAnswer(invocation -> null);

				// This test ensures the method signature matches the interface
				assertDoesNotThrow(() -> {
					javaExecuter.executeTestCases(buildMode, architectureMode, aopMode, essentialPackages,
							essentialClasses, testClasses, packageName, mainClassInPackageName,
							javaArchitectureTestCases, javaAOPTestCases);
				});
			}
		}
	}
}
