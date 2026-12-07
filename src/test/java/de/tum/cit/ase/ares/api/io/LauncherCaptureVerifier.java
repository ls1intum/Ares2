package de.tum.cit.ase.ares.api.io;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.ArrayList;
import java.util.List;

import org.junit.platform.engine.reporting.ReportEntry;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/**
 * Runs in a fresh Java process, started by {@link PermanentConsoleProcessTest}.
 * It runs Ares tests twice through a launcher that captures the output for its
 * report, so Ares sets up its permanent streams inside the first run. Both runs
 * must pass. Only the first run's report holds the output of a test without an
 * I/O manager, which is the documented limit. Exits with an error if a check
 * fails.
 */
public final class LauncherCaptureVerifier {

	/** Not to be created. */
	private LauncherCaptureVerifier() {
	}

	/**
	 * Runs the two launcher runs and checks them, then prints one line after both.
	 *
	 * @param arguments not used
	 */
	public static void main(String[] arguments) {
		List<String> first = run();
		List<String> second = run();
		if (!first.contains("launcher marker")) {
			throw new AssertionError("The first run's report misses the output: " + first);
		}
		if (second.contains("launcher marker")) {
			throw new AssertionError("The second run's report unexpectedly has the output: " + second);
		}
		System.out.println("after both launcher runs");
	}

	/**
	 * Runs the Ares tests once with output capture for the report.
	 *
	 * @return the captured standard output of each test, trimmed
	 */
	private static List<String> run() {
		LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
				.selectors(selectClass(StoredConsoleReferenceTest.CaptureFixture.class))
				.configurationParameter("junit.platform.output.capture.stdout", "true")
				.configurationParameter("junit.platform.output.capture.stderr", "true").build();
		SummaryGeneratingListener summary = new SummaryGeneratingListener();
		List<String> reported = new ArrayList<>();
		TestExecutionListener reports = new TestExecutionListener() {
			@Override
			public void reportingEntryPublished(TestIdentifier testIdentifier, ReportEntry entry) {
				entry.getKeyValuePairs().forEach((key, value) -> reported.add(value.trim()));
			}
		};
		LauncherFactory.create().execute(request, summary, reports);
		if (summary.getSummary().getTestsSucceededCount() != 2) {
			throw new AssertionError("A test failed: " + summary.getSummary().getFailures());
		}
		return reported;
	}
}
