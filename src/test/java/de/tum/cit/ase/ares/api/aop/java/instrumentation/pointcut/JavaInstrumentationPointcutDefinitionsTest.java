package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks how pointcut entries are read and turned into matchers, using made-up
 * classes and made-up pointcut maps only: the reading of an entry such as
 * {@code <init>(java.lang.String, int)}, the constructor matcher built from it,
 * and the edge cases of the class matcher.
 */
class JavaInstrumentationPointcutDefinitionsTest {

	/** Binary name of the private class that holds one parsed entry. */
	private static final String SPEC_CLASS = JavaInstrumentationPointcutDefinitions.class.getName()
			+ "$MethodPointcutSpec";

	/** A made-up class with three constructors. */
	static class Fixture {

		/** Creates the fixture without arguments. */
		Fixture() {
		}

		/**
		 * Creates the fixture from a text.
		 *
		 * @param text ignored
		 */
		Fixture(String text) {
			this();
		}

		/**
		 * Creates the fixture from a text and a number.
		 *
		 * @param text   ignored
		 * @param number ignored
		 */
		Fixture(String text, int number) {
			this(text);
		}
	}

	/** A made-up subclass, to check that a pointcut on the parent reaches it. */
	static final class FixtureChild extends Fixture {

		/**
		 * Creates the subclass from a number.
		 *
		 * @param number ignored
		 */
		FixtureChild(int number) {
			super("child", number);
		}
	}

	/**
	 * Reads one pointcut entry through the private parser.
	 *
	 * @param raw the entry as written in a pointcut map, or null
	 * @return the parsed name followed by the parsed parameter type names
	 * @throws ReflectiveOperationException if the parser cannot be reached
	 */
	private static List<Object> parse(String raw) throws ReflectiveOperationException {
		Class<?> specClass = Class.forName(SPEC_CLASS);
		Method parse = specClass.getDeclaredMethod("parse", String.class);
		parse.setAccessible(true);
		Method name = specClass.getDeclaredMethod("getName");
		name.setAccessible(true);
		Method parameters = specClass.getDeclaredMethod("getParameterTypeNames");
		parameters.setAccessible(true);
		Object spec = parse.invoke(null, raw);
		return List.of(name.invoke(spec), parameters.invoke(spec));
	}

	/**
	 * Lists pointcut entries with the name and parameter types they must be read
	 * as.
	 *
	 * @return one row per entry
	 */
	static Stream<Arguments> entries() {
		return Stream.of(Arguments.of(null, "", List.of()), Arguments.of("   ", "", List.of()),
				Arguments.of(" read ", "read", List.of()), Arguments.of("read(int", "read(int", List.of()),
				Arguments.of("(int)", "", List.of("int")), Arguments.of("<init>()", "<init>", List.of()),
				Arguments.of("<init>(  )", "<init>", List.of()),
				Arguments.of(" write ( java.lang.String , int ) ", "write", List.of("java.lang.String", "int")),
				Arguments.of("put(java.util.Map<java.lang.String, java.lang.Integer>, int)", "put",
						List.of("java.util.Map<java.lang.String, java.lang.Integer>", "int")),
				Arguments.of("nest(java.util.Map<java.lang.String, java.util.List<java.lang.Integer>>)", "nest",
						List.of("java.util.Map<java.lang.String, java.util.List<java.lang.Integer>>")),
				Arguments.of("gap(a,,b)", "gap", List.of("a", "b")), Arguments.of("tail(a,)", "tail", List.of("a")));
	}

	/**
	 * An entry is split into its name and its parameter types: spaces around both
	 * are dropped, commas inside angle brackets do not split, empty slots are left
	 * out, and an entry without a closing bracket is taken as a plain name.
	 *
	 * @param raw                the entry
	 * @param expectedName       the name it must be read as
	 * @param expectedParameters the parameter types it must be read as
	 * @throws ReflectiveOperationException if the parser cannot be reached
	 */
	@ParameterizedTest
	@MethodSource("entries")
	void entryIsReadAsNameAndParameterTypes(String raw, String expectedName, List<String> expectedParameters)
			throws ReflectiveOperationException {
		assertThat(parse(raw)).containsExactly(expectedName, expectedParameters);
	}

	/**
	 * Builds the constructor matcher for the fixture from one list of entries.
	 *
	 * @param type    the class being looked at
	 * @param entries the entries listed for the fixture class
	 * @return the matcher
	 */
	private static ElementMatcher<MethodDescription> constructorsOf(Class<?> type, List<String> entries) {
		Map<String, List<String>> pointcuts = new HashMap<>();
		pointcuts.put(Fixture.class.getName(), entries);
		return JavaInstrumentationPointcutDefinitions.getConstructorsMatcher(TypeDescription.ForLoadedType.of(type),
				pointcuts);
	}

	/**
	 * Tells whether a matcher selects a constructor of the given class.
	 *
	 * @param matcher    the matcher
	 * @param type       the class declaring the constructor
	 * @param parameters the parameter types of the constructor
	 * @return whether the constructor is selected
	 * @throws NoSuchMethodException if the class has no such constructor
	 */
	private static boolean selects(ElementMatcher<MethodDescription> matcher, Class<?> type, Class<?>... parameters)
			throws NoSuchMethodException {
		return matcher.matches(new MethodDescription.ForLoadedConstructor(type.getDeclaredConstructor(parameters)));
	}

	/**
	 * A bare {@code <init>} selects every constructor of the listed class.
	 *
	 * @throws NoSuchMethodException if a fixture constructor is missing
	 */
	@Test
	void bareConstructorEntrySelectsEveryConstructor() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> matcher = constructorsOf(Fixture.class, List.of("<init>"));
		assertThat(selects(matcher, Fixture.class)).isTrue();
		assertThat(selects(matcher, Fixture.class, String.class)).isTrue();
		assertThat(selects(matcher, Fixture.class, String.class, int.class)).isTrue();
	}

	/**
	 * A constructor entry with parameter types selects only the constructor with
	 * exactly those types, in that order.
	 *
	 * @throws NoSuchMethodException if a fixture constructor is missing
	 */
	@Test
	void typedConstructorEntrySelectsOnlyThatConstructor() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> oneText = constructorsOf(Fixture.class, List.of("<init>(java.lang.String)"));
		assertThat(selects(oneText, Fixture.class, String.class)).isTrue();
		assertThat(selects(oneText, Fixture.class)).isFalse();
		assertThat(selects(oneText, Fixture.class, String.class, int.class)).isFalse();
		ElementMatcher<MethodDescription> textAndNumber = constructorsOf(Fixture.class,
				List.of("<init>(java.lang.String, int)"));
		assertThat(selects(textAndNumber, Fixture.class, String.class, int.class)).isTrue();
		assertThat(selects(textAndNumber, Fixture.class, String.class)).isFalse();
		ElementMatcher<MethodDescription> wrongType = constructorsOf(Fixture.class, List.of("<init>(int)"));
		assertThat(selects(wrongType, Fixture.class, String.class)).isFalse();
	}

	/**
	 * An entry on the parent class also selects the constructors a subclass
	 * declares.
	 *
	 * @throws NoSuchMethodException if a fixture constructor is missing
	 */
	@Test
	void parentEntrySelectsTheSubclassConstructors() throws NoSuchMethodException {
		assertThat(selects(constructorsOf(FixtureChild.class, List.of("<init>")), FixtureChild.class, int.class))
				.isTrue();
	}

	/**
	 * Entries that name no constructor, a missing entry list and a class that is
	 * not listed all select no constructor.
	 *
	 * @throws NoSuchMethodException if a fixture constructor is missing
	 */
	@Test
	void entriesWithoutAConstructorSelectNothing() throws NoSuchMethodException {
		assertThat(selects(constructorsOf(Fixture.class, List.of("read", "")), Fixture.class)).isFalse();
		assertThat(selects(constructorsOf(Fixture.class, null), Fixture.class)).isFalse();
		assertThat(selects(constructorsOf(String.class, List.of("<init>")), String.class)).isFalse();
	}

	/** A class matcher built from no classes matches nothing. */
	@Test
	void classMatcherFromNoClassesMatchesNothing() {
		assertThat(JavaInstrumentationPointcutDefinitions.getClassesMatcher(Map.of())
				.matches(TypeDescription.ForLoadedType.of(Fixture.class))).isFalse();
	}

	/** A class matcher does not match a missing class. */
	@Test
	void classMatcherDoesNotMatchAMissingClass() {
		assertThat(JavaInstrumentationPointcutDefinitions
				.getClassesMatcher(Map.of(Fixture.class.getName(), List.of("read"))).matches(null)).isFalse();
	}

	/**
	 * When the supertypes of a class cannot be walked, the class matcher still
	 * matches the listed class by its own name.
	 */
	@Test
	void classMatcherFallsBackToTheNameWhenTheWalkFails() {
		TypeDescription unwalkable = mock(TypeDescription.class);
		when(unwalkable.getActualName()).thenReturn(Fixture.class.getName());
		when(unwalkable.iterator()).thenThrow(new IllegalStateException("hierarchy cannot be walked"));
		assertThat(JavaInstrumentationPointcutDefinitions
				.getClassesMatcher(Map.of(Fixture.class.getName(), List.of("read"))).matches(unwalkable)).isTrue();
	}

	/**
	 * The class only offers static definitions, so its hidden constructor refuses.
	 *
	 * @throws NoSuchMethodException if the constructor is missing
	 */
	@Test
	void hiddenConstructorRefuses() throws NoSuchMethodException {
		Constructor<JavaInstrumentationPointcutDefinitions> hidden = JavaInstrumentationPointcutDefinitions.class
				.getDeclaredConstructor();
		hidden.setAccessible(true);
		assertThatThrownBy(hidden::newInstance).isInstanceOf(InvocationTargetException.class).cause()
				.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
						"security.general.utility.initialization", "JavaInstrumentationPointcutDefinitions"));
	}
}
