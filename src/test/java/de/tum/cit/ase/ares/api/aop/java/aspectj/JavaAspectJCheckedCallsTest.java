package de.tum.cit.ase.ares.api.aop.java.aspectj;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import org.aspectj.lang.annotation.Pointcut;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;

/** Checks that every call the aspects watch is read from their pointcuts. */
class JavaAspectJCheckedCallsTest {

	/**
	 * No {@code call(...)} of a pointcut is written in a way the reader skips,
	 * since a reference to a skipped method would go unchecked.
	 *
	 * @param aspect the start of the aspect's name
	 */
	@ParameterizedTest
	@ValueSource(strings = { "FileSystem", "NetworkSystem", "CommandSystem", "ThreadSystem" })
	void everyCallOfAPointcutIsRead(String aspect) throws ClassNotFoundException {
		int read = 0;
		for (Method method : Class.forName("de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJ"
				+ aspect + "PointcutDefinitions").getDeclaredMethods()) {
			Pointcut pointcut = method.getAnnotation(Pointcut.class);
			if (pointcut == null) {
				continue;
			}
			String rest = JavaAspectJCheckedCalls.CALL.matcher(pointcut.value()).replaceAll("");
			assertFalse(rest.contains("call(") || rest.contains("target("), method.getName() + ": " + rest);
			read += (int) JavaAspectJCheckedCalls.CALL.matcher(pointcut.value()).results().count();
		}
		assertTrue(read > 0);
	}

	/** Parameter types and receiver types a pointcut names are respected. */
	@Test
	void parametersAndReceiversOfAPointcutCount() {
		JavaAspectJCheckedCalls threads = JavaAspectJCheckedCalls.of(Set.of(JavaAOPTestCaseSupported.THREAD_CREATION));
		assertTrue(threads.contains("java.lang.Thread", "start", List.of(), type -> false));
		assertFalse(threads.contains("java.lang.Thread", "start", List.of("int"), type -> true));
		assertTrue(threads.contains("java.lang.Object", "wait", List.of("long", "int"), "java.lang.Thread"::equals));
		assertFalse(threads.contains("java.lang.Object", "wait", List.of("long", "int"), type -> false));
		assertFalse(threads.hasName("readString"));
	}
}
