package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

import com.fasterxml.jackson.databind.JsonNode;

import de.tum.cit.ase.ares.api.structural.StructuralTestProvider.ExpectedClassStructure;

/**
 * Checks the comparisons all parts of the structural check share: modifiers,
 * annotations, parameters and type names against the instructor's description,
 * plus reading that description and finding the described class.
 */
class StructuralTestProviderChecksTest {

	/** The first annotation the fixtures carry. */
	@Retention(RUNTIME)
	@Target(TYPE)
	@interface FirstMarker {
	}

	/** The second annotation the fixtures carry. */
	@Retention(RUNTIME)
	@Target(TYPE)
	@interface SecondMarker {
	}

	/** A class with both annotations. */
	@FirstMarker
	@SecondMarker
	static final class BothMarkers {
	}

	/** A class with one annotation. */
	@FirstMarker
	static final class OneMarker {
	}

	/** A class with a generic field. */
	static final class GenericHolder {

		/** A field whose type has a type argument. */
		List<String> names;
	}

	/** The folder files of a test are written to. */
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

	/** No modifiers on either side match. */
	@Test
	void noModifiersMatchNoModifiers() {
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "" }, json("[]"))).isTrue();
	}

	/** An observed modifier the description does not allow does not match. */
	@Test
	void extraModifierDoesNotMatch() {
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "public" }, json("[]"))).isFalse();
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "public", "final" }, json("[\"public\"]")))
				.isFalse();
	}

	/** A required modifier that is missing does not match. */
	@Test
	void missingRequiredModifierDoesNotMatch() {
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "" }, json("[\"public\"]"))).isFalse();
	}

	/** An optional modifier may be present or absent. */
	@Test
	void optionalModifierMayBePresentOrAbsent() {
		var expected = json("[\"public\",\"optional: static\"]");
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "public", "static" }, expected)).isTrue();
		assertThat(StructuralTestProvider.checkModifiers(new String[] { "public" }, expected)).isTrue();
	}

	/** A modifier entry with a colon but without the optional marker is refused. */
	@Test
	void malformedModifierEntryIsRefused() {
		assertThatThrownBy(
				() -> StructuralTestProvider.checkModifiers(new String[] { "final" }, json("[\"x: final\"]")))
						.isInstanceOf(SecurityException.class)
						.hasMessage(localized("security.structural.oracle.modifier.invalid", "x: final"));
	}

	/** No annotations on either side match, one side alone does not. */
	@Test
	void annotationCountsMustAgree() {
		assertThat(StructuralTestProvider.checkAnnotations(new Annotation[0], json("[]"))).isTrue();
		assertThat(StructuralTestProvider.checkAnnotations(OneMarker.class.getAnnotations(), json("[]"))).isFalse();
		assertThat(StructuralTestProvider.checkAnnotations(new Annotation[0], json("[\"FirstMarker\"]"))).isFalse();
	}

	/**
	 * Every expected annotation is found, whatever order reflection lists them in.
	 */
	@Test
	void everyExpectedAnnotationIsFound() {
		var observed = BothMarkers.class.getAnnotations();
		assertThat(StructuralTestProvider.checkAnnotations(observed, json("[\"FirstMarker\",\"SecondMarker\"]")))
				.isTrue();
		assertThat(StructuralTestProvider.checkAnnotations(observed,
				json("[\"" + FirstMarker.class.getCanonicalName() + "\",\"SecondMarker\"]"))).isTrue();
	}

	/** The same number of annotations with another name does not match. */
	@Test
	void otherAnnotationOfTheSameCountDoesNotMatch() {
		assertThat(StructuralTestProvider.checkAnnotations(BothMarkers.class.getAnnotations(),
				json("[\"FirstMarker\",\"Deprecated\"]"))).isFalse();
	}

	/** Parameters on only one side do not match. */
	@Test
	void parametersOnOneSideOnlyDoNotMatch() {
		assertThat(StructuralTestProvider.checkParameters(new Class<?>[] { String.class }, json("[]"), false))
				.isFalse();
		assertThat(StructuralTestProvider.checkParameters(new Class<?>[0], json("[\"int\"]"), false)).isFalse();
	}

	/**
	 * Without a fixed order, a parameter already paired is paired again elsewhere
	 * when that lets every expected name find a parameter.
	 */
	@Test
	void unorderedParametersArePairedAgainWhenNeeded() {
		assertThat(StructuralTestProvider.checkParameters(new Class<?>[] { java.util.Date.class, java.sql.Date.class },
				json("[\"Date\",\"java.util.Date\"]"), false)).isTrue();
	}

	/** Without a fixed order, a name no free parameter fits does not match. */
	@Test
	void unorderedParametersFailWhenNoPairingExists() {
		assertThat(StructuralTestProvider.checkParameters(new Class<?>[] { String.class, int.class },
				json("[\"String\",\"java.lang.String\"]"), false)).isFalse();
	}

	/**
	 * A generic type is compared with its type arguments, by simple or full names.
	 *
	 * @throws NoSuchFieldException never, the field exists
	 */
	@Test
	void genericTypeIsComparedWithItsArguments() throws NoSuchFieldException {
		var field = GenericHolder.class.getDeclaredField("names");
		assertThat(StructuralTestProvider.checkExpectedType(field.getType(), field.getGenericType(), "List<String>"))
				.isTrue();
		assertThat(StructuralTestProvider.checkExpectedType(field.getType(), field.getGenericType(),
				"java.util.List<java.lang.String>")).isTrue();
		assertThat(StructuralTestProvider.checkExpectedType(field.getType(), field.getGenericType(), "List<Integer>"))
				.isFalse();
	}

	/** A name with only an opening angle bracket is compared as a plain name. */
	@Test
	void nameWithoutClosingBracketIsAPlainName() {
		assertThat(StructuralTestProvider.checkExpectedType(Map.class, Map.class, "Map<")).isFalse();
		assertThat(StructuralTestProvider.checkExpectedType(Map.class, Map.class, "Map")).isTrue();
	}

	/** A class without a canonical name is compared by its binary name. */
	@Test
	void anonymousClassIsComparedByItsBinaryName() {
		Class<?> anonymous = new Object() {
		}.getClass();
		assertThat(StructuralTestProvider.checkExpectedType(anonymous, anonymous, anonymous.getName())).isTrue();
	}

	/** No parameters and some parameters are described differently. */
	@Test
	void describeParametersSaysWhetherThereAreAny() {
		assertThat(StructuralTestProvider.describeParameters(json("[]")))
				.isEqualTo(localized("structural.common.noParams"));
		var parameters = json("[\"int\"]");
		assertThat(StructuralTestProvider.describeParameters(parameters))
				.isEqualTo(localized("structural.common.withParams", parameters));
	}

	/** A boolean property is false when absent and its value otherwise. */
	@Test
	void booleanPropertyIsReadOrFalse() {
		assertThat(StructuralTestProvider.getExpectedJsonBooleanProperty(json("{}"), "isEnum")).isFalse();
		assertThat(StructuralTestProvider.getExpectedJsonBooleanProperty(json("{\"isEnum\":true}"), "isEnum")).isTrue();
		assertThat(StructuralTestProvider.getExpectedJsonBooleanProperty(json("{\"isEnum\":false}"), "isEnum"))
				.isFalse();
	}

	/** An array property is empty when absent and its value otherwise. */
	@Test
	void arrayPropertyIsReadOrEmpty() {
		assertThat(StructuralTestProvider.getExpectedJsonProperty(json("{}"), "methods")).isEmpty();
		var element = json("{\"methods\":[1]}");
		assertThat(StructuralTestProvider.getExpectedJsonProperty(element, "methods")).isSameAs(element.get("methods"));
	}

	/** Parameter type names are counted. */
	@Test
	void parameterTypeNamesAreCounted() {
		assertThat(StructuralTestProvider.createParametersHashMap("int", "int", "String"))
				.isEqualTo(Map.of("int", 2, "String", 1));
		assertThat(StructuralTestProvider.createParametersHashMap()).isEmpty();
	}

	/**
	 * The oracle is read from a URL, and a missing URL gives no oracle.
	 *
	 * @throws IOException if the oracle file cannot be written
	 */
	@Test
	void oracleIsReadFromItsUrl() throws IOException {
		assertThat(StructuralTestProvider.retrieveStructureOracleJSON(null)).isNull();
		var oracle = Files.writeString(root.resolve("test.json"), "[{\"class\":{\"name\":\"A\"}}]",
				StandardCharsets.UTF_8);
		assertThat(StructuralTestProvider.retrieveStructureOracleJSON(oracle.toUri().toURL()))
				.isEqualTo(json("[{\"class\":{\"name\":\"A\"}}]"));
	}

	/** The expected class keeps what it was given and offers its properties. */
	@Test
	void expectedClassStructureOffersItsParts() {
		var classJson = json("{\"class\":{\"name\":\"A\"},\"methods\":[]}");
		var expected = new ExpectedClassStructure("A", "p", classJson);
		assertThat(expected.getExpectedClassName()).isEqualTo("A");
		assertThat(expected.getExpectedPackageName()).isEqualTo("p");
		assertThat(expected.getExpectedClassJson()).isSameAs(classJson);
		assertThat(expected.hasProperty("methods")).isTrue();
		assertThat(expected.hasProperty("attributes")).isFalse();
		assertThat(expected.getPropertyAsJsonObject("class")).isSameAs(classJson.get("class"));
		assertThat(expected.getPropertyAsJsonArray("methods")).isSameAs(classJson.get("methods"));
	}

	/**
	 * The class name to load joins the package and turns nested names into binary
	 * names.
	 */
	@Test
	void qualifiedClassNameIsTheBinaryName() {
		var json = json("{}");
		assertThat(new ExpectedClassStructure("Outer.Inner", "a.b", json).getQualifiedClassName())
				.isEqualTo("a.b.Outer$Inner");
		assertThat(new ExpectedClassStructure("Plain", "", json).getQualifiedClassName()).isEqualTo("Plain");
	}

	/** An expected class needs a name, a package and a description. */
	@Test
	void expectedClassStructureRefusesNull() {
		var json = json("{}");
		assertThatThrownBy(() -> new ExpectedClassStructure(null, "p", json)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new ExpectedClassStructure("A", null, json)).isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new ExpectedClassStructure("A", "p", null)).isInstanceOf(NullPointerException.class);
	}

	/** A failure carries the given message. */
	@Test
	void failureCarriesTheMessage() {
		assertThat(StructuralTestProvider.failure("m")).isInstanceOf(AssertionFailedError.class).hasMessage("m");
	}

	/**
	 * A described class the scanner finds is loaded.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void foundClassIsLoaded() throws IOException {
		var packageName = StructuralTestProviderChecksTest.class.getPackageName();
		try (var ignored = ScannedProject.open(root, Map.of(packageName.replace('.', '/') + "/Checks.java",
				"class StructuralTestProviderChecksTest { static final class OneMarker {} }"))) {
			var expected = new ExpectedClassStructure("StructuralTestProviderChecksTest.OneMarker", packageName,
					json("{}"));
			assertThat(StructuralTestProvider.findClassForTestType(expected, "class")).isEqualTo(OneMarker.class);
		}
	}
}
