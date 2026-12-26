package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.ThreadSystemContract;

/**
 * Runs the shared thread rules against this backend, plus the lookup the
 * instrumentation call site uses before it starts a thread.
 */
class JavaInstrumentationThreadSystemContractTest extends ThreadSystemContract {

	/** A task the lookup is tried on. */
	private static final class LookedUpTask implements Runnable {

		/** Does nothing; the task is never run. */
		@Override
		public void run() {
		}
	}

	/** Selects this backend. */
	@Override
	protected AOPMode threadMode() {
		return AOPMode.INSTRUMENTATION;
	}

	/** The lookup names the task class, or the thread class without a task. */
	@Test
	void theLookupNamesTheTaskOrTheThread() {
		Class<?>[] types = new Class<?>[] { Thread.class };
		assertThat((String) AdviceSettings.call(JavaInstrumentationAdviceThreadSystemToolbox.class,
				"resolveThreadClass", types, new Thread(new LookedUpTask()))).isEqualTo(LookedUpTask.class.getName());
		assertThat((String) AdviceSettings.call(JavaInstrumentationAdviceThreadSystemToolbox.class,
				"resolveThreadClass", types, new Thread())).isEqualTo(Thread.class.getName());
	}
}
