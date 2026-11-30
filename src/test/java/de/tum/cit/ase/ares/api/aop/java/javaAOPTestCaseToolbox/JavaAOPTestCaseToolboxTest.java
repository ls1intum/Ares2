package de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import de.tum.cit.ase.ares.api.localization.Messages;

public class JavaAOPTestCaseToolboxTest {

	@Test
	public void testGetStringAssignmentWithValidValue() {
		String result = JavaAOPTestCaseToolbox.getStringAssignment("myString", "hello");
		Assertions.assertEquals("private static String myString = \"hello\";" + System.lineSeparator(), result);
	}

	@Test
	public void testGetStringAssignmentWithInvalidValue() {
		Object invalidValue = 123;
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getStringAssignment("myString", invalidValue));
	}

	@Test
	public void testGetIntegerAssignmentWithValidValue() {
		String result = JavaAOPTestCaseToolbox.getIntegerAssignment("myInt", 42);
		Assertions.assertEquals("private static int myInt = 42;" + System.lineSeparator(), result);
	}

	@Test
	public void testGetIntegerAssignmentWithInvalidValue() {
		Object invalidValue = "notAnInt";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getIntegerAssignment("myInt", invalidValue));
	}

	@Test
	public void testGetStringOneDArrayAssignmentWithValidValue() {
		List<String> values = Arrays.asList("foo", "bar");
		String result = JavaAOPTestCaseToolbox.getStringOneDArrayAssignment("myArray", values);
		Assertions.assertEquals(
				"private static String[] myArray = new String[] {\"foo\", \"bar\"};" + System.lineSeparator(), result);
	}

	@Test
	public void testGetStringOneDArrayAssignmentWithInvalidValue() {
		Object invalidValue = "notAList";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getStringOneDArrayAssignment("myArray", invalidValue));
	}

	@Test
	public void testGetIntegerOneDArrayAssignmentWithValidValue() {
		List<Integer> values = Arrays.asList(1, 2, 3);
		String result = JavaAOPTestCaseToolbox.getIntegerOneDArrayAssignment("intArray", values);
		Assertions.assertEquals("private static int[] intArray = new int[] {1, 2, 3};" + System.lineSeparator(),
				result);
	}

	@Test
	public void testGetIntegerOneDArrayAssignmentWithInvalidValue() {
		Object invalidValue = "notAList";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getIntegerOneDArrayAssignment("intArray", invalidValue));
	}

	@Test
	public void testGetStringTwoDArrayAssignmentWithValidValue() {
		List<List<String>> values = Arrays.asList(Arrays.asList("a", "b"), Arrays.asList("c", "d"));
		String result = JavaAOPTestCaseToolbox.getStringTwoDArrayAssignment("twoDArray", values);
		Assertions.assertEquals(
				"private static String[][] twoDArray = new String[][] {new String[] {\"a\", \"b\"}, new String[] {\"c\", \"d\"}};"
						+ System.lineSeparator(),
				result);
	}

	@Test
	public void testGetStringTwoDArrayAssignmentWithInvalidValue() {
		Object invalidValue = "notAList";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getStringTwoDArrayAssignment("twoDArray", invalidValue));
	}

	@Test
	public void testGetIntegerTwoDArrayAssignmentWithValidValue() {
		List<List<Integer>> values = Arrays.asList(Arrays.asList(1, 2), Arrays.asList(3, 4));
		String result = JavaAOPTestCaseToolbox.getIntegerTwoDArrayAssignment("twoIntArray", values);
		Assertions.assertEquals("private static int[][] twoIntArray = new int[][] {new int[]{1, 2}, new int[]{3, 4}};"
				+ System.lineSeparator(), result);
	}

	@Test
	public void testGetIntegerTwoDArrayAssignmentWithInvalidValue() {
		Object invalidValue = "notAList";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getIntegerTwoDArrayAssignment("twoIntArray", invalidValue));
	}

	@Test
	public void testGetPublicStaticFinalStringAssignmentWithValidValue() {
		String result = JavaAOPTestCaseToolbox.getPublicStaticFinalStringAssignment("myString", "hello");
		Assertions.assertEquals("public static final String myString = \"hello\";" + System.lineSeparator(), result);
	}

	@Test
	public void testGetPublicStaticFinalStringAssignmentWithInvalidValue() {
		Object invalidValue = 123;
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getPublicStaticFinalStringAssignment("myString", invalidValue));
	}

	@Test
	public void testGetPublicStaticFinalBooleanAssignmentWithValidValue() {
		String result = JavaAOPTestCaseToolbox.getPublicStaticFinalBooleanAssignment("myBoolean", true);
		Assertions.assertEquals("public static final boolean myBoolean = true;" + System.lineSeparator(), result);
	}

	@Test
	public void testGetPublicStaticFinalBooleanAssignmentWithInvalidValue() {
		Object invalidValue = "notABoolean";
		Assertions.assertThrows(SecurityException.class,
				() -> JavaAOPTestCaseToolbox.getPublicStaticFinalBooleanAssignment("myBoolean", invalidValue));
	}

	@Test
	public void testGetStringAssignmentEscapesBackslashAndQuote() {
		// A Windows path and an embedded quote must not break out of the generated
		// string literal.
		String result = JavaAOPTestCaseToolbox.getStringAssignment("path", "C:\\Users\\\"x\"");
		Assertions.assertEquals("private static String path = \"C:\\\\Users\\\\\\\"x\\\"\";" + System.lineSeparator(),
				result);
	}

	@Test
	public void testGetStringOneDArrayAssignmentEscapesElements() {
		String result = JavaAOPTestCaseToolbox.getStringOneDArrayAssignment("paths", Arrays.asList("C:\\tmp", "a\"b"));
		Assertions.assertEquals(
				"private static String[] paths = new String[] {\"C:\\\\tmp\", \"a\\\"b\"};" + System.lineSeparator(),
				result);
	}

	/** Writes one advice setting as a line of Java source. */
	@FunctionalInterface
	private interface SettingWriter {

		/**
		 * Writes the setting.
		 *
		 * @param name  the name of the setting
		 * @param value the value of the setting
		 * @return the line of Java source
		 */
		String write(String name, Object value);
	}

	/**
	 * Lists each writer with the message key it refuses a wrong value with and a
	 * value of the wrong type.
	 *
	 * @return one named row per writer
	 */
	static Stream<Arguments> writersWithWrongValues() {
		return Stream.of(
				Arguments.of(Named.of("String", (SettingWriter) JavaAOPTestCaseToolbox::getStringAssignment),
						"security.advice.settings.data.type.mismatch.string", 1),
				Arguments.of(Named.of("int", (SettingWriter) JavaAOPTestCaseToolbox::getIntegerAssignment),
						"security.advice.settings.data.type.mismatch.int", "1"),
				Arguments.of(
						Named.of("public String",
								(SettingWriter) JavaAOPTestCaseToolbox::getPublicStaticFinalStringAssignment),
						"security.advice.settings.data.type.mismatch.string", 1),
				Arguments.of(
						Named.of("public boolean",
								(SettingWriter) JavaAOPTestCaseToolbox::getPublicStaticFinalBooleanAssignment),
						"security.advice.settings.data.type.mismatch.boolean", "true"),
				Arguments.of(Named.of("String[]", (SettingWriter) JavaAOPTestCaseToolbox::getStringOneDArrayAssignment),
						"security.advice.settings.data.type.mismatch.string[]", 1),
				Arguments.of(Named.of("int[]", (SettingWriter) JavaAOPTestCaseToolbox::getIntegerOneDArrayAssignment),
						"security.advice.settings.data.type.mismatch.int[]", 1),
				Arguments.of(
						Named.of("String[][]", (SettingWriter) JavaAOPTestCaseToolbox::getStringTwoDArrayAssignment),
						"security.advice.settings.data.type.mismatch.string[][]", 1),
				Arguments.of(Named.of("int[][]", (SettingWriter) JavaAOPTestCaseToolbox::getIntegerTwoDArrayAssignment),
						"security.advice.settings.data.type.mismatch.int[][]", 1));
	}

	/**
	 * A value of the wrong type is refused with a message that names its type.
	 *
	 * @param writer     the writer under test
	 * @param messageKey the key of the expected message
	 * @param wrongValue a value of the wrong type
	 */
	@ParameterizedTest
	@MethodSource("writersWithWrongValues")
	void wrongValueIsRefusedNamingItsType(SettingWriter writer, String messageKey, Object wrongValue) {
		assertThatThrownBy(() -> writer.write("setting", wrongValue)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized(messageKey, wrongValue.getClass()));
	}

	/**
	 * Lists each writer with the message key it refuses a wrong value with.
	 *
	 * @return one named row per writer
	 */
	static Stream<Arguments> writersWithKeys() {
		return writersWithWrongValues().map(row -> Arguments.of(row.get()[0], row.get()[1]));
	}

	/**
	 * A missing value is refused with a message that says it is null.
	 *
	 * @param writer     the writer under test
	 * @param messageKey the key of the expected message
	 */
	@ParameterizedTest
	@MethodSource("writersWithKeys")
	void missingValueIsRefusedAsNull(SettingWriter writer, String messageKey) {
		assertThatThrownBy(() -> writer.write("setting", null)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized(messageKey, (Object) null));
	}

	/**
	 * Line breaks and tabs are written as escapes, so the literal stays on one
	 * line.
	 */
	@Test
	void lineBreaksAndTabsAreEscaped() {
		assertThat(JavaAOPTestCaseToolbox.escapeJavaString("a\nb\rc\td")).isEqualTo("a\\nb\\rc\\td");
	}

	/**
	 * These inner shapes of a String[][] value are each written as one inner array:
	 * lists and arrays element by element with null kept as null, a missing inner
	 * value as an empty array, the padded, quoted text used here as one trimmed and
	 * escaped element, and a number as its text.
	 */
	@Test
	void stringTwoDArrayWriterAcceptsTheInnerShapes() {
		Object[] outer = { Arrays.asList("a", null), new String[] { "b", null }, new Object[] { 1, null }, null,
				"  padded \"q\"  ", 7 };
		assertThat(JavaAOPTestCaseToolbox.getStringTwoDArrayAssignment("shapes", outer)).isEqualTo(
				"private static String[][] shapes = new String[][] {new String[] {\"a\", null}, new String[] {\"b\", null}, "
						+ "new String[] {\"1\", null}, new String[] {}, new String[] {\"padded \\\"q\\\"\"}, "
						+ "new String[] {\"7\"}};" + System.lineSeparator());
	}

	/** An int[][] value whose inner element is not a list is refused. */
	@Test
	void intTwoDArrayWithANonListInnerIsRefused() {
		assertThatThrownBy(
				() -> JavaAOPTestCaseToolbox.getIntegerTwoDArrayAssignment("numbers", List.of(List.of(1), 2)))
						.isInstanceOf(SecurityException.class).hasMessageContaining("int[][]");
	}

	/**
	 * The class only offers static writers, so its hidden constructor refuses.
	 *
	 * @throws NoSuchMethodException if the constructor is missing
	 */
	@Test
	void hiddenConstructorRefuses() throws NoSuchMethodException {
		Constructor<JavaAOPTestCaseToolbox> hidden = JavaAOPTestCaseToolbox.class.getDeclaredConstructor();
		hidden.setAccessible(true);
		assertThatThrownBy(hidden::newInstance).isInstanceOf(InvocationTargetException.class).cause()
				.isInstanceOf(SecurityException.class).hasMessage(Messages
						.localized("security.instrumentation.utility.initialization", "JavaAOPTestCaseToolbox"));
	}
}
