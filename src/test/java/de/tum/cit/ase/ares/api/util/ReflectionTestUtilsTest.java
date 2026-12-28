package de.tum.cit.ase.ares.api.util;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.opentest4j.AssertionFailedError;

import de.tum.cit.ase.ares.api.util.ReflectionFixtures.OnlyNamed;
import de.tum.cit.ase.ares.api.util.ReflectionFixtures.RefusedSubject;
import de.tum.cit.ase.ares.api.util.ReflectionFixtures.Shape;
import de.tum.cit.ase.ares.api.util.ReflectionFixtures.Subject;
import de.tum.cit.ase.ares.testutilities.FreshCopyLoader;

/**
 * Checks the reflection helpers that structural tests use to reach a student's
 * classes, and the feedback each one gives when the class, the constructor, the
 * attribute or the method is not what the test expects.
 */
class ReflectionTestUtilsTest {

	/** The binary name of {@link Subject}. */
	private static final String SUBJECT = Subject.class.getName();

	/** The message of the failure the fixtures throw. */
	private static final String BOOM = ReflectionFixtures.BOOM;

	/** The words used for a list of parameter types with one String in it. */
	private static final String ONE_STRING = "[ String ]";

	/** The words used for a list of parameter types with one Integer in it. */
	private static final String ONE_INTEGER = "[ Integer ]";

	// <editor-fold desc="Classes">

	/** A class is found by its full name. */
	@Test
	void findsAClassByItsName() {
		assertSame(Subject.class, ReflectionTestUtils.getClazz(SUBJECT));
	}

	/** A missing class is reported by its simple name. */
	@Test
	void reportsAMissingClassByItsSimpleName() {
		assertFailure(localized("reflection_test_utils.class_not_found", "Missing"),
				() -> ReflectionTestUtils.getClazz("no.such.Missing"));
	}

	// </editor-fold>

	// <editor-fold desc="Constructors">

	/** A public constructor is called with the given arguments. */
	@Test
	void createsAnInstanceThroughAPublicConstructor() {
		Subject byName = (Subject) ReflectionTestUtils.newInstance(SUBJECT, "named");
		Subject byClass = (Subject) ReflectionTestUtils.newInstance(Subject.class, "classed");
		Subject byConstructor = (Subject) ReflectionTestUtils.newInstance(stringConstructor(), "constructed");

		assertEquals("named", byName.label);
		assertEquals("classed", byClass.label);
		assertEquals("constructed", byConstructor.label);
	}

	/** A private constructor is reached only by the methods that force access. */
	@Test
	void createsAnInstanceThroughAPrivateConstructorOnlyWhenForced() throws Throwable {
		Constructor<Subject> hidden = Subject.class.getDeclaredConstructor(Integer.class);

		assertEquals("7", ((Subject) ReflectionTestUtils.newInstanceFromNonPublicConstructor(SUBJECT, 7)).label);
		assertEquals("8", ((Subject) ReflectionTestUtils.newInstanceFromNonPublicConstructor(Subject.class, 8)).label);
		assertEquals("9", ((Subject) ReflectionTestUtils.newInstanceFromNonPublicConstructor(hidden, 9)).label);
		assertEquals("10",
				((Subject) ReflectionTestUtils.newInstanceFromNonPublicConstructorRethrowing(hidden, 10)).label);
		assertFailure(
				localized("reflection_test_utils.constructor_access", "Subject", ONE_INTEGER,
						localized("reflection_test_utils.construct.constructor")),
				() -> ReflectionTestUtils.newInstance(Subject.class, 5));
	}

	/** A null argument leaves the constructor unknown, so it is reported. */
	@Test
	void reportsANullConstructorArgument() {
		assertFailure(localized("reflection_test_utils.constructor_null_args", "Subject"),
				() -> ReflectionTestUtils.newInstance(Subject.class, new Object[] { null }));
	}

	/** A constructor that does not exist is named by its parameter types. */
	@Test
	void reportsAMissingConstructorByItsParameterTypes() {
		assertFailure(localized("reflection_test_utils.constructor_not_found_args", "Subject", "[ Double ]"),
				() -> ReflectionTestUtils.newInstance(Subject.class, 1.5));
		assertFailure(localized("reflection_test_utils.constructor_not_found_args", "OnlyNamed", "none"),
				() -> ReflectionTestUtils.newInstance(OnlyNamed.class));
	}

	/** Arguments of the wrong type for a given constructor are reported. */
	@Test
	void reportsArgumentsThatDoNotFitTheConstructor() {
		assertFailure(localized("reflection_test_utils.constructor_arguments", "Subject", ONE_STRING),
				() -> ReflectionTestUtils.newInstance(stringConstructor(), 5));
	}

	/** An abstract class cannot be created, which is reported. */
	@Test
	void reportsAnAbstractClass() {
		assertFailure(localized("reflection_test_utils.constructor_abstract_class", "Shape"),
				() -> ReflectionTestUtils.newInstance(Shape.class));
	}

	/**
	 * A constructor that throws is reported with its number of arguments, and the
	 * rethrowing variant passes the exception on unchanged.
	 */
	@Test
	void reportsOrRethrowsWhatAConstructorThrows() throws Throwable {
		Constructor<Subject> failing = Subject.class.getConstructor(Boolean.class);

		AssertionFailedError reported = assertThrows(AssertionFailedError.class,
				() -> ReflectionTestUtils.newInstance(Subject.class, true));
		assertEquals(localized("reflection_test_utils.constructor_internal_exception", "Subject", 1,
				ReflectionFixtures.FAILURE), reported.getMessage());
		assertTrue(reported.getMessage().contains("java.lang.IllegalStateException: " + BOOM));
		assertSame(ReflectionFixtures.FAILURE, reported.getCause());
		IllegalStateException rethrown = assertThrows(IllegalStateException.class,
				() -> ReflectionTestUtils.newInstanceRethrowing(failing, true));
		assertSame(ReflectionFixtures.FAILURE, rethrown);
		assertEquals("ok", ((Subject) ReflectionTestUtils.newInstanceRethrowing(failing, false)).label);
	}

	/** A refusal inside a constructor is passed on unchanged. */
	@Test
	void passesOnARefusalInsideAConstructor() {
		assertSame(ReflectionFixtures.REFUSAL,
				assertThrows(SecurityException.class, () -> ReflectionTestUtils.newInstance(RefusedSubject.class)));
	}

	/** A class whose start-up code fails is reported when it is created. */
	@Test
	void reportsAClassWhoseStartUpFails() throws ReflectiveOperationException {
		Constructor<?> constructor = freshFailingStart().getConstructor();

		assertFailure(localized("reflection_test_utils.constructor_class_init", "FailingStartUpFixture", 0),
				() -> ReflectionTestUtils.newInstance(constructor));
	}

	/** Public and private constructors are found by their parameter types. */
	@Test
	void findsConstructorsByTheirParameterTypes() {
		assertEquals(List.of(String.class),
				List.of(ReflectionTestUtils.getConstructor(Subject.class, String.class).getParameterTypes()));
		assertEquals(List.of(Integer.class),
				List.of(ReflectionTestUtils.getNonPublicConstructor(Subject.class, Integer.class).getParameterTypes()));
		assertFailure(
				localized("reflection_test_utils.constructor_not_found_params",
						localized("reflection_test_utils.with_parameters", ONE_INTEGER), "Subject"),
				() -> ReflectionTestUtils.getConstructor(Subject.class, Integer.class));
		assertFailure(
				localized("reflection_test_utils.constructor_not_found_params",
						localized("reflection_test_utils.with_parameters", "[ Double ]"), "Subject"),
				() -> ReflectionTestUtils.getNonPublicConstructor(Subject.class, Double.class));
	}

	// </editor-fold>

	// <editor-fold desc="Attributes">

	/** A public attribute is read and written. */
	@Test
	void readsAndWritesAPublicAttribute() {
		Subject subject = new Subject();

		ReflectionTestUtils.setValueOfAttribute(subject, "label", "changed");

		assertEquals("changed", subject.label);
		assertEquals("changed", ReflectionTestUtils.valueForAttribute(subject, "label"));
	}

	/** A private attribute is read and written only when access is forced. */
	@Test
	void reachesAPrivateAttributeOnlyWhenForced() {
		Subject subject = new Subject();
		String denied = localized("reflection_test_utils.attribute_access", "secret", "Subject",
				localized("reflection_test_utils.construct.field"));

		assertEquals("hidden", ReflectionTestUtils.valueForNonPublicAttribute(subject, "secret"));
		ReflectionTestUtils.setValueOfNonPublicAttribute(subject, "secret", "revealed");

		assertEquals("revealed", ReflectionTestUtils.valueForNonPublicAttribute(subject, "secret"));
		assertFailure(denied, () -> ReflectionTestUtils.valueForAttribute(subject, "secret"));
		assertFailure(denied, () -> ReflectionTestUtils.setValueOfAttribute(subject, "secret", "again"));
		assertEquals("revealed", ReflectionTestUtils.valueForNonPublicAttribute(subject, "secret"));
	}

	/** A final attribute is not written. */
	@Test
	void refusesToWriteAFinalAttribute() {
		Subject subject = new Subject();

		assertFailure(localized("reflection_test_utils.attribute_set_final", "fixed", "Subject"),
				() -> ReflectionTestUtils.setValueOfNonPublicAttribute(subject, "fixed", "changed"));
		assertEquals("fixed", ReflectionTestUtils.valueForAttribute(subject, "fixed"));
	}

	/** A missing attribute and a missing object are reported. */
	@Test
	void reportsAMissingAttributeOrObject() {
		assertFailure(localized("reflection_test_utils.attribute_not_found", "absent", "Subject"),
				() -> ReflectionTestUtils.valueForAttribute(new Subject(), "absent"));
		assertFailure(localized("reflection_test_utils.attribute_null", "label"),
				() -> ReflectionTestUtils.valueForAttribute(null, "label"));
	}

	// </editor-fold>

	// <editor-fold desc="Methods">

	/** Public and private methods are found through an object or a class. */
	@Test
	void findsMethodsThroughAnObjectOrAClass() {
		Subject subject = new Subject();

		assertEquals("greet", ReflectionTestUtils.getMethod(subject, "greet", String.class).getName());
		assertEquals("greet", ReflectionTestUtils.getMethod(Subject.class, "greet", String.class).getName());
		assertEquals("whisper", ReflectionTestUtils.getNonPublicMethod(subject, "whisper").getName());
		assertEquals("whisper", ReflectionTestUtils.getNonPublicMethod(Subject.class, "whisper").getName());
	}

	/** A missing method, a missing object and a missing name are reported. */
	@Test
	void reportsAMissingMethodObjectOrName() {
		assertFailure(
				localized("reflection_test_utils.method_not_found", "absent",
						localized("reflection_test_utils.no_parameters"), "Subject"),
				() -> ReflectionTestUtils.getMethod(Subject.class, "absent"));
		assertFailure(
				localized("reflection_test_utils.method_not_found", "absent",
						localized("reflection_test_utils.with_parameters", ONE_STRING), "Subject"),
				() -> ReflectionTestUtils.getNonPublicMethod(Subject.class, "absent", String.class));
		assertFailure(localized("reflection_test_utils.method_null_target", "greet"),
				() -> ReflectionTestUtils.getMethod((Object) null, "greet"));
		assertFailure(localized("reflection_test_utils.method_null_target", "whisper"),
				() -> ReflectionTestUtils.getNonPublicMethod((Object) null, "whisper"));
		assertFailure(
				localized("reflection_test_utils.method_name_null", null,
						localized("reflection_test_utils.no_parameters"), "Subject"),
				() -> ReflectionTestUtils.getMethod(Subject.class, null));
	}

	/** Methods are invoked by name, and a private one only when forced. */
	@Test
	void invokesMethodsByName() {
		Subject subject = new Subject();

		assertEquals("Hello Ada", ReflectionTestUtils.invokeMethod(subject, "greet", "Ada"));
		assertEquals("psst", ReflectionTestUtils.invokeNonPublicMethod(subject, "whisper"));
		assertFailure(
				localized("reflection_test_utils.method_access", "whisper", "Subject",
						localized("reflection_test_utils.construct.method")),
				() -> ReflectionTestUtils.invokeMethod(subject, "whisper"));
		assertFailure(localized("reflection_test_utils.method_null_args", "greet"),
				() -> ReflectionTestUtils.invokeMethod(subject, "greet", new Object[] { null }));
	}

	/**
	 * Methods are invoked through a method object, static ones without an object.
	 */
	@Test
	void invokesMethodObjects() throws Throwable {
		Subject subject = new Subject();
		Method whisper = Subject.class.getDeclaredMethod("whisper");

		assertEquals("Hello Bo", ReflectionTestUtils.invokeMethod(subject, greet(), "Bo"));
		assertEquals(8, ReflectionTestUtils.invokeMethod(null, Subject.class.getMethod("twice", Integer.class), 4));
		assertEquals("psst", ReflectionTestUtils.invokeNonPublicMethod(subject, whisper));
		assertEquals("psst", ReflectionTestUtils.invokeNonPublicMethodRethrowing(subject, whisper));
		assertEquals("Hello Cy", ReflectionTestUtils.invokeMethodRethrowing(subject, greet(), "Cy"));
	}

	/** Wrong arguments and a missing object for an instance method are reported. */
	@Test
	void reportsWrongArgumentsAndAMissingObject() {
		assertFailure(localized("reflection_test_utils.method_parameters", "greet", "Subject"),
				() -> ReflectionTestUtils.invokeMethod(new Subject(), greet(), 5));
		assertFailure(localized("reflection_test_utils.method_null_target_instance", "greet", "Subject"),
				() -> ReflectionTestUtils.invokeMethod(null, greet(), "Di"));
	}

	/**
	 * A method that throws is reported with the exception, and the rethrowing
	 * variant passes the exception on unchanged.
	 */
	@Test
	void reportsOrRethrowsWhatAMethodThrows() throws NoSuchMethodException {
		Subject subject = new Subject();
		Method fail = Subject.class.getMethod("fail");

		assertFailure(localized("reflection_test_utils.method_internal_exception", "fail", "Subject",
				new IllegalStateException(BOOM)), () -> ReflectionTestUtils.invokeMethod(subject, "fail"));
		IllegalStateException rethrown = assertThrows(IllegalStateException.class,
				() -> ReflectionTestUtils.invokeMethodRethrowing(subject, fail));
		assertSame(ReflectionFixtures.FAILURE, rethrown);
	}

	/**
	 * A public method of a class the caller cannot see is reported as a class whose
	 * modifiers deny access, not as a method.
	 */
	@Test
	void namesTheClassWhenAPublicMethodOfAHiddenClassIsDenied() throws NoSuchMethodException {
		List<String> hidden = Collections.unmodifiableList(new ArrayList<>());
		Method size = hidden.getClass().getMethod("size");

		assertFailure(
				localized("reflection_test_utils.method_access", "size", size.getDeclaringClass().getSimpleName(),
						localized("reflection_test_utils.construct.class")),
				() -> ReflectionTestUtils.invokeMethod(hidden, size));
	}

	/** A static method whose class fails to start up is reported. */
	@Test
	void reportsAMethodWhoseClassFailsToStartUp() throws ReflectiveOperationException {
		Method value = freshFailingStart().getMethod("value");

		assertFailure(localized("reflection_test_utils.method_class_init", "value", "FailingStartUpFixture"),
				() -> ReflectionTestUtils.invokeMethod(null, value));
	}

	// </editor-fold>

	// <editor-fold desc="Helpers">

	/**
	 * Runs an action and checks that it fails with exactly the given feedback.
	 *
	 * @param expected the feedback
	 * @param action   the call that should fail
	 */
	private static void assertFailure(String expected, Executable action) {
		AssertionFailedError failure = assertThrows(AssertionFailedError.class, action);
		assertEquals(expected, failure.getMessage());
	}

	/**
	 * The public constructor of {@link Subject} that takes a String.
	 *
	 * @return the constructor
	 */
	private static Constructor<Subject> stringConstructor() {
		try {
			return Subject.class.getConstructor(String.class);
		} catch (NoSuchMethodException missing) {
			throw new IllegalStateException(missing);
		}
	}

	/**
	 * The public method {@code greet} of {@link Subject}.
	 *
	 * @return the method
	 */
	private static Method greet() {
		try {
			return Subject.class.getMethod("greet", String.class);
		} catch (NoSuchMethodException missing) {
			throw new IllegalStateException(missing);
		}
	}

	/**
	 * A copy of {@link FailingStartUpFixture} that has not run its start-up code
	 * yet, so it fails again in every run of the test.
	 *
	 * @return the fresh copy
	 * @throws ClassNotFoundException if the copy cannot be made
	 */
	private static Class<?> freshFailingStart() throws ClassNotFoundException {
		return Class.forName(FailingStartUpFixture.class.getName(), false,
				new FreshCopyLoader(FailingStartUpFixture.class.getName()));
	}

	// </editor-fold>
}
