package de.tum.cit.ase.ares.integration.testuser;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Hidden;

/**
 * A hidden class whose early-run window, set in a policy the test writes just
 * before the run, closes while its test runs, so its shared setup runs inside
 * the window and its teardown after it.
 */
@Hidden
@Policy(value = ClosingWindowHiddenUser.POLICY, withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/helloWorld")
public class ClosingWindowHiddenUser {

	/** Where the test writes the policy before the run. */
	public static final String POLICY = "target/hidden-window/PolicyClosingWindow.yaml";

	/** The phases that ran, in order. */
	public static final List<String> PHASES = Collections.synchronizedList(new ArrayList<>());

	/** When the early-run window closes; the test sets it before the run. */
	public static volatile Instant closesAt = Instant.EPOCH;

	/** Records the shared setup. */
	@BeforeAll
	static void beforeAll() {
		PHASES.add("beforeAll");
	}

	/** Records the shared teardown. */
	@AfterAll
	static void afterAll() {
		PHASES.add("afterAll");
	}

	/**
	 * Records the body, then waits until the window has closed, so the teardown
	 * comes after it.
	 *
	 * @throws InterruptedException if the wait is interrupted.
	 */
	@Test
	void bodyOutlastsTheWindow() throws InterruptedException {
		PHASES.add("body");
		Duration left = Duration.between(Instant.now(), closesAt.plusMillis(1500));
		if (!left.isNegative()) {
			Thread.sleep(left.toMillis());
		}
	}
}
