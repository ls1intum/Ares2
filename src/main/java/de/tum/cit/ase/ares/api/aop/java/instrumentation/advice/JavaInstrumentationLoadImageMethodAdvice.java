package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.lang.invoke.MethodHandles;

import net.bytebuddy.asm.Advice;

/**
 * Runs when the JDK hands an image to its loading threads. Ares loads a still
 * icon whose bytes the JDK has read already at once, so no thread starts for
 * it.
 */
public final class JavaInstrumentationLoadImageMethodAdvice {

	/** Prevents creating instances. */
	private JavaInstrumentationLoadImageMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationLoadImageMethodAdvice"));
	}

	/**
	 * Loads such an icon and then skips the JDK's method, which so reports that no
	 * thread took the image. The JDK then tells everyone still waiting for it that
	 * it failed, and after loading nobody is.
	 *
	 * @param image the image to load
	 * @return whether the JDK's method is skipped
	 */
	@Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
	public static boolean onEnter(@Advice.Argument(0) Object image) {
		return JavaInstrumentationAdviceThreadSystemToolbox.loadsJdkIconOnThisThread(MethodHandles.lookup(), image);
	}
}
