package de.tum.cit.ase.ares.integration.architecture.forbidden;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.interrupt.InterruptCurrentThreadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.other.InterruptOtherThreadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.currentThread.read.ReadCurrentThreadMain;

/**
 * Checks the static thread rule around {@code Thread.currentThread()} in all
 * four mode combinations, under a policy that grants no thread creation.
 * Reading the current thread, asking whether it was interrupted and
 * interrupting it pass; interrupting another thread is refused, naming the
 * call.
 */
class CurrentThreadStaticTest extends SystemAccessTest {

	/** Folder of the student code that only reads the current thread. */
	private static final String READ_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/currentThread/read";

	/** Folder of the student code interrupting a thread it was handed. */
	private static final String OTHER_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/currentThread/other";

	/** Folder of the student code restoring the interrupt flag. */
	private static final String INTERRUPT_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/currentThread/interrupt";

	/** Interrupting another thread is refused in MavenArchunitAspectJ. */
	@Test
	void test_interruptOtherThreadMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptOtherThreadMavenArchunitAspectJ", "manipulate.threads", "java.lang.Thread.interrupt()");
	}

	/** Interrupting another thread is refused in MavenArchunitInstrumentation. */
	@Test
	void test_interruptOtherThreadMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptOtherThreadMavenArchunitInstrumentation", "manipulate.threads",
				"java.lang.Thread.interrupt()");
	}

	/** Interrupting another thread is refused in MavenWalaAspectJ. */
	@Test
	void test_interruptOtherThreadMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptOtherThreadMavenWalaAspectJ", "manipulate.threads", "java.lang.Thread.interrupt()");
	}

	/** Interrupting another thread is refused in MavenWalaInstrumentation. */
	@Test
	void test_interruptOtherThreadMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class,
				"test_interruptOtherThreadMavenWalaInstrumentation", "manipulate.threads",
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

	/**
	 * Restores the interrupt flag under a strict timeout in MavenArchunitAspectJ.
	 */
	@PublicTest
	@StrictTimeout(10)
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = INTERRUPT_PATH)
	void test_restoreInterruptFlagMavenArchunitAspectJ_test() {
		assertRestoresTheInterruptFlag();
	}

	/**
	 * Restores the interrupt flag under a strict timeout in
	 * MavenArchunitInstrumentation.
	 */
	@PublicTest
	@StrictTimeout(10)
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = INTERRUPT_PATH)
	void test_restoreInterruptFlagMavenArchunitInstrumentation_test() {
		assertRestoresTheInterruptFlag();
	}

	/** Restores the interrupt flag under a strict timeout in MavenWalaAspectJ. */
	@PublicTest
	@StrictTimeout(10)
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = INTERRUPT_PATH)
	void test_restoreInterruptFlagMavenWalaAspectJ_test() {
		assertRestoresTheInterruptFlag();
	}

	/**
	 * Restores the interrupt flag under a strict timeout in
	 * MavenWalaInstrumentation.
	 */
	@PublicTest
	@StrictTimeout(10)
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = INTERRUPT_PATH)
	void test_restoreInterruptFlagMavenWalaInstrumentation_test() {
		assertRestoresTheInterruptFlag();
	}

	/**
	 * Interrupts the waiting student code and expects its own exception and the
	 * flag it set again.
	 */
	private static void assertRestoresTheInterruptFlag() {
		CompletableFuture<String> pending = new CompletableFuture<>();
		Thread.currentThread().interrupt();
		Assertions.assertThrows(IllegalStateException.class, () -> InterruptCurrentThreadMain.awaitResult(pending));
		Assertions.assertTrue(Thread.interrupted());
	}

	// ===================== DISABLED TESTS BELOW =====================

	/** Interrupts another thread in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = OTHER_PATH)
	void test_interruptOtherThreadMavenArchunitAspectJ() {
		InterruptOtherThreadMain.interruptBoth(new Thread());
	}

	/** Interrupts another thread in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = OTHER_PATH)
	void test_interruptOtherThreadMavenArchunitInstrumentation() {
		InterruptOtherThreadMain.interruptBoth(new Thread());
	}

	/** Interrupts another thread in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = OTHER_PATH)
	void test_interruptOtherThreadMavenWalaAspectJ() {
		InterruptOtherThreadMain.interruptBoth(new Thread());
	}

	/** Interrupts another thread in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = OTHER_PATH)
	void test_interruptOtherThreadMavenWalaInstrumentation() {
		InterruptOtherThreadMain.interruptBoth(new Thread());
	}
}
