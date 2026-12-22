package de.tum.cit.ase.ares.integration.testuser.subject.presets.threadBasedConcurrency;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Student code for the THREAD_BASED_CONCURRENCY preset. */
public final class ThreadBasedConcurrencyPenguin {

	/** Not instantiable. */
	private ThreadBasedConcurrencyPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static int use() throws Exception {
		Map<String, Integer> counts = new ConcurrentHashMap<>();
		Thread worker = new Thread(() -> counts.put("lambda", 1));
		worker.start();
		worker.join();
		Thread.sleep(1);
		int sum = List.of(1, 2, 3).parallelStream().mapToInt(Integer::intValue).sum();
		return counts.size() + sum;
	}
}
