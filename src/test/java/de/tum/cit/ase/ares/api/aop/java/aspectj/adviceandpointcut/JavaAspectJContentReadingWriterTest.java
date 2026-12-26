package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks for which writers AspectJ asks for the overwrite rule. The class
 * {@code ClassFile} is missing before JDK 24, so its methods are only named.
 */
class JavaAspectJContentReadingWriterTest {

	/**
	 * The writers of {@code ClassFile} need the rule whatever they are given, and
	 * other writers do not need it for content of the JDK.
	 *
	 * @param type     the class of the writer
	 * @param method   the writer
	 * @param expected whether it needs the rule
	 * @throws ReflectiveOperationException if the check cannot be called
	 */
	@ParameterizedTest
	@CsvSource({ "java.lang.classfile.ClassFile,buildTo,true", "java.lang.classfile.ClassFile,buildModuleTo,true",
			"javax.sound.midi.MidiSystem,write,false", "java.awt.color.ICC_Profile,write,false" })
	void classFileWritersNeedTheOverwriteRule(String type, String method, boolean expected)
			throws ReflectiveOperationException {
		Method check = JavaAspectJFileSystemAdviceDefinitions.class.getDeclaredMethod("mayRunOtherCodeBeforeWriting",
				String.class, String.class, Object[].class, Object.class);
		check.setAccessible(true);
		assertThat(check.invoke(null, type + "." + method, method, new Object[] { "content" }, null))
				.isEqualTo(expected);
	}
}
