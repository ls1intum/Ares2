package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

/**
 * Runs when a JDK method has accepted a connection. It decides nothing and only
 * lets Ares remember the connection, so that using it later is checked against
 * the host and port the code listens on.
 */
public final class JavaInstrumentationAcceptNetworkMethodAdvice {

	/** Prevents creating instances. */
	private JavaInstrumentationAcceptNetworkMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationAcceptNetworkMethodAdvice"));
	}

	/**
	 * Hands over what the JDK method was given and what it returns. One of them is
	 * the accepted connection.
	 *
	 * @param returned   the returned value, or {@code null}
	 * @param parameters the arguments
	 */
	@Advice.OnMethodExit
	public static void onExit(@Advice.Return(typing = Assigner.Typing.DYNAMIC) Object returned,
			@Advice.AllArguments Object... parameters) {
		JavaInstrumentationAdviceNetworkSystemToolbox.recordAcceptedConnection(parameters, returned);
	}
}
