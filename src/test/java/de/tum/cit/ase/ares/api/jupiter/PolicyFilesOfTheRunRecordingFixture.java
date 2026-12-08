package de.tum.cit.ase.ares.api.jupiter;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * A test class that only {@link PolicyFilesOfTheRunTest} runs through a real
 * launcher. Its test records the policy files Ares would protect for it. It
 * names no policy and sits in its own file, so searching it finds nothing of
 * {@link PolicyFilesOfTheRunNotListedFixture}.
 */
class PolicyFilesOfTheRunRecordingFixture {

	/** What the test recorded, or null before it ran. */
	static volatile List<Path> recorded;

	/** Records the policy files Ares would protect for this class. */
	@Test
	void record() {
		recorded = PolicyFilesOfTheRun.namedWith(Optional.of(PolicyFilesOfTheRunRecordingFixture.class), List.of());
	}
}
