package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

/**
 * Runs when a proxy selector has named the proxies for an address. The JDK then
 * connects to them, so Ares checks them here, on the thread that asked.
 */
public final class JavaInstrumentationChooseProxyMethodAdvice {

	/** Prevents creating instances. */
	private JavaInstrumentationChooseProxyMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationChooseProxyMethodAdvice"));
	}

	/**
	 * Leaves the JDK only the proxies it may connect to.
	 *
	 * @param chosen the proxies the selector names
	 */
	@Advice.OnMethodExit
	public static void onExit(@Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object chosen) {
		chosen = JavaInstrumentationAdviceNetworkSystemToolbox.allowedProxies(chosen);
	}
}
