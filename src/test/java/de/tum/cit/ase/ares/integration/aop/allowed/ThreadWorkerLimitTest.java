package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.WorkersMain;

/**
 * Checks that a fork-join pool gets no more workers than the policy allows when
 * it starts them on its own, and that its tasks still end. The policy allows
 * two. The methods run by name, since one test uses the pool of the one before.
 */
@TestMethodOrder(MethodOrderer.MethodName.class)
class ThreadWorkerLimitTest {

	/** The folder holding the policies. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy, below a mode's folder. */
	private static final String POLICY = "/PolicyWorkerLimit.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/** The pool two tests share. */
	private static ForkJoinPool shared;

	/**
	 * Waiting tasks let a pool grow to two workers, not further.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void waitingTasks() throws Exception {
		ForkJoinPool pool = WorkersMain.pool(1);
		assertEquals(2, WorkersMain.waitInside(pool, 8));
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * A second pool gets none once both are used up.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void secondPool() throws Exception {
		WorkersMain.waitInside(WorkersMain.pool(1), 8);
		ForkJoinPool second = WorkersMain.pool(1);
		String message = assertThrows(SecurityException.class, () -> WorkersMain.waitInside(second, 1)).getMessage();
		assertTrue(message.contains("ForkJoinWorkerThread"), message);
	}

	/**
	 * A worker class of the supervised code is limited by its own entry.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void ownWorkers() throws Exception {
		ForkJoinPool pool = WorkersMain.poolOfOwnWorkers(false);
		assertEquals(2, WorkersMain.waitInside(pool, 8));
		assertTrue(WorkersMain.end(pool));
	}

	/**
	 * A worker that overrides how it starts is limited too. Where the JDK calls the
	 * override, supervised code is on the call stack, so the task that wants a
	 * third worker fails with the refusal.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void ownStart() throws Exception {
		ForkJoinPool pool = WorkersMain.poolOfOwnWorkers(true);
		try {
			assertEquals(2, WorkersMain.waitInside(pool, 8));
		} catch (ExecutionException refused) {
			assertTrue(refused.toString().contains("WorkersMain$OwnStart"), refused.toString());
		}
	}

	/**
	 * A worker that ended leaves its place to the next one.
	 *
	 * @throws Exception if a task fails
	 */
	private static void endedWorkers() throws Exception {
		assertEquals(5, WorkersMain.runWithPauses(5));
	}

	/**
	 * Gives the next test a pool with two workers.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void beforeTheNextTest() throws Exception {
		shared = WorkersMain.pool(1);
		assertEquals(2, WorkersMain.waitInside(shared, 8));
	}

	/**
	 * The workers of the test before stay and do not count, and two more start.
	 *
	 * @throws Exception if a task does not end
	 */
	private static void nextTest() throws Exception {
		assertEquals(4, WorkersMain.waitInside(shared, 12));
		assertTrue(WorkersMain.end(shared));
	}

	/**
	 * See {@link #waitingTasks()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void waitingTasksMavenArchunitInstrumentation() throws Exception {
		waitingTasks();
	}

	/**
	 * See {@link #secondPool()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondPoolMavenArchunitInstrumentation() throws Exception {
		secondPool();
	}

	/**
	 * See {@link #ownWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersMavenArchunitInstrumentation() throws Exception {
		ownWorkers();
	}

	/**
	 * See {@link #ownStart()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownStartMavenArchunitInstrumentation() throws Exception {
		ownStart();
	}

	/**
	 * See {@link #endedWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endedWorkersMavenArchunitInstrumentation() throws Exception {
		endedWorkers();
	}

	/**
	 * See {@link #beforeTheNextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitSharedPoolFirstMavenArchunitInstrumentation() throws Exception {
		beforeTheNextTest();
	}

	/**
	 * See {@link #nextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void archunitSharedPoolNextMavenArchunitInstrumentation() throws Exception {
		nextTest();
	}

	/**
	 * See {@link #waitingTasks()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void waitingTasksMavenWalaInstrumentation() throws Exception {
		waitingTasks();
	}

	/**
	 * See {@link #secondPool()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void secondPoolMavenWalaInstrumentation() throws Exception {
		secondPool();
	}

	/**
	 * See {@link #ownWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownWorkersMavenWalaInstrumentation() throws Exception {
		ownWorkers();
	}

	/**
	 * See {@link #ownStart()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void ownStartMavenWalaInstrumentation() throws Exception {
		ownStart();
	}

	/**
	 * See {@link #endedWorkers()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void endedWorkersMavenWalaInstrumentation() throws Exception {
		endedWorkers();
	}

	/**
	 * See {@link #beforeTheNextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaSharedPoolFirstMavenWalaInstrumentation() throws Exception {
		beforeTheNextTest();
	}

	/**
	 * See {@link #nextTest()}.
	 *
	 * @throws Exception if a task does not end
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void walaSharedPoolNextMavenWalaInstrumentation() throws Exception {
		nextTest();
	}
}
