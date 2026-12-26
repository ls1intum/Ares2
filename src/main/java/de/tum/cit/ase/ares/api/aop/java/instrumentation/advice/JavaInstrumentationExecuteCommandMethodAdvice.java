package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;

import net.bytebuddy.asm.Advice;

/**
 * This class provides advice for the execution of methods that execute
 * commands. It is responsible for verifying whether the method execution is
 * allowed based on the command system security policies defined within the
 * application.
 * <p>
 * If an execution attempt violates these policies, a SecurityException is
 * thrown, preventing unauthorised command execution. The class interacts with
 * the JavaInstrumentationAdviceCommandSystemToolbox to perform these security
 * checks.
 */
public final class JavaInstrumentationExecuteCommandMethodAdvice {
	private JavaInstrumentationExecuteCommandMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationExecuteCommandMethodAdvice"));
	}

	/**
	 * Runs before a method that executes a command and throws if the policy forbids
	 * it. The arguments and the receiver's fields, read in name order, go to the
	 * command check. A field it cannot read stays empty, so a JDK limit on
	 * reflection does not refuse legal code.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param methodSignature   for messages
	 * @param instance          receiver, or {@code null}
	 * @param parameters        arguments
	 * @throws SecurityException if forbidden
	 */
	@Advice.OnMethodEnter
	public static void onEnter(@Advice.Origin("#t") String declaringTypeName, @Advice.Origin("#m") String methodName,
			@Advice.Origin("#s") String methodSignature, @Advice.This(optional = true) Object instance,
			@Advice.AllArguments Object... parameters) {
		final Field[] fields = instance != null
				? JavaInstrumentationAdviceAbstractToolbox.declaredFieldsInNameOrder(instance.getClass())
				: new Field[0];
		final Object[] attributes = new Object[fields.length];
		if (instance != null) {
			for (int i = 0; i < fields.length; i++) {
				if (java.lang.reflect.Modifier.isStatic(fields[i].getModifiers())) {
					continue;
				}
				try {
					fields[i].setAccessible(true);
					attributes[i] = fields[i].get(instance);
				} catch (InaccessibleObjectException | IllegalAccessException | SecurityException
						| IllegalArgumentException | NullPointerException | ExceptionInInitializerError e) {
					continue;
				}
			}
		}
		JavaInstrumentationAdviceCommandSystemToolbox.checkCommandSystemInteraction("execute", declaringTypeName,
				methodName, methodSignature, attributes, parameters, instance);
	}
}
