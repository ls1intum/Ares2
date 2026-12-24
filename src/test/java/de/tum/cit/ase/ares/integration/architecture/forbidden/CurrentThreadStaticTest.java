package de.tum.cit.ase.ares.integration.architecture.forbidden;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.testkit.engine.EngineTestKit;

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

	/**
	 * Student code that only asks about its own thread passes.
	 *
	 * @param probe the probe in this class
	 */
	@ParameterizedTest
	@ValueSource(strings = { "test_readCurrentThreadMavenArchunitAspectJ",
			"test_readCurrentThreadMavenArchunitInstrumentation", "test_readCurrentThreadMavenWalaAspectJ",
			"test_readCurrentThreadMavenWalaInstrumentation", "test_stopWhenInterruptedMavenArchunitAspectJ",
			"test_stopWhenInterruptedMavenArchunitInstrumentation", "test_stopWhenInterruptedMavenWalaAspectJ",
			"test_stopWhenInterruptedMavenWalaInstrumentation" })
	void askingAboutTheOwnThreadIsAllowed_test(String probe) {
		EngineTestKit.engine("junit-jupiter")
				.configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
				.selectors(selectMethod(CurrentThreadStaticTest.class, probe)).execute().testEvents()
				.assertStatistics(stats -> stats.failed(0).aborted(0).succeeded(1));
	}

	/**
	 * Interrupting a thread is refused by the thread rule, even the current one.
	 *
	 * @param probe the probe in this class
	 */
	@ParameterizedTest
	@ValueSource(strings = { "test_interruptCurrentThreadMavenArchunitAspectJ",
			"test_interruptCurrentThreadMavenArchunitInstrumentation", "test_interruptCurrentThreadMavenWalaAspectJ",
			"test_interruptCurrentThreadMavenWalaInstrumentation" })
	void interruptingAThreadIsRefused_test(String probe) {
		executeTestAndExpectSecurityException(CurrentThreadStaticTest.class, probe, "manipulate.threads",
				"java.lang.Thread.interrupt()");
	}

	// ===================== DISABLED TESTS BELOW =====================

	/** Reads the current thread in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenArchunitAspectJ() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenArchunitInstrumentation() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenWalaAspectJ() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Reads the current thread in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_readCurrentThreadMavenWalaInstrumentation() {
		Assertions.assertTrue(ReadCurrentThreadMain.readsTheSameThreadTwice());
	}

	/** Counts until interrupted, which clears the flag in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenArchunitAspectJ() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/**
	 * Counts until interrupted, which clears the flag in
	 * MavenArchunitInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenArchunitInstrumentation() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/** Counts until interrupted, which clears the flag in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenWalaAspectJ() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

	/**
	 * Counts until interrupted, which clears the flag in MavenWalaInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = READ_PATH)
	void test_stopWhenInterruptedMavenWalaInstrumentation() {
		Thread.currentThread().interrupt();
		Assertions.assertEquals(0, ReadCurrentThreadMain.countUntilInterrupted(5));
		Assertions.assertEquals(5, ReadCurrentThreadMain.countUntilInterrupted(5));
	}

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
