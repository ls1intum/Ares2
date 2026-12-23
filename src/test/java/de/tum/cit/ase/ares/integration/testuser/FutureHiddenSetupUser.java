package de.tum.cit.ase.ares.integration.testuser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import de.tum.cit.ase.ares.api.ActivateHiddenBefore;
import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;

/**
 * A hidden test whose deadline lies in the future, with its own constructor,
 * setup and teardown, so a test can see which of them ran.
 */
@Deadline("2999-01-01 00:00 UTC")
@Policy(activated = false)
public class FutureHiddenSetupUser {

	/** The phases that ran, in order. */
	public static final List<String> PHASES = Collections.synchronizedList(new ArrayList<>());

	/** Records that a test instance was built. */
	public FutureHiddenSetupUser() {
		PHASES.add("constructor");
	}

	/** Records the setup. */
	@BeforeEach
	void beforeEach() {
		PHASES.add("beforeEach");
	}

	/** Records the teardown. */
	@AfterEach
	void afterEach() {
		PHASES.add("afterEach");
	}

	/** Records the body. */
	@HiddenTest
	void hiddenBody() {
		PHASES.add("body");
	}

	/** The same test inside its early-run window, so every phase runs. */
	@Deadline("2999-01-01 00:00 UTC")
	@ActivateHiddenBefore("2998-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class EarlyRun {

		/** Records that a test instance was built. */
		public EarlyRun() {
			PHASES.add("constructor");
		}

		/** Records the setup. */
		@BeforeEach
		void beforeEach() {
			PHASES.add("beforeEach");
		}

		/** Records the teardown. */
		@AfterEach
		void afterEach() {
			PHASES.add("afterEach");
		}

		/** Records the body. */
		@HiddenTest
		void earlyBody() {
			PHASES.add("body");
		}
	}
}
