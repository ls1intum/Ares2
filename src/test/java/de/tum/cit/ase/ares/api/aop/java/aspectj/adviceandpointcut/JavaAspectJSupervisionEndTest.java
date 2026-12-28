package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;

/**
 * The AspectJ advice tells which threads go unchecked once a test has ended,
 * gives the reason for a refusal then, and stops its walk for Ares' own utility
 * reads at the first student frame.
 */
class JavaAspectJSupervisionEndTest {

	/** The package standing in for student code. */
	private static final String STUDENT_PACKAGE = "org.example";

	/** Leaves nothing armed for the next test class. */
	@AfterEach
	void resetSettings() {
		JavaAOPTestCaseSettings.reset();
	}

	/** A thread that tells whether it goes unchecked. */
	private static final class AskingThread extends Thread {

		/** What the check said on this thread. */
		private final AtomicBoolean unchecked = new AtomicBoolean();

		/** Creates a thread that inherits what the current one hands on. */
		AskingThread() {
			this(true);
		}

		/**
		 * Creates the thread.
		 *
		 * @param inherits whether it inherits what the current one hands on
		 */
		AskingThread(boolean inherits) {
			super(null, null, "asking", 0, inherits);
		}

		/** Asks the check. */
		@Override
		public void run() {
			unchecked.set(JavaAspectJAbstractAdviceDefinitions.isUncheckedOutsideASupervisedTest());
		}

		/**
		 * Starts the thread and waits for its answer.
		 *
		 * @return {@code true} if the thread is unchecked
		 * @throws InterruptedException if waiting for the thread is interrupted
		 */
		boolean goesUnchecked() throws InterruptedException {
			start();
			join();
			return unchecked.get();
		}
	}

	/**
	 * After a test, the thread that ended it goes unchecked and one created before
	 * does not, and a refusal names the ended test as its reason.
	 */
	@Test
	void onlyTheEndingThreadGoesUncheckedAfterTheTest() throws InterruptedException {
		JavaAOPTestCaseSettings.reset();
		AskingThread createdDuringTheTest = new AskingThread();
		assertFalse(JavaAspectJAbstractAdviceDefinitions.isUncheckedOutsideASupervisedTest());

		JavaAOPTestCaseSettings.endSupervision();

		assertTrue(JavaAspectJAbstractAdviceDefinitions.isUncheckedOutsideASupervisedTest());
		assertFalse(createdDuringTheTest.goesUnchecked());
		assertEquals(JavaAspectJAbstractAdviceDefinitions.localize("security.advice.denial.reason.test.ended"),
				JavaAspectJAbstractAdviceDefinitions.buildDenialReason("file", "read", true));
	}

	/**
	 * A thread the ending thread creates after the test goes unchecked, until the
	 * next test ends.
	 */
	@Test
	void threadCreatedAfterTheTestGoesUncheckedUntilTheNextEnd() throws InterruptedException {
		JavaAOPTestCaseSettings.endSupervision();
		AskingThread createdAfterTheTest = new AskingThread();
		AskingThread leftForTheNextTest = new AskingThread();

		assertTrue(createdAfterTheTest.goesUnchecked());
		JavaAOPTestCaseSettings.endSupervision();
		assertFalse(leftForTheNextTest.goesUnchecked());
	}

	/**
	 * While a test is still ahead, a refusal names the policy as its reason, since
	 * the allowances of the paused phase stay.
	 */
	@Test
	void refusalBeforeTheTestNamesThePolicy() {
		JavaAOPTestCaseSettings.reset();
		JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeRead", new String[0], "ARCHUNIT", "ASPECTJ");
		JavaAOPTestCaseSettings.pauseSupervision();

		assertTrue(JavaAspectJAbstractAdviceDefinitions.isUncheckedOutsideASupervisedTest());
		assertEquals(JavaAspectJAbstractAdviceDefinitions.localize("security.advice.denial.reason.no.rule.file"),
				JavaAspectJAbstractAdviceDefinitions.buildDenialReason("file", "read", true));
	}

	/** An unguarded phase leaves each thread unchecked that no phase made. */
	@Test
	void suspendedSupervisionLeavesThreadsOutsideAPhaseUnchecked() throws InterruptedException {
		AskingThread createdBefore = new AskingThread(false);
		JavaAOPTestCaseSettings.openPhase();
		JavaAOPTestCaseSettings.endSupervision();
		AskingThread createdBetween = new AskingThread();
		JavaAOPTestCaseSettings.suspendSupervision();

		assertTrue(JavaAspectJAbstractAdviceDefinitions.isUncheckedOutsideASupervisedTest());
		assertTrue(createdBefore.goesUnchecked());
		assertTrue(createdBetween.goesUnchecked());
		assertTrue(new AskingThread().goesUnchecked());
		assertTrue(new AskingThread(false).goesUnchecked());
	}

	/** A thread made during a phase stays checked in an unguarded one. */
	@Test
	void suspendedSupervisionKeepsThreadsOfAPhaseChecked() throws InterruptedException {
		JavaAOPTestCaseSettings.openPhase();
		AskingThread ofThePhase = new AskingThread();
		AskingThread withoutInheritance = new AskingThread(false);
		JavaAOPTestCaseSettings.endSupervision();
		JavaAOPTestCaseSettings.suspendSupervision();

		assertFalse(ofThePhase.goesUnchecked());
		assertFalse(withoutInheritance.goesUnchecked());
	}

	/**
	 * A utility read counts as Ares' own only if Ares called the utility and no
	 * student frame comes before it; the walk ends at that student frame.
	 */
	@Test
	void utilityReadCountsOnlyWithoutStudentCodeBeforeIt() {
		assertTrue(JavaAspectJAbstractAdviceDefinitions.isTrustedUtilityReadForAres(
				List.of("de.tum.cit.ase.ares.api.util.ProjectSourcesFinder", "de.tum.cit.ase.ares.api.ast.Probe")
						.iterator(),
				STUDENT_PACKAGE));
		assertFalse(JavaAspectJAbstractAdviceDefinitions
				.isTrustedUtilityReadForAres(Stream.iterate("org.example.Hog", name -> {
					throw new IllegalStateException("read past the first student frame");
				}).iterator(), STUDENT_PACKAGE));
	}
}
