package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static de.tum.cit.ase.ares.api.structural.ScannedProject.withOracle;
import static java.lang.annotation.ElementType.METHOD;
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
 * Checks the method part of the structural check: whether a class declares the
 * methods the instructor describes, with the expected parameters, modifiers,
 * annotations and return type, also when a name is overloaded.
 */
class MethodTestProviderTest {

	/** The name the failure messages use for {@link SingleMethod}. */
	private static final String SINGLE = "MethodTestProviderTest.SingleMethod";

	/**
	 * The description of {@link SingleMethod#single(int)}, with each property to
	 * fill in.
	 */
	private static final String SINGLE_DESCRIPTION = "[{\"name\":\"%s\",\"returnType\":\"%s\",\"parameters\":[\"%s\"],"
			+ "\"modifiers\":[%s],\"annotations\":[%s]}]";

	/** An annotation the single method carries. */
	@Retention(RUNTIME)
	@Target(METHOD)
	@interface MethodMarker {
	}

	/** A class with exactly one method, so a failure has one cause. */
	static final class SingleMethod {

		/**
		 * Returns its argument.
		 *
		 * @param value the argument
		 * @return the argument
		 */
		@MethodMarker
		static int single(int value) {
			return value;
		}
	}

	/** A class with one overloaded method name. */
	static final class Overloads {

		/**
		 * Returns its number.
		 *
		 * @param value the number
		 * @return the number
		 */
		int pick(int value) {
			return value;
		}

		/**
		 * Returns its text.
		 *
		 * @param value the text
		 * @return the text
		 */
		String pick(String value) {
			return value;
		}
	}

	/** A class with one method that takes any number of arguments. */
	static final class VariableArguments {

		/**
		 * Counts its arguments.
		 *
		 * @param values the arguments
		 * @return how many there are
		 */
		static int count(String... values) {
			return values.length;
		}
	}

	/** The folder a scanned project is written to. */
	@TempDir
	Path root;

	/**
	 * Checks {@link SingleMethod} against a description built from its parts.
	 *
	 * @param name        the expected name
	 * @param returnType  the expected return type
	 * @param parameter   the expected parameter type
	 * @param modifiers   the expected modifiers, as quoted JSON strings
	 * @param annotations the expected annotations, as quoted JSON strings
	 */
	private static void checkSingle(String name, String returnType, String parameter, String modifiers,
			String annotations) {
		MethodTestProvider.checkMethods(SINGLE, SingleMethod.class, StructuralTestProvider
				.parseJsonArray(SINGLE_DESCRIPTION.formatted(name, returnType, parameter, modifiers, annotations)));
	}

	/**
	 * The message a failed check of the single method gives.
	 *
	 * @param key  the message key
	 * @param name the method name the description expected
	 * @return the message
	 */
	private static String singleFailure(String key, String name) {
		return localized(key, name, SINGLE,
				StructuralTestProvider.describeParameters(StructuralTestProvider.parseJsonArray("[\"int\"]")));
	}

	/** A method matching its description passes. */
	@Test
	void matchingMethodPasses() {
		assertThatCode(() -> checkSingle("single", "int", "int", "\"static\"", "\"MethodMarker\""))
				.doesNotThrowAnyException();
	}

	/** A method name the class does not declare is reported. */
	@Test
	void missingNameIsReported() {
		assertThatThrownBy(() -> checkSingle("absent", "int", "int", "\"static\"", "\"MethodMarker\""))
				.isInstanceOf(AssertionFailedError.class).hasMessage(singleFailure("structural.method.name", "absent"));
	}

	/** Other parameters are reported. */
	@Test
	void wrongParametersAreReported() {
		assertThatThrownBy(() -> checkSingle("single", "int", "long", "\"static\"", "\"MethodMarker\""))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.method.parameters", "single", SINGLE, StructuralTestProvider
						.describeParameters(StructuralTestProvider.parseJsonArray("[\"long\"]"))));
	}

	/** Other modifiers are reported. */
	@Test
	void wrongModifiersAreReported() {
		assertThatThrownBy(() -> checkSingle("single", "int", "int", "\"public\",\"static\"", "\"MethodMarker\""))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(singleFailure("structural.method.modifiers", "single"));
	}

	/** Other annotations are reported. */
	@Test
	void wrongAnnotationsAreReported() {
		assertThatThrownBy(() -> checkSingle("single", "int", "int", "\"static\"", ""))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(singleFailure("structural.method.annotations", "single"));
	}

	/** Another return type is reported. */
	@Test
	void wrongReturnTypeIsReported() {
		assertThatThrownBy(() -> checkSingle("single", "long", "int", "\"static\"", "\"MethodMarker\""))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(singleFailure("structural.method.return", "single"));
	}

	/**
	 * Both overloads of a name are found when both are described, whichever order
	 * reflection lists them in: for one of the two descriptions the matching
	 * overload comes first, for the other it comes last.
	 */
	@Test
	void bothOverloadsAreFound() {
		assertThatCode(() -> MethodTestProvider.checkMethods("MethodTestProviderTest.Overloads", Overloads.class,
				StructuralTestProvider
						.parseJsonArray("[{\"name\":\"pick\",\"returnType\":\"int\",\"parameters\":[\"int\"]},"
								+ "{\"name\":\"pick\",\"returnType\":\"String\",\"parameters\":[\"String\"]}]")))
										.doesNotThrowAnyException();
	}

	/**
	 * Each class with described methods becomes one named test that checks them,
	 * and a wrong description fails when that test runs.
	 *
	 * @throws Throwable if writing the project, generating or running the tests
	 *                   fails unexpectedly
	 */
	@Test
	void describedClassesBecomeTests() throws Throwable {
		var packageName = MethodTestProviderTest.class.getPackageName();
		var source = "class MethodTestProviderTest { static final class SingleMethod {} }";
		var oracle = "[{\"class\":{\"name\":\"" + SINGLE + "\",\"package\":\"" + packageName + "\"},\"methods\":"
				+ "[{\"name\":\"single\",\"returnType\":\"%s\",\"parameters\":[\"int\"],\"modifiers\":[\"static\"],"
				+ "\"annotations\":[\"MethodMarker\"]}]}]";
		try (var ignored = ScannedProject.open(root,
				Map.of(packageName.replace('.', '/') + "/MethodTestProviderTest.java", source))) {
			var passing = withOracle(new StructuralProvidersTest.MethodProvider(), oracle.formatted("int"))
					.generateTestsForAllClasses();
			assertThat(ScannedProject.runAll(passing)).containsExactly("testMethods[" + SINGLE + "]");
			var failing = withOracle(new StructuralProvidersTest.MethodProvider(), oracle.formatted("long"))
					.generateTestsForAllClasses();
			assertThatThrownBy(() -> ScannedProject.runAll(failing)).isInstanceOf(AssertionFailedError.class)
					.hasMessage(singleFailure("structural.method.return", "single"));
		}
	}

	/**
	 * A method with a variable number of arguments has only the modifiers written
	 * in its source, and any other is still reported.
	 */
	@Test
	void aMethodWithVariableArgumentsHasOnlyItsWrittenModifiers() {
		assertThatCode(() -> checkVariableArguments("\"static\"")).doesNotThrowAnyException();
		assertThatThrownBy(() -> checkVariableArguments("\"static\",\"transient\""))
				.isInstanceOf(AssertionFailedError.class);
		assertThatThrownBy(() -> checkVariableArguments("\"public\",\"static\""))
				.isInstanceOf(AssertionFailedError.class);
	}

	/**
	 * Checks {@link VariableArguments} against the given modifiers.
	 *
	 * @param modifiers the expected modifiers, as quoted JSON strings
	 */
	private static void checkVariableArguments(String modifiers) {
		MethodTestProvider.checkMethods("VariableArguments", VariableArguments.class, StructuralTestProvider
				.parseJsonArray(SINGLE_DESCRIPTION.formatted("count", "int", "String[]", modifiers, "")));
	}
}
