package de.tum.cit.ase.ares.api.securitytest.java.creator;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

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
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.util.ProjectSourcesFinder;

/**
 * Checks, on a real Maven project, that a compiled class outside the supervised
 * folder is refused unless the {@code withinPath} of the policy names that
 * folder itself, also when a later phase reuses the test cases.
 */
class JavaCreatorNamedScopeTest {

	/** The supervised package, which holds the compiled fixture. */
	private static final String PACKAGE = "example.nest";

	/** The {@code withinPath} that names the folder of that package. */
	private static final Path NAMED = Path.of("classes/example/nest");

	/** The {@code withinPath} of a policy that names none. */
	private static final Path NOT_NAMED = Path.of("");

	/** The project the creator works on. */
	@TempDir
	Path project;

	/** The compiled production output. */
	private Path classes;

	/** The creator under test. */
	private JavaCreator creator;

	/**
	 * Writes a Maven project with one supervised class.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@BeforeEach
	void writeProject() throws IOException {
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		classes = project.resolve("target/classes");
		copyFixtureInto(classes.resolve("example/nest"));
		creator = new JavaCreator(ProjectSourcesFinder.discover(project, BuildMode.MAVEN));
	}

	/**
	 * Both scopes name the same folder, yet only the named one lets the class
	 * beside it pass. One creator answers for each scope, also from its cache.
	 *
	 * @throws IOException if the class file cannot be written
	 */
	@Test
	void onlyANamedScopeAcceptsAClassOutsideIt() throws IOException {
		addClassOutside();
		for (int run = 0; run < 2; run++) {
			createTestCases(NOT_NAMED, PACKAGE);
			assertOutsideIsRefused();
			createTestCases(NAMED, PACKAGE);
			assertDoesNotThrow(() -> creator.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
		}
	}

	/**
	 * A named folder below the supervised package leaves the rest of the package
	 * out on purpose.
	 *
	 * @throws IOException if the class file cannot be written
	 */
	@Test
	void aNamedScopeMayCoverAPartOfThePackage() throws IOException {
		Files.createFile(classes.resolve("example/Sibling.class"));
		createTestCases(NAMED, "example");
		assertDoesNotThrow(() -> creator.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
	}

	/** A misspelt supervised package is refused although the scope is named. */
	@Test
	void aNamedScopeStillHasToLieInThePackage() {
		createTestCases(NAMED, "example.nets");
		assertThrows(SecurityException.class, () -> creator.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
	}

	/**
	 * Only white space names no folder, although the builder accepts such a path
	 * and a folder of that name may exist.
	 *
	 * @throws IOException if a class file cannot be written
	 */
	@Test
	void whiteSpaceNamesNoScope() throws IOException {
		assumeFalse(System.getProperty("os.name").startsWith("Windows"), "Windows has no folder of this name");
		copyFixtureInto(classes.resolve(" "));
		addClassOutside();
		createTestCases(Path.of(" "), PACKAGE);
		assertThrows(SecurityException.class, () -> creator.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
	}

	/**
	 * A class added outside the folder between two phases changes no analysed
	 * class, so the test cases are reused. The check then runs again and judges it
	 * by the scope.
	 *
	 * @throws IOException if the class file cannot be written
	 */
	@Test
	void reuseJudgesALaterClassByTheScope() throws IOException {
		JavaCreator named = creator;
		createTestCases(NAMED, PACKAGE);
		creator = new JavaCreator(ProjectSourcesFinder.discover(project, BuildMode.MAVEN));
		createTestCases(NOT_NAMED, PACKAGE);
		addClassOutside();
		for (JavaCreator reused : List.of(named, creator)) {
			assertTrue(reused.createdFromUnchangedInput(ArchitectureMode.ARCHUNIT));
			reused.requireNoReservedSupervisedClass();
		}
		assertDoesNotThrow(() -> named.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
		assertOutsideIsRefused();
	}

	/** Asserts that the creator refuses the class outside and names it. */
	private void assertOutsideIsRefused() {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> creator.requireScopeToMatchSupervisedPackage(BuildMode.MAVEN));
		assertTrue(refusal.getMessage().contains("other.Outside"), refusal.getMessage());
	}

	/**
	 * Adds a class of another package to the production output.
	 *
	 * @throws IOException if the class file cannot be written
	 */
	private void addClassOutside() throws IOException {
		Files.createFile(Files.createDirectories(classes.resolve("other")).resolve("Outside.class"));
	}

	/**
	 * Creates the test cases of a policy.
	 *
	 * @param withinPath        the folder the policy names, or the empty path
	 * @param supervisedPackage the supervised package
	 */
	private void createTestCases(Path withinPath, String supervisedPackage) {
		creator.createTestCases(BuildMode.MAVEN, ArchitectureMode.ARCHUNIT, AOPMode.ASPECTJ, List.of("java.lang"),
				List.of(), List.of(), supervisedPackage, "Main", new ArrayList<>(), new ArrayList<>(),
				new ArrayList<>(), ResourceAccesses.createRestrictive(), withinPath, false);
	}

	/**
	 * Copies the compiled fixture into a folder.
	 *
	 * @param folder the folder
	 * @throws IOException if it cannot be copied
	 */
	private static void copyFixtureInto(Path folder) throws IOException {
		Files.createDirectories(folder);
		try (InputStream input = JavaCreatorNamedScopeTest.class.getClassLoader()
				.getResourceAsStream("example/nest/NestHostFixture.class")) {
			Files.write(folder.resolve("NestHostFixture.class"),
					Objects.requireNonNull(input, "the fixture is compiled").readAllBytes());
		}
	}
}
