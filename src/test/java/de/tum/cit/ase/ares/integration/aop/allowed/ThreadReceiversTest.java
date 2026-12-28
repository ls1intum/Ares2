package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ReceiverKindsMain;

/**
 * Checks that a thread, a pool, a thread factory or a publisher of the
 * supervised code counts each started thread once, by what it runs, and that
 * the next thread beyond the allowance is still refused.
 */
class ThreadReceiversTest {

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * Where the supervised subject's classes are.
	 */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/**
	 * A policy that allows a publisher by the classes of its threads, below a
	 * mode's folder.
	 */
	private static final String PUBLISHER_THREADS = "/PolicyPublisherThreads.yaml";

	/**
	 * The policy that allows each kind of thread, below a mode's folder.
	 */
	private static final String RECEIVERS = "/PolicyThreadReceivers.yaml";

	/**
	 * A policy that names no publisher, below a mode's folder.
	 */
	private static final String WITHOUT_PUBLISHER = "/PolicyCountedThreadOperations.yaml";

	/**
	 * Asserts that Ares refuses a call with a message naming the given text.
	 *
	 * @param executable the call
	 * @param named      a part of the message
	 */
	private static void assertRefused(Executable executable, String named) {
		SecurityException refusal = assertThrows(SecurityException.class, executable);
		assertTrue(String.valueOf(refusal.getMessage()).contains(named), refusal.getMessage());
	}

	/**
	 * A thread that keeps a supplier, tasks and another thread uses only the one
	 * unit of its own class. Its task is still checked, and so is a second thread.
	 */
	private static void threadWithFields() {
		assertRefused(ReceiverKindsMain::startAThreadWithFieldsAndAnUnlistedTask, "UnlistedTask");
		assertRefused(ReceiverKindsMain::startAThreadIgnoringItsTask, "UnlistedTask");
		assertDoesNotThrow(ReceiverKindsMain::startAThreadWithFields);
		assertRefused(ReceiverKindsMain::startAThreadWithFields, "KeepingThread");
	}

	/**
	 * A pool with two threads of its own runs three tasks. A fourth task is
	 * refused.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	private static void poolWithAThreadList() throws InterruptedException {
		assertEquals(3, ReceiverKindsMain.executeOnAPoolWithAThreadList(3));
		assertRefused(() -> ReceiverKindsMain.executeOnAPoolWithAThreadList(0), "PoolThread");
	}

	/**
	 * A pool with two threads of its own refuses a fourth task.
	 */
	private static void poolWithAThreadListBeyondItsLimit() {
		assertRefused(() -> ReceiverKindsMain.executeOnAPoolWithAThreadList(4), "CountedTask");
	}

	/**
	 * Only the value computed on another thread counts, and a second one is
	 * refused.
	 */
	private static void combinedFutures() {
		assertEquals(43, ReceiverKindsMain.combineTwoFutures());
		assertRefused(ReceiverKindsMain::combineTwoFutures, "CountedSupplier");
	}

	/**
	 * A pool with a named thread factory runs three tasks and refuses a fourth. The
	 * factory cannot start another task and is checked when it is asked directly.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	private static void namedFactory() throws InterruptedException {
		assertRefused(ReceiverKindsMain::askANamedFactory, "UnlistedTask");
		assertTrue(ReceiverKindsMain.executeWithANamedFactory(3, false));
		assertRefused(() -> ReceiverKindsMain.executeWithANamedFactory(1, false), "CountedTask");
	}

	/**
	 * A named thread factory that starts a task no allowance names is refused.
	 */
	private static void namedFactoryStartingAnotherTask() {
		assertRefused(() -> ReceiverKindsMain.executeWithANamedFactory(1, true), "UnlistedTask");
	}

	/**
	 * Two threads whose class overrides {@code start} use two units, and a third is
	 * refused.
	 */
	private static void overriddenStart() {
		assertDoesNotThrow(ReceiverKindsMain::startAnOverridingThread);
		assertDoesNotThrow(ReceiverKindsMain::startAnOverridingThread);
		assertRefused(ReceiverKindsMain::startAnOverridingThread, "OverridingThread");
	}

	/**
	 * A second thread started by an overridden {@code start} counts by its own
	 * task, and is refused if no allowance names it.
	 */
	private static void secondThreadInAnOverriddenStart() {
		assertDoesNotThrow(() -> ReceiverKindsMain.startAnOverridingThreadAnd(new CountedTask()));
		assertRefused(() -> ReceiverKindsMain.startAnOverridingThreadAnd(ReceiverKindsMain.unlistedTask()),
				"UnlistedTask");
	}

	/**
	 * An item reaches its consumer with the token for publishing. The fourth item
	 * beyond it is refused. An executor of the supervised code is still checked.
	 */
	private static void publishing() {
		assertRefused(ReceiverKindsMain::publishThroughAnOwnExecutor, "ConsumerTask");
		assertDoesNotThrow(() -> ReceiverKindsMain.publish(1));
		assertRefused(() -> ReceiverKindsMain.publishWithoutSubscribers(4), "SubmissionPublisher.submit");
	}

	/**
	 * A thread that changes its task while it starts is checked for the new one. An
	 * allowed one uses no further unit, so three threads start in all.
	 * Instrumentation only: AspectJ does not see the call through {@code super}.
	 */
	private static void swappedTask() {
		assertRefused(() -> ReceiverKindsMain.startAThreadSwappingItsTask(ReceiverKindsMain.unlistedTask()),
				"UnlistedTask");
		assertDoesNotThrow(() -> ReceiverKindsMain.startAThreadSwappingItsTask(new CountedTask()));
		assertDoesNotThrow(() -> ReceiverKindsMain.startAThreadSwappingItsTask(new CountedTask()));
		assertRefused(() -> ReceiverKindsMain.startAThreadSwappingItsTask(new CountedTask()), "CountedTask");
	}

	/**
	 * A task of another class that a thread gets while it starts uses a unit of its
	 * own entry, which allows one.
	 */
	private static void taskOfAnotherClass() {
		assertDoesNotThrow(ReceiverKindsMain::startAThreadGettingAnotherKindOfTask);
		assertRefused(ReceiverKindsMain::startAThreadGettingAnotherKindOfTask, "KeepingThread");
	}

	/**
	 * The same task counts when two classes of the thread override {@code start}.
	 */
	private static void startOverriddenTwice() {
		assertDoesNotThrow(ReceiverKindsMain::startAThreadOverridingStartTwice);
		assertRefused(ReceiverKindsMain::startAThreadOverridingStartTwice, "KeepingThread");
	}

	/**
	 * A policy that names the classes of a publisher's threads instead of its
	 * methods allows publishing, up to the numbers it gives.
	 */
	private static void publishingByThreadClasses() {
		assertDoesNotThrow(() -> ReceiverKindsMain.publish(1));
		assertDoesNotThrow(ReceiverKindsMain::offerAnItem);
		assertRefused(() -> ReceiverKindsMain.publish(20), "SubmissionPublisher");
	}

	/**
	 * The same policy allows a publisher with an executor of the supervised code.
	 */
	private static void ownExecutorByThreadClasses() {
		assertDoesNotThrow(ReceiverKindsMain::publishThroughAnOwnExecutor);
	}

	/**
	 * Under that policy a publisher starts no more subscribers than the entry of
	 * its task allows.
	 */
	private static void subscribingByThreadClasses() {
		assertDoesNotThrow(() -> ReceiverKindsMain.subscribeWithoutPublishing(9));
		assertRefused(() -> ReceiverKindsMain.subscribeWithoutPublishing(1), "ConsumerTask");
	}

	/**
	 * Each subscriber started without an item uses one unit of the token for
	 * publishing, and the fifth is refused.
	 */
	private static void subscribing() {
		assertDoesNotThrow(() -> ReceiverKindsMain.subscribeWithoutPublishing(4));
		assertRefused(() -> ReceiverKindsMain.subscribeWithoutPublishing(1), "SubmissionPublisher.submit");
	}

	/**
	 * The fields of a thread are not counted in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void threadFieldsAreNotCountedMavenArchunitAspectJ() {
		threadWithFields();
	}

	/**
	 * A pool's own threads are not counted with its tasks in ArchunitAspectJ.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRunsItsTasksMavenArchunitAspectJ() throws InterruptedException {
		poolWithAThreadList();
	}

	/**
	 * A pool refuses the task beyond the allowance in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRefusesAFourthTaskMavenArchunitAspectJ() {
		poolWithAThreadListBeyondItsLimit();
	}

	/**
	 * Combining two futures is not counted in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void combiningFuturesStartsNoThreadMavenArchunitAspectJ() {
		combinedFutures();
	}

	/**
	 * A named thread factory needs no entry of its own in ArchunitAspectJ.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryNeedsNoEntryMavenArchunitAspectJ() throws InterruptedException {
		namedFactory();
	}

	/**
	 * A named thread factory cannot start another task in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryStartsNoOtherTaskMavenArchunitAspectJ() {
		namedFactoryStartingAnotherTask();
	}

	/**
	 * A thread that overrides {@code start} counts once in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartCountsOnceMavenArchunitAspectJ() {
		overriddenStart();
	}

	/**
	 * A second thread in an overridden {@code start} counts in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartHidesNoThreadMavenArchunitAspectJ() {
		secondThreadInAnOverriddenStart();
	}

	/**
	 * Handing items to a consumer is part of publishing in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void publishingCoversTheDeliveryMavenArchunitAspectJ() {
		publishing();
	}

	/**
	 * Publishing to a consumer is refused without a token for it in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + WITHOUT_PUBLISHER, withinPath = WITHIN_PATH)
	void publishingRefusedWithoutTokenMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, () -> ReceiverKindsMain.publish(1));
	}

	/**
	 * The fields of a thread are not counted in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void threadFieldsAreNotCountedMavenArchunitInstrumentation() {
		threadWithFields();
	}

	/**
	 * A pool's own threads are not counted with its tasks in
	 * ArchunitInstrumentation.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRunsItsTasksMavenArchunitInstrumentation() throws InterruptedException {
		poolWithAThreadList();
	}

	/**
	 * A pool refuses the task beyond the allowance in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRefusesAFourthTaskMavenArchunitInstrumentation() {
		poolWithAThreadListBeyondItsLimit();
	}

	/**
	 * Combining two futures is not counted in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void combiningFuturesStartsNoThreadMavenArchunitInstrumentation() {
		combinedFutures();
	}

	/**
	 * A named thread factory needs no entry of its own in ArchunitInstrumentation.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryNeedsNoEntryMavenArchunitInstrumentation() throws InterruptedException {
		namedFactory();
	}

	/**
	 * A named thread factory cannot start another task in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryStartsNoOtherTaskMavenArchunitInstrumentation() {
		namedFactoryStartingAnotherTask();
	}

	/**
	 * A thread that overrides {@code start} counts once in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartCountsOnceMavenArchunitInstrumentation() {
		overriddenStart();
	}

	/**
	 * A second thread in an overridden {@code start} counts in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartHidesNoThreadMavenArchunitInstrumentation() {
		secondThreadInAnOverriddenStart();
	}

	/**
	 * Handing items to a consumer is part of publishing in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void publishingCoversTheDeliveryMavenArchunitInstrumentation() {
		publishing();
	}

	/**
	 * Publishing to a consumer is refused without a token for it in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + WITHOUT_PUBLISHER, withinPath = WITHIN_PATH)
	void publishingRefusedWithoutTokenMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, () -> ReceiverKindsMain.publish(1));
	}

	/**
	 * Subscribers use up the token for publishing in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void subscribersUseTheTokenMavenArchunitInstrumentation() {
		subscribing();
	}

	/**
	 * The fields of a thread are not counted in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void threadFieldsAreNotCountedMavenWalaAspectJ() {
		threadWithFields();
	}

	/**
	 * A pool's own threads are not counted with its tasks in WalaAspectJ.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRunsItsTasksMavenWalaAspectJ() throws InterruptedException {
		poolWithAThreadList();
	}

	/**
	 * A pool refuses the task beyond the allowance in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRefusesAFourthTaskMavenWalaAspectJ() {
		poolWithAThreadListBeyondItsLimit();
	}

	/**
	 * Combining two futures is not counted in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void combiningFuturesStartsNoThreadMavenWalaAspectJ() {
		combinedFutures();
	}

	/**
	 * A named thread factory needs no entry of its own in WalaAspectJ.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryNeedsNoEntryMavenWalaAspectJ() throws InterruptedException {
		namedFactory();
	}

	/**
	 * A named thread factory cannot start another task in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryStartsNoOtherTaskMavenWalaAspectJ() {
		namedFactoryStartingAnotherTask();
	}

	/**
	 * A thread that overrides {@code start} counts once in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartCountsOnceMavenWalaAspectJ() {
		overriddenStart();
	}

	/**
	 * A second thread in an overridden {@code start} counts in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartHidesNoThreadMavenWalaAspectJ() {
		secondThreadInAnOverriddenStart();
	}

	/**
	 * Handing items to a consumer is part of publishing in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + RECEIVERS, withinPath = WITHIN_PATH)
	void publishingCoversTheDeliveryMavenWalaAspectJ() {
		publishing();
	}

	/**
	 * Publishing to a consumer is refused without a token for it in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + WITHOUT_PUBLISHER, withinPath = WITHIN_PATH)
	void publishingRefusedWithoutTokenMavenWalaAspectJ() {
		assertThrows(SecurityException.class, () -> ReceiverKindsMain.publish(1));
	}

	/**
	 * The fields of a thread are not counted in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void threadFieldsAreNotCountedMavenWalaInstrumentation() {
		threadWithFields();
	}

	/**
	 * A pool's own threads are not counted with its tasks in WalaInstrumentation.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRunsItsTasksMavenWalaInstrumentation() throws InterruptedException {
		poolWithAThreadList();
	}

	/**
	 * A pool refuses the task beyond the allowance in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void ownPoolRefusesAFourthTaskMavenWalaInstrumentation() {
		poolWithAThreadListBeyondItsLimit();
	}

	/**
	 * Combining two futures is not counted in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void combiningFuturesStartsNoThreadMavenWalaInstrumentation() {
		combinedFutures();
	}

	/**
	 * A named thread factory needs no entry of its own in WalaInstrumentation.
	 *
	 * @throws InterruptedException if a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryNeedsNoEntryMavenWalaInstrumentation() throws InterruptedException {
		namedFactory();
	}

	/**
	 * A named thread factory cannot start another task in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void namedFactoryStartsNoOtherTaskMavenWalaInstrumentation() {
		namedFactoryStartingAnotherTask();
	}

	/**
	 * A thread that overrides {@code start} counts once in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartCountsOnceMavenWalaInstrumentation() {
		overriddenStart();
	}

	/**
	 * A second thread in an overridden {@code start} counts in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void overriddenStartHidesNoThreadMavenWalaInstrumentation() {
		secondThreadInAnOverriddenStart();
	}

	/**
	 * Handing items to a consumer is part of publishing in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void publishingCoversTheDeliveryMavenWalaInstrumentation() {
		publishing();
	}

	/**
	 * Publishing to a consumer is refused without a token for it in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + WITHOUT_PUBLISHER, withinPath = WITHIN_PATH)
	void publishingRefusedWithoutTokenMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, () -> ReceiverKindsMain.publish(1));
	}

	/**
	 * Subscribers use up the token for publishing in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void subscribersUseTheTokenMavenWalaInstrumentation() {
		subscribing();
	}

	/**
	 * Entries for the classes of its threads allow publishing in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowPublishingMavenArchunitAspectJ() {
		publishingByThreadClasses();
	}

	/**
	 * Such entries allow a publisher with an executor of its own in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowAnOwnExecutorMavenArchunitAspectJ() {
		ownExecutorByThreadClasses();
	}

	/**
	 * A thread that changes its task while it starts is checked again in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void swappedTaskIsCheckedMavenArchunitInstrumentation() {
		swappedTask();
	}

	/**
	 * Entries for the classes of its threads allow publishing in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowPublishingMavenArchunitInstrumentation() {
		publishingByThreadClasses();
	}

	/**
	 * Such entries allow a publisher with an executor of its own in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowAnOwnExecutorMavenArchunitInstrumentation() {
		ownExecutorByThreadClasses();
	}

	/**
	 * The entry of its task limits the subscribers of a publisher in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesLimitSubscribersMavenArchunitInstrumentation() {
		subscribingByThreadClasses();
	}

	/**
	 * Entries for the classes of its threads allow publishing in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowPublishingMavenWalaAspectJ() {
		publishingByThreadClasses();
	}

	/**
	 * Such entries allow a publisher with an executor of its own in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowAnOwnExecutorMavenWalaAspectJ() {
		ownExecutorByThreadClasses();
	}

	/**
	 * A thread that changes its task while it starts is checked again in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void swappedTaskIsCheckedMavenWalaInstrumentation() {
		swappedTask();
	}

	/**
	 * Entries for the classes of its threads allow publishing in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowPublishingMavenWalaInstrumentation() {
		publishingByThreadClasses();
	}

	/**
	 * Such entries allow a publisher with an executor of its own in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesAllowAnOwnExecutorMavenWalaInstrumentation() {
		ownExecutorByThreadClasses();
	}

	/**
	 * The entry of its task limits the subscribers of a publisher in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + PUBLISHER_THREADS, withinPath = WITHIN_PATH)
	void threadClassesLimitSubscribersMavenWalaInstrumentation() {
		subscribingByThreadClasses();
	}

	/**
	 * A task of another class counts by its own entry in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void taskOfAnotherClassCountsMavenArchunitInstrumentation() {
		taskOfAnotherClass();
	}

	/**
	 * A task of another class counts by its own entry in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void taskOfAnotherClassCountsMavenWalaInstrumentation() {
		taskOfAnotherClass();
	}

	/**
	 * A task counts by its own entry also below two overridden {@code start}
	 * methods, in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void startOverriddenTwiceCountsMavenArchunitInstrumentation() {
		startOverriddenTwice();
	}

	/**
	 * A task counts by its own entry also below two overridden {@code start}
	 * methods, in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + RECEIVERS, withinPath = WITHIN_PATH)
	void startOverriddenTwiceCountsMavenWalaInstrumentation() {
		startOverriddenTwice();
	}
}
