package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static de.tum.cit.ase.ares.api.structural.ScannedProject.withOracle;
import static java.lang.annotation.ElementType.FIELD;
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

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Checks the attribute part of the structural check: whether a class declares
 * the fields the instructor describes, with the expected type, modifiers and
 * annotations, and whether an enum declares exactly the expected constants.
 */
class AttributeTestProviderTest {

	/** The name the failure messages use for {@link FieldFixture}. */
	private static final String FIELDS = "AttributeTestProviderTest.FieldFixture";

	/** The name the failure messages use for {@link ColourFixture}. */
	private static final String COLOURS = "AttributeTestProviderTest.ColourFixture";

	/** An annotation one field of the fixture carries. */
	@Retention(RUNTIME)
	@Target(FIELD)
	@interface FieldMarker {
	}

	/** A class with a plain field and an annotated field. */
	static final class FieldFixture {

		/** A plain package-private field. */
		int count;

		/** An annotated package-private field. */
		@FieldMarker
		String label;
	}

	/** An enum with two constants. */
	enum ColourFixture {
		/** The first constant. */
		RED,
		/** The second constant. */
		GREEN
	}

	/** The folder a scanned project is written to. */
	@TempDir
	Path root;

	/**
	 * Parses a JSON fragment.
	 *
	 * @param json the fragment
	 * @return the parsed fragment
	 */
	private static JsonNode json(String json) {
		return StructuralTestProvider.parseJsonArray(json);
	}

	/**
	 * Checks the fields of {@link FieldFixture} against a description.
	 *
	 * @param attributes the expected attributes as JSON
	 */
	private static void checkFields(String attributes) {
		AttributeTestProvider.checkAttributes(FIELDS, FieldFixture.class, json(attributes));
	}

	/**
	 * Fields that match their description in name, type, modifiers and annotations
	 * pass.
	 */
	@Test
	void matchingFieldsPass() {
		assertThatCode(() -> checkFields("[{\"name\":\"count\",\"type\":\"int\"},"
				+ "{\"name\":\"label\",\"type\":\"String\",\"annotations\":[\"FieldMarker\"]}]"))
						.doesNotThrowAnyException();
	}

	/** A field the class does not declare is reported by name. */
	@Test
	void missingFieldIsReported() {
		assertThatThrownBy(() -> checkFields("[{\"name\":\"absent\",\"type\":\"int\"}]"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.name", "absent", FIELDS));
	}

	/** A field of another type is reported. */
	@Test
	void wrongTypeIsReported() {
		assertThatThrownBy(() -> checkFields("[{\"name\":\"count\",\"type\":\"long\"}]"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.type", "count", FIELDS));
	}

	/** A field with other modifiers is reported. */
	@Test
	void wrongModifiersAreReported() {
		assertThatThrownBy(() -> checkFields("[{\"name\":\"count\",\"type\":\"int\",\"modifiers\":[\"private\"]}]"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.modifiers", "count", FIELDS));
	}

	/** A field with other annotations is reported. */
	@Test
	void wrongAnnotationsAreReported() {
		assertThatThrownBy(() -> checkFields("[{\"name\":\"label\",\"type\":\"String\"}]"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.annotations", "label", FIELDS));
	}

	/** Enum constants are only checked on an enum. */
	@Test
	void constantsOfAClassThatIsNoEnumAreReported() {
		assertThatThrownBy(() -> AttributeTestProvider.checkEnumValues(FIELDS, FieldFixture.class, json("[\"RED\"]")))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.noEnumConstants", FIELDS));
	}

	/** An enum with exactly the expected constants passes. */
	@Test
	void exactConstantsPass() {
		assertThatCode(
				() -> AttributeTestProvider.checkEnumValues(COLOURS, ColourFixture.class, json("[\"RED\",\"GREEN\"]")))
						.doesNotThrowAnyException();
	}

	/** An expected constant the enum lacks is reported. */
	@Test
	void missingConstantIsReported() {
		assertThatThrownBy(() -> AttributeTestProvider.checkEnumValues(COLOURS, ColourFixture.class,
				json("[\"RED\",\"GREEN\",\"BLUE\"]"))).isInstanceOf(AssertionFailedError.class)
						.hasMessage(localized("structural.attribute.missingEnumConstants", COLOURS, "BLUE"));
	}

	/** A constant the description does not expect is reported. */
	@Test
	void unexpectedConstantIsReported() {
		assertThatThrownBy(() -> AttributeTestProvider.checkEnumValues(COLOURS, ColourFixture.class, json("[\"RED\"]")))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.attribute.unexpectedEnumConstants", COLOURS, "GREEN"));
	}

	/**
	 * Each class with attributes or enum constants becomes one named test that
	 * checks what is described, and a wrong description fails when that test runs.
	 *
	 * @throws Throwable if writing the project, generating or running the tests
	 *                   fails unexpectedly
	 */
	@Test
	void describedClassesBecomeTests() throws Throwable {
		var packageName = AttributeTestProviderTest.class.getPackageName();
		var source = "class AttributeTestProviderTest { static final class FieldFixture {} enum ColourFixture {} }";
		var fields = "{\"class\":{\"name\":\"" + FIELDS + "\",\"package\":\"" + packageName + "\"},"
				+ "\"attributes\":[{\"name\":\"count\",\"type\":\"%s\"}]}";
		var colours = "{\"class\":{\"name\":\"" + COLOURS + "\",\"package\":\"" + packageName + "\"},"
				+ "\"enumValues\":[%s]}";
		try (var ignored = ScannedProject.open(root,
				Map.of(packageName.replace('.', '/') + "/AttributeTestProviderTest.java", source))) {
			var passing = withOracle(new StructuralProvidersTest.AttributeProvider(),
					"[" + fields.formatted("int") + "," + colours.formatted("\"RED\",\"GREEN\"") + "]")
							.generateTestsForAllClasses();
			assertThat(ScannedProject.runAll(passing)).containsExactly("testAttributes[" + FIELDS + "]",
					"testAttributes[" + COLOURS + "]");
			var wrongField = withOracle(new StructuralProvidersTest.AttributeProvider(),
					"[" + fields.formatted("long") + "]").generateTestsForAllClasses();
			assertThatThrownBy(() -> ScannedProject.runAll(wrongField)).isInstanceOf(AssertionFailedError.class)
					.hasMessage(localized("structural.attribute.type", "count", FIELDS));
			var wrongConstants = withOracle(new StructuralProvidersTest.AttributeProvider(),
					"[" + colours.formatted("\"RED\"") + "]").generateTestsForAllClasses();
			assertThatThrownBy(() -> ScannedProject.runAll(wrongConstants)).isInstanceOf(AssertionFailedError.class)
					.hasMessage(localized("structural.attribute.unexpectedEnumConstants", COLOURS, "GREEN"));
		}
	}
}
