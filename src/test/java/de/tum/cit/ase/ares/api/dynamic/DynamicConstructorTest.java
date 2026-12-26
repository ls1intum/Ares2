package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.logging.Level;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Checks how a dynamic constructor, the helper a test uses to call a
 * constructor it only knows by its parameter types, finds the constructor,
 * creates objects and reports what went wrong.
 */
class DynamicConstructorTest {

	/** A class with two package-private constructors. */
	static final class Built {

		/** The label the constructor stored. */
		final String label;

		/** Creates an object with the default label. */
		Built() {
			this("default");
		}

		/**
		 * Creates an object with the given label. It is private, so the helper has to
		 * make it accessible before calling it.
		 *
		 * @param label the label
		 */
		private Built(String label) {
			this.label = label;
		}
	}

	/** An abstract class, which cannot be created. */
	abstract static class AbstractBuilt {

		/**
		 * Gives the class an abstract method, as an abstract class should have.
		 *
		 * @return a size
		 */
		abstract int size();
	}

	/** A class whose constructor always throws. */
	static final class Exploding {

		/** Throws, so the test can see the exception come through unchanged. */
		Exploding() {
			throw new IllegalStateException("boom");
		}
	}

	/**
	 * A constructor that was looked up exists, and it is the declared one.
	 *
	 * @throws NoSuchMethodException never, the constructor exists
	 */
	@Test
	void foundConstructorExists() throws NoSuchMethodException {
		var constructor = DynamicClass.toDynamic(Built.class).constructor(String.class);
		assertThat(constructor.toConstructor()).isEqualTo(Built.class.getDeclaredConstructor(String.class));
		assertThat(constructor.exists()).isTrue();
	}

	/** A constructor that was not looked up yet exists if it is declared. */
	@Test
	void existsFindsADeclaredConstructor() {
		assertThat(DynamicClass.toDynamic(Built.class).constructor(String.class).exists()).isTrue();
	}

	/**
	 * A constructor that is not declared does not exist and cannot be looked up.
	 */
	@Test
	void missingConstructorDoesNotExist() {
		var dynamic = DynamicClass.toDynamic(Built.class);
		assertThat(dynamic.constructor(int.class).exists()).isFalse();
		assertThatThrownBy(() -> dynamic.constructor(int.class).toConstructor())
				.isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.constructor.not_found", dynamic, "(int)"));
	}

	/** A new object is created with the given arguments. */
	@Test
	void newInstanceCallsTheConstructor() {
		assertThat(DynamicClass.toDynamic(Built.class).constructor(String.class).newInstance("given").label)
				.isEqualTo("given");
	}

	/** An argument of the wrong type is reported with the types that were given. */
	@Test
	void wrongArgumentIsReported() {
		var constructor = DynamicClass.toDynamic(Built.class).constructor(String.class);
		assertThatThrownBy(() -> constructor.newInstance(1)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.constructor.arguments", constructor, "(java.lang.Integer)"));
	}

	/** An abstract class is reported as one that cannot be created. */
	@Test
	void abstractClassIsReported() {
		var dynamic = DynamicClass.toDynamic(AbstractBuilt.class);
		assertThatThrownBy(() -> dynamic.constructor().newInstance()).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.constructor.abstract", dynamic));
	}

	/** An exception thrown by the constructor comes through unchanged. */
	@Test
	void exceptionOfTheConstructorComesThrough() {
		var constructor = DynamicClass.toDynamic(Exploding.class).constructor();
		assertThatThrownBy(constructor::newInstance).isExactlyInstanceOf(IllegalStateException.class)
				.hasMessage("boom");
	}

	/**
	 * A constructor the module system keeps closed is reported as not accessible.
	 * The protected constructor of {@link Level} is part of the exported API, and
	 * its package is not opened to the tests; if the build ever opens it, pick
	 * another one.
	 */
	@Test
	void closedConstructorIsReportedAsNotAccessible() {
		var constructor = DynamicClass.toDynamic(Level.class).constructor(String.class, int.class);
		assertThatThrownBy(() -> constructor.newInstance("CUSTOM", 1)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.constructor.access", constructor))
				.hasCauseInstanceOf(IllegalAccessException.class);
	}

	/** The text of a constructor is its class and its parameter types. */
	@Test
	void toStringNamesClassAndParameters() {
		var dynamic = DynamicClass.toDynamic(Built.class);
		assertThat(dynamic.constructor(String.class)).hasToString(dynamic + "(java.lang.String)");
	}

	/** A constructor passes a modifier check it meets and fails one it does not. */
	@Test
	void checkComparesTheModifiersOfTheConstructor() {
		var constructor = DynamicClass.toDynamic(Built.class).constructor();
		assertThatCode(() -> constructor.check(Check.PACKAGE_PRIVATE)).doesNotThrowAnyException();
		assertThatThrownBy(() -> constructor.check(Check.PUBLIC)).isInstanceOf(AssertionFailedError.class).hasMessage(
				localized("dynamics.check.not_public", localized("dynamics.constructor.name", constructor)));
	}
}
