package de.tum.cit.ase.ares.api.securitytest.java.executer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCase;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Arms a policy in WALA mode over real class files, and checks how often the
 * files the student code depends on are read and what a change to them does.
 */
class JavaExecuterSharedDependencyTest {

	/** A helper that does nothing forbidden. */
	private static final String HARMLESS = "package q; public class Helper { public static void help() { } }";

	/** The same helper, now deleting a file. */
	private static final String DELETING = "package q; public class Helper { public static void help() {"
			+ " new java.io.File(\"x\").delete(); } }";

	/**
	 * Makes the student class differ in every test, so no older verdict applies.
	 */
	private final String unique = UUID.randomUUID().toString();

	/** The executer, the same for all checks of a test. */
	private final JavaExecuter executer = new JavaExecuter();

	/** A folder for the compiled classes. */
	@TempDir
	Path folder;

	/** The folder of the compiled classes. */
	private Path compiled;

	/** The student class, which calls the helper. */
	private JavaClasses student;

	/**
	 * Compiles the student class with the harmless helper.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@BeforeEach
	void compileTheStudentCode() throws IOException {
		compiled = compile("first", HARMLESS);
		student = new ClassFileImporter().importPath(compiled.resolve("p"));
	}

	/**
	 * Compiles the student class together with the given helper into a project of
	 * its own, so that Ares looks for the helper there.
	 *
	 * @param name   the name of the folder to use
	 * @param helper the source of the helper
	 * @return the folder of the compiled classes
	 * @throws IOException if a file cannot be written
	 */
	private Path compile(String name, String helper) throws IOException {
		Path target = Files.createDirectories(folder.resolve(name).resolve("target"));
		Files.writeString(folder.resolve(name).resolve("pom.xml"), "<project/>");
		return JavacFixtures.compileSourceTexts(target,
				Map.of("p/Student.java",
						"package p; public class Student { static String unique = \"" + unique
								+ "\"; public static void main(String[] a) { q.Helper.help(); } }",
						"q/Helper.java", helper));
	}

	/**
	 * Replaces the compiled helper with the deleting one.
	 */
	private void replaceTheHelper() {
		try {
			Files.copy(compile("second", DELETING).resolve("q/Helper.class"), compiled.resolve("q/Helper.class"),
					java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	/**
	 * Returns the content of the compiled helper. It stands in for the fingerprint
	 * of the dependencies, since the real one only finds files on the class path of
	 * the running tests.
	 *
	 * @return the content as text
	 */
	private String contentOfTheHelper() {
		try {
			return Base64.getEncoder().encodeToString(Files.readAllBytes(compiled.resolve("q/Helper.class")));
		} catch (IOException e) {
			throw new SecurityException(e);
		}
	}

	/**
	 * Builds the case of one rule.
	 *
	 * @param rule the rule
	 * @return the case
	 */
	private JavaArchitectureTestCase caseOf(JavaArchitectureTestCaseSupported rule) {
		return JavaArchitectureTestCase.builder().javaArchitectureTestCaseSupported(rule).allowedPackages(Set.of())
				.javaClasses(student)
				.callGraphSupplier(
						() -> new CustomCallgraphBuilder(compiled.toString()).buildCallGraph(compiled.toString()))
				.supervisedPackage("p").supervisedScopeWasDerived(false).build();
	}

	/**
	 * Builds the cases of three rules.
	 *
	 * @return the cases, the file-system rule first
	 */
	private List<JavaArchitectureTestCase> cases() {
		return new ArrayList<>(List.of(caseOf(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION),
				caseOf(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION),
				caseOf(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION)));
	}

	/**
	 * Arms the policy with the given cases. If it may not take effect, the runtime
	 * checks must not have been touched either.
	 *
	 * @param cases the architecture cases
	 * @param armed how often the policy may take effect
	 * @param reads how often the dependencies may be read
	 * @return the refusal, or {@code null} if there was none
	 */
	private SecurityException arm(List<JavaArchitectureTestCase> cases, int armed, int reads) {
		try (MockedStatic<JavaAOPTestCase> settings = mockStatic(JavaAOPTestCase.class);
				MockedStatic<JavaInstrumentationAgent> agent = mockStatic(JavaInstrumentationAgent.class);
				MockedStatic<JavaWalaTestCase> reader = mockStatic(JavaWalaTestCase.class,
						call -> "dependencyFingerprintOf".equals(call.getMethod().getName()) ? contentOfTheHelper()
								: call.callRealMethod())) {
			SecurityException refusal = null;
			JavaAOPTestCase runtimeCase = mock(JavaAOPTestCase.class);
			try {
				executer.executeTestCases(BuildMode.MAVEN, ArchitectureMode.WALA, AOPMode.INSTRUMENTATION, List.of(),
						List.of(), List.of(), "p", "Student", cases, List.of(runtimeCase));
			} catch (SecurityException e) {
				refusal = e;
			}
			settings.verify(
					() -> JavaAOPTestCase.setJavaAdviceSettingValue(eq("restrictedPackage"), any(), any(), any()),
					times(armed));
			reader.verify(() -> JavaWalaTestCase.dependencyFingerprintOf(any()), times(reads));
			verify(runtimeCase, times(armed)).executeAOPTestCase("WALA", "INSTRUMENTATION");
			agent.verify(JavaInstrumentationAgent::activate, times(armed));
			return refusal;
		}
	}

	/**
	 * Three new verdicts need three readings, three known ones two, and the next
	 * check reads again rather than keeping anything.
	 */
	@Test
	void knownVerdictsReadTheDependenciesTwicePerCheck() {
		List<JavaArchitectureTestCase> cases = cases();

		assertEquals(null, arm(cases, 1, 3));
		assertEquals(null, arm(cases, 1, 2));
		assertEquals(null, arm(cases, 1, 2));
	}

	/**
	 * A helper that turns forbidden between two checks is refused in the second.
	 */
	@Test
	void aChangeBetweenTwoChecksIsJudgedAnew() {
		List<JavaArchitectureTestCase> cases = cases();
		assertEquals(null, arm(cases, 1, 3));
		replaceTheHelper();

		SecurityException refusal = arm(cases, 0, 1);

		assertNotEquals(null, refusal);
		assertNotEquals(Messages.localized("security.architecture.wala.dependency.changed"), refusal.getMessage());
	}

	/**
	 * A helper that changes between two rules with known verdicts is noticed before
	 * the policy takes effect. The case that changes it replaces the released
	 * method, which shows that such a case is still run through it.
	 */
	@Test
	void aChangeWithinOneCheckStopsItBeforeThePolicyTakesEffect() {
		assertEquals(null, arm(cases(), 1, 3));
		List<JavaArchitectureTestCase> cases = cases();
		cases.add(1, new JavaArchitectureTestCase(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, Set.of(),
				student, null, () -> null, Set.of(), Set.of(), "p", false) {
			/**
			 * Changes the helper instead of checking a rule.
			 *
			 * @param architectureMode the architecture mode
			 * @param aopMode          the AOP mode
			 */
			@Override
			public void executeArchitectureTestCase(String architectureMode, String aopMode) {
				replaceTheHelper();
			}
		});

		SecurityException refusal = arm(cases, 0, 2);

		assertEquals(Messages.localized("security.architecture.wala.dependency.changed"), refusal.getMessage());
	}

	/**
	 * A WALA case handed in directly still finds its call graph supplier. It shares
	 * nothing and reads the dependencies in every check.
	 */
	@Test
	void aWalaCaseHandedInDirectlyStillRuns() {
		List<JavaArchitectureTestCase> cases = List.of(new JavaWalaTestCase(
				JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, Set.of(), student,
				() -> new CustomCallgraphBuilder(compiled.toString()).buildCallGraph(compiled.toString()), "p", false));

		assertEquals(null, arm(cases, 1, 1));
		assertEquals(null, arm(cases, 1, 1));
	}

	/** A helper that is gone stops the check, and one put back lets it pass. */
	@Test
	void aMissingDependencyStopsTheCheckUntilItIsBack() {
		assertEquals(null, arm(cases(), 1, 3));
		Path helper = compiled.resolve("q/Helper.class");
		Path aside = folder.resolve("Helper.class");
		assertDoesNotThrow(() -> Files.move(helper, aside));

		assertThrows(SecurityException.class, () -> {
			throw arm(cases(), 0, 1);
		});

		assertDoesNotThrow(() -> Files.move(aside, helper));
		assertEquals(null, arm(cases(), 1, 2));
	}
}
