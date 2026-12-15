package de.tum.cit.ase.ares.integration.testuser;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.both.TwoPresetsPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presetMerge.threads.ThreadQuotaPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.outside.BuildFilePenguin;

/**
 * Combines two presets, and a preset with the file, in every mode combination.
 * The merge policy names NO_EXTERNAL_ACCESS and SWING, so each grants a package
 * the other does not; the shared evidence policy with one annotation preset
 * shows each package denied without its preset. The thread cases add
 * THREAD_BASED_CONCURRENCY through the annotation.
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

	/** Without NO_EXTERNAL_ACCESS, java.util is denied, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.SWING })
	void withoutNoExternalAccessItsPackageIsDeniedArchunitAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Without SWING, javax.swing is denied, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void withoutSwingItsPackageIsDeniedArchunitAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/**
	 * Reading the build file stays denied although java.nio.file is granted,
	 * archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presets/outside")
	void whatNeitherPresetGrantsIsDeniedArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six threads of any class where the annotation preset names
	 * lambdas with four, so six lambda threads start, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theLargerThreadCountWinsArchunitAspectj() throws Exception {
		ThreadQuotaPenguin.start(6);
	}

	/**
	 * The seventh lambda thread is past the merged limit of six, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theSeventhThreadIsDeniedArchunitAspectj() throws Exception {
		ThreadQuotaPenguin.start(7);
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

	/**
	 * Without NO_EXTERNAL_ACCESS, java.util is denied, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.SWING })
	void withoutNoExternalAccessItsPackageIsDeniedArchunitInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Without SWING, javax.swing is denied, archunit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void withoutSwingItsPackageIsDeniedArchunitInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/**
	 * Reading the build file stays denied although java.nio.file is granted,
	 * archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presets/outside")
	void whatNeitherPresetGrantsIsDeniedArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six threads of any class where the annotation preset names
	 * lambdas with four, so six lambda threads start, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theLargerThreadCountWinsArchunitInstrumentation() throws Exception {
		ThreadQuotaPenguin.start(6);
	}

	/**
	 * The seventh lambda thread is past the merged limit of six, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theSeventhThreadIsDeniedArchunitInstrumentation() throws Exception {
		ThreadQuotaPenguin.start(7);
	}

	/** A package from each of two presets is usable, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presetMerge/both")
	void bothPresetsGrantWalaAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Without NO_EXTERNAL_ACCESS, java.util is denied, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.SWING })
	void withoutNoExternalAccessItsPackageIsDeniedWalaAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Without SWING, javax.swing is denied, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void withoutSwingItsPackageIsDeniedWalaAspectj() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/**
	 * Reading the build file stays denied although java.nio.file is granted, wala
	 * and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS + "presets/outside")
	void whatNeitherPresetGrantsIsDeniedWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six threads of any class where the annotation preset names
	 * lambdas with four, so six lambda threads start, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theLargerThreadCountWinsWalaAspectj() throws Exception {
		ThreadQuotaPenguin.start(6);
	}

	/**
	 * The seventh lambda thread is past the merged limit of six, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theSeventhThreadIsDeniedWalaAspectj() throws Exception {
		ThreadQuotaPenguin.start(7);
	}

	/** A package from each of two presets is usable, wala and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both")
	void bothPresetsGrantWalaInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/**
	 * Without NO_EXTERNAL_ACCESS, java.util is denied, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.SWING })
	void withoutNoExternalAccessItsPackageIsDeniedWalaInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/** Without SWING, javax.swing is denied, wala and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/both", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void withoutSwingItsPackageIsDeniedWalaInstrumentation() throws Exception {
		TwoPresetsPenguin.useBoth();
	}

	/**
	 * Reading the build file stays denied although java.nio.file is granted, wala
	 * and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presets/outside")
	void whatNeitherPresetGrantsIsDeniedWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The file allows six threads of any class where the annotation preset names
	 * lambdas with four, so six lambda threads start, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theLargerThreadCountWinsWalaInstrumentation() throws Exception {
		ThreadQuotaPenguin.start(6);
	}

	/**
	 * The seventh lambda thread is past the merged limit of six, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetMergeUser.yaml", withinPath = SUBJECTS
			+ "presetMerge/threads", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void theSeventhThreadIsDeniedWalaInstrumentation() throws Exception {
		ThreadQuotaPenguin.start(7);
	}
}
