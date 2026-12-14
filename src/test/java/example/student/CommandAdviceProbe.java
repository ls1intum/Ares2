package example.student;

import java.util.Arrays;
import java.util.stream.Collectors;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJCommandSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecuteCommandConstructorAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationExecuteCommandMethodAdvice;
import de.tum.cit.ase.ares.testutilities.AspectJJoinPoints;

/**
 * Enters the command check of either backend from a supervised frame, as if a
 * student called the given method with the given receiver and arguments.
 * Nothing is started. The method need not exist with that signature: the checks
 * read its class, name, parameter types, receiver and arguments. For
 * {@code Runtime.exec} and {@code ProcessBuilder.start} the name also decides
 * which argument or receiver field holds the command.
 */
public final class CommandAdviceProbe {

	/** The name a constructor has in a method signature. */
	private static final String CONSTRUCTOR = "<init>";

	/** Prevents creating probe instances. */
	private CommandAdviceProbe() {
	}

	/**
	 * Runs the command check of one backend for one intercepted call. Each element
	 * of {@code parameters} is one argument of the call, so a command line given as
	 * an array must be wrapped in an outer array.
	 *
	 * @param mode           the backend to run
	 * @param owner          the class that declares the intercepted method
	 * @param method         the name of the intercepted method, or {@code <init>}
	 *                       for a constructor
	 * @param parameterTypes the parameter types of the intercepted method
	 * @param instance       the receiver of the call, or null
	 * @param parameters     the arguments of the call
	 */
	public static void execute(AOPMode mode, Class<?> owner, String method, Class<?>[] parameterTypes, Object instance,
			Object[] parameters) {
		if (mode != AOPMode.INSTRUMENTATION) {
			JavaAspectJCommandSystemAdviceDefinitions.checkCommandSystemInteraction("execute", AspectJJoinPoints
					.methodCall(CommandAdviceProbe.class, owner, method, parameterTypes, instance, parameters));
		} else if (CONSTRUCTOR.equals(method)) {
			JavaInstrumentationExecuteCommandConstructorAdvice.onEnter(owner.getName(), parameters);
		} else {
			JavaInstrumentationExecuteCommandMethodAdvice.onEnter(owner.getName(), method,
					Arrays.stream(parameterTypes).map(Class::getTypeName).collect(Collectors.joining(",", "(", ")")),
					instance, parameters);
		}
	}
}
