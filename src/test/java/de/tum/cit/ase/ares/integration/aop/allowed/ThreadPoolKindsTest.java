package de.tum.cit.ase.ares.integration.aop.allowed;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.BatchChangingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.BatchForwardingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedCall;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ExecutingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.InlinePool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.PoolKindsMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.QueuedStepMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.RepeatingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ReplacingPool;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedCall;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedTask;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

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

	/** The policy that allows lambda expressions and one parallel operation. */
	private static final String POLICY_WITH_LAMBDAS = "/PolicyCountedThreadOperationsWithLambdas.yaml";

	/**
	 * A copy of {@link PoolKindsMain} compiled as an exercise with instrumentation
	 * compiles it. In the woven original the agent turns every method reference
	 * into a visible method, which hides how the JDK calls a plain one.
	 */
	private static Class<?> plainMain;

	/**
	 * Compiles and loads the plain copy.
	 *
	 * @param folder a folder for it
	 * @throws Exception if it cannot be compiled or loaded
	 */
	@BeforeAll
	static void compilePlainCopy(@TempDir Path folder) throws Exception {
		String original = PoolKindsMain.class.getName().replace('.', '/');
		String source = Files.readString(Path.of("src/test/java", original + ".java")).replace("PoolKindsMain",
				"PlainPoolKindsMain");
		Path classes = JavacFixtures.compileSourceTexts(folder,
				Map.of(original.replace("PoolKindsMain", "PlainPoolKindsMain") + ".java", source));
		try (URLClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() },
				ThreadPoolKindsTest.class.getClassLoader())) {
			plainMain = Class.forName(PoolKindsMain.class.getName().replace("PoolKindsMain", "PlainPoolKindsMain"),
					true, loader);
		}
	}

	/**
	 * Names a method of the plain copy without parameters.
	 *
	 * @param method the name of the method
	 * @return the call, which throws what the method throws
	 */
	private static Executable plain(String method) {
		return () -> {
			try {
				plainMain.getMethod(method).invoke(null);
			} catch (InvocationTargetException thrown) {
				throw thrown.getCause();
			}
		};
	}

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

	/**
	 * A second step of a {@code CompletableFuture} exceeds the allowance, and the
	 * refusal names the class of its function in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void secondStepOfAFutureIsRefusedByItsFunctionMavenArchunitAspectJ() throws Exception {
		PoolKindsMain.thenAcceptAsync();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * Each further step counts once by its function, so three allowed tasks cover
	 * two steps and not four in ArchunitAspectJ.
	 *
	 * @throws Exception if a step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void furtherStepsCountOnceByTheirFunctionMavenArchunitAspectJ() throws Exception {
		PoolKindsMain.runAfterOthers();
		assertRefused(PoolKindsMain::runAfterOthers, "CountedTask");
	}

	/**
	 * A time limit on a future needs an entry for the timer task, which the policy
	 * lacks, in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aTimeLimitOnAFutureNeedsItsOwnEntryMavenArchunitAspectJ() {
		assertRefused(PoolKindsMain::waitWithATimeLimit, "CompletableFuture$DelayedCompleter");
	}

	/**
	 * A parallel operation of a {@code ConcurrentHashMap} uses the one allowed
	 * parallel operation, while one that stays on the calling thread uses none, in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aMapOperationCountsAsAParallelOneMavenArchunitAspectJ() {
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(1));
		assertRefused(() -> PoolKindsMain.addUpAMap(1), "implicit-thread-op:parallel");
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
	}

	/**
	 * A task handed to a pool through a {@code CompletionService} counts by its
	 * class in ArchunitAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aCompletionServiceCountsItsTasksMavenArchunitAspectJ() throws Exception {
		PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 3);
		assertRefused(() -> PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 1),
				"CountedCall");
	}

	/**
	 * Each further step counts once by its function, so three allowed tasks cover
	 * two steps and not four in ArchunitInstrumentation.
	 *
	 * @throws Exception if a step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void furtherStepsCountOnceByTheirFunctionMavenArchunitInstrumentation() throws Exception {
		PoolKindsMain.runAfterOthers();
		assertRefused(PoolKindsMain::runAfterOthers, "CountedTask");
	}

	/**
	 * A time limit on a future needs an entry for the timer task, which the policy
	 * lacks, in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aTimeLimitOnAFutureNeedsItsOwnEntryMavenArchunitInstrumentation() {
		assertRefused(PoolKindsMain::waitWithATimeLimit, "CompletableFuture$DelayedCompleter");
	}

	/**
	 * A parallel operation of a {@code ConcurrentHashMap} uses the one allowed
	 * parallel operation, while one that stays on the calling thread uses none, in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aMapOperationCountsAsAParallelOneMavenArchunitInstrumentation() {
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(1));
		assertRefused(() -> PoolKindsMain.addUpAMap(1), "implicit-thread-op:parallel");
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
	}

	/**
	 * A task handed to a pool through a {@code CompletionService} counts by its
	 * class in ArchunitInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aCompletionServiceCountsItsTasksMavenArchunitInstrumentation() throws Exception {
		PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 3);
		assertRefused(() -> PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 1),
				"CountedCall");
	}

	/**
	 * A second step of a {@code CompletableFuture} exceeds the allowance, and the
	 * refusal names the class of its function in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void secondStepOfAFutureIsRefusedByItsFunctionMavenWalaAspectJ() throws Exception {
		PoolKindsMain.thenAcceptAsync();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * Each further step counts once by its function, so three allowed tasks cover
	 * two steps and not four in WalaAspectJ.
	 *
	 * @throws Exception if a step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void furtherStepsCountOnceByTheirFunctionMavenWalaAspectJ() throws Exception {
		PoolKindsMain.runAfterOthers();
		assertRefused(PoolKindsMain::runAfterOthers, "CountedTask");
	}

	/**
	 * A time limit on a future needs an entry for the timer task, which the policy
	 * lacks, in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aTimeLimitOnAFutureNeedsItsOwnEntryMavenWalaAspectJ() {
		assertRefused(PoolKindsMain::waitWithATimeLimit, "CompletableFuture$DelayedCompleter");
	}

	/**
	 * A parallel operation of a {@code ConcurrentHashMap} uses the one allowed
	 * parallel operation, while one that stays on the calling thread uses none, in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aMapOperationCountsAsAParallelOneMavenWalaAspectJ() {
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(1));
		assertRefused(() -> PoolKindsMain.addUpAMap(1), "implicit-thread-op:parallel");
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
	}

	/**
	 * A task handed to a pool through a {@code CompletionService} counts by its
	 * class in WalaAspectJ.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aCompletionServiceCountsItsTasksMavenWalaAspectJ() throws Exception {
		PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 3);
		assertRefused(() -> PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 1),
				"CountedCall");
	}

	/**
	 * Each further step counts once by its function, so three allowed tasks cover
	 * two steps and not four in WalaInstrumentation.
	 *
	 * @throws Exception if a step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void furtherStepsCountOnceByTheirFunctionMavenWalaInstrumentation() throws Exception {
		PoolKindsMain.runAfterOthers();
		assertRefused(PoolKindsMain::runAfterOthers, "CountedTask");
	}

	/**
	 * A time limit on a future needs an entry for the timer task, which the policy
	 * lacks, in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aTimeLimitOnAFutureNeedsItsOwnEntryMavenWalaInstrumentation() {
		assertRefused(PoolKindsMain::waitWithATimeLimit, "CompletableFuture$DelayedCompleter");
	}

	/**
	 * A parallel operation of a {@code ConcurrentHashMap} uses the one allowed
	 * parallel operation, while one that stays on the calling thread uses none, in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aMapOperationCountsAsAParallelOneMavenWalaInstrumentation() {
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(1));
		assertRefused(() -> PoolKindsMain.addUpAMap(1), "implicit-thread-op:parallel");
		Assertions.assertEquals(1000, PoolKindsMain.addUpAMap(Long.MAX_VALUE));
	}

	/**
	 * A task handed to a pool through a {@code CompletionService} counts by its
	 * class in WalaInstrumentation.
	 *
	 * @throws Exception if a pool fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aCompletionServiceCountsItsTasksMavenWalaInstrumentation() throws Exception {
		PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 3);
		assertRefused(() -> PoolKindsMain.submitToACompletionService(Executors.newFixedThreadPool(2), 1),
				"CountedCall");
	}

	/**
	 * A step requested before its future is done counts when it is requested, and
	 * not again when it runs, in ArchunitAspectJ.
	 *
	 * @throws Exception if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aWaitingStepCountsOnceMavenArchunitAspectJ() throws Exception {
		PoolKindsMain.completeAfterRequestingAStep();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step requested before its future is done counts when it is requested, and
	 * not again when it runs, in ArchunitInstrumentation.
	 *
	 * @throws Exception if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aWaitingStepCountsOnceMavenArchunitInstrumentation() throws Exception {
		PoolKindsMain.completeAfterRequestingAStep();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step requested before its future is done counts when it is requested, and
	 * not again when it runs, in WalaAspectJ.
	 *
	 * @throws Exception if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aWaitingStepCountsOnceMavenWalaAspectJ() throws Exception {
		PoolKindsMain.completeAfterRequestingAStep();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step requested before its future is done counts when it is requested, and
	 * not again when it runs, in WalaInstrumentation.
	 *
	 * @throws Exception if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aWaitingStepCountsOnceMavenWalaInstrumentation() throws Exception {
		PoolKindsMain.completeAfterRequestingAStep();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A task a map operation or a step hands to a pool through a method reference
	 * counts by its own class, although the operation itself is allowed, in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aTaskHandedOverByAMethodReferenceCountsMavenArchunitAspectJ() {
		assertRefused(PoolKindsMain::handOverFromAMapOperation, "UnlistedTask");
		assertRefused(PoolKindsMain::executeFromAStep, "UnlistedTask");
		assertRefused(PoolKindsMain::submitFromAStep, "UnlistedTask");
	}

	/**
	 * A step counts by its function also when the JDK requests it for the code, in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepRequestedThroughTheJdkCountsMavenArchunitAspectJ() {
		PoolKindsMain.requestAStepThroughTheJdk();
		assertRefused(PoolKindsMain::requestAStepThroughTheJdk, "CountedConsumer");
	}

	/**
	 * A task a map operation or a step hands to a pool through a method reference
	 * counts by its own class, although the operation itself is allowed, in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aTaskHandedOverByAMethodReferenceCountsMavenArchunitInstrumentation() throws Throwable {
		assertRefused(plain("handOverFromAMapOperation"), "UnlistedTask");
		assertRefused(plain("executeFromAStep"), "UnlistedTask");
		assertRefused(plain("submitFromAStep"), "UnlistedTask");
	}

	/**
	 * A step counts by its function also when the JDK requests it for the code, in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepRequestedThroughTheJdkCountsMavenArchunitInstrumentation() throws Throwable {
		plain("requestAStepThroughTheJdk").execute();
		assertRefused(plain("requestAStepThroughTheJdk"), "CountedConsumer");
	}

	/**
	 * A task a map operation or a step hands to a pool through a method reference
	 * counts by its own class, although the operation itself is allowed, in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aTaskHandedOverByAMethodReferenceCountsMavenWalaAspectJ() {
		assertRefused(PoolKindsMain::handOverFromAMapOperation, "UnlistedTask");
		assertRefused(PoolKindsMain::executeFromAStep, "UnlistedTask");
		assertRefused(PoolKindsMain::submitFromAStep, "UnlistedTask");
	}

	/**
	 * A step counts by its function also when the JDK requests it for the code, in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepRequestedThroughTheJdkCountsMavenWalaAspectJ() {
		PoolKindsMain.requestAStepThroughTheJdk();
		assertRefused(PoolKindsMain::requestAStepThroughTheJdk, "CountedConsumer");
	}

	/**
	 * A task a map operation or a step hands to a pool through a method reference
	 * counts by its own class, although the operation itself is allowed, in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aTaskHandedOverByAMethodReferenceCountsMavenWalaInstrumentation() throws Throwable {
		assertRefused(plain("handOverFromAMapOperation"), "UnlistedTask");
		assertRefused(plain("executeFromAStep"), "UnlistedTask");
		assertRefused(plain("submitFromAStep"), "UnlistedTask");
	}

	/**
	 * A step counts by its function also when the JDK requests it for the code, in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepRequestedThroughTheJdkCountsMavenWalaInstrumentation() throws Throwable {
		plain("requestAStepThroughTheJdk").execute();
		assertRefused(plain("requestAStepThroughTheJdk"), "CountedConsumer");
	}

	/**
	 * A step counts once when its executor is a method reference to a pool, in
	 * ArchunitAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAReferencedPoolCountsOnceMavenArchunitAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnAReferencedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when its executor is a method reference to a pool, in
	 * ArchunitInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAReferencedPoolCountsOnceMavenArchunitInstrumentation() throws Throwable {
		plain("runAStepOnAReferencedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when its executor is a method reference to a pool, in
	 * WalaAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAReferencedPoolCountsOnceMavenWalaAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnAReferencedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when its executor is a method reference to a pool, in
	 * WalaInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAReferencedPoolCountsOnceMavenWalaInstrumentation() throws Throwable {
		plain("runAStepOnAReferencedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step whose function the JDK composed of the code's own counts as well, also
	 * when the JDK requests it, in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aComposedStepRequestedThroughTheJdkCountsMavenArchunitAspectJ() {
		assertRefused(PoolKindsMain::requestAComposedStepThroughTheJdk, "CompletableFuture.thenAcceptAsync");
	}

	/**
	 * A step whose function the JDK composed of the code's own counts as well, also
	 * when the JDK requests it, in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aComposedStepRequestedThroughTheJdkCountsMavenArchunitInstrumentation() {
		assertRefused(plain("requestAComposedStepThroughTheJdk"), "CompletableFuture.thenAcceptAsync");
	}

	/**
	 * A step whose function the JDK composed of the code's own counts as well, also
	 * when the JDK requests it, in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aComposedStepRequestedThroughTheJdkCountsMavenWalaAspectJ() {
		assertRefused(PoolKindsMain::requestAComposedStepThroughTheJdk, "CompletableFuture.thenAcceptAsync");
	}

	/**
	 * A step whose function the JDK composed of the code's own counts as well, also
	 * when the JDK requests it, in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aComposedStepRequestedThroughTheJdkCountsMavenWalaInstrumentation() {
		assertRefused(plain("requestAComposedStepThroughTheJdk"), "CompletableFuture.thenAcceptAsync");
	}

	/**
	 * A step counts once when the JDK delays its hand-over to a pool, in
	 * ArchunitAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnADelayedPoolCountsOnceMavenArchunitAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnADelayedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when the JDK delays its hand-over to a pool, in
	 * ArchunitInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnADelayedPoolCountsOnceMavenArchunitInstrumentation() throws Throwable {
		plain("runAStepOnADelayedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when the JDK delays its hand-over to a pool, in
	 * WalaAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnADelayedPoolCountsOnceMavenWalaAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnADelayedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once when the JDK delays its hand-over to a pool, in
	 * WalaInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnADelayedPoolCountsOnceMavenWalaInstrumentation() throws Throwable {
		plain("runAStepOnADelayedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once on a pool behind a wrapper of the JDK, in ArchunitAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAWrappedPoolCountsOnceMavenArchunitAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnAWrappedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once on a pool behind a wrapper of the JDK, in WalaAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAWrappedPoolCountsOnceMavenWalaAspectJ() throws Throwable {
		PoolKindsMain.runAStepOnAWrappedPool();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once on a pool behind a wrapper of the JDK, in
	 * ArchunitInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAWrappedPoolCountsOnceMavenArchunitInstrumentation() throws Throwable {
		plain("runAStepOnAWrappedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A step counts once on a pool behind a wrapper of the JDK, in
	 * WalaInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aStepOnAWrappedPoolCountsOnceMavenWalaInstrumentation() throws Throwable {
		plain("runAStepOnAWrappedPool").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A refused task neither runs later nor blocks its pool for an allowed step, in
	 * ArchunitAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aRefusedTaskLeavesThePoolUsableMavenArchunitAspectJ() throws Throwable {
		PoolKindsMain.runAStepAfterARefusedTask();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A refused task neither runs later nor blocks its pool for an allowed step, in
	 * ArchunitInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aRefusedTaskLeavesThePoolUsableMavenArchunitInstrumentation() throws Throwable {
		plain("runAStepAfterARefusedTask").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A refused task neither runs later nor blocks its pool for an allowed step, in
	 * WalaAspectJ.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void aRefusedTaskLeavesThePoolUsableMavenWalaAspectJ() throws Throwable {
		PoolKindsMain.runAStepAfterARefusedTask();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A refused task neither runs later nor blocks its pool for an allowed step, in
	 * WalaInstrumentation.
	 *
	 * @throws Throwable if the step fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void aRefusedTaskLeavesThePoolUsableMavenWalaInstrumentation() throws Throwable {
		plain("runAStepAfterARefusedTask").execute();
		assertRefused(PoolKindsMain::thenAcceptAsync, "CountedConsumer");
	}

	/**
	 * A refused call on a running worker leaves the steps waiting in its pool
	 * alone, in ArchunitInstrumentation.
	 *
	 * @throws Throwable if a waiting step is lost
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aRefusedCallOnAWorkerKeepsWaitingStepsMavenArchunitInstrumentation() throws Throwable {
		QueuedStepMain.notifyAWorker();
	}

	/**
	 * A refused call on a running worker leaves the steps waiting in its pool
	 * alone, in WalaInstrumentation.
	 *
	 * @throws Throwable if a waiting step is lost
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY_WITH_LAMBDAS, withinPath = WITHIN_PATH)
	void aRefusedCallOnAWorkerKeepsWaitingStepsMavenWalaInstrumentation() throws Throwable {
		QueuedStepMain.notifyAWorker();
	}
}
