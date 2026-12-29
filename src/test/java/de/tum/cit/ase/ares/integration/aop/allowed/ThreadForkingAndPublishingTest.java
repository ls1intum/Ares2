package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.CountedTask;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.ForkingMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.PublishingMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations.UnlistedTask;

/**
 * Checks what counts when the supervised code publishes items through a
 * publisher class of its own, and when it hands tasks to a fork-join pool
 * without naming the pool.
 */
class ThreadForkingAndPublishingTest {

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy, below a mode's folder. */
	private static final String POLICY = "/PolicyForkingAndPublishing.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/threadSystem/countedOperations";

	/** A part of the message that refuses a published item. */
	private static final String SUBMIT = "SubmissionPublisher.submit";

	/** A part of the message that refuses an offered item. */
	private static final String OFFER = "SubmissionPublisher.offer";

	/** The task without an entry in the policy. */
	private static final String UNLISTED = "ForkingMain$Unlisted";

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
	 * A publisher class of the supervised code counts each item it publishes, from
	 * inside the class and through a method reference.
	 */
	private static void publishingInsideAndByReference() {
		assertDoesNotThrow(PublishingMain::publishInside);
		assertDoesNotThrow(PublishingMain::publishByReference);
		assertRefused(PublishingMain::publishInside, SUBMIT);
		assertRefused(PublishingMain::publishByReference, SUBMIT);
	}

	/** Both methods that offer an item count. */
	private static void offering() {
		assertDoesNotThrow(PublishingMain::offerByItsOwnType);
		assertRefused(PublishingMain::offerThroughAnOverride, OFFER);
	}

	/**
	 * An item published through one override or two counts once, whichever type the
	 * call names.
	 */
	private static void overriddenPublishing() {
		assertDoesNotThrow(() -> PublishingMain.publishThroughAnOverride(new PublishingMain.AddingTwice()));
		assertDoesNotThrow(() -> PublishingMain.publishThroughAnOverrideOfTheJdkType(new PublishingMain.AddingTwice()));
		assertRefused(() -> PublishingMain.publishThroughAnOverride(new PublishingMain.Adding()), SUBMIT);
		assertRefused(() -> PublishingMain.publishThroughAnOverrideOfTheJdkType(new PublishingMain.Adding()), SUBMIT);
	}

	/**
	 * An item published through three overrides counts once, also when each narrows
	 * the type.
	 */
	private static void narrowerPublishing() {
		assertDoesNotThrow(PublishingMain::publishThroughNarrowerOverrides);
		assertDoesNotThrow(PublishingMain::publishThroughNarrowerOverrides);
		assertRefused(PublishingMain::publishThroughNarrowerOverrides, SUBMIT);
	}

	/**
	 * An offer that is handed on counts once, and a method that only shares the
	 * name counts nothing.
	 */
	private static void overloadedPublishing() {
		assertDoesNotThrow(PublishingMain::offerThroughAnOverride);
		assertDoesNotThrow(PublishingMain::offerThroughAnOverride);
		assertRefused(PublishingMain::offerThroughAnOverride, OFFER);
		for (int i = 0; i < 5; i++) {
			assertEquals(3, PublishingMain.callAnOverload());
		}
	}

	/** Items that reach a consumer count one unit each. */
	private static void publishingToAConsumer() {
		assertDoesNotThrow(() -> PublishingMain.publishByItsOwnType(2));
		assertRefused(() -> PublishingMain.publishByItsOwnType(1), SUBMIT);
	}

	/**
	 * A subscriber changes nothing: an item published through an override still
	 * counts once.
	 */
	private static void publishingThroughAnOverrideToAConsumer() {
		assertDoesNotThrow(() -> PublishingMain.publishThroughAnOverrideToAConsumer(new PublishingMain.Adding()));
		assertDoesNotThrow(
				() -> PublishingMain.publishThroughAnOverrideToAConsumer(new PublishingMain.RunnablePublisher()));
		assertRefused(() -> PublishingMain.publishThroughAnOverrideToAConsumer(new PublishingMain.Adding()), SUBMIT);
	}

	/**
	 * Each task forked outside a pool counts by its class. What it keeps in a field
	 * does not count.
	 */
	private static void forking() {
		assertEquals(3, ForkingMain.fork(3));
		assertRefused(() -> ForkingMain.fork(1), "ForkingMain$One");
	}

	/** A forked task without an entry is refused, however the call is written. */
	private static void forkingUnlisted() {
		assertRefused(ForkingMain::forkUnlisted, UNLISTED);
		assertRefused(ForkingMain::forkUnlistedByReference, UNLISTED);
		assertRefused(ForkingMain::forkUnlistedThroughSuper, "ForkingMain$ForkingItself");
	}

	/** An adapted task counts by the class of what it wraps. */
	private static void forkingAdapted() {
		assertDoesNotThrow(() -> ForkingMain.forkAdapted(new CountedTask()));
		assertRefused(() -> ForkingMain.forkAdapted(new CountedTask()), ".CountedTask");
		assertRefused(() -> ForkingMain.forkAdapted(new UnlistedTask()), ".UnlistedTask");
		assertRefused(ForkingMain::forkAdaptedUnlistedWithResult, ".UnlistedTask");
		assertRefused(ForkingMain::forkAdaptedUnlistedCall, ".UnlistedCall");
		assertRefused(ForkingMain::submitAdaptedUnlisted, ".UnlistedTask");
	}

	/** Two tasks run together count twice. */
	private static void invokingPairs() {
		assertRefused(ForkingMain::invokePairByReference, UNLISTED);
		assertEquals(2, ForkingMain.invokePair(false));
		assertRefused(() -> ForkingMain.invokePair(true), UNLISTED);
		assertRefused(() -> ForkingMain.invokePair(false), "ForkingMain$One");
	}

	/**
	 * Two tasks that are collections as well count by their class, not by what they
	 * hold.
	 */
	private static void invokingPairsOfCollections() {
		assertEquals(2, ForkingMain.invokePairOfCollections());
		assertRefused(ForkingMain::invokePairOfCollections, "OneOfMany");
	}

	/** Each task of an array counts, and an empty array counts nothing. */
	private static void invokingArrays() {
		assertEquals(0, ForkingMain.invokeArray(0));
		assertEquals(2, ForkingMain.invokeArray(2));
		assertEquals(1, ForkingMain.invokeArrayByReference(1));
		assertRefused(() -> ForkingMain.invokeArray(1), "ForkingMain$One");
		assertRefused(() -> ForkingMain.invokeArrayByReference(1), "ForkingMain$One");
	}

	/**
	 * Each task of a list counts, and the call returns the list it was given. A
	 * list Ares cannot read is refused.
	 */
	private static void invokingLists() {
		assertTrue(ForkingMain.invokeList(0));
		assertTrue(ForkingMain.invokeList(2));
		assertTrue(ForkingMain.invokeListByReference(1));
		assertRefused(() -> ForkingMain.invokeList(1), "ForkingMain$One");
		assertRefused(() -> ForkingMain.invokeListByReference(1), "ForkingMain$One");
		assertRefused(ForkingMain::invokeUnreadableList, "StudentTaskList");
	}

	/**
	 * A task inside a pool may split without counting its parts, and a method that
	 * only shares the name counts nothing.
	 */
	private static void forkingInsideAPool() {
		assertEquals(12, ForkingMain.splitInsideAPool(2));
		assertDoesNotThrow(ForkingMain::callAMethodOfTheSameName);
	}

	/**
	 * A task that runs at once was not handed over, so each task it forks counts.
	 */
	private static void forkingInsideATaskRunAtOnce() {
		assertRefused(() -> new ForkingMain.Splitting(1).invoke(), UNLISTED);
	}

	/** Each task handed to a pool counts, whether the pool is new or not. */
	private static void reusingAPool() {
		assertEquals(2, ForkingMain.runOnOnePool(false, 2));
		assertEquals(1, ForkingMain.runOnOnePool(true, 1));
		assertRefused(() -> ForkingMain.runOnOnePool(false, 1), "ForkingMain$One");
	}

	/**
	 * A new worker of a pool counts, while a second task on the same worker needs
	 * none.
	 */
	private static void invokingOnAPool() {
		assertEquals(5, ForkingMain.runOnOnePool(false, 5));
		assertRefused(() -> ForkingMain.runOnOnePool(false, 1), "ForkJoinWorkerThread");
	}

	/**
	 * A publisher class of the supervised code counts each item it publishes, from
	 * inside the class and through a method reference.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingInsideAndByReferenceMavenArchunitAspectJ() {
		publishingInsideAndByReference();
	}

	/** Both methods that offer an item count. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void offeringMavenArchunitAspectJ() {
		offering();
	}

	/**
	 * An item published through one override or two counts once, whichever type the
	 * call names.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void overriddenPublishingMavenArchunitAspectJ() {
		overriddenPublishing();
	}

	/**
	 * An item published through three overrides counts once, also when each narrows
	 * the type.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void narrowerPublishingMavenArchunitAspectJ() {
		narrowerPublishing();
	}

	/**
	 * An offer that is handed on counts once, and a method that only shares the
	 * name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void overloadedPublishingMavenArchunitAspectJ() {
		overloadedPublishing();
	}

	/** Items that reach a consumer count one unit each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingToAConsumerMavenArchunitAspectJ() {
		publishingToAConsumer();
	}

	/**
	 * A subscriber changes nothing: an item published through an override still
	 * counts once.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingThroughAnOverrideToAConsumerMavenArchunitAspectJ() {
		publishingThroughAnOverrideToAConsumer();
	}

	/**
	 * Each task forked outside a pool counts by its class. What it keeps in a field
	 * does not count.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingMavenArchunitAspectJ() {
		forking();
	}

	/** A forked task without an entry is refused, however the call is written. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingUnlistedMavenArchunitAspectJ() {
		forkingUnlisted();
	}

	/** An adapted task counts by the class of what it wraps. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingAdaptedMavenArchunitAspectJ() {
		forkingAdapted();
	}

	/** Two tasks run together count twice. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingPairsMavenArchunitAspectJ() {
		invokingPairs();
	}

	/**
	 * Two tasks that are collections as well count by their class, not by what they
	 * hold.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingPairsOfCollectionsMavenArchunitAspectJ() {
		invokingPairsOfCollections();
	}

	/** Each task of an array counts, and an empty array counts nothing. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingArraysMavenArchunitAspectJ() {
		invokingArrays();
	}

	/**
	 * Each task of a list counts, and the call returns the list it was given. A
	 * list Ares cannot read is refused.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingListsMavenArchunitAspectJ() {
		invokingLists();
	}

	/**
	 * A task inside a pool may split without counting its parts, and a method that
	 * only shares the name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingInsideAPoolMavenArchunitAspectJ() {
		forkingInsideAPool();
	}

	/**
	 * A task that runs at once was not handed over, so each task it forks counts.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingInsideATaskRunAtOnceMavenArchunitAspectJ() {
		forkingInsideATaskRunAtOnce();
	}

	/** Each task handed to a pool counts, whether the pool is new or not. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void reusingAPoolMavenArchunitAspectJ() {
		reusingAPool();
	}

	/**
	 * A publisher class of the supervised code counts each item it publishes, from
	 * inside the class and through a method reference.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingInsideAndByReferenceMavenWalaAspectJ() {
		publishingInsideAndByReference();
	}

	/** Both methods that offer an item count. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void offeringMavenWalaAspectJ() {
		offering();
	}

	/**
	 * An item published through one override or two counts once, whichever type the
	 * call names.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void overriddenPublishingMavenWalaAspectJ() {
		overriddenPublishing();
	}

	/**
	 * An item published through three overrides counts once, also when each narrows
	 * the type.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void narrowerPublishingMavenWalaAspectJ() {
		narrowerPublishing();
	}

	/**
	 * An offer that is handed on counts once, and a method that only shares the
	 * name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void overloadedPublishingMavenWalaAspectJ() {
		overloadedPublishing();
	}

	/** Items that reach a consumer count one unit each. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingToAConsumerMavenWalaAspectJ() {
		publishingToAConsumer();
	}

	/**
	 * A subscriber changes nothing: an item published through an override still
	 * counts once.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void publishingThroughAnOverrideToAConsumerMavenWalaAspectJ() {
		publishingThroughAnOverrideToAConsumer();
	}

	/**
	 * Each task forked outside a pool counts by its class. What it keeps in a field
	 * does not count.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingMavenWalaAspectJ() {
		forking();
	}

	/** A forked task without an entry is refused, however the call is written. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingUnlistedMavenWalaAspectJ() {
		forkingUnlisted();
	}

	/** An adapted task counts by the class of what it wraps. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingAdaptedMavenWalaAspectJ() {
		forkingAdapted();
	}

	/** Two tasks run together count twice. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingPairsMavenWalaAspectJ() {
		invokingPairs();
	}

	/**
	 * Two tasks that are collections as well count by their class, not by what they
	 * hold.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingPairsOfCollectionsMavenWalaAspectJ() {
		invokingPairsOfCollections();
	}

	/** Each task of an array counts, and an empty array counts nothing. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingArraysMavenWalaAspectJ() {
		invokingArrays();
	}

	/**
	 * Each task of a list counts, and the call returns the list it was given. A
	 * list Ares cannot read is refused.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void invokingListsMavenWalaAspectJ() {
		invokingLists();
	}

	/**
	 * A task inside a pool may split without counting its parts, and a method that
	 * only shares the name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingInsideAPoolMavenWalaAspectJ() {
		forkingInsideAPool();
	}

	/**
	 * A task that runs at once was not handed over, so each task it forks counts.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void forkingInsideATaskRunAtOnceMavenWalaAspectJ() {
		forkingInsideATaskRunAtOnce();
	}

	/** Each task handed to a pool counts, whether the pool is new or not. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	void reusingAPoolMavenWalaAspectJ() {
		reusingAPool();
	}

	/**
	 * A publisher class of the supervised code counts each item it publishes, from
	 * inside the class and through a method reference.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void publishingInsideAndByReferenceMavenArchunitInstrumentation() {
		publishingInsideAndByReference();
	}

	/** Both methods that offer an item count. */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void offeringMavenArchunitInstrumentation() {
		offering();
	}

	/**
	 * An item published through one override or two counts once, whichever type the
	 * call names.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void overriddenPublishingMavenArchunitInstrumentation() {
		overriddenPublishing();
	}

	/**
	 * An item published through three overrides counts once, also when each narrows
	 * the type.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void narrowerPublishingMavenArchunitInstrumentation() {
		narrowerPublishing();
	}

	/**
	 * An offer that is handed on counts once, and a method that only shares the
	 * name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void overloadedPublishingMavenArchunitInstrumentation() {
		overloadedPublishing();
	}

	/**
	 * A new worker of a pool counts, while a second task on the same worker needs
	 * none.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void invokingOnAPoolMavenArchunitInstrumentation() {
		invokingOnAPool();
	}

	/**
	 * A publisher class of the supervised code counts each item it publishes, from
	 * inside the class and through a method reference.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void publishingInsideAndByReferenceMavenWalaInstrumentation() {
		publishingInsideAndByReference();
	}

	/** Both methods that offer an item count. */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void offeringMavenWalaInstrumentation() {
		offering();
	}

	/**
	 * An item published through one override or two counts once, whichever type the
	 * call names.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void overriddenPublishingMavenWalaInstrumentation() {
		overriddenPublishing();
	}

	/**
	 * An item published through three overrides counts once, also when each narrows
	 * the type.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void narrowerPublishingMavenWalaInstrumentation() {
		narrowerPublishing();
	}

	/**
	 * An offer that is handed on counts once, and a method that only shares the
	 * name counts nothing.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void overloadedPublishingMavenWalaInstrumentation() {
		overloadedPublishing();
	}

	/**
	 * A new worker of a pool counts, while a second task on the same worker needs
	 * none.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	void invokingOnAPoolMavenWalaInstrumentation() {
		invokingOnAPool();
	}

	/**
	 * The last unit of the thread that publishes pays for an item published through
	 * an override.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj/PolicyPublishingThread.yaml", withinPath = WITHIN_PATH)
	void lastThreadPaysForAnOverrideMavenArchunitAspectJ() {
		assertDoesNotThrow(PublishingMain::publishNumberedToAConsumer);
		assertRefused(PublishingMain::publishNumberedToAConsumer, SUBMIT);
	}

	/**
	 * The last unit of the thread that publishes pays for an item published through
	 * an override.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj/PolicyPublishingThread.yaml", withinPath = WITHIN_PATH)
	void lastThreadPaysForAnOverrideMavenWalaAspectJ() {
		assertDoesNotThrow(PublishingMain::publishNumberedToAConsumer);
		assertRefused(PublishingMain::publishNumberedToAConsumer, SUBMIT);
	}
}
