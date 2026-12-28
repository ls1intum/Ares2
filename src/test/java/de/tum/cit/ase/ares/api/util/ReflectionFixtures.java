package de.tum.cit.ase.ares.api.util;

/**
 * Classes with members of every kind, for the tests of the reflection helpers
 * in {@link ReflectionTestUtils}. They are public and nested in a public class,
 * so their public members are reachable from any package.
 */
public final class ReflectionFixtures {

	/** The message of the failure the fixtures throw. */
	static final String BOOM = "boom";

	/** The one failure the fixtures throw, so a test can tell it from a copy. */
	static final IllegalStateException FAILURE = new IllegalStateException(BOOM);

	/** The refusal {@link RefusedSubject} runs into. */
	static final SecurityException REFUSAL = new SecurityException("refused");

	/** Not meant to be created; it only holds the fixtures. */
	private ReflectionFixtures() {
	}

	/** A class whose constructor does something that is refused. */
	public static final class RefusedSubject {

		/** Always ends with the refusal. */
		public RefusedSubject() {
			throw REFUSAL;
		}
	}

	/** A class with members of every kind the helpers reach. */
	public static final class Subject {

		/** A public attribute, set by the constructors. */
		public String label = "default";

		/** A final attribute, which may not be written. */
		public final String fixed = "fixed";

		/** A private attribute, reached only through reflection. */
		@SuppressWarnings("PMD.UnusedPrivateField")
		private String secret = "hidden";

		/** Creates a subject with the default label. */
		public Subject() {
		}

		/**
		 * Creates a subject with the given label.
		 *
		 * @param label the label
		 */
		public Subject(String label) {
			this.label = label;
		}

		/**
		 * Creates a subject, or fails when asked to.
		 *
		 * @param explode whether to fail
		 */
		public Subject(Boolean explode) {
			if (explode) {
				throw FAILURE;
			}
			this.label = "ok";
		}

		/**
		 * A private constructor that labels the subject with a number.
		 *
		 * @param number the number
		 */
		private Subject(Integer number) {
			this.label = String.valueOf(number);
		}

		/**
		 * Greets someone.
		 *
		 * @param name the name
		 * @return the greeting
		 */
		public String greet(String name) {
			return "Hello " + name;
		}

		/**
		 * A private method.
		 *
		 * @return a fixed word
		 */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		private String whisper() {
			return "psst";
		}

		/** Always fails. */
		public void fail() {
			throw FAILURE;
		}

		/**
		 * Doubles a number.
		 *
		 * @param value the number
		 * @return twice the number
		 */
		public static Integer twice(Integer value) {
			return value * 2;
		}
	}

	/** A class that only has a constructor with a parameter. */
	public static final class OnlyNamed {

		/**
		 * Creates the object.
		 *
		 * @param name ignored
		 */
		public OnlyNamed(String name) {
		}
	}

	/** An abstract class, which cannot be created. */
	public abstract static class Shape {

		/** The constructor a subclass would call. */
		public Shape() {
		}
	}
}
