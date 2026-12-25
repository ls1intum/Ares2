package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.matcher.ElementMatchers;

import example.student.InstrumentationSecurityProbe;

/**
 * Checks which calls count as Byte Buddy reading the bytecode of a class it
 * instruments. Ares lets such a read pass, since refusing it stops all
 * enforcement.
 */
class JavaInstrumentationTransformationInProgressTest {

	/**
	 * A call inside a transformation counts only while no supervised class stands
	 * between it and Byte Buddy.
	 *
	 * @throws Exception if the class cannot be read or transformed
	 */
	@Test
	void onlyByteBuddysOwnReadingCounts() throws Exception {
		BooleanSupplier inProgress = JavaInstrumentationAdviceAbstractToolbox::isByteBuddyTransformationInProgress;
		List<Boolean> answers = new ArrayList<>();
		transformAClass(() -> {
			answers.add(inProgress.getAsBoolean());
			answers.add(InstrumentationSecurityProbe.askAsStudent(inProgress));
		});
		assertEquals(List.of(true, false), answers);
		assertFalse(inProgress.getAsBoolean());
	}

	/**
	 * Lets Byte Buddy transform one class and runs an action inside that
	 * transformation. No agent is installed.
	 *
	 * @param action the action
	 * @throws Exception if the class cannot be read or transformed
	 */
	private static void transformAClass(Runnable action) throws Exception {
		Class<?> type = InstrumentationSecurityProbe.class;
		new AgentBuilder.Default().type(ElementMatchers.is(type))
				.transform((builder, description, loader, module, domain) -> {
					action.run();
					return builder;
				}).makeRaw().transform(type.getClassLoader(), type.getName().replace('.', '/'), null,
						type.getProtectionDomain(), bytecodeOf(type));
	}

	/**
	 * Reads the bytecode of a class.
	 *
	 * @param type the class
	 * @return its bytecode
	 * @throws IOException if it cannot be read
	 */
	private static byte[] bytecodeOf(Class<?> type) throws IOException {
		return ClassFileLocator.ForClassLoader.of(type.getClassLoader()).locate(type.getName()).resolve();
	}
}
