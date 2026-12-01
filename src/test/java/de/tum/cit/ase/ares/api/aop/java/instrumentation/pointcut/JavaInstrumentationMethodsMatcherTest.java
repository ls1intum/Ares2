package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.RandomAccessFile;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Checks which methods of a class the instrumentation picks for a pointcut
 * list: the named methods of a listed class or of a class below it, without
 * constructors and without the methods Ares leaves out on purpose.
 */
class JavaInstrumentationMethodsMatcherTest {

	/**
	 * Builds the method matcher for a class.
	 *
	 * @param type    the class
	 * @param methods the pointcut list, by class name
	 * @return the matcher
	 */
	private static ElementMatcher<MethodDescription> matcherFor(Class<?> type, Map<String, List<String>> methods) {
		return JavaInstrumentationPointcutDefinitions.getMethodsMatcher(TypeDescription.ForLoadedType.of(type),
				methods);
	}

	/**
	 * Describes a public method.
	 *
	 * @param type       the class declaring it
	 * @param name       its name
	 * @param parameters its parameter types
	 * @return the description
	 * @throws NoSuchMethodException if the class has no such method
	 */
	private static MethodDescription method(Class<?> type, String name, Class<?>... parameters)
			throws NoSuchMethodException {
		return new MethodDescription.ForLoadedMethod(type.getMethod(name, parameters));
	}

	/**
	 * A listed method of the listed class is picked, another method is not, and a
	 * listed constructor name picks no method.
	 *
	 * @throws NoSuchMethodException if a method or constructor used is missing
	 */
	@Test
	void aListedMethodOfTheListedClassIsPicked() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> matcher = matcherFor(FileInputStream.class,
				Map.of("java.io.FileInputStream", List.of("<init>", "read")));
		assertThat(matcher.matches(method(FileInputStream.class, "read"))).isTrue();
		assertThat(matcher.matches(method(FileInputStream.class, "close"))).isFalse();
		assertThat(matcher.matches(
				new MethodDescription.ForLoadedConstructor(FileInputStream.class.getConstructor(String.class))))
						.isFalse();
	}

	/**
	 * A class below a listed class has its version of a listed method picked.
	 *
	 * @throws NoSuchMethodException if a method used is missing
	 */
	@Test
	void aClassBelowAListedClassIsPicked() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> matcher = matcherFor(FileInputStream.class,
				Map.of("java.io.InputStream", List.of("read")));
		assertThat(matcher.matches(method(FileInputStream.class, "read"))).isTrue();
	}

	/**
	 * A class that is not listed and lies below no listed class has nothing picked.
	 *
	 * @throws NoSuchMethodException if a method used is missing
	 */
	@Test
	void anUnlistedClassHasNothingPicked() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> matcher = matcherFor(FileInputStream.class,
				Map.of("java.io.OutputStream", List.of("read", "write")));
		assertThat(matcher.matches(method(FileInputStream.class, "read"))).isFalse();
	}

	/**
	 * The methods Ares leaves out on purpose are not picked, even when listed,
	 * while other listed methods of the same class still are.
	 *
	 * @throws NoSuchMethodException if a method used is missing
	 */
	@Test
	void aMethodLeftOutOnPurposeIsNotPicked() throws NoSuchMethodException {
		ElementMatcher<MethodDescription> readOnly = matcherFor(ByteArrayInputStream.class,
				Map.of("java.io.InputStream", List.of("read")));
		assertThat(readOnly.matches(method(ByteArrayInputStream.class, "read"))).isFalse();
		ElementMatcher<MethodDescription> randomAccess = matcherFor(RandomAccessFile.class,
				Map.of("java.io.RandomAccessFile", List.of("read", "readFully", "write")));
		assertThat(randomAccess.matches(method(RandomAccessFile.class, "read"))).isFalse();
		assertThat(randomAccess.matches(method(RandomAccessFile.class, "readFully", byte[].class))).isFalse();
		assertThat(randomAccess.matches(method(RandomAccessFile.class, "write", int.class))).isTrue();
	}
}
