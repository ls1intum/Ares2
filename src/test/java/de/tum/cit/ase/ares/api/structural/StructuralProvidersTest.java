package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.structural.ScannedProject.withOracle;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URISyntaxException;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opentest4j.AssertionFailedError;

/**
 * Checks what the four structural test providers, which turn the instructor's
 * description of the expected classes into tests, do when that description is
 * missing or describes nothing they test.
 */
class StructuralProvidersTest {

	/** The attribute provider as an exercise would subclass it. */
	static final class AttributeProvider extends AttributeTestProvider {
	}

	/** The class provider as an exercise would subclass it. */
	static final class ClassProvider extends ClassTestProvider {
	}

	/** The constructor provider as an exercise would subclass it. */
	static final class ConstructorProvider extends ConstructorTestProvider {
	}

	/** The method provider as an exercise would subclass it. */
	static final class MethodProvider extends MethodTestProvider {
	}

	/** Generates a provider's tests from an oracle given as JSON text. */
	@FunctionalInterface
	interface TestGeneration {

		/**
		 * Generates the tests.
		 *
		 * @param oracle the oracle as JSON text, or null for a missing oracle
		 * @return the generated tests
		 * @throws URISyntaxException if the provider's name is not a valid URI
		 */
		DynamicContainer generate(String oracle) throws URISyntaxException;
	}

	/**
	 * Every provider with its message for a missing oracle, its message for an
	 * oracle without anything it tests, and such an oracle.
	 *
	 * @return the provider and what it is expected to say
	 */
	static Stream<Arguments> providers() {
		return Stream.of(
				Arguments.of(Named.of("attributes",
						(TestGeneration) oracle -> withOracle(new AttributeProvider(), oracle)
								.generateTestsForAllClasses()),
						"The AttributeTest test can only run if the structural oracle (test.json) is present. If you do not provide it, delete AttributeTest.java!",
						"No tests for attributes available in the structural oracle (test.json). Either provide attributes information or delete AttributeTest.java!",
						"[{\"class\":{\"name\":\"A\",\"package\":\"p\"}},{\"attributes\":[],\"enumValues\":[]}]"),
				Arguments.of(
						Named.of("classes",
								(TestGeneration) oracle -> withOracle(new ClassProvider(), oracle)
										.generateTestsForAllClasses()),
						"The ClassTest test can only run if the structural oracle (test.json) is present. If you do not provide it, delete ClassTest.java!",
						"No tests for classes available in the structural oracle (test.json). Either provide attributes information or delete ClassTest.java!",
						"[{\"class\":{\"name\":\"A\",\"package\":\"p\"}},{\"class\":{\"name\":\"A\",\"isAbstract\":true}},"
								+ "{\"class\":{\"package\":\"p\",\"isAbstract\":true}}]"),
				Arguments.of(
						Named.of("constructors",
								(TestGeneration) oracle -> withOracle(new ConstructorProvider(), oracle)
										.generateTestsForAllClasses()),
						"The ConstructorTest can only run if the structural oracle (test.json) is present. If you do not provide it, delete ConstructorTest.java!",
						"No tests for constructors available in the structural oracle (test.json). Either provide constructor information or delete ConstructorTest.java!",
						"[{\"class\":{\"name\":\"A\",\"package\":\"p\"}},{\"constructors\":[]}]"),
				Arguments.of(
						Named.of("methods",
								(TestGeneration) oracle -> withOracle(new MethodProvider(), oracle)
										.generateTestsForAllClasses()),
						"The MethodTest test can only run if the structural oracle (test.json) is present. If you do not provide it, delete MethodTest.java!",
						"No tests for methods available in the structural oracle (test.json). Either provide attributes information or delete MethodTest.java!",
						"[{\"class\":{\"name\":\"A\",\"package\":\"p\"}},{\"methods\":[]}]"));
	}

	/**
	 * A provider without an oracle fails and says the oracle is missing.
	 *
	 * @param generation     the provider's test generation
	 * @param missingMessage what the provider says about a missing oracle
	 * @param emptyMessage   not used here
	 * @param emptyOracle    not used here
	 */
	@ParameterizedTest
	@MethodSource("providers")
	void missingOracleIsReported(TestGeneration generation, String missingMessage, String emptyMessage,
			String emptyOracle) {
		assertThatThrownBy(() -> generation.generate(null)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(missingMessage);
	}

	/**
	 * A provider whose oracle describes nothing it tests fails and says so.
	 *
	 * @param generation     the provider's test generation
	 * @param missingMessage not used here
	 * @param emptyMessage   what the provider says about an oracle without tests
	 * @param emptyOracle    an oracle whose entries this provider skips
	 */
	@ParameterizedTest
	@MethodSource("providers")
	void oracleWithoutTestsIsReported(TestGeneration generation, String missingMessage, String emptyMessage,
			String emptyOracle) {
		assertThatThrownBy(() -> generation.generate(emptyOracle)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(emptyMessage);
	}
}
