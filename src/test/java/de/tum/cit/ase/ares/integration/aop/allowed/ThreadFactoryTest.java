package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Function;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.FactoriesMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedTask;

/**
 * Checks the threads a factory of the supervised code makes for a pool, and
 * that the threads a pool starts without a task count.
 */
class ThreadFactoryTest {

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy, below a mode's folder. */
	private static final String POLICY = "/PolicyThreadFactory.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/** The task without an entry in the policy. */
	private static final String UNLISTED = "UnlistedTask";

	/** The class by which a thread started without a task counts. */
	private static final String WORKER = "ThreadPoolExecutor$Worker";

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
	 * A factory cannot give a thread another task, however a call hands it to the
	 * pool.
	 */
	private static void substitutedByCall() {
		int number = 0;
		for (Function<ThreadFactory, Executor> way : FactoriesMain.poolsByCall()) {
			SecurityException refusal = assertThrows(SecurityException.class, () -> FactoriesMain.substitute(way),
					"way " + number++);
			assertTrue(refusal.getMessage().contains(UNLISTED), refusal.getMessage());
		}
	}

	/**
	 * The same for references, own pool classes and calls through {@code super}.
	 */
	private static void substitutedWithoutCall() {
		int number = 0;
		for (Function<ThreadFactory, Executor> way : FactoriesMain.poolsWithoutCall()) {
			SecurityException refusal = assertThrows(SecurityException.class, () -> FactoriesMain.substitute(way),
					"way " + number++);
			assertTrue(refusal.getMessage().contains(UNLISTED), refusal.getMessage());
		}
	}

	/** A thread without a task and an own worker each count by their class. */
	private static void ownThreadClasses() {
		assertDoesNotThrow(FactoriesMain::executeOnABusyThread);
		assertRefused(FactoriesMain::executeOnABusyThread, "FactoriesMain$Busy");
		assertDoesNotThrow(FactoriesMain::executeOnAnOwnWorker);
		assertRefused(FactoriesMain::executeOnAnOwnWorker, "FactoriesMain$OwnWorker");
	}

	/** A thread a pool starts without a task counts, one unit each. */
	private static void threadsWithoutATask() {
		assertTrue(FactoriesMain.prestartEach(FactoriesMain.threeThreads()));
		assertRefused(() -> FactoriesMain.prestartEach(FactoriesMain.threeThreads()), WORKER);
	}

	/** A cleaner takes such a factory no more than a pool. */
	private static void substitutedForACleaner() {
		assertRefused(FactoriesMain::cleanWithASubstitute, UNLISTED);
	}

	/** A factory whose threads only do the work of the pool needs no entry. */
	private static void harmlessFactories() {
		assertDoesNotThrow(FactoriesMain::executeWithHarmlessFactories);
		assertTrue(FactoriesMain.showsTheGivenFactory());
	}

	/** Starting all threads of a pool counts one unit for each. */
	private static void allThreadsAtOnce() {
		assertEquals(3, FactoriesMain.prestartAll(FactoriesMain.threeThreads()));
		assertRefused(() -> FactoriesMain.prestartAll(FactoriesMain.threeThreads()), WORKER);
	}

	/** The same through method references. */
	private static void startingByReference() {
		assertEquals(3, FactoriesMain.prestartByReference());
		assertRefused(FactoriesMain::prestartByReference, WORKER);
	}

	/**
	 * An own pool class that calls the method it overrides counts each thread once.
	 */
	private static void startingThroughSuper() {
		assertTrue(FactoriesMain.prestartEach(new FactoriesMain.ChoosingPool()));
		assertRefused(() -> FactoriesMain.prestartAll(new FactoriesMain.ChoosingPool()), WORKER);
	}

	/** The same for all threads at once. */
	private static void startingAllThroughSuper() {
		assertEquals(3, FactoriesMain.prestartAll(new FactoriesMain.ChoosingPool()));
		assertRefused(() -> FactoriesMain.prestartAll(new FactoriesMain.ChoosingPool()), WORKER);
	}

	/** A pool that grows while tasks wait counts each further thread. */
	private static void growing() {
		assertEquals(3, FactoriesMain.growWithWaitingTasks(false));
		assertRefused(() -> FactoriesMain.growWithWaitingTasks(false), WORKER);
	}

	/** The same through a method reference. */
	private static void growingByReference() {
		assertEquals(3, FactoriesMain.growWithWaitingTasks(true));
		assertRefused(() -> FactoriesMain.growWithWaitingTasks(true), WORKER);
	}

	/**
	 * No unit is needed if the factory makes no thread, or if the thread counts by
	 * its own task, not even once all units are used up.
	 */
	private static void noThreadNoUnit() {
		needNoUnit();
		assertEquals(3, FactoriesMain.prestartAll(FactoriesMain.threeThreads()));
		needNoUnit();
	}

	/** Prestarts pools whose threads need no unit for a thread without a task. */
	private static void needNoUnit() {
		assertDoesNotThrow(() -> FactoriesMain.prestartInVain(false));
		assertDoesNotThrow(() -> FactoriesMain.prestartInVain(true));
		for (int i = 0; i < 4; i++) {
			assertRefused(() -> FactoriesMain.prestartAll(new FactoriesMain.AnsweringPool()), UNLISTED);
			assertRefused(
					() -> FactoriesMain
							.prestartAll(new FactoriesMain.PoolWithFactory(new FactoriesMain.Substituting())),
					UNLISTED);
		}
	}

	/** Another factory chosen meanwhile does not end the counting. */
	private static void changedMeanwhile() {
		assertRefused(FactoriesMain::changeTheFactoryMeanwhile, WORKER);
	}

	/** Two pools with one factory between them do not end the counting either. */
	private static void sharedFactory() {
		assertRefused(FactoriesMain::shareAFactory, WORKER);
	}

	/**
	 * A thread of a supervised factory counts once. The one that is refused never
	 * runs, and the pool does not keep it.
	 */
	private static void countedOnce() {
		List<Thread> made = new ArrayList<>();
		assertEquals(3, FactoriesMain.prestartAll(FactoriesMain.poolThatKeeps(made)));
		ThreadPoolExecutor another = FactoriesMain.poolThatKeeps(made);
		assertRefused(() -> FactoriesMain.prestartAll(another), WORKER);
		assertEquals(4, made.size());
		assertEquals(Thread.State.NEW, made.get(3).getState());
		assertEquals(0, another.getPoolSize());
	}

	/** A factory of the test class is left alone. */
	private static void factoryOfTheTest() {
		ThreadFactory own = work -> new Thread(new UnlistedTask());
		assertDoesNotThrow(() -> new FactoriesMain.PoolWithFactory(own).execute(new CountedTask()));
	}

	/**
	 * A factory cannot give a thread another task, however a call hands it to the
	 * pool.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedByCallMavenArchunitAspectJ() {
		substitutedByCall();
	}

	/**
	 * The same for references, own pool classes and calls through {@code super}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedWithoutCallMavenArchunitAspectJ() {
		substitutedWithoutCall();
	}

	/** A thread without a task and an own worker each count by their class. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownThreadClassesMavenArchunitAspectJ() {
		ownThreadClasses();
	}

	/** A thread a pool starts without a task counts, one unit each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void threadsWithoutATaskMavenArchunitAspectJ() {
		threadsWithoutATask();
	}

	/** A cleaner takes such a factory no more than a pool. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedForACleanerMavenArchunitAspectJ() {
		substitutedForACleaner();
	}

	/** A factory whose threads only do the work of the pool needs no entry. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void harmlessFactoriesMavenArchunitAspectJ() {
		harmlessFactories();
	}

	/** Starting all threads of a pool counts one unit for each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void allThreadsAtOnceMavenArchunitAspectJ() {
		allThreadsAtOnce();
	}

	/** The same through method references. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingByReferenceMavenArchunitAspectJ() {
		startingByReference();
	}

	/**
	 * An own pool class that calls the method it overrides counts each thread once.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingThroughSuperMavenArchunitAspectJ() {
		startingThroughSuper();
	}

	/** The same for all threads at once. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingAllThroughSuperMavenArchunitAspectJ() {
		startingAllThroughSuper();
	}

	/** A pool that grows while tasks wait counts each further thread. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void growingMavenArchunitAspectJ() {
		growing();
	}

	/** The same through a method reference. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void growingByReferenceMavenArchunitAspectJ() {
		growingByReference();
	}

	/** A factory that makes no thread uses up nothing. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void noThreadNoUnitMavenArchunitAspectJ() {
		noThreadNoUnit();
	}

	/** Another factory chosen meanwhile does not end the counting. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void changedMeanwhileMavenArchunitAspectJ() {
		changedMeanwhile();
	}

	/** Two pools that share a factory are counted apart. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void sharedFactoryMavenArchunitAspectJ() {
		sharedFactory();
	}

	/** A thread of a supervised factory counts once. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void countedOnceMavenArchunitAspectJ() {
		countedOnce();
	}

	/** A factory of the test class is left alone. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void factoryOfTheTestMavenArchunitAspectJ() {
		factoryOfTheTest();
	}

	/**
	 * A factory cannot give a thread another task, however a call hands it to the
	 * pool.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedByCallMavenWalaAspectJ() {
		substitutedByCall();
	}

	/**
	 * The same for references, own pool classes and calls through {@code super}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedWithoutCallMavenWalaAspectJ() {
		substitutedWithoutCall();
	}

	/** A thread without a task and an own worker each count by their class. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void ownThreadClassesMavenWalaAspectJ() {
		ownThreadClasses();
	}

	/** A thread a pool starts without a task counts, one unit each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void threadsWithoutATaskMavenWalaAspectJ() {
		threadsWithoutATask();
	}

	/** A cleaner takes such a factory no more than a pool. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void substitutedForACleanerMavenWalaAspectJ() {
		substitutedForACleaner();
	}

	/** A factory whose threads only do the work of the pool needs no entry. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void harmlessFactoriesMavenWalaAspectJ() {
		harmlessFactories();
	}

	/** Starting all threads of a pool counts one unit for each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void allThreadsAtOnceMavenWalaAspectJ() {
		allThreadsAtOnce();
	}

	/** The same through method references. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingByReferenceMavenWalaAspectJ() {
		startingByReference();
	}

	/**
	 * An own pool class that calls the method it overrides counts each thread once.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingThroughSuperMavenWalaAspectJ() {
		startingThroughSuper();
	}

	/** The same for all threads at once. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void startingAllThroughSuperMavenWalaAspectJ() {
		startingAllThroughSuper();
	}

	/** A pool that grows while tasks wait counts each further thread. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void growingMavenWalaAspectJ() {
		growing();
	}

	/** The same through a method reference. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void growingByReferenceMavenWalaAspectJ() {
		growingByReference();
	}

	/** A factory that makes no thread uses up nothing. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void noThreadNoUnitMavenWalaAspectJ() {
		noThreadNoUnit();
	}

	/** Another factory chosen meanwhile does not end the counting. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void changedMeanwhileMavenWalaAspectJ() {
		changedMeanwhile();
	}

	/** Two pools that share a factory are counted apart. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void sharedFactoryMavenWalaAspectJ() {
		sharedFactory();
	}

	/** A thread of a supervised factory counts once. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void countedOnceMavenWalaAspectJ() {
		countedOnce();
	}

	/** A factory of the test class is left alone. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void factoryOfTheTestMavenWalaAspectJ() {
		factoryOfTheTest();
	}

	/**
	 * A factory cannot give a thread another task, however a call hands it to the
	 * pool.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void substitutedByCallMavenArchunitInstrumentation() {
		substitutedByCall();
	}

	/**
	 * The same for references, own pool classes and calls through {@code super}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void substitutedWithoutCallMavenArchunitInstrumentation() {
		substitutedWithoutCall();
	}

	/** A thread without a task and an own worker each count by their class. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownThreadClassesMavenArchunitInstrumentation() {
		ownThreadClasses();
	}

	/**
	 * A factory cannot give a thread another task, however a call hands it to the
	 * pool.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void substitutedByCallMavenWalaInstrumentation() {
		substitutedByCall();
	}

	/**
	 * The same for references, own pool classes and calls through {@code super}.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void substitutedWithoutCallMavenWalaInstrumentation() {
		substitutedWithoutCall();
	}

	/** A thread without a task and an own worker each count by their class. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownThreadClassesMavenWalaInstrumentation() {
		ownThreadClasses();
	}
}
