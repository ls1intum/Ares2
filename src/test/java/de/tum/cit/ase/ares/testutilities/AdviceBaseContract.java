package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.modifier.Ownership;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.FixedValue;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJAbstractAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.AdviceBaseProbe;

/**
 * Runs the same checks against the shared base of each runtime backend: the
 * quota counter, the filter for checked arguments, the search for the calling
 * student method and the texts of a refusal. The base is asked directly, never
 * through a subclass of it.
 */
public abstract class AdviceBaseContract {

	/** Parameter types of a method that takes no arguments. */
	private static final Class<?>[] NO_TYPES = new Class<?>[0];

	/** Parameter types of a method that takes one text. */
	private static final Class<?>[] TEXT = new Class<?>[] { String.class };

	/** Parameter types of the call-stack check. */
	private static final Class<?>[] CRITERIA = new Class<?>[] { String.class, String[].class, String.class,
			String.class };

	/** The setting holding a quota per allowed thread class. */
	private static final String QUOTA = "threadNumberAllowedToBeCreated";

	/** A package that holds no class on any call stack. */
	private static final String NOBODY = "example.nobody";

	/** The method the probe's outer frame runs, as the base names it. */
	private static final String OUTER = AdviceBaseProbe.class.getName() + ".outer";

	/** The probe's inner frame, used as a package naming only that class. */
	private static final String NESTED = AdviceBaseProbe.Nested.class.getName();

	/** The arguments the filter is tried on. */
	private static final Object[] VARIABLES = new Object[] { "a", "b", "c" };

	/** A class loader that asks a question while it looks for a class. */
	private static final class AskingLoader extends ClassLoader {

		/** The question to ask. */
		private final BooleanSupplier question;

		/** The answer, once a class was looked for. */
		private Boolean answer;

		/**
		 * Creates the loader with no parent of its own, so a lookup of a class the JDK
		 * does not have reaches it.
		 *
		 * @param question the question to ask
		 */
		private AskingLoader(BooleanSupplier question) {
			super(null);
			this.question = question;
		}

		/**
		 * Asks the question and then finds nothing.
		 *
		 * @param name the class looked for
		 * @return never
		 * @throws ClassNotFoundException always
		 */
		@Override
		protected Class<?> findClass(String name) throws ClassNotFoundException {
			answer = question.getAsBoolean();
			throw new ClassNotFoundException(name);
		}
	}

	/**
	 * Selects the backend whose base the concrete test class checks.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode baseMode();

	/**
	 * Calls a helper of the base under test.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private <T> T call(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(base(), name, types, arguments);
	}

	/**
	 * Names the base class of the backend under test.
	 *
	 * @return the base class
	 */
	private Class<?> base() {
		return baseMode() == AOPMode.ASPECTJ ? JavaAspectJAbstractAdviceDefinitions.class
				: JavaInstrumentationAdviceAbstractToolbox.class;
	}

	/**
	 * Builds the filter rule of this backend's own kind, from the class loader of
	 * its base.
	 *
	 * @param factory the factory method, or the name of a constant
	 * @param index   the index for a factory method, or null for a constant
	 * @return the rule
	 */
	private Object ignoreValues(String factory, Integer index) {
		try {
			Class<?> rule = Class.forName(base().getPackageName() + ".IgnoreValues", true, base().getClassLoader());
			return index == null ? rule.getField(factory).get(null)
					: AdviceSettings.call(rule, factory, new Class<?>[] { int.class }, index);
		} catch (ReflectiveOperationException missing) {
			throw new IllegalStateException(missing);
		}
	}

	/**
	 * Filters the sample arguments with a rule.
	 *
	 * @param rule the rule
	 * @return what the filter keeps
	 */
	private Object[] filter(Object rule) {
		return call("filterVariables", new Class<?>[] { Object[].class, rule.getClass() }, VARIABLES, rule);
	}

	/** Starts every test from empty settings and no remembered stack. */
	@BeforeEach
	void clearState() {
		AOPMode.ASPECTJ.reset();
		forgetStack();
	}

	/** Clears the settings and the remembered stack again, also after a failure. */
	@AfterEach
	void restoreState() {
		AOPMode.ASPECTJ.reset();
		forgetStack();
	}

	/**
	 * Drops what the call-stack check remembers for this thread, by running it once
	 * for a package that matches nothing.
	 */
	private void forgetStack() {
		call("checkIfCallstackCriteriaIsViolated", CRITERIA, NOBODY, new String[0], "java.lang.Thread", "start");
	}

	/**
	 * A class's declared fields are listed sorted by name, its static field among
	 * them.
	 */
	@Test
	void declaredFieldsAreListedInNameOrder() {
		Field[] fields = call("declaredFieldsInNameOrder", new Class<?>[] { Class.class }, NameOrderFixture.class);
		assertThat(fields).extracting(Field::getName).containsExactly("MIKE", "alpha", "zulu")
				.containsExactlyInAnyOrderElementsOf(
						Arrays.stream(NameOrderFixture.class.getDeclaredFields()).map(Field::getName).toList());
	}

	/** A positive quota is lowered by one into a new array. */
	@Test
	void aPositiveQuotaIsLoweredIntoANewArray() {
		AdviceSettings.set(baseMode(), QUOTA, new int[] { 2, 0 });
		int[] before = AdviceSettings.read(baseMode(), QUOTA);
		assertThat((Boolean) call("checkAndDecrementSettingsArrayValue", new Class<?>[] { String.class, int.class },
				QUOTA, 0)).isTrue();
		int[] after = AdviceSettings.read(baseMode(), QUOTA);
		assertThat(after).containsExactly(1, 0).isNotSameAs(before);
		assertThat(before).containsExactly(2, 0);
	}

	/**
	 * A used-up quota and an index outside the array both answer no and change
	 * nothing.
	 *
	 * @param index the index asked for
	 */
	@ParameterizedTest
	@CsvSource({ "1", "-1", "2" })
	void noQuotaAnswersNoAndChangesNothing(int index) {
		AdviceSettings.set(baseMode(), QUOTA, new int[] { 2, 0 });
		int[] before = AdviceSettings.read(baseMode(), QUOTA);
		assertThat((Boolean) call("checkAndDecrementSettingsArrayValue", new Class<?>[] { String.class, int.class },
				QUOTA, index)).isFalse();
		assertThat((int[]) AdviceSettings.read(baseMode(), QUOTA)).isSameAs(before).containsExactly(2, 0);
	}

	/** A quota that was never set answers no. */
	@Test
	void anUnsetQuotaAnswersNo() {
		assertThat((Boolean) call("checkAndDecrementSettingsArrayValue", new Class<?>[] { String.class, int.class },
				QUOTA, 0)).isFalse();
		assertThat((int[]) AdviceSettings.read(baseMode(), QUOTA)).isNull();
	}

	/** Each filter rule keeps what its name says, in a new array. */
	@Test
	void eachFilterRuleKeepsWhatItSays() {
		assertThat(filter(ignoreValues("NONE", null))).containsExactly("a", "b", "c").isNotSameAs(VARIABLES);
		assertThat(filter(ignoreValues("ALL", null))).isEmpty();
		assertThat(filter(ignoreValues("allExcept", 2))).containsExactly("c");
		assertThat(filter(ignoreValues("allExcept", 0))).containsExactly("a");
		assertThat(filter(ignoreValues("noneExcept", 1))).containsExactly("a", "c");
		assertThat(filter(ignoreValues("noneExcept", 0))).containsExactly("b", "c");
		assertThat(VARIABLES).containsExactly("a", "b", "c");
	}

	/**
	 * A filter rule pointing past the last argument is refused.
	 *
	 * @param factory the factory of the rule
	 */
	@ParameterizedTest
	@CsvSource({ "allExcept", "noneExcept" })
	void aFilterIndexPastTheEndIsRefused(String factory) {
		Object rule = ignoreValues(factory, 3);
		assertThatThrownBy(() -> filter(rule)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.instrumentation.ignore.values.index.invalid", 3, 3));
	}

	/**
	 * A filter rule with a negative index is refused when it is made.
	 *
	 * @param factory the factory of the rule
	 */
	@ParameterizedTest
	@CsvSource({ "allExcept", "noneExcept" })
	void aNegativeFilterIndexIsRefused(String factory) {
		assertThatThrownBy(() -> ignoreValues(factory, -1)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.instrumentation.ignore.values.index.negative"));
	}

	/** Without a package there is no calling method to find. */
	@Test
	void noPackageFindsNoCaller() {
		assertThat((String) call("findFirstMethodOutsideOfRestrictedPackage", TEXT, (Object) null)).isNull();
	}

	/** Walking the stack finds the method that called into the package. */
	@Test
	void theStackWalkFindsTheCaller() {
		String caller = AdviceBaseProbe.outer(() -> call("findFirstMethodOutsideOfRestrictedPackage", TEXT, NESTED));
		assertThat(caller).isEqualTo(OUTER);
	}

	/** A package that no frame belongs to has no caller. */
	@Test
	void aPackageOffTheStackHasNoCaller() {
		assertThat((String) call("findFirstMethodOutsideOfRestrictedPackage", TEXT, NOBODY)).isNull();
	}

	/**
	 * The caller the call-stack check found is handed out once, whatever package is
	 * asked for next, and then the stack is walked again.
	 */
	@Test
	void theRememberedCallerIsHandedOutOnce() {
		String[] answers = AdviceBaseProbe.outer(() -> new String[] {
				call("checkIfCallstackCriteriaIsViolated", CRITERIA, "example.student", new String[0],
						"java.lang.Thread", "start"),
				call("findFirstMethodOutsideOfRestrictedPackage", TEXT, NOBODY),
				call("findFirstMethodOutsideOfRestrictedPackage", TEXT, NOBODY) });
		assertThat(answers).containsExactly(NESTED + ".inner", OUTER, null);
	}

	/** A check that finds nothing forgets the caller found before it. */
	@Test
	void aCheckWithoutViolationForgetsTheRememberedCaller() {
		String[] answers = AdviceBaseProbe.outer(() -> new String[] {
				call("checkIfCallstackCriteriaIsViolated", CRITERIA, "example.student", new String[0],
						"java.lang.Thread", "start"),
				call("checkIfCallstackCriteriaIsViolated", CRITERIA, NOBODY, new String[0], "java.lang.Thread",
						"start"),
				call("findFirstMethodOutsideOfRestrictedPackage", TEXT, NOBODY) });
		assertThat(answers).containsExactly(NESTED + ".inner", null, null);
	}

	/** An allowed package covers its own classes but not a longer name. */
	@Test
	void anAllowedPackageEndsAtADot() {
		AdviceSettings.set(baseMode(), "allowedListedPackages", new String[] { "example.stud" });
		assertThat(askCriteria(new String[0])).isEqualTo(NESTED + ".inner");
		AdviceSettings.set(baseMode(), "allowedListedPackages", new String[] { "example.student" });
		assertThat(askCriteria(new String[0])).isNull();
	}

	/** Allowed classes are matched by their exact name, frame by frame. */
	@Test
	void allowedClassesMatchByExactName() {
		assertThat(askCriteria(new String[] { NESTED })).isEqualTo(OUTER);
		assertThat(askCriteria(new String[] { AdviceBaseProbe.class.getName() })).isEqualTo(NESTED + ".inner");
		assertThat(askCriteria(new String[] { NESTED, AdviceBaseProbe.class.getName() })).isNull();
	}

	/** A missing list of allowed classes counts as an empty one. */
	@Test
	void noListOfAllowedClassesAllowsNone() {
		assertThat(askCriteria(null)).isEqualTo(NESTED + ".inner");
	}

	/**
	 * Runs the call-stack check for the package {@code example.student} with both
	 * probe frames on the stack, and forgets the remembered stack again.
	 *
	 * @param allowedClasses the allowed classes
	 * @return the first frame that breaks the rules, or null
	 */
	private String askCriteria(String[] allowedClasses) {
		String violation = AdviceBaseProbe.outer(() -> call("checkIfCallstackCriteriaIsViolated", CRITERIA,
				"example.student", allowedClasses, "java.lang.Thread", "start"));
		forgetStack();
		return violation;
	}

	/** Outside a class loader no class is being loaded. */
	@Test
	void noClassIsLoadedOutsideAClassLoader() {
		assertThat((Boolean) call("isClassLoadingInProgress", NO_TYPES)).isFalse();
	}

	/** Inside a class loader's lookup a class is being loaded. */
	@Test
	void aClassIsLoadedInsideAClassLoader() {
		AskingLoader loader = new AskingLoader(() -> call("isClassLoadingInProgress", NO_TYPES));
		assertThatThrownBy(() -> loader.loadClass("example.student.NotThere"))
				.isInstanceOf(ClassNotFoundException.class);
		assertThat(loader.answer).isTrue();
	}

	/**
	 * Type names are written as Java source writes them.
	 *
	 * @param typeName the name the JVM uses
	 * @param expected the name in source notation
	 */
	@ParameterizedTest
	@CsvSource({ "[Z, boolean[]", "[B, byte[]", "[C, char[]", "[S, short[]", "[I, int[]", "[J, long[]", "[F, float[]",
			"[[D, double[][]", "[LA;, A[]", "[L;, [L;", "[Q, [Q", "[[, [[", "java.lang.String, java.lang.String" })
	void typeNamesAreWrittenAsSource(String typeName, String expected) {
		assertThat((String) call("describeTypeName", TEXT, typeName)).isEqualTo(expected);
	}

	/**
	 * Signatures are written as Java source writes them, and a text that is not a
	 * signature stays as it is.
	 *
	 * @param signature the signature the backend sees
	 * @param expected  the signature in source notation
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "plain|plain", "m)x(|m)x(", "m()|m()", "m( )|m()", "m(int,[I)|m(int, int[])",
			"([I)|(int[])" })
	void signaturesAreWrittenAsSource(String signature, String expected) {
		assertThat((String) call("describeSignature", TEXT, signature)).isEqualTo(expected);
	}

	/**
	 * Every action is worded in English and in German, and an unknown one is kept
	 * as it is. German is needed because most English words equal the raw name.
	 *
	 * @param action  the raw action name
	 * @param english the expected English wording
	 * @param german  the expected German wording
	 */
	@ParameterizedTest
	@MethodSource("de.tum.cit.ase.ares.api.localization.AdviceActionWording#actions")
	void everyActionIsWordedInBothLanguages(String action, String english, String german) {
		assertThat(AdviceActionWording.inLocale(Locale.ENGLISH, () -> call("localizeAction", TEXT, action)))
				.isEqualTo(english);
		assertThat(AdviceActionWording.inLocale(Locale.GERMAN, () -> call("localizeAction", TEXT, action)))
				.isEqualTo(german);
	}

	/**
	 * A refusal tells apart a target off the list, a missing action rule and no
	 * rule.
	 */
	@Test
	void theReasonTellsTheThreeCasesApart() {
		Class<?>[] types = new Class<?>[] { String.class, String.class, boolean.class };
		assertThat((String) call("buildDenialReason", types, "file", "read", false))
				.isEqualTo(Messages.localized("security.advice.denial.reason.target.not.allowed.file"));
		assertThat((String) call("buildDenialReason", types, "file", "read", true))
				.isEqualTo(Messages.localized("security.advice.denial.reason.no.rule.file"));
		AdviceSettings.set(baseMode(), "pathsAllowedToBeOverwritten", new String[] { "somewhere" });
		assertThat((String) call("buildDenialReason", types, "file", "read", true))
				.isEqualTo(Messages.localized("security.advice.denial.reason.no.action.rule.file",
						Messages.localized("security.advice.action.read")));
		assertThat((String) call("buildDenialReason", types, "thread", "create", true))
				.isEqualTo(Messages.localized("security.advice.denial.reason.no.rule.thread"));
	}

	/** Reading a setting that does not exist is refused. */
	@Test
	void anUnknownSettingIsRefused() {
		assertThatThrownBy(() -> call("getValueFromSettings", TEXT, "noSuchSetting"))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.no.such.field.exception", "noSuchSetting"));
	}

	/** Reading a setting without a name is refused. */
	@Test
	void aSettingWithoutNameIsRefused() {
		assertThatThrownBy(() -> call("getValueFromSettings", TEXT, (Object) null))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.null.pointer.exception", (Object) null));
	}

	/**
	 * Writing a setting is refused, naming it, when the setting does not exist, has
	 * no name, gets a value of the wrong type or cannot be changed, and works
	 * otherwise.
	 */
	@Test
	void writingASettingIsRefusedUnlessItFits() {
		Class<?>[] types = new Class<?>[] { String.class, Object.class };
		assertThatThrownBy(() -> call("setValueToSettings", types, "noSuchSetting", "x"))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.no.such.field.exception", "noSuchSetting"));
		assertThatThrownBy(() -> call("setValueToSettings", types, null, "x")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.null.pointer.exception", (Object) null));
		assertThatThrownBy(() -> call("setValueToSettings", types, "aopMode", new int[0]))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.illegal.argument.exception", "aopMode"));
		assertThatThrownBy(() -> call("setValueToSettings", types, "SETTINGS_LOCK", new Object()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.illegal.access.exception", "SETTINGS_LOCK"));
		call("setValueToSettings", types, "restrictedPackage", "example.written");
		assertThat((String) call("getValueFromSettings", TEXT, "restrictedPackage")).isEqualTo("example.written");
	}

	/**
	 * The class loader of the current thread, which student code can replace, does
	 * not decide which text is shown and is not asked for it.
	 */
	@Test
	void theLoaderOfTheThreadDoesNotChooseTheTexts() {
		String key = "security.advice.no.such.field.exception";
		assertThat((String) withContextLoader(silentMessagesLoader(),
				() -> call("localize", new Class<?>[] { String.class, Object[].class }, key, new Object[] { "x" })))
						.isEqualTo(Messages.localized(key, "x"));
	}

	/**
	 * Without the message texts, a text is replaced by its key.
	 */
	@Test
	void withoutMessageTextsTheKeyIsShown() {
		assertThat((String) call("localizeFrom", new Class<?>[] { ClassLoader.class, String.class, Object[].class },
				new ClassLoader(null) {
				}, "some.key", new Object[0])).isEqualTo("some.key");
	}

	/**
	 * A message class that answers no text yields a fixed key instead of asking
	 * again, which could repeat without end.
	 */
	@Test
	void aMessageClassWithoutTextYieldsTheFixedKey() {
		assertThat((String) call("localizeFrom", new Class<?>[] { ClassLoader.class, String.class, Object[].class },
				silentMessagesLoader(), "some.key", new Object[0]))
						.isEqualTo("security.localization.method.return.type");
	}

	/**
	 * Runs a question with another class loader as the current thread's own.
	 *
	 * @param loader   the class loader
	 * @param question the question
	 * @param <T>      the type of the answer
	 * @return the answer
	 */
	protected static <T> T withContextLoader(ClassLoader loader, Supplier<T> question) {
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		current.setContextClassLoader(loader);
		try {
			return question.get();
		} finally {
			current.setContextClassLoader(previous);
		}
	}

	/**
	 * Builds a class loader that holds a message class of the right name whose text
	 * lookup answers nothing.
	 *
	 * @return the class loader
	 */
	protected static ClassLoader silentMessagesLoader() {
		return new ByteBuddy().subclass(Object.class).name("de.tum.cit.ase.ares.api.localization.Messages")
				.defineMethod("localized", String.class, Visibility.PUBLIC, Ownership.STATIC)
				.withParameters(String.class, Object[].class).intercept(FixedValue.nullValue()).make()
				.load(new ClassLoader(null) {
				}, ClassLoadingStrategy.Default.WRAPPER).getLoaded().getClassLoader();
	}

	/**
	 * A rule that keeps all arguments or none has no position to give.
	 *
	 * @param constant the name of the rule
	 */
	@ParameterizedTest
	@CsvSource({ "ALL", "NONE" })
	void aRuleWithoutPositionHasNone(String constant) {
		Object rule = ignoreValues(constant, null);
		assertThatThrownBy(() -> invokeIndex(rule)).isInstanceOf(IllegalStateException.class)
				.hasMessage(Messages.localized("aop.ignore.index.not.available", constant));
	}

	/**
	 * Asks a filter rule for its position.
	 *
	 * @param rule the rule
	 * @return the position
	 */
	private static Object invokeIndex(Object rule) {
		try {
			return rule.getClass().getMethod("getIndex").invoke(rule);
		} catch (InvocationTargetException thrown) {
			if (thrown.getCause() instanceof RuntimeException unchecked) {
				throw unchecked;
			}
			throw new IllegalStateException(thrown.getCause());
		} catch (ReflectiveOperationException missing) {
			throw new IllegalStateException(missing);
		}
	}
}
