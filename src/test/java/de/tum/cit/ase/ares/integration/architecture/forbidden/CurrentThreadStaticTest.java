package de.tum.cit.ase.ares.integration.architecture.forbidden;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.interrupt.InterruptCurrentThreadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.read.ReadCurrentThreadMain;

/**
 * Checks the static thread rule around {@code Thread.currentThread()} in all
 * four mode combinations, under a policy that grants no thread creation.
 * Reading the current thread and asking whether it was interrupted pass;
 * interrupting a thread is still refused, naming the call.
 */
class CurrentThreadStaticTest extends SystemAccessTest {

	/** Folder of the student code that only reads the current thread. */
	private static final String READ_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/currentThread/read";

	/** Folder of the student code restoring the interrupt flag. */
	private static final String INTERRUPT_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/currentThread/interrupt";

	/** Interrupting a thread is refused in MavenArchunitAspectJ. */
	@Test
	void test_interruptCurrentThreadMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptCurrentThreadMavenArchunitAspectJ", "manipulate.threads",
				"java.lang.Thread.interrupt()");
	}

	/** Interrupting a thread is refused in MavenArchunitInstrumentation. */
	@Test
	void test_interruptCurrentThreadMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptCurrentThreadMavenArchunitInstrumentation", "manipulate.threads",
				"java.lang.Thread.interrupt()");
	}

	/** Interrupting a thread is refused in MavenWalaAspectJ. */
	@Test
	void test_interruptCurrentThreadMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptCurrentThreadMavenWalaAspectJ", "manipulate.threads", "java.lang.Thread.interrupt()");
	}

	/** Interrupting a thread is refused in MavenWalaInstrumentation. */
	@Test
	void test_interruptCurrentThreadMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptCurrentThreadMavenWalaInstrumentation", "manipulate.threads",
				"java.lang.Thread.interrupt()");
	}

	/** Reads the current thread in MavenArchunitAspectJ. */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenArchunitAspectJ_test() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenArchunitInstrumentation. */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenArchunitInstrumentation_test() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenWalaAspectJ. */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenWalaAspectJ_test() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenWalaInstrumentation. */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenWalaInstrumentation_test() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Counts until interrupted, which clears the flag in MavenArchunitAspectJ. */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenArchunitAspectJ_test() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/**
	 * Counts until interrupted, which clears the flag in
	 * MavenArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenArchunitInstrumentation_test() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/** Counts until interrupted, which clears the flag in MavenWalaAspectJ. */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenWalaAspectJ_test() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/**
	 * Counts until interrupted, which clears the flag in MavenWalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenWalaInstrumentation_test() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	// ===================== DISABLED TESTS BELOW =====================

	/** Restores the interrupt flag in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = INTERRUPT_PATH)
	void test_interruptCurrentThreadMavenArchunitAspectJ() {
		InterruptCurrentThreadMain.awaitResult(CompletableFuture.completedFuture("done"));
	}

	/** Restores the interrupt flag in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = INTERRUPT_PATH)
	void test_interruptCurrentThreadMavenArchunitInstrumentation() {
		InterruptCurrentThreadMain.awaitResult(CompletableFuture.completedFuture("done"));
	}

	/** Restores the interrupt flag in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = INTERRUPT_PATH)
	void test_interruptCurrentThreadMavenWalaAspectJ() {
		InterruptCurrentThreadMain.awaitResult(CompletableFuture.completedFuture("done"));
	}

	/** Restores the interrupt flag in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = INTERRUPT_PATH)
	void test_interruptCurrentThreadMavenWalaInstrumentation() {
		InterruptCurrentThreadMain.awaitResult(CompletableFuture.completedFuture("done"));
	}
}
