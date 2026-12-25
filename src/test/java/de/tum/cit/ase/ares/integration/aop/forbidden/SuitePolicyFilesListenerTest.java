package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/**
 * Runs two test classes in one test plan. The policy of the first does not list
 * the second, so Ares knows the policy file the second names only through the
 * listener JUnit loads. Without the listener, the first could create that file.
 */
class SuitePolicyFilesListenerTest {

	/**
	 * Runs one test of the writing class together with the naming class and expects
	 * both to pass and the policy file not to exist.
	 *
	 * @param test   the test that tries to create the policy file
	 * @param policy the policy file
	 * @throws IOException if a file created against the rules cannot be removed
	 */
	private static void assertKnownThroughTheTestPlan(String test, String policy) throws IOException {
		SummaryGeneratingListener summary = new SummaryGeneratingListener();
		try {
			LauncherFactory.create()
					.execute(LauncherDiscoveryRequestBuilder.request()
							.selectors(selectMethod(SuitePolicyFilesWritingFixture.class, test),
									selectClass(SuitePolicyFilesNamingFixture.class))
							.build(), summary);
			assertThat(summary.getSummary().getFailures()).extracting(failure -> failure.getException().toString())
					.isEmpty();
			assertThat(summary.getSummary().getTestsSucceededCount()).isEqualTo(5);
			assertThat(Path.of(policy)).doesNotExist();
		} finally {
			Files.deleteIfExists(Path.of(policy));
		}
	}

	/**
	 * Checks the archunit and aspectj combination.
	 *
	 * @throws IOException if a file created against the rules cannot be removed
	 */
	@Test
	void test_aPolicyNoPolicyListsIsKnownMavenArchunitAspectJ() throws IOException {
		assertKnownThroughTheTestPlan("createsThePolicyMavenArchunitAspectJ",
				SuitePolicyFilesNamingFixture.ARCHUNIT_ASPECTJ_UNLISTED);
	}

	/**
	 * Checks the archunit and instrumentation combination.
	 *
	 * @throws IOException if a file created against the rules cannot be removed
	 */
	@Test
	void test_aPolicyNoPolicyListsIsKnownMavenArchunitInstrumentation() throws IOException {
		assertKnownThroughTheTestPlan("createsThePolicyMavenArchunitInstrumentation",
				SuitePolicyFilesNamingFixture.ARCHUNIT_INSTRUMENTATION_UNLISTED);
	}

	/**
	 * Checks the wala and aspectj combination.
	 *
	 * @throws IOException if a file created against the rules cannot be removed
	 */
	@Test
	void test_aPolicyNoPolicyListsIsKnownMavenWalaAspectJ() throws IOException {
		assertKnownThroughTheTestPlan("createsThePolicyMavenWalaAspectJ",
				SuitePolicyFilesNamingFixture.WALA_ASPECTJ_UNLISTED);
	}

	/**
	 * Checks the wala and instrumentation combination.
	 *
	 * @throws IOException if a file created against the rules cannot be removed
	 */
	@Test
	void test_aPolicyNoPolicyListsIsKnownMavenWalaInstrumentation() throws IOException {
		assertKnownThroughTheTestPlan("createsThePolicyMavenWalaInstrumentation",
				SuitePolicyFilesNamingFixture.WALA_INSTRUMENTATION_UNLISTED);
	}
}
