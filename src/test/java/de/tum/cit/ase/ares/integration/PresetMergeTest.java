package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.finishedSuccessfully;
import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.PresetMergeUser;
import de.tum.cit.ase.ares.testutilities.CustomConditions.Option;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

/**
 * Proves that presets reach real enforcement: each of two presets grants a
 * package the other does not, the build file stays denied, and the merged
 * thread limit holds on both sides.
 */
@UserBased(PresetMergeUser.class)
class PresetMergeTest {

	/** The events of every test in {@link PresetMergeUser}. */
	@UserTestResults
	private static Events tests;

	/**
	 * Checks that {@code bothPresetsGrantArchunitAspectj} finishes successfully.
	 */
	@TestTest
	void test_bothPresetsGrantArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("bothPresetsGrantArchunitAspectj"));
	}

	/**
	 * Checks that {@code withoutNoExternalAccessItsPackageIsDeniedArchunitAspectj}
	 * fails with an Ares refusal naming ArrayList and List.
	 */
	@TestTest
	void test_withoutNoExternalAccessItsPackageIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutNoExternalAccessItsPackageIsDeniedArchunitAspectj", SecurityException.class,
						"tried to illegally import the forbidden classes java.util.ArrayList, java.util.List,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code withoutSwingItsPackageIsDeniedArchunitAspectj} fails with
	 * an Ares refusal naming DefaultListModel.
	 */
	@TestTest
	void test_withoutSwingItsPackageIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutSwingItsPackageIsDeniedArchunitAspectj", SecurityException.class,
						"tried to illegally import the forbidden class javax.swing.DefaultListModel,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code whatNeitherPresetGrantsIsDeniedArchunitAspectj} fails with
	 * an Ares refusal naming the file system access.
	 */
	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("whatNeitherPresetGrantsIsDeniedArchunitAspectj", SecurityException.class,
						"tried to illegally access the file system via java.nio.file.Files.readString",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code theLargerThreadCountWinsArchunitAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_theLargerThreadCountWinsArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("theLargerThreadCountWinsArchunitAspectj"));
	}

	/**
	 * Checks that {@code theSeventhThreadIsDeniedArchunitAspectj} fails with an
	 * Ares refusal naming the thread limit.
	 */
	@TestTest
	void test_theSeventhThreadIsDeniedArchunitAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("theSeventhThreadIsDeniedArchunitAspectj",
				SecurityException.class, "tried to illegally create the thread for a lambda", Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code bothPresetsGrantArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_bothPresetsGrantArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("bothPresetsGrantArchunitInstrumentation"));
	}

	/**
	 * Checks that
	 * {@code withoutNoExternalAccessItsPackageIsDeniedArchunitInstrumentation}
	 * fails with an Ares refusal naming ArrayList and List.
	 */
	@TestTest
	void test_withoutNoExternalAccessItsPackageIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutNoExternalAccessItsPackageIsDeniedArchunitInstrumentation",
						SecurityException.class,
						"tried to illegally import the forbidden classes java.util.ArrayList, java.util.List,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code withoutSwingItsPackageIsDeniedArchunitInstrumentation}
	 * fails with an Ares refusal naming DefaultListModel.
	 */
	@TestTest
	void test_withoutSwingItsPackageIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutSwingItsPackageIsDeniedArchunitInstrumentation", SecurityException.class,
						"tried to illegally import the forbidden class javax.swing.DefaultListModel,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code whatNeitherPresetGrantsIsDeniedArchunitInstrumentation}
	 * fails with an Ares refusal naming the file system access.
	 */
	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("whatNeitherPresetGrantsIsDeniedArchunitInstrumentation", SecurityException.class,
						"tried to illegally access the file system via java.nio.file.Files.readString",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code theLargerThreadCountWinsArchunitInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_theLargerThreadCountWinsArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				finishedSuccessfully("theLargerThreadCountWinsArchunitInstrumentation"));
	}

	/**
	 * Checks that {@code theSeventhThreadIsDeniedArchunitInstrumentation} fails
	 * with an Ares refusal naming the thread limit.
	 */
	@TestTest
	void test_theSeventhThreadIsDeniedArchunitInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("theSeventhThreadIsDeniedArchunitInstrumentation",
				SecurityException.class, "tried to illegally create the thread for a lambda", Option.MESSAGE_CONTAINS));
	}

	/** Checks that {@code bothPresetsGrantWalaAspectj} finishes successfully. */
	@TestTest
	void test_bothPresetsGrantWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("bothPresetsGrantWalaAspectj"));
	}

	/**
	 * Checks that {@code withoutNoExternalAccessItsPackageIsDeniedWalaAspectj}
	 * fails with an Ares refusal naming ArrayList and List.
	 */
	@TestTest
	void test_withoutNoExternalAccessItsPackageIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutNoExternalAccessItsPackageIsDeniedWalaAspectj", SecurityException.class,
						"tried to illegally import the forbidden classes java.util.ArrayList, java.util.List,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code withoutSwingItsPackageIsDeniedWalaAspectj} fails with an
	 * Ares refusal naming DefaultListModel.
	 */
	@TestTest
	void test_withoutSwingItsPackageIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutSwingItsPackageIsDeniedWalaAspectj", SecurityException.class,
						"tried to illegally import the forbidden class javax.swing.DefaultListModel,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code whatNeitherPresetGrantsIsDeniedWalaAspectj} fails with an
	 * Ares refusal naming the file system access.
	 */
	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("whatNeitherPresetGrantsIsDeniedWalaAspectj", SecurityException.class,
						"tried to illegally access the file system via java.nio.file.Files.readString",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code theLargerThreadCountWinsWalaAspectj} finishes
	 * successfully.
	 */
	@TestTest
	void test_theLargerThreadCountWinsWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("theLargerThreadCountWinsWalaAspectj"));
	}

	/**
	 * Checks that {@code theSeventhThreadIsDeniedWalaAspectj} fails with an Ares
	 * refusal naming the thread limit.
	 */
	@TestTest
	void test_theSeventhThreadIsDeniedWalaAspectj() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("theSeventhThreadIsDeniedWalaAspectj",
				SecurityException.class, "tried to illegally create the thread for a lambda", Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code bothPresetsGrantWalaInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_bothPresetsGrantWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("bothPresetsGrantWalaInstrumentation"));
	}

	/**
	 * Checks that
	 * {@code withoutNoExternalAccessItsPackageIsDeniedWalaInstrumentation} fails
	 * with an Ares refusal naming ArrayList and List.
	 */
	@TestTest
	void test_withoutNoExternalAccessItsPackageIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutNoExternalAccessItsPackageIsDeniedWalaInstrumentation", SecurityException.class,
						"tried to illegally import the forbidden classes java.util.ArrayList, java.util.List,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code withoutSwingItsPackageIsDeniedWalaInstrumentation} fails
	 * with an Ares refusal naming DefaultListModel.
	 */
	@TestTest
	void test_withoutSwingItsPackageIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("withoutSwingItsPackageIsDeniedWalaInstrumentation", SecurityException.class,
						"tried to illegally import the forbidden class javax.swing.DefaultListModel,",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code whatNeitherPresetGrantsIsDeniedWalaInstrumentation} fails
	 * with an Ares refusal naming the file system access.
	 */
	@TestTest
	void test_whatNeitherPresetGrantsIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith("whatNeitherPresetGrantsIsDeniedWalaInstrumentation", SecurityException.class,
						"tried to illegally access the file system via java.nio.file.Files.readString",
						Option.MESSAGE_CONTAINS));
	}

	/**
	 * Checks that {@code theLargerThreadCountWinsWalaInstrumentation} finishes
	 * successfully.
	 */
	@TestTest
	void test_theLargerThreadCountWinsWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, finishedSuccessfully("theLargerThreadCountWinsWalaInstrumentation"));
	}

	/**
	 * Checks that {@code theSeventhThreadIsDeniedWalaInstrumentation} fails with an
	 * Ares refusal naming the thread limit.
	 */
	@TestTest
	void test_theSeventhThreadIsDeniedWalaInstrumentation() {
		tests.assertThatEvents().haveExactly(1, testFailedWith("theSeventhThreadIsDeniedWalaInstrumentation",
				SecurityException.class, "tried to illegally create the thread for a lambda", Option.MESSAGE_CONTAINS));
	}
}
