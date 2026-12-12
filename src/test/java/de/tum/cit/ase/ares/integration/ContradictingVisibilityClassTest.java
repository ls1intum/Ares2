package de.tum.cit.ase.ares.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.ContradictingVisibilityClassUser;

/**
 * Checks that a policy entry contradicting a class's own {@code @Public} fails
 * the class once, as a {@link SecurityException} naming entry and annotation,
 * and that none of its tests runs.
 */
class ContradictingVisibilityClassTest {

	/** The class fails once and no test of it starts. */
	@Test
	void aContradictingEntryFailsTheClassOnce() {
		EngineExecutionResults results = EngineTestKit.engine("junit-jupiter")
				.selectors(selectClass(ContradictingVisibilityClassUser.class)).execute();
		Events failedClasses = results.containerEvents().failed();

		assertThat(results.testEvents().started().count()).isZero();
		assertThat(failedClasses.count()).isOne();
		Throwable failure = failedClasses.stream().findFirst().orElseThrow()
				.getRequiredPayload(TestExecutionResult.class).getThrowable().orElseThrow();
		assertThat(failure).isInstanceOf(SecurityException.class)
				.hasMessageStartingWith("Ares Security Error (Reason: Ares-Code; Stage: Execution): ")
				.hasMessageContaining("contradicts the annotation @Public on");
	}
}
