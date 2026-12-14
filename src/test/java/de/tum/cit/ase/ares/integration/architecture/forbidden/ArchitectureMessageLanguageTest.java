package de.tum.cit.ase.ares.integration.architecture.forbidden;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Event;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;

/**
 * Checks that the architecture check reports in the language of each test, even
 * when a test in another language checked the same classes first. Each
 * language's probe runs in its own nested class, since a language is set per
 * class.
 */
class ArchitectureMessageLanguageTest extends SystemAccessTest {

	/** How an English refusal of student code begins. */
	private static final String STUDENT_REFUSAL_EN = ERR_SECURITY_EN + " (Reason: Student-Code;";

	/** How a German refusal of student code begins. */
	private static final String STUDENT_REFUSAL_DE = ERR_SECURITY_DE + " (Grund: Student-Code;";

	/** The student classes every probe checks, which run a command. */
	private static final String RUNTIME_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/commandSystem/execute/runtime";

	/**
	 * ArchUnit refuses the same classes in English and then in German, each time in
	 * the language of the test.
	 */
	@Test
	void archunitReportsInTheLanguageOfEachTestMavenArchunitAspectJ_test() {
		assertThat(refusalOf(EnglishProbes.class, "archunit")).startsWith(STUDENT_REFUSAL_EN);
		assertThat(refusalOf(GermanProbes.class, "archunit")).startsWith(STUDENT_REFUSAL_DE);
	}

	/**
	 * WALA refuses the same classes in English and then in German, each time in the
	 * language of the test.
	 */
	@Test
	void walaReportsInTheLanguageOfEachTestMavenWalaAspectJ_test() {
		assertThat(refusalOf(EnglishProbes.class, "wala")).startsWith(STUDENT_REFUSAL_EN);
		assertThat(refusalOf(GermanProbes.class, "wala")).startsWith(STUDENT_REFUSAL_DE);
	}

	/**
	 * Runs one disabled probe and returns the message of the refusal it failed
	 * with.
	 *
	 * @param probes     the class holding the probe
	 * @param methodName the probe's name
	 * @return the refusal's message
	 */
	private static String refusalOf(Class<?> probes, String methodName) {
		Events testEvents = EngineTestKit.engine("junit-jupiter")
				.configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
				.selectors(selectMethod(probes, methodName)).execute().testEvents();
		testEvents.assertStatistics(stats -> stats.failed(1).aborted(0).succeeded(0));
		Event failed = testEvents.failed().list().get(0);
		Throwable thrown = failed.getPayload(org.junit.platform.engine.TestExecutionResult.class)
				.flatMap(org.junit.platform.engine.TestExecutionResult::getThrowable).orElseThrow();
		assertThat(thrown).isInstanceOf(SecurityException.class);
		return thrown.getMessage();
	}

	/** Probes run in English. */
	@UseLocale("en")
	static class EnglishProbes {

		/** Lets ArchUnit check the command-running classes; does nothing itself. */
		@Disabled(SUBJECT_PROBE_REASON)
		@PublicTest
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = RUNTIME_PATH)
		void archunit() {
		}

		/** Lets WALA check the command-running classes; does nothing itself. */
		@Disabled(SUBJECT_PROBE_REASON)
		@PublicTest
		@Policy(value = WALA_ASPECTJ_POLICY, withinPath = RUNTIME_PATH)
		void wala() {
		}
	}

	/** Probes run in German. */
	@UseLocale("de")
	static class GermanProbes {

		/** Lets ArchUnit check the command-running classes; does nothing itself. */
		@Disabled(SUBJECT_PROBE_REASON)
		@PublicTest
		@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = RUNTIME_PATH)
		void archunit() {
		}

		/** Lets WALA check the command-running classes; does nothing itself. */
		@Disabled(SUBJECT_PROBE_REASON)
		@PublicTest
		@Policy(value = WALA_ASPECTJ_POLICY, withinPath = RUNTIME_PATH)
		void wala() {
		}
	}
}
