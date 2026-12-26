package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJCallRewriter;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.testutilities.FreshJvm;

/**
 * Runs student code with method references, {@code super} and
 * {@code super(...)} as the first thing in a JVM, as in an exercise.
 */
class UnwovenCallsFirstUseTest {

	/** The class with the tests to run. */
	private static final String TESTS = "de.tum.cit.ase.ares.integration.aop.forbidden.UnwovenCallsTest";

	/** The name of the student class with the calls, which must not load early. */
	private static final String STUDENT_CLASS = "de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls.UnwovenCallsMain";

	/**
	 * Instrumentation refuses a forbidden port, although no JDK class for it was
	 * loaded before the student code.
	 *
	 * @param method    the test to run
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "networkMavenArchunitInstrumentation", "networkMavenWalaInstrumentation" })
	void theFirstForbiddenPortIsRefused(String method, @TempDir Path directory) throws Exception {
		String output = FreshJvm.run(directory, true, PresetFirstUseTest.class.getName(), TESTS, method);
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), output);
	}

	/**
	 * A policy with instrumentation may be the first one of a JVM. It changes the
	 * classes loaded so far, such as a nested one that WALA looked at. The class
	 * around it stays prepared for a later policy with AspectJ.
	 *
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@Test
	void theClassAroundALoadedOneStaysPrepared(@TempDir Path directory) throws Exception {
		String output = FreshJvm.run(directory, true, UnwovenCallsFirstUseTest.class.getName());
		assertTrue(output.contains("PREPARED true"), output);
	}

	/**
	 * Loads a nested class, activates instrumentation and prints whether the class
	 * around the nested one is prepared.
	 *
	 * @param arguments none
	 * @throws ClassNotFoundException if there is no such class
	 */
	public static void main(String[] arguments) throws ClassNotFoundException {
		Class.forName(STUDENT_CLASS + "$PassingReader", false, UnwovenCallsFirstUseTest.class.getClassLoader());
		JavaInstrumentationAgent.activate();
		System.out.println("PREPARED " + JavaAspectJCallRewriter.covers(STUDENT_CLASS));
	}

	/**
	 * Without the agent an AspectJ policy refuses the same code before it runs, and
	 * the message names the agent.
	 *
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@Test
	void withoutTheAgentTheCodeIsRefused(@TempDir Path directory) throws Exception {
		String output = FreshJvm.run(directory, false, PresetFirstUseTest.class.getName(), TESTS,
				"filesMavenArchunitAspectJ");
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=0 failed=1"), output);
		assertTrue(output.contains("java.lang.SecurityException") && output.contains("-javaagent:ares-agent.jar"),
				output);
	}
}
