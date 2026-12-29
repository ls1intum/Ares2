package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import net.bytebuddy.asm.Advice;

/**
 * Runs when a fork-join pool tried to start a worker. If Ares withheld the
 * worker, the pool goes on with those it has instead of losing a task.
 */
public final class JavaInstrumentationFinishWorkerMethodAdvice {

	/** Prevents creating instances. */
	private JavaInstrumentationFinishWorkerMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationFinishWorkerMethodAdvice"));
	}

	/**
	 * Drops the exception that withheld a worker. The pool has already taken back
	 * what it counted for the worker, as if the worker had ended at once, so it is
	 * told that the start worked.
	 *
	 * @param thrown  what the pool passes on, or {@code null}
	 * @param started whether the pool started a worker
	 */
	@Advice.OnMethodExit(onThrowable = Throwable.class)
	public static void onExit(@Advice.Thrown(readOnly = false) Throwable thrown,
			@Advice.Return(readOnly = false) boolean started) {
		if (JavaInstrumentationAdviceThreadSystemToolbox.isWorkerWithheld(thrown)) {
			thrown = null;
			started = true;
		}
	}
}
