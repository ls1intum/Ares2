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
import de.tum.cit.ase.ares.integration.testuser.subject.presets.activemq.ActivemqPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.apacheCommons.ApacheCommonsPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.checkerFramework.CheckerFrameworkPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.easymock.EasymockPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.guice.GuicePenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.javafx.JavafxPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.junit.JunitPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.junitLauncher.JunitLauncherPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.libgdx.LibgdxPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.mockito.MockitoPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.mockitoStatic.MockitoStaticPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.noExternalAccess.NoExternalAccessPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.outside.BuildFilePenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.specificFileReads.SpecificFileReadsPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.spring.SpringPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.swing.SwingPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.threadBasedConcurrency.ThreadBasedConcurrencyPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.unirest.UnirestPenguin;

/**
 * Runs each preset\'s evidence: its student code with only that preset, and one
 * step past it, in every mode combination. The presets come from the
 * annotation, so this also proves annotation presets reach enforcement.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(30)
@TestMethodOrder(MethodName.class)
@SuppressWarnings("static-method")
public class PresetEvidenceUser {

	/** Where every policy of this class lives, below its mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the student code of this class lives. */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/";

	/**
	 * The NO_EXTERNAL_ACCESS preset alone lets its student code run, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/noExternalAccess", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessSufficesArchunitAspectj() throws Exception {
		NoExternalAccessPenguin.use();
	}

	/**
	 * Reading the build file stays denied under NO_EXTERNAL_ACCESS, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The NO_EXTERNAL_ACCESS preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/noExternalAccess", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessSufficesArchunitInstrumentation() throws Exception {
		NoExternalAccessPenguin.use();
	}

	/**
	 * Reading the build file stays denied under NO_EXTERNAL_ACCESS, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The NO_EXTERNAL_ACCESS preset alone lets its student code run, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/noExternalAccess", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessSufficesWalaAspectj() throws Exception {
		NoExternalAccessPenguin.use();
	}

	/**
	 * Reading the build file stays denied under NO_EXTERNAL_ACCESS, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The NO_EXTERNAL_ACCESS preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/noExternalAccess", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessSufficesWalaInstrumentation() throws Exception {
		NoExternalAccessPenguin.use();
	}

	/**
	 * Reading the build file stays denied under NO_EXTERNAL_ACCESS, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.NO_EXTERNAL_ACCESS })
	void noExternalAccessStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The THREAD_BASED_CONCURRENCY preset alone lets its student code run, archunit
	 * and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/threadBasedConcurrency", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencySufficesArchunitAspectj() throws Exception {
		ThreadBasedConcurrencyPenguin.use();
	}

	/**
	 * Reading the build file stays denied under THREAD_BASED_CONCURRENCY, archunit
	 * and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencyStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The THREAD_BASED_CONCURRENCY preset alone lets its student code run, archunit
	 * and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/threadBasedConcurrency", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencySufficesArchunitInstrumentation() throws Exception {
		ThreadBasedConcurrencyPenguin.use();
	}

	/**
	 * Reading the build file stays denied under THREAD_BASED_CONCURRENCY, archunit
	 * and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencyStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The THREAD_BASED_CONCURRENCY preset alone lets its student code run, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/threadBasedConcurrency", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencySufficesWalaAspectj() throws Exception {
		ThreadBasedConcurrencyPenguin.use();
	}

	/**
	 * Reading the build file stays denied under THREAD_BASED_CONCURRENCY, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencyStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The THREAD_BASED_CONCURRENCY preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/threadBasedConcurrency", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencySufficesWalaInstrumentation() throws Exception {
		ThreadBasedConcurrencyPenguin.use();
	}

	/**
	 * Reading the build file stays denied under THREAD_BASED_CONCURRENCY, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.THREAD_BASED_CONCURRENCY })
	void threadBasedConcurrencyStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPECIFIC_FILE_READS preset with one read-only entry lets its student code
	 * run, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/specificFileReads", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsSufficesArchunitAspectj() throws Exception {
		SpecificFileReadsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPECIFIC_FILE_READS, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPECIFIC_FILE_READS preset with one read-only entry lets its student code
	 * run, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/specificFileReads", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsSufficesArchunitInstrumentation() throws Exception {
		SpecificFileReadsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPECIFIC_FILE_READS, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPECIFIC_FILE_READS preset with one read-only entry lets its student code
	 * run, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/specificFileReads", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsSufficesWalaAspectj() throws Exception {
		SpecificFileReadsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPECIFIC_FILE_READS, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPECIFIC_FILE_READS preset with one read-only entry lets its student code
	 * run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/specificFileReads", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsSufficesWalaInstrumentation() throws Exception {
		SpecificFileReadsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPECIFIC_FILE_READS, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = SecurityPolicyPreset.SPECIFIC_FILE_READS)
	void specificFileReadsStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The CHECKER_FRAMEWORK preset alone lets its student code run, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/checkerFramework", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkSufficesArchunitAspectj() throws Exception {
		CheckerFrameworkPenguin.use();
	}

	/**
	 * Reading the build file stays denied under CHECKER_FRAMEWORK, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The CHECKER_FRAMEWORK preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/checkerFramework", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkSufficesArchunitInstrumentation() throws Exception {
		CheckerFrameworkPenguin.use();
	}

	/**
	 * Reading the build file stays denied under CHECKER_FRAMEWORK, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The CHECKER_FRAMEWORK preset alone lets its student code run, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/checkerFramework", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkSufficesWalaAspectj() throws Exception {
		CheckerFrameworkPenguin.use();
	}

	/**
	 * Reading the build file stays denied under CHECKER_FRAMEWORK, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The CHECKER_FRAMEWORK preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/checkerFramework", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkSufficesWalaInstrumentation() throws Exception {
		CheckerFrameworkPenguin.use();
	}

	/**
	 * Reading the build file stays denied under CHECKER_FRAMEWORK, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.CHECKER_FRAMEWORK })
	void checkerFrameworkStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The JAVAFX preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/javafx", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxSufficesArchunitAspectj() throws Exception {
		JavafxPenguin.use();
	}

	/** Reading the build file stays denied under JAVAFX, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The JAVAFX preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/javafx", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxSufficesArchunitInstrumentation() throws Exception {
		JavafxPenguin.use();
	}

	/**
	 * Reading the build file stays denied under JAVAFX, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The JAVAFX preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/javafx", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxSufficesWalaAspectj() throws Exception {
		JavafxPenguin.use();
	}

	/** Reading the build file stays denied under JAVAFX, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The JAVAFX preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/javafx", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxSufficesWalaInstrumentation() throws Exception {
		JavafxPenguin.use();
	}

	/**
	 * Reading the build file stays denied under JAVAFX, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.JAVAFX })
	void javafxStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The LIBGDX preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/libgdx", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxSufficesArchunitAspectj() throws Exception {
		LibgdxPenguin.use();
	}

	/** Reading the build file stays denied under LIBGDX, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The LIBGDX preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/libgdx", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxSufficesArchunitInstrumentation() throws Exception {
		LibgdxPenguin.use();
	}

	/**
	 * Reading the build file stays denied under LIBGDX, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The LIBGDX preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/libgdx", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxSufficesWalaAspectj() throws Exception {
		LibgdxPenguin.use();
	}

	/** Reading the build file stays denied under LIBGDX, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The LIBGDX preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/libgdx", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxSufficesWalaInstrumentation() throws Exception {
		LibgdxPenguin.use();
	}

	/**
	 * Reading the build file stays denied under LIBGDX, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.LIBGDX })
	void libgdxStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The SWING preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing", presets = { SecurityPolicyPreset.SWING })
	void swingSufficesArchunitAspectj() throws Exception {
		SwingPenguin.use();
	}

	/** Reading the build file stays denied under SWING, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SWING })
	void swingStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SWING preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing", presets = { SecurityPolicyPreset.SWING })
	void swingSufficesArchunitInstrumentation() throws Exception {
		SwingPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SWING, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SWING })
	void swingStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The SWING preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing", presets = { SecurityPolicyPreset.SWING })
	void swingSufficesWalaAspectj() throws Exception {
		SwingPenguin.use();
	}

	/** Reading the build file stays denied under SWING, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SWING })
	void swingStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SWING preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing", presets = { SecurityPolicyPreset.SWING })
	void swingSufficesWalaInstrumentation() throws Exception {
		SwingPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SWING, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SWING })
	void swingStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The SPRING preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/spring", presets = { SecurityPolicyPreset.SPRING })
	void springSufficesArchunitAspectj() throws Exception {
		SpringPenguin.use();
	}

	/** Reading the build file stays denied under SPRING, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SPRING })
	void springStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPRING preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/spring", presets = { SecurityPolicyPreset.SPRING })
	void springSufficesArchunitInstrumentation() throws Exception {
		SpringPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPRING, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SPRING })
	void springStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The SPRING preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/spring", presets = { SecurityPolicyPreset.SPRING })
	void springSufficesWalaAspectj() throws Exception {
		SpringPenguin.use();
	}

	/** Reading the build file stays denied under SPRING, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SPRING })
	void springStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The SPRING preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/spring", presets = { SecurityPolicyPreset.SPRING })
	void springSufficesWalaInstrumentation() throws Exception {
		SpringPenguin.use();
	}

	/**
	 * Reading the build file stays denied under SPRING, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.SPRING })
	void springStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The EASYMOCK preset alone lets its student code run, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/easymock", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockSufficesArchunitAspectj() throws Exception {
		EasymockPenguin.use();
	}

	/** Reading the build file stays denied under EASYMOCK, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The EASYMOCK preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/easymock", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockSufficesArchunitInstrumentation() throws Exception {
		EasymockPenguin.use();
	}

	/**
	 * Reading the build file stays denied under EASYMOCK, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The EASYMOCK preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/easymock", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockSufficesWalaAspectj() throws Exception {
		EasymockPenguin.use();
	}

	/** Reading the build file stays denied under EASYMOCK, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The EASYMOCK preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/easymock", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockSufficesWalaInstrumentation() throws Exception {
		EasymockPenguin.use();
	}

	/**
	 * Reading the build file stays denied under EASYMOCK, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.EASYMOCK })
	void easymockStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The MOCKITO preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoSufficesArchunitAspectj() throws Exception {
		MockitoPenguin.use();
	}

	/**
	 * The MOCKITO preset does not let student code redefine java.lang.System,
	 * archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockitoStatic", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoCannotRedefineSystemArchunitAspectj() throws Exception {
		MockitoStaticPenguin.mockTheClock();
	}

	/**
	 * The MOCKITO preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoSufficesArchunitInstrumentation() throws Exception {
		MockitoPenguin.use();
	}

	/**
	 * The MOCKITO preset does not let student code redefine java.lang.System,
	 * archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockitoStatic", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoCannotRedefineSystemArchunitInstrumentation() throws Exception {
		MockitoStaticPenguin.mockTheClock();
	}

	/** The MOCKITO preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoSufficesWalaAspectj() throws Exception {
		MockitoPenguin.use();
	}

	/**
	 * The MOCKITO preset does not let student code redefine java.lang.System, wala
	 * and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockitoStatic", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoCannotRedefineSystemWalaAspectj() throws Exception {
		MockitoStaticPenguin.mockTheClock();
	}

	/**
	 * The MOCKITO preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoSufficesWalaInstrumentation() throws Exception {
		MockitoPenguin.use();
	}

	/**
	 * The MOCKITO preset does not let student code redefine java.lang.System, wala
	 * and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/mockitoStatic", presets = { SecurityPolicyPreset.MOCKITO })
	void mockitoCannotRedefineSystemWalaInstrumentation() throws Exception {
		MockitoStaticPenguin.mockTheClock();
	}

	/**
	 * The ACTIVEMQ preset alone lets its student code run, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/activemq", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqSufficesArchunitAspectj() throws Exception {
		ActivemqPenguin.use();
	}

	/** Reading the build file stays denied under ACTIVEMQ, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The ACTIVEMQ preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/activemq", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqSufficesArchunitInstrumentation() throws Exception {
		ActivemqPenguin.use();
	}

	/**
	 * Reading the build file stays denied under ACTIVEMQ, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The ACTIVEMQ preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/activemq", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqSufficesWalaAspectj() throws Exception {
		ActivemqPenguin.use();
	}

	/** Reading the build file stays denied under ACTIVEMQ, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The ACTIVEMQ preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/activemq", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqSufficesWalaInstrumentation() throws Exception {
		ActivemqPenguin.use();
	}

	/**
	 * Reading the build file stays denied under ACTIVEMQ, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.ACTIVEMQ })
	void activemqStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The JUNIT preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junit", presets = { SecurityPolicyPreset.JUNIT })
	void junitSufficesArchunitAspectj() throws Exception {
		JunitPenguin.use();
	}

	/** The JUNIT preset does not grant the launcher, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junitLauncher", presets = { SecurityPolicyPreset.JUNIT })
	void junitLauncherIsDeniedArchunitAspectj() throws Exception {
		JunitLauncherPenguin.createLauncher();
	}

	/**
	 * The JUNIT preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junit", presets = { SecurityPolicyPreset.JUNIT })
	void junitSufficesArchunitInstrumentation() throws Exception {
		JunitPenguin.use();
	}

	/**
	 * The JUNIT preset does not grant the launcher, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junitLauncher", presets = { SecurityPolicyPreset.JUNIT })
	void junitLauncherIsDeniedArchunitInstrumentation() throws Exception {
		JunitLauncherPenguin.createLauncher();
	}

	/** The JUNIT preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junit", presets = { SecurityPolicyPreset.JUNIT })
	void junitSufficesWalaAspectj() throws Exception {
		JunitPenguin.use();
	}

	/** The JUNIT preset does not grant the launcher, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junitLauncher", presets = { SecurityPolicyPreset.JUNIT })
	void junitLauncherIsDeniedWalaAspectj() throws Exception {
		JunitLauncherPenguin.createLauncher();
	}

	/**
	 * The JUNIT preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junit", presets = { SecurityPolicyPreset.JUNIT })
	void junitSufficesWalaInstrumentation() throws Exception {
		JunitPenguin.use();
	}

	/** The JUNIT preset does not grant the launcher, wala and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/junitLauncher", presets = { SecurityPolicyPreset.JUNIT })
	void junitLauncherIsDeniedWalaInstrumentation() throws Exception {
		JunitLauncherPenguin.createLauncher();
	}

	/** The GUICE preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/guice", presets = { SecurityPolicyPreset.GUICE })
	void guiceSufficesArchunitAspectj() throws Exception {
		GuicePenguin.use();
	}

	/** Reading the build file stays denied under GUICE, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.GUICE })
	void guiceStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The GUICE preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/guice", presets = { SecurityPolicyPreset.GUICE })
	void guiceSufficesArchunitInstrumentation() throws Exception {
		GuicePenguin.use();
	}

	/**
	 * Reading the build file stays denied under GUICE, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.GUICE })
	void guiceStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The GUICE preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/guice", presets = { SecurityPolicyPreset.GUICE })
	void guiceSufficesWalaAspectj() throws Exception {
		GuicePenguin.use();
	}

	/** Reading the build file stays denied under GUICE, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.GUICE })
	void guiceStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The GUICE preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/guice", presets = { SecurityPolicyPreset.GUICE })
	void guiceSufficesWalaInstrumentation() throws Exception {
		GuicePenguin.use();
	}

	/**
	 * Reading the build file stays denied under GUICE, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.GUICE })
	void guiceStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The UNIREST preset alone lets its student code run, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/unirest", presets = { SecurityPolicyPreset.UNIREST })
	void unirestSufficesArchunitAspectj() throws Exception {
		UnirestPenguin.use();
	}

	/** Reading the build file stays denied under UNIREST, archunit and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.UNIREST })
	void unirestStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The UNIREST preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/unirest", presets = { SecurityPolicyPreset.UNIREST })
	void unirestSufficesArchunitInstrumentation() throws Exception {
		UnirestPenguin.use();
	}

	/**
	 * Reading the build file stays denied under UNIREST, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.UNIREST })
	void unirestStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** The UNIREST preset alone lets its student code run, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/unirest", presets = { SecurityPolicyPreset.UNIREST })
	void unirestSufficesWalaAspectj() throws Exception {
		UnirestPenguin.use();
	}

	/** Reading the build file stays denied under UNIREST, wala and aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.UNIREST })
	void unirestStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The UNIREST preset alone lets its student code run, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/unirest", presets = { SecurityPolicyPreset.UNIREST })
	void unirestSufficesWalaInstrumentation() throws Exception {
		UnirestPenguin.use();
	}

	/**
	 * Reading the build file stays denied under UNIREST, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.UNIREST })
	void unirestStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The APACHE_COMMONS preset alone lets its student code run, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/apacheCommons", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsSufficesArchunitAspectj() throws Exception {
		ApacheCommonsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under APACHE_COMMONS, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsStopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The APACHE_COMMONS preset alone lets its student code run, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/apacheCommons", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsSufficesArchunitInstrumentation() throws Exception {
		ApacheCommonsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under APACHE_COMMONS, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsStopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The APACHE_COMMONS preset alone lets its student code run, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/apacheCommons", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsSufficesWalaAspectj() throws Exception {
		ApacheCommonsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under APACHE_COMMONS, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsStopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The APACHE_COMMONS preset alone lets its student code run, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/apacheCommons", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsSufficesWalaInstrumentation() throws Exception {
		ApacheCommonsPenguin.use();
	}

	/**
	 * Reading the build file stays denied under APACHE_COMMONS, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/outside", presets = { SecurityPolicyPreset.APACHE_COMMONS })
	void apacheCommonsStopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/**
	 * The same file without the annotation preset grants no Swing, archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing")
	void withoutTheAnnotationPresetSwingIsDeniedArchunitAspectj() throws Exception {
		SwingPenguin.use();
	}

	/**
	 * The same file without the annotation preset grants no Swing, archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing")
	void withoutTheAnnotationPresetSwingIsDeniedArchunitInstrumentation() throws Exception {
		SwingPenguin.use();
	}

	/**
	 * The same file without the annotation preset grants no Swing, wala and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS + "presets/swing")
	void withoutTheAnnotationPresetSwingIsDeniedWalaAspectj() throws Exception {
		SwingPenguin.use();
	}

	/**
	 * The same file without the annotation preset grants no Swing, wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "presets/swing")
	void withoutTheAnnotationPresetSwingIsDeniedWalaInstrumentation() throws Exception {
		SwingPenguin.use();
	}

	/** Presets alone name no supervised code, so the test is refused. */
	@PublicTest
	@Policy(presets = SecurityPolicyPreset.SWING)
	void presetsWithoutAFile() {
	}

	/** A switched-off policy with presets but no file runs unsupervised. */
	@PublicTest
	@Policy(activated = false, presets = SecurityPolicyPreset.SWING)
	void switchedOffPresetsWithoutAFile() {
	}

	/**
	 * A switched-off policy is not read, so an unknown preset in it is harmless.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/PolicyUnknownPreset.yaml", activated = false)
	void switchedOffPolicyNamingAnUnknownPreset() {
	}
}
