package example.student;

import java.util.Arrays;
import java.util.stream.Collectors;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationCreateThreadMethodAdvice;
import de.tum.cit.ase.ares.testutilities.AspectJJoinPoints;

/**
 * Enters the thread check of either backend from a supervised frame, as if a
 * student called the given thread method with the given receiver and arguments.
 * No thread is started. Both backends are entered from one method, so a refusal
 * names the same student method in both. Under instrumentation a creation goes
 * through the advice the agent inserts, which reads the receiver's fields; a
 * manipulation goes to the toolbox without fields, as the call site does.
 */
public final class ThreadAdviceProbe {

	/** Prevents creating probe instances. */
	private ThreadAdviceProbe() {
	}

	/**
	 * Runs the thread check of one backend for one intercepted call.
	 *
	 * @param mode           the backend
	 * @param action         {@code create} or {@code manipulate}
	 * @param owner          the class declaring the method
	 * @param method         the method name
	 * @param parameterTypes its parameter types
	 * @param instance       the receiver, or null
	 * @param parameters     the arguments
	 */
	public static void check(AOPMode mode, String action, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object... parameters) {
		String signature = Arrays.stream(parameterTypes).map(Class::getName).collect(Collectors.joining(",", "(", ")"));
		if (mode == AOPMode.ASPECTJ) {
			JavaAspectJThreadSystemAdviceDefinitions.aspectOf().checkThreadSystemInteraction(action, AspectJJoinPoints
					.methodCall(ThreadAdviceProbe.class, owner, method, parameterTypes, instance, parameters),
					!"manipulate".equals(action));
		} else if ("manipulate".equals(action)) {
			JavaInstrumentationAdviceThreadSystemToolbox.checkThreadSystemInteraction(action, owner.getName(), method,
					signature, new Object[0], parameters, instance);
		} else {
			JavaInstrumentationCreateThreadMethodAdvice.onEnter(owner.getName(), method, signature, instance,
					parameters);
		}
	}
}
