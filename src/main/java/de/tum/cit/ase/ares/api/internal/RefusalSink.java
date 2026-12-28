package de.tum.cit.ase.ares.api.internal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * Collects the actions Ares refuses while one test runs, so a refusal the test
 * or the tested code catches can still be shown. A thread the test starts
 * inherits the sink. Once closed, a sink takes nothing more, so a thread left
 * running never adds to a later test. It needs no lock, so no code can hold
 * one.
 */
@API(status = Status.INTERNAL)
public final class RefusalSink {

	/** How many different refusals one test keeps. */
	private static final int CAPACITY = 20;

	/** How many texts describe a refusal: kind, action, target and message. */
	private static final int TEXTS = 4;

	/** Fills every place of a closed sink. No refusal equals it. */
	private static final String[] CLOSED = new String[TEXTS];

	/** The sink of the test that each thread belongs to, if any. */
	private static final InheritableThreadLocal<AtomicReferenceArray<String[]>> OF_THE_THREAD = new InheritableThreadLocal<>();

	/** The refusals, first come first kept, in types every class loader shares. */
	private final AtomicReferenceArray<String[]> refusals = new AtomicReferenceArray<>(CAPACITY);

	/** The sink the thread used before, as for a test run inside a test. */
	private final AtomicReferenceArray<String[]> outer = OF_THE_THREAD.get();

	/**
	 * Gives what the runtime checks read the sink of the calling thread from. It
	 * cannot replace a sink.
	 *
	 * @return gives the sink, or {@code null} if the thread belongs to no test
	 */
	public static Supplier<AtomicReferenceArray<String[]>> ofTheThread() {
		return OF_THE_THREAD::get;
	}

	/** Makes the calling thread, and each thread it makes, add to this sink. */
	public void use() {
		OF_THE_THREAD.set(refusals);
	}

	/**
	 * Notes that a refusal is shown as a failure, so it is not listed again.
	 *
	 * @param failure the refusal that is reported
	 */
	static void markAsFailure(SecurityViolationFeedback.Violation failure) {
		AtomicReferenceArray<String[]> sink = OF_THE_THREAD.get();
		String[] reported = { failure.kind(), failure.action(), failure.target(), failure.message() };
		for (int i = 0; sink != null && i < sink.length(); i++) {
			String[] refusal = sink.get(i);
			if (Arrays.equals(refusal, reported)) {
				sink.compareAndSet(i, refusal, Arrays.copyOf(refusal, TEXTS + 1));
			}
		}
	}

	/**
	 * Closes the sink for every thread, and gives the calling thread its earlier
	 * sink back if it still uses this one. A second call returns nothing.
	 *
	 * @return the refusals that are not shown as a failure
	 */
	public List<SecurityViolationFeedback.Violation> close() {
		if (OF_THE_THREAD.get() == refusals) {
			OF_THE_THREAD.set(outer);
		}
		List<SecurityViolationFeedback.Violation> caught = new ArrayList<>();
		for (int i = 0; i < CAPACITY; i++) {
			String[] refusal = refusals.getAndSet(i, CLOSED);
			if (refusal != null && refusal != CLOSED && refusal.length == TEXTS) {
				caught.add(new SecurityViolationFeedback.Violation(refusal[0], refusal[1], refusal[2], refusal[3]));
			}
		}
		return caught;
	}
}
