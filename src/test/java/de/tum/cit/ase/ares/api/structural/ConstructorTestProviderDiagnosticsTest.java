package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static de.tum.cit.ase.ares.api.structural.ScannedProject.withOracle;
import static java.lang.annotation.ElementType.CONSTRUCTOR;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

/**
 * Checks what the constructor part of the structural check reports when a
 * constructor differs from the instructor's description in its modifiers or
 * annotations, and that each described class becomes a test.
 */
class ConstructorTestProviderDiagnosticsTest {

	/** The name the failure messages use for {@link OneConstructor}. */
	private static final String ONE = "ConstructorTestProviderDiagnosticsTest.OneConstructor";

	/** The name the failure messages use for {@link TwoConstructors}. */
	private static final String TWO = "ConstructorTestProviderDiagnosticsTest.TwoConstructors";

	/** An annotation some constructors carry. */
	@Retention(RUNTIME)
	@Target(CONSTRUCTOR)
	@interface BuilderMarker {
	}

	/** A class with exactly one constructor, so a failure has one cause. */
	static final class OneConstructor {

		/** The only constructor, annotated. */
		@BuilderMarker
		OneConstructor() {
		}
	}

	/** A class with two constructors, found in whatever order reflection gives. */
	static final class TwoConstructors {

		/** The constructor without parameters. */
		TwoConstructors() {
		}

		/**
		 * The annotated constructor with one parameter.
		 *
		 * @param size ignored
		 */
		@BuilderMarker
		TwoConstructors(int size) {
		}
	}

	/** The folder a scanned project is written to. */
	@TempDir
	Path root;

	/**
	 * Checks the constructors of a class against a description.
	 *
	 * @param name         the class name the messages use
	 * @param observed     the class
	 * @param constructors the expected constructors as JSON
	 */
	private static void check(String name, Class<?> observed, String constructors) {
		ConstructorTestProvider.checkConstructors(name, observed, StructuralTestProvider.parseJsonArray(constructors));
	}

	/** Both constructors are found, whichever comes first. */
	@Test
	void everyDescribedConstructorIsFound() {
		assertThatCode(() -> check(TWO, TwoConstructors.class,
				"[{\"parameters\":[]},{\"parameters\":[\"int\"],\"annotations\":[\"BuilderMarker\"],\"strictOrder\":true}]"))
						.doesNotThrowAnyException();
	}

	/** A constructor with other modifiers is reported. */
	@Test
	void wrongModifiersAreReported() {
		assertThatThrownBy(() -> check(ONE, OneConstructor.class,
				"[{\"modifiers\":[\"public\"],\"annotations\":[\"BuilderMarker\"]}]"))
						.isInstanceOf(AssertionFailedError.class).hasMessage(localized(
								"structural.constructor.modifiers", ONE, localized("structural.common.noParams")));
	}

	/** A constructor with other annotations is reported. */
	@Test
	void wrongAnnotationsAreReported() {
		assertThatThrownBy(() -> check(ONE, OneConstructor.class, "[{}]")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(
						localized("structural.constructor.annotations", ONE, localized("structural.common.noParams")));
	}

	/**
	 * Each class with described constructors becomes one named test that checks
	 * them, and a wrong description fails when that test runs.
	 *
	 * @throws Throwable if writing the project, generating or running the tests
	 *                   fails unexpectedly
	 */
	@Test
	void describedClassesBecomeTests() throws Throwable {
		var packageName = ConstructorTestProviderDiagnosticsTest.class.getPackageName();
		var source = "class ConstructorTestProviderDiagnosticsTest { static final class OneConstructor {} }";
		var oracle = "[{\"class\":{\"name\":\"" + ONE + "\",\"package\":\"" + packageName + "\"},"
				+ "\"constructors\":[{\"annotations\":[%s]}]}]";
		try (var ignored = ScannedProject.open(root,
				Map.of(packageName.replace('.', '/') + "/ConstructorTestProviderDiagnosticsTest.java", source))) {
			var passing = withOracle(new StructuralProvidersTest.ConstructorProvider(),
					oracle.formatted("\"BuilderMarker\"")).generateTestsForAllClasses();
			assertThat(ScannedProject.runAll(passing)).containsExactly("testConstructors[" + ONE + "]");
			var failing = withOracle(new StructuralProvidersTest.ConstructorProvider(), oracle.formatted(""))
					.generateTestsForAllClasses();
			assertThatThrownBy(() -> ScannedProject.runAll(failing)).isInstanceOf(AssertionFailedError.class)
					.hasMessage(localized("structural.constructor.annotations", ONE,
							localized("structural.common.noParams")));
		}
	}
}
