package de.tum.cit.ase.ares.api.architecture.java.packageimport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;

import de.tum.cit.ase.ares.api.architecture.java.AresSecurityViolation;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.UsesCollections;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.UsesForEach;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.UsesListAndDate;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.UsesMapEntry;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.testcode.InstructorCheck;
import de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.testcode.UsesInstructorCheckArray;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;

/**
 * Checks an import permission that names one class: it opens that class, the
 * classes nested in it and arrays of them, never the rest of the package and
 * never test code. ArchUnit and WALA give the same verdict and text.
 */
class ClassPermissionImportTest {

	/** What the shipped configuration permits a woven fixture anyway. */
	private static final List<String> BASELINE = List.of("java.lang", "java.io", "org.aspectj",
			"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut");

	/** The fixture standing for a declared test class. */
	private static final String TEST_CODE = InstructorCheck.class.getName();

	/**
	 * Fixtures, the entries that open them, and the classes still refused.
	 *
	 * @return rows of fixture, entries and refused classes
	 */
	static Stream<Arguments> verdicts() {
		return Stream.of(Arguments.of(UsesListAndDate.class, List.of("java.util.List", "java.util.Date"), List.of()),
				Arguments.of(UsesListAndDate.class, List.of("java.util.Date"), List.of("java.util.List")),
				Arguments.of(UsesListAndDate.class, List.of("java.util.Li", "java.util.Dat", "java.util.List$Date"),
						List.of("java.util.Date", "java.util.List")),
				Arguments.of(UsesForEach.class, List.of("java.util.List"), List.of("java.util.Iterator")),
				Arguments.of(UsesForEach.class, List.of("java.util.List", "java.util.Iterator"), List.of()),
				Arguments.of(UsesMapEntry.class, List.of("java.util.Map"), List.of()),
				Arguments.of(UsesMapEntry.class, List.of("java.util.Map$Entry"), List.of()),
				Arguments.of(UsesMapEntry.class, List.of("java.util.Map.Entry"), List.of("java.util.Map$Entry")));
	}

	/**
	 * An entry opens exactly the class it names, with its nested classes and
	 * arrays, in both engines, and the refusal names every class still closed.
	 *
	 * @param fixture the checked class
	 * @param entries the entries of the policy
	 * @param refused the classes the refusal must name
	 */
	@ParameterizedTest
	@MethodSource("verdicts")
	void anEntryOpensExactlyTheClassItNames(Class<?> fixture, List<String> entries, List<String> refused) {
		for (String engine : List.of("archunit", "wala")) {
			if (refused.isEmpty()) {
				rule(engine, entries, Set.of()).check(imported(fixture));
				continue;
			}
			AresSecurityViolation refusal = refusal(engine, entries, Set.of(), fixture);
			assertEquals("import", refusal.action());
			assertEquals(String.join(", ", refused), refusal.target());
			assertEquals(Messages.localized(
					"security.archunit.package.import.violation" + (refused.size() > 1 ? ".plural" : ""),
					fixture.getName(), String.join(", ", refused)), refusal.getMessage());
		}
	}

	/**
	 * Permitting {@code List} neither permits {@code ArrayList} nor a package below
	 * its own.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "archunit", "wala" })
	void aClassEntryOpensNoOtherClassOfThePackage(String engine) {
		String target = refusal(engine, List.of("java.util.List"), Set.of(), UsesCollections.class).target();
		assertTrue(target.contains("java.util.ArrayList"), target);
		assertFalse(List.of(target.split(", ")).contains("java.util.List"), target);
	}

	/**
	 * A class of a reserved namespace is opened by naming it, and nothing beside it
	 * is.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "archunit", "wala" })
	void aReservedClassIsOpenedOnlyByItsOwnName(String engine) {
		String self = ClassPermissionImportTest.class.getPackageName();
		List<String> named = List.of(self, "java.util", "com.tngtech.archunit",
				"de.tum.cit.ase.ares.api.localization.Messages", "org.junit.jupiter.api.Assertions");
		Set<String> refused = Set
				.of(refusal(engine, named, Set.of(), ClassPermissionImportTest.class).target().split(", "));
		assertFalse(refused.contains("org.junit.jupiter.api.Assertions"), refused.toString());
		assertFalse(refused.contains("de.tum.cit.ase.ares.api.localization.Messages"), refused.toString());
		assertTrue(refused.contains("org.junit.jupiter.params.ParameterizedTest"), refused.toString());
		assertTrue(refused.contains("de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission"),
				refused.toString());
	}

	/**
	 * Arrays of test code stay refused whether the policy names the class or its
	 * package, and the refusal says that no entry can permit them.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "archunit", "wala" })
	void anArrayOfTestCodeStaysRefused(String engine) {
		for (String entry : List.of(TEST_CODE, InstructorCheck.class.getPackageName())) {
			AresSecurityViolation refusal = refusal(engine, List.of(entry), Set.of(TEST_CODE),
					UsesInstructorCheckArray.class);
			assertEquals("import.test.code", refusal.action());
			assertEquals(TEST_CODE, refusal.target());
			assertEquals(
					Messages.localized("security.archunit.package.import.violation",
							UsesInstructorCheckArray.class.getName(), TEST_CODE) + " "
							+ Messages.localized("security.archunit.package.import.test.code", TEST_CODE),
					refusal.getMessage());
		}
	}

	/**
	 * The import rule of one engine with the baseline and the given entries.
	 *
	 * @param engine      {@code archunit} or {@code wala}
	 * @param entries     the entries of the policy
	 * @param testClasses the test classes
	 * @return the rule
	 */
	private static ArchRule rule(String engine, List<String> entries, Set<String> testClasses) {
		Set<PackagePermission> allowed = Stream.concat(BASELINE.stream(), entries.stream()).map(PackagePermission::new)
				.collect(Collectors.toSet());
		return "wala".equals(engine)
				? JavaWalaTestCaseCollection.noClassMustImportForbiddenPackages(allowed, Set.of(), testClasses)
				: JavaArchunitTestCaseCollection.noClassMustImportForbiddenPackages(allowed, Set.of(), testClasses);
	}

	/**
	 * Imports one fixture.
	 *
	 * @param fixture the class
	 * @return the imported class
	 */
	private static JavaClasses imported(Class<?> fixture) {
		return new ClassFileImporter().importClasses(fixture);
	}

	/**
	 * Runs the rule over a fixture and returns the refusal it ends in.
	 *
	 * @param engine      {@code archunit} or {@code wala}
	 * @param entries     the entries of the policy
	 * @param testClasses the test classes
	 * @param fixture     the checked class
	 * @return the refusal
	 */
	private static AresSecurityViolation refusal(String engine, List<String> entries, Set<String> testClasses,
			Class<?> fixture) {
		ArchRule rule = rule(engine, entries, testClasses);
		JavaClasses checked = imported(fixture);
		AssertionError report = assertThrows(AssertionError.class, () -> rule.check(checked));
		return assertThrows(AresSecurityViolation.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(report, testClasses));
	}
}
