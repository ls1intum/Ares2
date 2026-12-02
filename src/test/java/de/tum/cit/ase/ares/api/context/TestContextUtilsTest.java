package de.tum.cit.ase.ares.api.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.annotation.Inherited;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/**
 * Checks how annotations are looked up for a test: on the test method first,
 * then on its class and the classes around it, innermost first.
 */
class TestContextUtilsTest {

	/** A marker with a name, looked up once. */
	@Retention(RetentionPolicy.RUNTIME)
	@interface Marker {

		/**
		 * Names the place the marker sits on.
		 *
		 * @return the name
		 */
		String value();
	}

	/** A marker that passes to subclasses. */
	@Inherited
	@Retention(RetentionPolicy.RUNTIME)
	@interface InheritedMarker {
	}

	/** A note that may be written several times on one place. */
	@Retention(RetentionPolicy.RUNTIME)
	@Repeatable(Notes.class)
	@interface Note {

		/**
		 * Names the note.
		 *
		 * @return the name
		 */
		String value();
	}

	/** The container of repeated notes. */
	@Retention(RetentionPolicy.RUNTIME)
	@interface Notes {

		/**
		 * Lists the notes.
		 *
		 * @return the notes
		 */
		Note[] value();
	}

	/** The outer class of the fixtures, marked and noted itself. */
	@Marker("outer")
	@Note("outer")
	static class Outer {

		/** A class inside the outer one, with its own marker and note. */
		@Marker("inner")
		@Note("inner")
		static class Inner {

			/** A method with its own marker and two notes. */
			@Marker("method")
			@Note("first")
			@Note("second")
			void marked() {
			}

			/** A method without any marker. */
			void unmarked() {
			}
		}

		/** A class inside the outer one without a marker. */
		static class Unmarked {

			/** A method without any marker. */
			void unmarked() {
			}
		}
	}

	/** A class whose marker passes to its subclasses. */
	@InheritedMarker
	static class Parent {
	}

	/** A subclass that has the marker only through its parent. */
	static class Child extends Parent {
	}

	/** A context whose answers are fixed when it is made. */
	static final class FixedContext extends TestContext {

		/** The test method, if any. */
		private final Optional<Method> method;

		/** The test class, if any. */
		private final Optional<Class<?>> testClass;

		/**
		 * Makes a context.
		 *
		 * @param method    the test method, or null
		 * @param testClass the test class, or null
		 */
		FixedContext(Method method, Class<?> testClass) {
			this.method = Optional.ofNullable(method);
			this.testClass = Optional.ofNullable(testClass);
		}

		/** {@inheritDoc} */
		@Override
		public Optional<Method> testMethod() {
			return method;
		}

		/** {@inheritDoc} */
		@Override
		public Optional<Class<?>> testClass() {
			return testClass;
		}

		/** {@inheritDoc} */
		@Override
		public Optional<Object> testInstance() {
			return Optional.empty();
		}

		/** {@inheritDoc} */
		@Override
		public Optional<String> displayName() {
			return Optional.of("shown");
		}

		/** {@inheritDoc} */
		@Override
		public Optional<AnnotatedElement> annotatedElement() {
			return Optional.empty();
		}

		/** {@inheritDoc} */
		@Override
		public Optional<TestType> findTestType() {
			return Optional.of(TestType.HIDDEN);
		}
	}

	/**
	 * Builds a context for a method of a fixture class.
	 *
	 * @param fixture    the class that declares the method
	 * @param methodName the name of the method
	 * @return the context
	 * @throws NoSuchMethodException if there is no such method
	 */
	private static TestContext methodContext(Class<?> fixture, String methodName) throws NoSuchMethodException {
		return new FixedContext(fixture.getDeclaredMethod(methodName), fixture);
	}

	/**
	 * Finds the name of the first marker in a context.
	 *
	 * @param context the context
	 * @return the name, if a marker was found
	 */
	private static Optional<String> markerIn(TestContext context) {
		return TestContextUtils.findAnnotationIn(context, Marker.class).map(Marker::value);
	}

	/**
	 * The marker closest to the test wins: the method's, else its class's, else
	 * that of a class around it.
	 */
	@Test
	void theClosestMarkerWins() throws NoSuchMethodException {
		assertEquals(Optional.of("method"), markerIn(methodContext(Outer.Inner.class, "marked")));
		assertEquals(Optional.of("inner"), markerIn(methodContext(Outer.Inner.class, "unmarked")));
		assertEquals(Optional.of("outer"), markerIn(methodContext(Outer.Unmarked.class, "unmarked")));
	}

	/**
	 * Nothing is found without a marker, or without a test method and class.
	 */
	@Test
	void nothingIsFoundWhereNothingIsMarked() {
		assertTrue(markerIn(new FixedContext(null, TestContextUtilsTest.class)).isEmpty());
		assertTrue(markerIn(new FixedContext(null, null)).isEmpty());
	}

	/** A class finds a marker that its parent passes on. */
	@Test
	void anInheritedMarkerIsFound() {
		assertTrue(TestContextUtils.findAnnotationIn(new FixedContext(null, Child.class), InheritedMarker.class)
				.isPresent());
	}

	/** Every note is found, in the order of method first, then outwards. */
	@Test
	void everyNoteIsFoundInnermostFirst() throws NoSuchMethodException {
		List<String> notes = TestContextUtils
				.findRepeatableAnnotationsIn(methodContext(Outer.Inner.class, "marked"), Note.class).map(Note::value)
				.collect(Collectors.toList());

		assertEquals(List.of("first", "second", "inner", "outer"), notes);
	}

	/**
	 * The places searched are the method, then the test class and every class
	 * around it, innermost first.
	 */
	@Test
	void thePlacesSearchedGoOutwardsFromTheMethod() throws NoSuchMethodException {
		Method marked = Outer.Inner.class.getDeclaredMethod("marked");
		TestContext context = new FixedContext(marked, Outer.Inner.class);

		assertEquals(List.of(Outer.Inner.class, Outer.class, TestContextUtilsTest.class),
				TestContextUtils.getClassNestingInnermostFirst(context).collect(Collectors.toList()));
		assertEquals(List.of(marked, Outer.Inner.class, Outer.class, TestContextUtilsTest.class),
				TestContextUtils.getAnnotatedElementsInnermostFirst(context).collect(Collectors.toList()));
	}

	/** Without a test class there is no class to search. */
	@Test
	void withoutATestClassThereIsNoNesting() {
		assertEquals(0L, TestContextUtils.getClassNestingInnermostFirst(new FixedContext(null, null)).count());
	}

	/**
	 * The text form of a context names its test method, display name and test type.
	 */
	@Test
	void theTextFormNamesMethodDisplayNameAndType() throws NoSuchMethodException {
		Method marked = Outer.Inner.class.getDeclaredMethod("marked");
		TestContext context = new FixedContext(marked, Outer.Inner.class);

		assertEquals("TestContext [testMethod()=" + Optional.of(marked) + ", displayName()=Optional[shown]"
				+ ", findTestType()=Optional[HIDDEN]]", context.toString());
	}

	/**
	 * A context of Ares keeps the test context it was made for and refuses to be
	 * made without one.
	 */
	@Test
	void anAresContextKeepsItsTestContext() {
		TestContext testContext = new FixedContext(null, null);

		assertSame(testContext, new AresContext(testContext) {
		}.testContext());
		assertThrows(NullPointerException.class, () -> new AresContext(null) {
		});
	}
}
