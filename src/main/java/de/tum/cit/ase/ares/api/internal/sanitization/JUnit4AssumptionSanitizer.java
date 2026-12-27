package de.tum.cit.ase.ares.api.internal.sanitization;

import org.opentest4j.TestAbortedException;

/**
 * Reports a failed JUnit 4 assumption, which AssertJ's {@code assumeThat}
 * throws too, as JUnit's own abort, so the test is skipped and not failed.
 */
enum JUnit4AssumptionSanitizer implements SpecificThrowableSanitizer {
	/** The only instance. */
	INSTANCE;

	/**
	 * Says whether the failure is one of JUnit 4's own failed assumptions, never a
	 * subclass someone else wrote.
	 *
	 * @param t the failure.
	 * @return whether this sanitiser handles it.
	 */
	@Override
	public boolean canSanitize(Throwable t) {
		return ThrowableSets.JUNIT4_ASSUMPTIONS.contains(t.getClass());
	}

	/**
	 * Returns an abort with the assumption's message, stack and sanitised cause.
	 *
	 * @param t                  the failed assumption.
	 * @param messageTransformer what to do with the message.
	 * @return the abort to report.
	 */
	@Override
	public Throwable sanitize(Throwable t, MessageTransformer messageTransformer) {
		var info = ThrowableInfo.getEssentialInfosSafeFrom(t).sanitize();
		TestAbortedException abort = new TestAbortedException(messageTransformer.apply(info));
		SanitizationUtils.copyThrowableInfoSafe(info, abort);
		return abort;
	}
}
