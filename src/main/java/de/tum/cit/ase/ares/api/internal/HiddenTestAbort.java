package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import org.opentest4j.TestAbortedException;

/**
 * An aborted hidden test: it keeps the aborted status, which only a
 * {@link TestAbortedException} can, and shows a fixed Ares message instead of
 * its reason.
 */
final class HiddenTestAbort extends TestAbortedException {

	/** Serialization identifier for the abort marker. */
	private static final long serialVersionUID = 1L;

	/** Creates an aborted result with the fixed message, no cause and no stack. */
	HiddenTestAbort() {
		super(localized("test_guard.hidden_test_aborted")); //$NON-NLS-1$
		setStackTrace(new StackTraceElement[0]);
	}
}
