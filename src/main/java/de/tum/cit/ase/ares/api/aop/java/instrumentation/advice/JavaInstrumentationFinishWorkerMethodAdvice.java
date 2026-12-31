package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import net.bytebuddy.asm.Advice;

/**
 * Runs around the method with which a fork-join pool starts a worker. If Ares
 * withheld the worker, the pool goes on with those it has.
 */
public final class JavaInstrumentationFinishWorkerMethodAdvice {

	/** Prevents creating instances. */
	private JavaInstrumentationFinishWorkerMethodAdvice() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
				"security.instrumentation.utility.initialization", "JavaInstrumentationFinishWorkerMethodAdvice"));
	}

	/**
	 * Remembers which pool starts a worker, since its factory may return one of
	 * another pool.
	 *
	 * @param pool the pool
	 * @return the pool that was creating a worker on this thread before, or
	 *         {@code null}
	 */
	@Advice.OnMethodEnter
	public static Object onEnter(@Advice.This Object pool) {
		return JavaInstrumentationAdviceThreadSystemToolbox.swapCreatingPool(pool);
	}

	/**
	 * Drops the exception that withheld a worker. The pool has already taken back
	 * what it counted for the worker, as if the worker had ended at once, so it is
	 * told that the start worked.
	 *
	 * @param before  what {@link #onEnter} returned
	 * @param thrown  what the pool passes on, or {@code null}
	 * @param started whether the pool started a worker
	 */
	@Advice.OnMethodExit(onThrowable = Throwable.class)
	public static void onExit(@Advice.Enter Object before, @Advice.Thrown(readOnly = false) Throwable thrown,
			@Advice.Return(readOnly = false) boolean started) {
		JavaInstrumentationAdviceThreadSystemToolbox.swapCreatingPool(before);
		if (JavaInstrumentationAdviceThreadSystemToolbox.isWorkerWithheld(thrown)) {
			thrown = null;
			started = true;
		}
	}
}
