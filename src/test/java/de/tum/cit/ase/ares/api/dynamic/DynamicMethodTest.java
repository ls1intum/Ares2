package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ObjectInputStream;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Checks how a dynamic method, the helper a test uses to call a method it only
 * knows by name and parameter types, finds the method, calls it, describes it
 * and reports what went wrong.
 */
class DynamicMethodTest {

	/** The canonical name of {@link Calculator}, as an error message shows it. */
	private static final String CALCULATOR_NAME = Calculator.class.getCanonicalName();

	/** A class with a static method, an instance method and a throwing method. */
	static final class Calculator {

		/**
		 * Doubles a number.
		 *
		 * @param value the number
		 * @return twice the number
		 */
		static int twice(int value) {
			return 2 * value;
		}

		/**
		 * Greets someone. It is private and only called through the helper, which has
		 * to make it accessible first.
		 *
		 * @param name who to greet
		 * @return the greeting
		 */
		@SuppressWarnings("PMD.UnusedPrivateMethod")
		private String greet(String name) {
			return "hi " + name;
		}

		/** Always throws, so the test can see the exception come through unchanged. */
		void explode() {
			throw new IllegalStateException("boom");
		}
	}

	/**
	 * Looks up {@link Calculator#greet(String)} with the given return type.
	 *
	 * @param <R>        the return type
	 * @param returnType the return type the lookup asks for
	 * @return a fresh helper that has not looked anything up yet
	 */
	private static <R> DynamicMethod<R> greet(Class<R> returnType) {
		return DynamicClass.toDynamic(Calculator.class).method(returnType, "greet", String.class);
	}

	/**
	 * A method that was looked up exists, and it is the declared one.
	 *
	 * @throws NoSuchMethodException never, the method exists
	 */
	@Test
	void foundMethodExists() throws NoSuchMethodException {
		var method = greet(String.class);
		assertThat(method.toMethod()).isEqualTo(Calculator.class.getDeclaredMethod("greet", String.class));
		assertThat(method.exists()).isTrue();
	}

	/** A method that was not looked up yet exists if it is declared. */
	@Test
	void existsFindsADeclaredMethod() {
		assertThat(greet(String.class).exists()).isTrue();
	}

	/** A method returning a subtype of the asked type is found and called. */
	@Test
	void subtypeOfTheReturnTypeIsAccepted() {
		assertThat(greet(CharSequence.class).invokeOn(new Calculator(), "x")).isEqualTo("hi x");
	}

	/**
	 * A method with another return type does not exist and is reported on lookup.
	 */
	@Test
	void otherReturnTypeIsRefused() {
		assertThat(greet(Integer.class).exists()).isFalse();
		var method = greet(Integer.class);
		assertThatThrownBy(method::toMethod).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.method.return", method, "java.lang.Integer"));
	}

	/**
	 * A method with another return type is refused every time it is asked for, not
	 * only the first time.
	 */
	@Test
	void otherReturnTypeIsRefusedEveryTime() {
		var method = greet(Integer.class);
		assertThat(method.exists()).isFalse();
		assertThat(method.exists()).isFalse();
		assertThatThrownBy(method::toMethod).isInstanceOf(AssertionFailedError.class);
		assertThatThrownBy(method::toMethod).isInstanceOf(AssertionFailedError.class);
		assertThat(method.exists()).isFalse();
	}

	/** A method that is not declared does not exist and is reported on lookup. */
	@Test
	void missingMethodIsRefused() {
		var dynamic = DynamicClass.toDynamic(Calculator.class);
		assertThat(dynamic.method(int.class, "absent").exists()).isFalse();
		var method = dynamic.method(int.class, "absent");
		assertThatThrownBy(method::toMethod).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.method.not_found", "int", method));
	}

	/** A static method is called without an object. */
	@Test
	void invokeStaticCallsAStaticMethod() {
		assertThat(DynamicClass.toDynamic(Calculator.class).method(int.class, "twice", int.class).invokeStatic(4))
				.isEqualTo(8);
	}

	/** An instance method cannot be called as a static one. */
	@Test
	void invokeStaticRefusesAnInstanceMethod() {
		var method = greet(String.class);
		assertThatThrownBy(() -> method.invokeStatic("x")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.method.static", method));
	}

	/** An instance method called without an object is reported. */
	@Test
	void instanceMethodWithoutObjectIsReported() {
		var method = greet(String.class);
		assertThatThrownBy(() -> method.invokeOn(null, "x")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.method.null", method));
	}

	/**
	 * An argument of the wrong type is reported with the types and the object's
	 * class.
	 */
	@Test
	void wrongArgumentIsReported() {
		var method = greet(String.class);
		assertThatThrownBy(() -> method.invokeOn(new Calculator(), 5)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.method.arguments", method, "(java.lang.Integer)", CALCULATOR_NAME));
	}

	/** An exception thrown by the method comes through unchanged. */
	@Test
	void exceptionOfTheMethodComesThrough() {
		var method = DynamicClass.toDynamic(Calculator.class).method(void.class, "explode");
		assertThatThrownBy(() -> method.invokeOn(new Calculator())).isExactlyInstanceOf(IllegalStateException.class)
				.hasMessage("boom");
	}

	/**
	 * A method the module system keeps closed is reported as not accessible. The
	 * method belongs to the documented serialised form of {@link SimpleDateFormat},
	 * and its package is not opened to the tests; if the build ever opens it, pick
	 * another one. Access is checked before the argument is used.
	 */
	@Test
	void closedMethodIsReportedAsNotAccessible() {
		var method = DynamicClass.toDynamic(SimpleDateFormat.class).method(void.class, "readObject",
				ObjectInputStream.class);
		assertThatThrownBy(() -> method.invokeOn(new SimpleDateFormat(), (Object) null))
				.isInstanceOf(AssertionFailedError.class).hasMessage(localized("dynamics.method.access", method))
				.hasCauseInstanceOf(IllegalAccessException.class);
	}

	/**
	 * The signature is the name and the parameter types, the text adds the class.
	 */
	@Test
	void signatureAndTextDescribeTheMethod() {
		var dynamic = DynamicClass.toDynamic(Calculator.class);
		var method = dynamic.method(String.class, "greet", String.class);
		assertThat(method.signature()).isEqualTo("greet(java.lang.String)");
		assertThat(method).hasToString(dynamic + ".greet(java.lang.String)");
	}

	/**
	 * Every way to describe several methods gives their signatures in order.
	 *
	 * @throws NoSuchMethodException never, the methods exist
	 */
	@Test
	void signatureOfAllDescribesEveryMethodInOrder() throws NoSuchMethodException {
		Method greet = Calculator.class.getDeclaredMethod("greet", String.class);
		Method twice = Calculator.class.getDeclaredMethod("twice", int.class);
		var dynamic = DynamicClass.toDynamic(Calculator.class);
		DynamicMethod<?> greetHelper = dynamic.method(String.class, "greet", String.class);
		DynamicMethod<?> twiceHelper = dynamic.method(int.class, "twice", int.class);
		List<DynamicMethod<?>> helpers = List.of(greetHelper, twiceHelper);
		String[] expected = { "greet(java.lang.String)", "twice(int)" };
		assertThat(DynamicMethod.signatureOf(greet)).isEqualTo(expected[0]);
		assertThat(DynamicMethod.signatureOfAll(greet, twice)).containsExactly(expected);
		assertThat(DynamicMethod.signatureOfAll(List.of(greet, twice))).containsExactly(expected);
		assertThat(DynamicMethod.signatureOfAll(greetHelper, twiceHelper)).containsExactly(expected);
		assertThat(DynamicMethod.signatureOfAll(helpers)).containsExactly(expected);
	}

	/** Arguments are described by their classes, a null argument as null. */
	@Test
	void descArgsNamesTheClassesOfTheArguments() {
		assertThat(DynamicMethod.descArgs("a", null)).isEqualTo("(java.lang.String, null)");
		assertThat(DynamicMethod.descParams(DynamicClass.toDynamic(int.class))).isEqualTo("(int)");
	}

	/** A method passes a modifier check it meets and fails one it does not. */
	@Test
	void checkComparesTheModifiersOfTheMethod() {
		var method = DynamicClass.toDynamic(Calculator.class).method(int.class, "twice", int.class);
		assertThatCode(() -> method.check(Check.STATIC)).doesNotThrowAnyException();
		assertThatThrownBy(() -> method.check(Check.NOT_STATIC)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.check.static", localized("dynamics.method.name", method)));
	}
}
