package de.tum.cit.ase.ares.api.securitytest.java.creator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.CommandPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.util.ProjectSourcesFinder;

/**
 * Checks, on a real Maven project, that a submission that passed the checks
 * before arming is known for every later policy that asks the same of them, and
 * for no other policy.
 */
class JavaCreatorPassedChecksTest {

	/** A compiled fixture without nested classes, standing in for a test class. */
	private static final String TEST_CLASS = "example.nest.NestHostFixture$Evil";

	/** The supervised package. */
	private static final String PACKAGE = "example.task";

	/** The project the creator works on. */
	@TempDir
	Path project;

	/**
	 * Writes a Maven project with one supervised class file and the test class.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@BeforeEach
	void writeTheProject() throws IOException {
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path supervised = Files.createDirectories(project.resolve("target/classes/example/task"));
		copyFixture(TEST_CLASS, supervised.resolve("Supervised.class"));
		Path testClass = project.resolve("target/test-classes/" + TEST_CLASS.replace('.', '/') + ".class");
		Files.createDirectories(testClass.getParent());
		copyFixture(TEST_CLASS, testClass);
	}

	/**
	 * Creates the test cases of one policy, with a creator of its own as every test
	 * has.
	 *
	 * @param testClasses     the test classes the policy names
	 * @param accesses        what the policy permits
	 * @param scopeWasDerived whether Ares worked the scope out itself
	 * @return the creator
	 */
	private JavaCreator creatorFor(List<String> testClasses, ResourceAccesses accesses, boolean scopeWasDerived) {
		JavaCreator creator = new JavaCreator(ProjectSourcesFinder.discover(project, BuildMode.MAVEN));
		creator.createTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of("java.lang"),
				List.of(), testClasses, PACKAGE, "Main", new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
				accesses, Path.of(""), scopeWasDerived);
		return creator;
	}

	/** Another policy that permits the same finds the passed checks. */
	@Test
	void aLaterPolicyOfTheSameKindFindsThePassedChecks() {
		JavaCreator first = creatorFor(List.of(TEST_CLASS), ResourceAccesses.createRestrictive(), false);
		assertFalse(first.passedChecksBefore(AOPMode.ASPECTJ));

		first.rememberPassedChecks(AOPMode.ASPECTJ);

		assertTrue(creatorFor(List.of(TEST_CLASS), ResourceAccesses.createRestrictive(), false)
				.passedChecksBefore(AOPMode.ASPECTJ));
	}

	/**
	 * A policy with another AOP mode, other test classes or an area it grants
	 * something in asks something else of the checks, so they run for it.
	 */
	@Test
	void aPolicyThatDiffersIsCheckedItself() {
		creatorFor(List.of(TEST_CLASS), ResourceAccesses.createRestrictive(), false)
				.rememberPassedChecks(AOPMode.ASPECTJ);
		ResourceAccesses granting = mock(ResourceAccesses.class);
		when(granting.regardingCommandExecutions()).thenReturn(List.of(mock(CommandPermission.class)));

		assertFalse(creatorFor(List.of(TEST_CLASS), ResourceAccesses.createRestrictive(), false)
				.passedChecksBefore(AOPMode.INSTRUMENTATION));
		assertFalse(
				creatorFor(List.of(), ResourceAccesses.createRestrictive(), false).passedChecksBefore(AOPMode.ASPECTJ));
		assertFalse(creatorFor(List.of(TEST_CLASS), granting, false).passedChecksBefore(AOPMode.ASPECTJ));
	}

	/** With a scope Ares worked out itself, the checks always run. */
	@Test
	void aDerivedScopeIsAlwaysChecked() {
		JavaCreator derived = creatorFor(List.of(TEST_CLASS), ResourceAccesses.createRestrictive(), true);

		derived.rememberPassedChecks(AOPMode.ASPECTJ);

		assertFalse(derived.passedChecksBefore(AOPMode.ASPECTJ));
	}

	/**
	 * Copies a compiled fixture's class file.
	 *
	 * @param className the fixture's binary name
	 * @param target    where to copy it
	 * @throws IOException if it cannot be copied
	 */
	private static void copyFixture(String className, Path target) throws IOException {
		try (InputStream input = JavaCreatorPassedChecksTest.class.getClassLoader()
				.getResourceAsStream(className.replace('.', '/') + ".class")) {
			Files.write(target, Objects.requireNonNull(input, "the fixture is compiled").readAllBytes());
		}
	}
}
