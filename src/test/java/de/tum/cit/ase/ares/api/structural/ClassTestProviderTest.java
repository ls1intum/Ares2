package de.tum.cit.ase.ares.api.structural;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static de.tum.cit.ase.ares.api.structural.ScannedProject.withOracle;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

import de.tum.cit.ase.ares.api.structural.StructuralTestProvider.ExpectedClassStructure;

/**
 * Checks the class part of the structural check: whether a class is abstract,
 * an enum or an interface, has the expected modifiers, superclass, interfaces
 * and annotations, as the instructor's description asks. The classes below are
 * the submission; a small project on disk lets the class name scanner find
 * them.
 */
class ClassTestProviderTest {

	/** The package of this test, where the scanner finds the classes below. */
	private static final String PACKAGE = ClassTestProviderTest.class.getPackageName();

	/**
	 * The source the scanner reads, declaring the nested classes below and one
	 * more.
	 */
	private static final String SOURCE = """
			class ClassTestProviderTest {
				static class BaseFixture {}
				static final class PlainFixture {}
				abstract static class AbstractFixture {}
				enum EnumFixture {}
				interface FirstFixtureInterface {}
				interface SecondFixtureInterface {}
				static class GhostFixture {}
			}
			""";

	/** An annotation the plain fixture carries. */
	@Retention(RUNTIME)
	@Target(TYPE)
	@interface ClassMarker {
	}

	/** The superclass of the plain fixture. */
	static class BaseFixture {
	}

	/** The first interface the plain fixture implements. */
	interface FirstFixtureInterface {
	}

	/** The second interface the plain fixture implements. */
	interface SecondFixtureInterface {
	}

	/** A class that is neither abstract, an enum nor an interface. */
	@ClassMarker
	static final class PlainFixture extends BaseFixture implements FirstFixtureInterface, SecondFixtureInterface {
	}

	/** An abstract class. */
	abstract static class AbstractFixture {

		/**
		 * Gives the class an abstract method, as an abstract class should have.
		 *
		 * @return a size
		 */
		abstract int size();
	}

	/** An enum. */
	enum EnumFixture {
		/** Its only constant. */
		ONLY
	}

	/** The folder the scanned project is written to. */
	@TempDir
	Path root;

	/** The project the scanner searches during each test. */
	private ScannedProject project;

	/**
	 * Writes the project and points Ares at it.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@BeforeEach
	void openProject() throws IOException {
		project = ScannedProject.open(root, Map.of(PACKAGE.replace('.', '/') + "/ClassTestProviderTest.java", SOURCE));
	}

	/** Points Ares back at the build files it used before. */
	@AfterEach
	void closeProject() {
		project.close();
	}

	/**
	 * Checks one nested class of this test against a description.
	 *
	 * @param simpleName the nested class's own name
	 * @param classJson  the description of the class, as the oracle's "class" entry
	 */
	private static void testClass(String simpleName, String classJson) {
		var json = StructuralTestProvider.parseJsonArray("{\"class\":" + classJson + "}");
		ClassTestProvider.testClass(new ExpectedClassStructure("ClassTestProviderTest." + simpleName, PACKAGE, json));
	}

	/**
	 * The message a failed class check gives for the plain fixture.
	 *
	 * @param key  the message key
	 * @param more what the message names after the class
	 * @return the message
	 */
	private static String plainFailure(String key, Object... more) {
		Object[] arguments = new Object[more.length + 1];
		arguments[0] = "ClassTestProviderTest.PlainFixture";
		System.arraycopy(more, 0, arguments, 1, more.length);
		return localized(key, arguments);
	}

	/** An abstract class meets the description of an abstract class. */
	@Test
	void abstractClassIsAccepted() {
		assertThatCode(() -> testClass("AbstractFixture", "{\"isAbstract\":true}")).doesNotThrowAnyException();
	}

	/** A class that is not abstract fails the description of an abstract class. */
	@Test
	void classThatIsNotAbstractIsReported() {
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"isAbstract\":true}"))
				.isInstanceOf(AssertionFailedError.class).hasMessage(plainFailure("structural.class.abstract"));
	}

	/** A description that says the class is not abstract asks for nothing. */
	@Test
	void notAbstractAsksForNothing() {
		assertThatCode(() -> testClass("PlainFixture", "{\"isAbstract\":false}")).doesNotThrowAnyException();
	}

	/** An enum meets the description of an enum, another class does not. */
	@Test
	void enumIsCheckedForBeingAnEnum() {
		assertThatCode(() -> testClass("EnumFixture", "{\"isEnum\":true}")).doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"isEnum\":true}"))
				.isInstanceOf(AssertionFailedError.class).hasMessage(plainFailure("structural.class.enum"));
	}

	/** An interface meets the description of an interface, a class does not. */
	@Test
	void interfaceIsCheckedForBeingAnInterface() {
		assertThatCode(() -> testClass("FirstFixtureInterface", "{\"isInterface\":true}")).doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"isInterface\":true}"))
				.isInstanceOf(AssertionFailedError.class).hasMessage(plainFailure("structural.class.interface"));
	}

	/** The modifiers of the class are compared with the expected ones. */
	@Test
	void modifiersAreCompared() {
		assertThatCode(() -> testClass("PlainFixture", "{\"modifiers\":[\"static\",\"final\"]}"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"modifiers\":[\"public\"]}"))
				.isInstanceOf(AssertionFailedError.class).hasMessage(plainFailure("structural.class.modifiers"));
	}

	/**
	 * The superclass is compared, and an expected enum superclass is left to the
	 * enum check.
	 */
	@Test
	void superclassIsCompared() {
		assertThatCode(() -> testClass("PlainFixture", "{\"superclass\":\"BaseFixture\"}")).doesNotThrowAnyException();
		assertThatCode(() -> testClass("PlainFixture", "{\"superclass\":\"Enum\"}")).doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"superclass\":\"Object\"}"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(plainFailure("structural.class.extends", "Object"));
	}

	/**
	 * Every expected interface has to be implemented; the second one is found after
	 * the first one does not match.
	 */
	@Test
	void interfacesAreCompared() {
		assertThatCode(() -> testClass("PlainFixture", "{\"interfaces\":[\"SecondFixtureInterface\"]}"))
				.doesNotThrowAnyException();
		assertThatCode(() -> testClass("PlainFixture",
				"{\"interfaces\":[\"FirstFixtureInterface\",\"SecondFixtureInterface\"]}")).doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"interfaces\":[\"Comparable\"]}"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(plainFailure("structural.class.implements", "Comparable"));
	}

	/** The annotations of the class are compared with the expected ones. */
	@Test
	void annotationsAreCompared() {
		assertThatCode(() -> testClass("PlainFixture", "{\"annotations\":[\"ClassMarker\"]}"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> testClass("PlainFixture", "{\"annotations\":[\"Deprecated\"]}"))
				.isInstanceOf(AssertionFailedError.class).hasMessage(plainFailure("structural.class.annotations"));
	}

	/**
	 * A class the scanner finds in the source but that was never compiled is
	 * reported as not loadable, with the scanner's finding.
	 */
	@Test
	void classMissingFromTheBuildIsReported() {
		assertThatThrownBy(() -> testClass("GhostFixture", "{\"isAbstract\":false}"))
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.common.classLoadFailed", "class",
						localized("structural.scan.correctNameCorrectPlace", "ClassTestProviderTest.GhostFixture")));
	}

	/** A class the scanner does not find is reported with the scanner's finding. */
	@Test
	void classMissingFromTheSourceIsReported() {
		assertThatThrownBy(() -> testClass("Absent", "{\"isAbstract\":false}")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("structural.scan.notFound", "ClassTestProviderTest.Absent", PACKAGE));
	}

	/**
	 * Only properties besides the name and the package count as something to test.
	 */
	@Test
	void onlyPropertiesBesidesNameAndPackageCount() {
		assertThat(ClassTestProvider
				.hasAdditionalProperties(StructuralTestProvider.parseJsonArray("{\"name\":\"A\",\"package\":\"p\"}")))
						.isFalse();
		assertThat(ClassTestProvider.hasAdditionalProperties(
				StructuralTestProvider.parseJsonArray("{\"name\":\"A\",\"package\":\"p\",\"isEnum\":false}"))).isTrue();
	}

	/**
	 * Each described class becomes one named test that checks it.
	 *
	 * @throws Throwable if generating or running the tests fails unexpectedly
	 */
	@Test
	void describedClassesBecomeTests() throws Throwable {
		var passing = withOracle(new StructuralProvidersTest.ClassProvider(), "[{\"class\":{\"name\":"
				+ "\"ClassTestProviderTest.PlainFixture\",\"package\":\"" + PACKAGE + "\",\"isAbstract\":false}}]")
						.generateTestsForAllClasses();
		assertThat(passing.getDisplayName()).isEqualTo(StructuralProvidersTest.ClassProvider.class.getName());
		assertThat(ScannedProject.runAll(passing)).containsExactly("testClass[ClassTestProviderTest.PlainFixture]");
		var failing = withOracle(new StructuralProvidersTest.ClassProvider(), "[{\"class\":{\"name\":"
				+ "\"ClassTestProviderTest.PlainFixture\",\"package\":\"" + PACKAGE + "\",\"isAbstract\":true}}]")
						.generateTestsForAllClasses();
		assertThatThrownBy(() -> ScannedProject.runAll(failing)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(plainFailure("structural.class.abstract"));
	}
}
