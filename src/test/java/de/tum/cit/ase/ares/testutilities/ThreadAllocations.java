package de.tum.cit.ase.ares.testutilities;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;

/**
 * Measures how much memory the current thread allocates, so a test can show
 * that an action does not copy a large input.
 */
public final class ThreadAllocations {

	/** Prevents creating instances of this helper. */
	private ThreadAllocations() {
	}

	/**
	 * How many bytes the current thread allocates while an action runs. Switches
	 * the measurement on for that time when it is off, then restores the setting.
	 * Skips the test only when this Java runtime cannot measure it at all, and
	 * fails when a reading is negative, so an unmeasured run never passes.
	 *
	 * @param action the action to measure.
	 * @return the bytes it allocated
	 */
	public static long allocatedWhile(Runnable action) {
		ThreadMXBean bean = ManagementFactory.getThreadMXBean();
		Assumptions.assumeTrue(
				bean instanceof com.sun.management.ThreadMXBean measuring
						&& measuring.isThreadAllocatedMemorySupported(),
				"this Java runtime cannot measure what a thread allocates");
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) bean;
		boolean wasEnabled = threads.isThreadAllocatedMemoryEnabled();
		threads.setThreadAllocatedMemoryEnabled(true);
		try {
			long before = threads.getCurrentThreadAllocatedBytes();
			action.run();
			long after = threads.getCurrentThreadAllocatedBytes();
			Assertions.assertTrue(before >= 0 && after >= 0,
					"the allocation readings were " + before + " and " + after);
			return after - before;
		} finally {
			threads.setThreadAllocatedMemoryEnabled(wasEnabled);
		}
	}
}
