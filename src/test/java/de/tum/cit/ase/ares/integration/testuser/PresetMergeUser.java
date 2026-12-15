package de.tum.cit.ase.ares.integration.testuser;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.both.TwoPresetsPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.threads.FiveThreadsPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.outside.BuildFilePenguin;

/**
 * Combines two presets, and a preset with the file, in every mode combination.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(30)
@TestMethodOrder(MethodName.class)
@SuppressWarnings("static-method")
public class PresetMergeUser {

	/** Where every policy of this class lives, below its mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the student code of this class lives. */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/";

	/** A package from each of two presets is usable, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both")
	void bothPresetsGrantArchunitAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Reading the build file stays denied, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presets/outside")
	void whatNeitherPresetGrantsIsDeniedArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six lambda threads where the preset allows four, so five
	 * start, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetThreadMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads")
	void theLargerThreadCountWinsArchunitAspectj() throws Exception {
		FiveThreadsPenguin.startFive();
	}

	/**
	 * A package from each of two presets is usable, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both")
	void bothPresetsGrantArchunitInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Reading the build file stays denied, archunit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presets/outside")
	void whatNeitherPresetGrantsIsDeniedArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six lambda threads where the preset allows four, so five
	 * start, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetThreadMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads")
	void theLargerThreadCountWinsArchunitInstrumentation() throws Exception {
		FiveThreadsPenguin.startFive();
	}

	/** A package from each of two presets is usable, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presetMerge/both")
	void bothPresetsGrantWalaAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Reading the build file stays denied, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presets/outside")
	void whatNeitherPresetGrantsIsDeniedWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six lambda threads where the preset allows four, so five
	 * start, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetThreadMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads")
	void theLargerThreadCountWinsWalaAspectj() throws Exception {
		FiveThreadsPenguin.startFive();
	}

	/** A package from each of two presets is usable, wala and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both")
	void bothPresetsGrantWalaInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Reading the build file stays denied, wala and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presets/outside")
	void whatNeitherPresetGrantsIsDeniedWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six lambda threads where the preset allows four, so five
	 * start, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetThreadMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads")
	void theLargerThreadCountWinsWalaInstrumentation() throws Exception {
		FiveThreadsPenguin.startFive();
	}
}
