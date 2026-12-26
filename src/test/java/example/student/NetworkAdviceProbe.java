package example.student;

import java.util.Arrays;
import java.util.stream.Collectors;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJNetworkSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceNetworkSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationConnectNetworkMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationReceiveNetworkMethodAdvice;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationSendNetworkMethodAdvice;
import de.tum.cit.ase.ares.testutilities.AspectJJoinPoints;

/**
 * Enters the network check of either backend from a supervised frame, as if a
 * student called the given network method with the given receiver and
 * arguments. Nothing is connected, sent or received. The method need not exist
 * with that signature: the decision reads only the declaring class, the name,
 * the receiver and the arguments, as long as no method is listed for special
 * treatment by name.
 */
public final class NetworkAdviceProbe {

	/** Prevents creating probe instances. */
	private NetworkAdviceProbe() {
	}

	/**
	 * Runs the network check of one backend for one intercepted call.
	 *
	 * @param mode           the backend to run
	 * @param action         the network action the call counts as
	 * @param owner          the class that declares the intercepted method
	 * @param method         the name of the intercepted method
	 * @param parameterTypes the parameter types of the intercepted method
	 * @param instance       the receiver of the call, or null
	 * @param parameters     the arguments of the call
	 */
	public static void check(AOPMode mode, String action, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object... parameters) {
		if (mode == AOPMode.INSTRUMENTATION) {
			checkInstrumentation(action, owner, method, parameterTypes, instance, parameters);
		} else {
			checkAspectJ(action, owner, method, parameterTypes, instance, parameters);
		}
	}

	/**
	 * Runs the instrumentation backend through the advice the agent would insert
	 * for the action, or through the toolbox for an action no advice exists for.
	 *
	 * @param action         the network action the call counts as
	 * @param owner          the class that declares the intercepted method
	 * @param method         the name of the intercepted method
	 * @param parameterTypes the parameter types of the intercepted method
	 * @param instance       the receiver of the call, or null
	 * @param parameters     the arguments of the call
	 */
	private static void checkInstrumentation(String action, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object[] parameters) {
		String signature = Arrays.stream(parameterTypes).map(Class::getName).collect(Collectors.joining(",", "(", ")"));
		switch (action) {
		case "connect" -> JavaInstrumentationConnectNetworkMethodAdvice.onEnter(owner.getName(), method, signature,
				instance, parameters);
		case "send" -> JavaInstrumentationSendNetworkMethodAdvice.onEnter(owner.getName(), method, signature, instance,
				parameters);
		case "receive" -> JavaInstrumentationReceiveNetworkMethodAdvice.onEnter(owner.getName(), method, signature,
				instance, parameters);
		default -> JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteraction(action, owner.getName(),
				method, signature, new Object[0], parameters, instance);
		}
	}

	/**
	 * Runs the AspectJ backend with a join point for the call.
	 *
	 * @param action         the network action the call counts as
	 * @param owner          the class that declares the intercepted method
	 * @param method         the name of the intercepted method
	 * @param parameterTypes the parameter types of the intercepted method
	 * @param instance       the receiver of the call, or null
	 * @param parameters     the arguments of the call
	 */
	private static void checkAspectJ(String action, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object[] parameters) {
		JavaAspectJNetworkSystemAdviceDefinitions.aspectOf().checkNetworkSystemInteraction(action, AspectJJoinPoints
				.methodCall(NetworkAdviceProbe.class, owner, method, parameterTypes, instance, parameters));
	}
}
