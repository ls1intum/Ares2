package de.tum.cit.ase.ares.integration.aop.allowed;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.BatchChangingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.BatchForwardingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedCall;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ExecutingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.InlinePool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.PoolKindsMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.RepeatingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ReplacingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedCall;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedTask;

/**
 * Checks that a task counts once by its own class whatever kind of pool runs
 * it: a work-stealing pool, a pool the student wrote, or one with a thread per
 * task. Ares compiles for Java 17, so what came later is called by reflection.
 */
class ThreadPoolKindsTest {

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/** The policy that allows three tasks of each kind and one step. */
	private static final String POLICY = "/PolicyCountedThreadOperations.yaml";

	/**
	 * Asserts that Ares refuses the call, directly or as the cause of the failure,
	 * with a message naming the given text.
	 *
	 * @param executable the call
	 * @param named      a part of the refusal message
	 */
	private static void assertRefused(Executable executable, String named) {
		Throwable cause = Assertions.assertThrows(Throwable.class, executable);
		while (cause != null && !(cause instanceof SecurityException)) {
			cause = cause.getCause();
		}
		Assertions.assertNotNull(cause, "expected a SecurityException");
		Assertions.assertTrue(String.valueOf(cause.getMessage()).contains(named), cause.getMessage());
	}

	/**
	 * Calls a public method of the JDK by reflection and passes on what it throws.
	 *
	 * @param type      the name of the class or interface declaring it
	 * @param name      its name
	 * @param receiver  the receiver, or {@code null} for a static method
	 * @param parameter the type of its only parameter, or {@code null} for none
	 * @param argument  its argument, or {@code null}
	 * @return what it returns
	 */
	private static Object call(String type, String name, Object receiver, Class<?> parameter, Object argument) {
		try {
			Class<?> owner = Class.forName(type);
			Method method = parameter == null ? owner.getMethod(name) : owner.getMethod(name, parameter);
			return parameter == null ? method.invoke(receiver) : method.invoke(receiver, argument);
		} catch (InvocationTargetException thrown) {
			if (thrown.getCause() instanceof RuntimeException failure) {
				throw failure;
			}
			throw new IllegalStateException(thrown.getCause());
		} catch (ReflectiveOperationException unavailable) {
			throw new IllegalStateException(unavailable);
		}
	}

	/** Starts a counted task with {@code Thread.ofPlatform().start}. */
	private static void startWithPlatformBuilder() {
		call("java.lang.Thread$Builder", "start", call("java.lang.Thread", "ofPlatform", null, null, null),
				Runnable.class, new CountedTask());
	}

	/**
	 * Builds the JDK's pool with one thread per task.
	 *
	 * @param factory what makes the threads
	 * @return the pool
	 */
	private static ExecutorService threadPerTask(ThreadFactory factory) {
		return (ExecutorService) call("java.util.concurrent.Executors", "newThreadPerTaskExecutor", null,
				ThreadFactory.class, factory);
	}

	/**
	 * Builds the JDK's pool with one platform thread per task.
	 *
	 * @return the pool
	 */
	private static ExecutorService platformThreadPerTask() {
		return threadPerTask(factoryOf("ofPlatform"));
	}

	/**
	 * Builds a pool of two virtual threads.
	 *
	 * @return the pool
	 */
	private static ExecutorService poolOfVirtualThreads() {
		return Executors.newFixedThreadPool(2, factoryOf("ofVirtual"));
	}

	/**
	 * Returns the thread factory of one of the JDK's thread builders.
	 *
	 * @param kind {@code ofPlatform} or {@code ofVirtual}
	 * @return the factory
	 */
	private static ThreadFactory factoryOf(String kind) {
		return (ThreadFactory) call("java.lang.Thread$Builder", "factory",
				call("java.lang.Thread", kind, null, null, null), null, null);
	}

	/**
	 * A work-stealing pool runs a batch of three allowed tasks and refuses a fourth
	 * task in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfABatchOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs {@code invokeAny} on three allowed tasks and
	 * refuses a fourth task in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfInvokeAnyOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A step of a {@code CompletableFuture} runs with an entry for the class of its
	 * function in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stepOfAFutureNeedsOnlyItsOwnEntryMavenArchunitAspectJ() throws Exception {
		PoolKindsMain.thenAcceptAsync();
	}

	/**
	 * A pool the student wrote runs three submitted tasks and refuses a fourth in
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsASubmittedTaskOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote executes three tasks and refuses a fourth in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsAnExecutedTaskOnceMavenArchunitAspectJ() {
		Assertions.assertEquals(3, PoolKindsMain.execute(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.execute(new ExecutingPool(), 1), "CountedTask");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAll} for lists of its own:
	 * three tasks run and a fourth is refused in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAllMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAllForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAllForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAny} for lists of its own:
	 * it takes three tasks and refuses a fourth in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAnyMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAnyForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAnyForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAll} runs a batch of
	 * three tasks and refuses a fourth in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfABatchOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAny} takes three tasks
	 * and refuses a fourth in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfInvokeAnyOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAny(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote may pass the tasks of a batch on in a list of its
	 * own: three run and a fourth is refused in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolPassingACopyOnCountsEachTaskOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that hands a batch to another pool uses an allowance
	 * for each of the two in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void batchHandedToAnotherPoolCountsForBothMavenArchunitAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchForwardingPool(), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to a batch is
	 * refused in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToABatchIsRefusedMavenArchunitAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to the tasks of
	 * invokeAny is refused in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToInvokeAnyIsRefusedMavenArchunitAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that runs tasks at once takes three tasks and
	 * refuses a fourth in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void inlinePoolCountsASubmittedTaskOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new InlinePool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new InlinePool(), 1), "CountedCall");
	}

	/**
	 * A pool with one platform thread per task runs three tasks and refuses a
	 * fourth in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadPerTaskCountsOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(platformThreadPerTask(), 3));
		assertRefused(() -> PoolKindsMain.submit(platformThreadPerTask(), 1), "CountedCall");
	}

	/**
	 * A pool of two virtual threads runs three tasks and refuses a fourth in
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void poolOfVirtualThreadsCountsOnceMavenArchunitAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(poolOfVirtualThreads(), 3));
		assertRefused(() -> PoolKindsMain.submit(poolOfVirtualThreads(), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs a batch of three allowed tasks and refuses a fourth
	 * task in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfABatchOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs {@code invokeAny} on three allowed tasks and
	 * refuses a fourth task in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfInvokeAnyOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A step of a {@code CompletableFuture} runs with an entry for the class of its
	 * function in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stepOfAFutureNeedsOnlyItsOwnEntryMavenArchunitInstrumentation() throws Exception {
		PoolKindsMain.thenAcceptAsync();
	}

	/**
	 * A second step of a {@code CompletableFuture} exceeds the allowance, and the
	 * refusal names the class of its function in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondStepOfAFutureIsRefusedByItsFunctionMavenArchunitInstrumentation() throws Exception {
		PoolKindsMain.thenAcceptAsync();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A pool the student wrote runs three submitted tasks and refuses a fourth in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsASubmittedTaskOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote executes three tasks and refuses a fourth in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsAnExecutedTaskOnceMavenArchunitInstrumentation() {
		Assertions.assertEquals(3, PoolKindsMain.execute(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.execute(new ExecutingPool(), 1), "CountedTask");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAll} for lists of its own:
	 * three tasks run and a fourth is refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAllMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAllForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAllForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAny} for lists of its own:
	 * it takes three tasks and refuses a fourth in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAnyMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAnyForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAnyForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAll} runs a batch of
	 * three tasks and refuses a fourth in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfABatchOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAny} takes three tasks
	 * and refuses a fourth in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfInvokeAnyOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAny(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote may pass the tasks of a batch on in a list of its
	 * own: three run and a fourth is refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolPassingACopyOnCountsEachTaskOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that hands a batch to another pool uses an allowance
	 * for each of the two in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void batchHandedToAnotherPoolCountsForBothMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchForwardingPool(), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to a batch is
	 * refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToABatchIsRefusedMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to the tasks of
	 * invokeAny is refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToInvokeAnyIsRefusedMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a fourth task to a batch of three is
	 * refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingAFourthTaskIsRefusedMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new CountedCall(), 1), 3),
				"CountedCall");
	}

	/**
	 * A pool the student wrote that runs another batch than the one it was given is
	 * refused in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningAnotherBatchIsRefusedMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(false, new UnlistedCall(), 1), 1),
				"UnlistedCall");
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(false, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that runs a batch twice uses two allowances for each
	 * of its tasks in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningABatchTwiceCountsItTwiceMavenArchunitInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 2), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that runs tasks at once takes three tasks and
	 * refuses a fourth in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void inlinePoolCountsASubmittedTaskOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new InlinePool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new InlinePool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that runs each task twice uses two allowances for it
	 * in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningATaskTwiceCountsItTwiceMavenArchunitInstrumentation() {
		assertRefused(() -> PoolKindsMain.execute(new RepeatingPool(), 2), "CountedTask");
	}

	/**
	 * A pool the student wrote that runs a task no entry names is refused in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningAnotherTaskIsRefusedMavenArchunitInstrumentation() {
		assertRefused(() -> PoolKindsMain.execute(new ReplacingPool(), 1), "UnlistedTask");
	}

	/**
	 * A thread started with {@code Thread.ofPlatform().start} counts once: three
	 * run and a fourth is refused in ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadOfABuilderCountsOnceMavenArchunitInstrumentation() {
		for (int i = 0; i < 3; i++) {
			startWithPlatformBuilder();
		}
		assertRefused(ThreadPoolKindsTest::startWithPlatformBuilder, "CountedTask");
	}

	/**
	 * A pool with one platform thread per task runs three tasks and refuses a
	 * fourth in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadPerTaskCountsOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(platformThreadPerTask(), 3));
		assertRefused(() -> PoolKindsMain.submit(platformThreadPerTask(), 1), "CountedCall");
	}

	/**
	 * A pool with one thread per task whose factory gives a thread a task no entry
	 * names is refused in ArchunitInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void threadPerTaskWithAnotherTaskIsRefusedMavenArchunitInstrumentation() {
		assertRefused(() -> PoolKindsMain.submit(threadPerTask(ignored -> new Thread(new UnlistedTask())), 1),
				"UnlistedTask");
	}

	/**
	 * A pool of two virtual threads runs three tasks and refuses a fourth in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void poolOfVirtualThreadsCountsOnceMavenArchunitInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(poolOfVirtualThreads(), 3));
		assertRefused(() -> PoolKindsMain.submit(poolOfVirtualThreads(), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs a batch of three allowed tasks and refuses a fourth
	 * task in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfABatchOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs {@code invokeAny} on three allowed tasks and
	 * refuses a fourth task in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfInvokeAnyOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A step of a {@code CompletableFuture} runs with an entry for the class of its
	 * function in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void stepOfAFutureNeedsOnlyItsOwnEntryMavenWalaAspectJ() throws Exception {
		PoolKindsMain.thenAcceptAsync();
	}

	/**
	 * A pool the student wrote runs three submitted tasks and refuses a fourth in
	 * WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsASubmittedTaskOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote executes three tasks and refuses a fourth in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsAnExecutedTaskOnceMavenWalaAspectJ() {
		Assertions.assertEquals(3, PoolKindsMain.execute(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.execute(new ExecutingPool(), 1), "CountedTask");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAll} for lists of its own:
	 * three tasks run and a fourth is refused in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAllMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAllForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAllForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAny} for lists of its own:
	 * it takes three tasks and refuses a fourth in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAnyMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAnyForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAnyForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAll} runs a batch of
	 * three tasks and refuses a fourth in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfABatchOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAny} takes three tasks
	 * and refuses a fourth in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfInvokeAnyOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAny(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote may pass the tasks of a batch on in a list of its
	 * own: three run and a fourth is refused in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolPassingACopyOnCountsEachTaskOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that hands a batch to another pool uses an allowance
	 * for each of the two in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void batchHandedToAnotherPoolCountsForBothMavenWalaAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchForwardingPool(), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to a batch is
	 * refused in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToABatchIsRefusedMavenWalaAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to the tasks of
	 * invokeAny is refused in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToInvokeAnyIsRefusedMavenWalaAspectJ() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that runs tasks at once takes three tasks and
	 * refuses a fourth in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void inlinePoolCountsASubmittedTaskOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new InlinePool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new InlinePool(), 1), "CountedCall");
	}

	/**
	 * A pool with one platform thread per task runs three tasks and refuses a
	 * fourth in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadPerTaskCountsOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(platformThreadPerTask(), 3));
		assertRefused(() -> PoolKindsMain.submit(platformThreadPerTask(), 1), "CountedCall");
	}

	/**
	 * A pool of two virtual threads runs three tasks and refuses a fourth in
	 * WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void poolOfVirtualThreadsCountsOnceMavenWalaAspectJ() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(poolOfVirtualThreads(), 3));
		assertRefused(() -> PoolKindsMain.submit(poolOfVirtualThreads(), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs a batch of three allowed tasks and refuses a fourth
	 * task in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfABatchOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A work-stealing pool runs {@code invokeAny} on three allowed tasks and
	 * refuses a fourth task in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stealingPoolCountsEachTaskOfInvokeAnyOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(Executors.newWorkStealingPool(2), 3));
		assertRefused(() -> PoolKindsMain.submit(Executors.newWorkStealingPool(2), 1), "CountedCall");
	}

	/**
	 * A step of a {@code CompletableFuture} runs with an entry for the class of its
	 * function in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void stepOfAFutureNeedsOnlyItsOwnEntryMavenWalaInstrumentation() throws Exception {
		PoolKindsMain.thenAcceptAsync();
	}

	/**
	 * A second step of a {@code CompletableFuture} exceeds the allowance, and the
	 * refusal names the class of its function in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondStepOfAFutureIsRefusedByItsFunctionMavenWalaInstrumentation() throws Exception {
		PoolKindsMain.thenAcceptAsync();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A pool the student wrote runs three submitted tasks and refuses a fourth in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsASubmittedTaskOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote executes three tasks and refuses a fourth in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsAnExecutedTaskOnceMavenWalaInstrumentation() {
		Assertions.assertEquals(3, PoolKindsMain.execute(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.execute(new ExecutingPool(), 1), "CountedTask");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAll} for lists of its own:
	 * three tasks run and a fourth is refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAllMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAllForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAllForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote may have an {@code invokeAny} for lists of its own:
	 * it takes three tasks and refuses a fourth in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolTakesAListInItsOwnInvokeAnyMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAnyForLists(3));
		assertRefused(() -> PoolKindsMain.invokeAnyForLists(1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAll} runs a batch of
	 * three tasks and refuses a fourth in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfABatchOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that overrides {@code invokeAny} takes three tasks
	 * and refuses a fourth in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolCountsEachTaskOfInvokeAnyOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(1, PoolKindsMain.invokeAny(new ExecutingPool(), 3));
		assertRefused(() -> PoolKindsMain.invokeAny(new ExecutingPool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote may pass the tasks of a batch on in a list of its
	 * own: three run and a fourth is refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolPassingACopyOnCountsEachTaskOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 3));
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 1), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that hands a batch to another pool uses an allowance
	 * for each of the two in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void batchHandedToAnotherPoolCountsForBothMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchForwardingPool(), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to a batch is
	 * refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToABatchIsRefusedMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a task no entry names to the tasks of
	 * invokeAny is refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingATaskToInvokeAnyIsRefusedMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(true, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that adds a fourth task to a batch of three is
	 * refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolAddingAFourthTaskIsRefusedMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, new CountedCall(), 1), 3),
				"CountedCall");
	}

	/**
	 * A pool the student wrote that runs another batch than the one it was given is
	 * refused in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningAnotherBatchIsRefusedMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(false, new UnlistedCall(), 1), 1),
				"UnlistedCall");
		assertRefused(() -> PoolKindsMain.invokeAny(new BatchChangingPool(false, new UnlistedCall(), 1), 1),
				"UnlistedCall");
	}

	/**
	 * A pool the student wrote that runs a batch twice uses two allowances for each
	 * of its tasks in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningABatchTwiceCountsItTwiceMavenWalaInstrumentation() throws Exception {
		assertRefused(() -> PoolKindsMain.invokeAll(new BatchChangingPool(true, null, 2), 2), "CountedCall");
	}

	/**
	 * A pool the student wrote that runs tasks at once takes three tasks and
	 * refuses a fourth in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void inlinePoolCountsASubmittedTaskOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(new InlinePool(), 3));
		assertRefused(() -> PoolKindsMain.submit(new InlinePool(), 1), "CountedCall");
	}

	/**
	 * A pool the student wrote that runs each task twice uses two allowances for it
	 * in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningATaskTwiceCountsItTwiceMavenWalaInstrumentation() {
		assertRefused(() -> PoolKindsMain.execute(new RepeatingPool(), 2), "CountedTask");
	}

	/**
	 * A pool the student wrote that runs a task no entry names is refused in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownPoolRunningAnotherTaskIsRefusedMavenWalaInstrumentation() {
		assertRefused(() -> PoolKindsMain.execute(new ReplacingPool(), 1), "UnlistedTask");
	}

	/**
	 * A thread started with {@code Thread.ofPlatform().start} counts once: three
	 * run and a fourth is refused in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadOfABuilderCountsOnceMavenWalaInstrumentation() {
		for (int i = 0; i < 3; i++) {
			startWithPlatformBuilder();
		}
		assertRefused(ThreadPoolKindsTest::startWithPlatformBuilder, "CountedTask");
	}

	/**
	 * A pool with one platform thread per task runs three tasks and refuses a
	 * fourth in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void platformThreadPerTaskCountsOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(platformThreadPerTask(), 3));
		assertRefused(() -> PoolKindsMain.submit(platformThreadPerTask(), 1), "CountedCall");
	}

	/**
	 * A pool with one thread per task whose factory gives a thread a task no entry
	 * names is refused in WalaInstrumentation.
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void threadPerTaskWithAnotherTaskIsRefusedMavenWalaInstrumentation() {
		assertRefused(() -> PoolKindsMain.submit(threadPerTask(ignored -> new Thread(new UnlistedTask())), 1),
				"UnlistedTask");
	}

	/**
	 * A pool of two virtual threads runs three tasks and refuses a fourth in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@EnabledForJreRange(min = JRE.JAVA_21)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void poolOfVirtualThreadsCountsOnceMavenWalaInstrumentation() throws Exception {
		Assertions.assertEquals(3, PoolKindsMain.submit(poolOfVirtualThreads(), 3));
		assertRefused(() -> PoolKindsMain.submit(poolOfVirtualThreads(), 1), "CountedCall");
	}
}
