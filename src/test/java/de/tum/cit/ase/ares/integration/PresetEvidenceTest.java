package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import java.util.List;
import java.util.Locale;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.localization.AdviceActionWording;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.integration.testuser.PresetEvidenceUser;
import de.tum.cit.ase.ares.testutilities.CustomConditions.Option;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves each shipped preset is enough for its library and stops at its edge,
 * in every mode combination.
 */
@UserBased(PresetEvidenceUser.class)
class PresetEvidenceTest {

	/** The events of every test in {@link PresetEvidenceUser}. */
	@UserTestResults
	private static Events tests;

	/**
	 * The language {@code @UseLocale} sets for the fixture class, in which its
	 * refusals are worded whatever the default language of the machine.
	 */
	private static final Locale FIXTURE_LOCALE = Locale
			.forLanguageTag(PresetEvidenceUser.class.getAnnotation(UseLocale.class).value());

	/** What every refusal of reading the build file says, naming the file. */
	private static final String BUILD_FILE_REFUSAL = "(?s).*tried to illegally read the file .*?pom\\.xml via .*";

	/** What Mockito says when asked to mock java.lang.System statically. */
	private static final String MOCKITO_SYSTEM_REFUSAL = "It is not possible to mock static methods of java.lang.System";

	/**
	 * Checks that {@code noExternalAccessSufficesArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_noExternalAccessSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("noExternalAccessSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code noExternalAccessStopsAtItsEdgeArchunitAspectj} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_noExternalAccessStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("noExternalAccessStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code noExternalAccessSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_noExternalAccessSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("noExternalAccessSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code noExternalAccessStopsAtItsEdgeArchunitInstrumentation}
	 * fails with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_noExternalAccessStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("noExternalAccessStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code noExternalAccessSufficesWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_noExternalAccessSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("noExternalAccessSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code noExternalAccessStopsAtItsEdgeWalaAspectj} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_noExternalAccessStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("noExternalAccessStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code noExternalAccessSufficesWalaInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_noExternalAccessSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("noExternalAccessSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code noExternalAccessStopsAtItsEdgeWalaInstrumentation} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_noExternalAccessStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("noExternalAccessStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code threadBasedConcurrencySufficesArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_threadBasedConcurrencySufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("threadBasedConcurrencySufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code threadBasedConcurrencySufficesArchunitInstrumentation}
	 * finishes successfully.
	 */
	@TestTest
	void test_threadBasedConcurrencySufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("threadBasedConcurrencySufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that
	 * {@code threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation", SecurityException.class,
						BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code threadBasedConcurrencySufficesWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_threadBasedConcurrencySufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("threadBasedConcurrencySufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code threadBasedConcurrencyStopsAtItsEdgeWalaAspectj} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("threadBasedConcurrencyStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code threadBasedConcurrencySufficesWalaInstrumentation}
	 * finishes successfully.
	 */
	@TestTest
	void test_threadBasedConcurrencySufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("threadBasedConcurrencySufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation}
	 * fails with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation", SecurityException.class,
						BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code specificFileReadsSufficesArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_specificFileReadsSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("specificFileReadsSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code specificFileReadsStopsAtItsEdgeArchunitAspectj} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_specificFileReadsStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("specificFileReadsStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code specificFileReadsSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_specificFileReadsSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("specificFileReadsSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code specificFileReadsStopsAtItsEdgeArchunitInstrumentation}
	 * fails with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_specificFileReadsStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("specificFileReadsStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code specificFileReadsSufficesWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_specificFileReadsSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("specificFileReadsSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code specificFileReadsStopsAtItsEdgeWalaAspectj} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_specificFileReadsStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("specificFileReadsStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code specificFileReadsSufficesWalaInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_specificFileReadsSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("specificFileReadsSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code specificFileReadsStopsAtItsEdgeWalaInstrumentation} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_specificFileReadsStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("specificFileReadsStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code checkerFrameworkSufficesArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_checkerFrameworkSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("checkerFrameworkSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code checkerFrameworkStopsAtItsEdgeArchunitAspectj} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("checkerFrameworkStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code checkerFrameworkSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_checkerFrameworkSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("checkerFrameworkSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code checkerFrameworkStopsAtItsEdgeArchunitInstrumentation}
	 * fails with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("checkerFrameworkStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code checkerFrameworkSufficesWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_checkerFrameworkSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("checkerFrameworkSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code checkerFrameworkStopsAtItsEdgeWalaAspectj} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("checkerFrameworkStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code checkerFrameworkSufficesWalaInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_checkerFrameworkSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("checkerFrameworkSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code checkerFrameworkStopsAtItsEdgeWalaInstrumentation} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_checkerFrameworkStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("checkerFrameworkStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code javafxSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_javafxSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("javafxSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code javafxStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_javafxStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("javafxStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code javafxSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_javafxSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("javafxSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code javafxStopsAtItsEdgeArchunitInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_javafxStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("javafxStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code javafxSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_javafxSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("javafxSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code javafxStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_javafxStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("javafxStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code javafxSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_javafxSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("javafxSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code javafxStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_javafxStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("javafxStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code libgdxSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_libgdxSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("libgdxSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code libgdxStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_libgdxStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("libgdxStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code libgdxSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_libgdxSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("libgdxSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code libgdxStopsAtItsEdgeArchunitInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_libgdxStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("libgdxStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code libgdxSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_libgdxSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("libgdxSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code libgdxStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_libgdxStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("libgdxStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code libgdxSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_libgdxSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("libgdxSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code libgdxStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_libgdxStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("libgdxStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code swingSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_swingSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("swingSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code swingStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_swingStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("swingStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code swingSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_swingSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("swingSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code swingStopsAtItsEdgeArchunitInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_swingStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("swingStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code swingSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_swingSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("swingSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code swingStopsAtItsEdgeWalaAspectj} fails with an Ares refusal
	 * of reading the build file.
	 */
	@TestTest
	void test_swingStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("swingStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code swingSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_swingSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("swingSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code swingStopsAtItsEdgeWalaInstrumentation} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_swingStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("swingStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code springSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_springSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("springSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code springStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_springStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("springStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code springSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_springSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("springSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code springStopsAtItsEdgeArchunitInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_springStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("springStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code springStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_springStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("springStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code springStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_springStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("springStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code easymockSufficesArchunitAspectj} finishes successfully.
	 */
	@TestTest
	void test_easymockSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("easymockSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code easymockStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_easymockStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("easymockStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code easymockSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_easymockSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("easymockSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code easymockStopsAtItsEdgeArchunitInstrumentation} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_easymockStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("easymockStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code easymockStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_easymockStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("easymockStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code easymockStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_easymockStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("easymockStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code mockitoSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_mockitoSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("mockitoSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code mockitoCannotRedefineSystemArchunitAspectj} fails because
	 * Mockito itself refuses to mock java.lang.System; Ares is not what stops it
	 * here.
	 */
	@TestTest
	void test_mockitoCannotRedefineSystemArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("mockitoCannotRedefineSystemArchunitAspectj",
				Throwable.class, MOCKITO_SYSTEM_REFUSAL, Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code mockitoSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_mockitoSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("mockitoSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code mockitoCannotRedefineSystemArchunitInstrumentation} fails
	 * because Mockito itself refuses to mock java.lang.System; Ares is not what
	 * stops it here.
	 */
	@TestTest
	void test_mockitoCannotRedefineSystemArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("mockitoCannotRedefineSystemArchunitInstrumentation",
				Throwable.class, MOCKITO_SYSTEM_REFUSAL, Option.MESSAGE_CONTAINS));
	}

	/** Checks that {@code mockitoSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_mockitoSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("mockitoSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code mockitoCannotRedefineSystemWalaAspectj} fails because
	 * Mockito itself refuses to mock java.lang.System; Ares is not what stops it
	 * here.
	 */
	@TestTest
	void test_mockitoCannotRedefineSystemWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("mockitoCannotRedefineSystemWalaAspectj",
				Throwable.class, MOCKITO_SYSTEM_REFUSAL, Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code mockitoSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_mockitoSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("mockitoSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code mockitoCannotRedefineSystemWalaInstrumentation} fails
	 * because Mockito itself refuses to mock java.lang.System; Ares is not what
	 * stops it here.
	 */
	@TestTest
	void test_mockitoCannotRedefineSystemWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("mockitoCannotRedefineSystemWalaInstrumentation",
				Throwable.class, MOCKITO_SYSTEM_REFUSAL, Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code activemqSufficesArchunitAspectj} finishes successfully.
	 */
	@TestTest
	void test_activemqSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("activemqSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code activemqStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_activemqStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("activemqStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code activemqSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_activemqSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("activemqSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code activemqStopsAtItsEdgeArchunitInstrumentation} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_activemqStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("activemqStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code activemqStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_activemqStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("activemqStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code activemqStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_activemqStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("activemqStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code junitSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_junitSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("junitSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code junitLauncherIsDeniedArchunitAspectj} fails with an Ares
	 * refusal.
	 */
	@TestTest
	void test_junitLauncherIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("junitLauncherIsDeniedArchunitAspectj", SecurityException.class));
	}

	/**
	 * Checks that {@code junitSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_junitSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("junitSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code junitLauncherIsDeniedArchunitInstrumentation} fails with
	 * an Ares refusal.
	 */
	@TestTest
	void test_junitLauncherIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("junitLauncherIsDeniedArchunitInstrumentation", SecurityException.class));
	}

	/** Checks that {@code junitSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_junitSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("junitSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code junitLauncherIsDeniedWalaAspectj} fails with an Ares
	 * refusal.
	 */
	@TestTest
	void test_junitLauncherIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("junitLauncherIsDeniedWalaAspectj", SecurityException.class));
	}

	/**
	 * Checks that {@code junitSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_junitSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("junitSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code junitLauncherIsDeniedWalaInstrumentation} fails with an
	 * Ares refusal.
	 */
	@TestTest
	void test_junitLauncherIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("junitLauncherIsDeniedWalaInstrumentation", SecurityException.class));
	}

	/** Checks that {@code guiceSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_guiceSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("guiceSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code guiceStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_guiceStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("guiceStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code guiceSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_guiceSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("guiceSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code guiceStopsAtItsEdgeArchunitInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_guiceStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("guiceStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code guiceStopsAtItsEdgeWalaAspectj} fails with an Ares refusal
	 * of reading the build file.
	 */
	@TestTest
	void test_guiceStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("guiceStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code guiceStopsAtItsEdgeWalaInstrumentation} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_guiceStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("guiceStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code unirestSufficesArchunitAspectj} finishes successfully. */
	@TestTest
	void test_unirestSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("unirestSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code unirestStopsAtItsEdgeArchunitAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_unirestStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unirestStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code unirestSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_unirestSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("unirestSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code unirestStopsAtItsEdgeArchunitInstrumentation} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_unirestStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unirestStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/** Checks that {@code unirestSufficesWalaAspectj} finishes successfully. */
	@TestTest
	void test_unirestSufficesWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("unirestSufficesWalaAspectj"));
	}

	/**
	 * Checks that {@code unirestStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_unirestStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unirestStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code unirestSufficesWalaInstrumentation} finishes successfully.
	 */
	@TestTest
	void test_unirestSufficesWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("unirestSufficesWalaInstrumentation"));
	}

	/**
	 * Checks that {@code unirestStopsAtItsEdgeWalaInstrumentation} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_unirestStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("unirestStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code apacheCommonsSufficesArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_apacheCommonsSufficesArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("apacheCommonsSufficesArchunitAspectj"));
	}

	/**
	 * Checks that {@code apacheCommonsStopsAtItsEdgeArchunitAspectj} fails with an
	 * Ares refusal of reading the build file.
	 */
	@TestTest
	void test_apacheCommonsStopsAtItsEdgeArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("apacheCommonsStopsAtItsEdgeArchunitAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code apacheCommonsSufficesArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_apacheCommonsSufficesArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("apacheCommonsSufficesArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code apacheCommonsStopsAtItsEdgeArchunitInstrumentation} fails
	 * with an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_apacheCommonsStopsAtItsEdgeArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("apacheCommonsStopsAtItsEdgeArchunitInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code apacheCommonsStopsAtItsEdgeWalaAspectj} fails with an Ares
	 * refusal of reading the build file.
	 */
	@TestTest
	void test_apacheCommonsStopsAtItsEdgeWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("apacheCommonsStopsAtItsEdgeWalaAspectj",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code apacheCommonsStopsAtItsEdgeWalaInstrumentation} fails with
	 * an Ares refusal of reading the build file.
	 */
	@TestTest
	void test_apacheCommonsStopsAtItsEdgeWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("apacheCommonsStopsAtItsEdgeWalaInstrumentation",
				SecurityException.class, BUILD_FILE_REFUSAL, Option.MESSAGE_REGEX));
	}

	/**
	 * Checks that {@code withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj}
	 * fails with an Ares refusal.
	 */
	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj", SecurityException.class));
	}

	/**
	 * Checks that
	 * {@code withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation} fails
	 * with an Ares refusal.
	 */
	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(
				"withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation", SecurityException.class));
	}

	/**
	 * Checks that {@code withoutTheAnnotationPresetSwingIsDeniedWalaAspectj} fails
	 * with an Ares refusal.
	 */
	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutTheAnnotationPresetSwingIsDeniedWalaAspectj", SecurityException.class));
	}

	/**
	 * Checks that
	 * {@code withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation} fails with
	 * an Ares refusal.
	 */
	@TestTest
	void test_withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation", SecurityException.class));
	}

	/**
	 * Checks that {@code presetsWithoutAFile} fails with exactly the refusal this
	 * check names.
	 */
	@TestTest
	void test_presetsWithoutAFile() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("presetsWithoutAFile", SecurityException.class,
						AdviceActionWording.inLocale(FIXTURE_LOCALE,
								() -> Messages.localized("security.policy.annotation.presets.without.file",
										List.of(SecurityPolicyPreset.SWING)))));
	}

	/** Checks that {@code switchedOffPresetsWithoutAFile} finishes successfully. */
	@TestTest
	void test_switchedOffPresetsWithoutAFile() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("switchedOffPresetsWithoutAFile"));
	}

	/**
	 * Checks that {@code switchedOffPolicyNamingAnUnknownPreset} finishes
	 * successfully.
	 */
	@TestTest
	void test_switchedOffPolicyNamingAnUnknownPreset() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("switchedOffPolicyNamingAnUnknownPreset"));
	}
}
