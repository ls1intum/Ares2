package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.Executor;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.ThreadAdviceProbe;

/**
 * Runs the same thread rules against both runtime backends: which task classes
 * an allowlist admits, how often, what a manipulation of a thread may do, and
 * why a call is refused. No thread is started; the probe only enters each
 * backend's check. Every call the checks let through is one the policy admits.
 */
public abstract class ThreadSystemContract {

	/** Parameter types of {@code Executor.execute}. */
	private static final Class<?>[] RUNNABLE = new Class<?>[] { Runnable.class };

	/** Parameter types of a method that takes no arguments. */
	private static final Class<?>[] NO_TYPES = new Class<?>[0];

	/** The class name of the task most tests hand over. */
	private static final String TASK = NamedTask.class.getName();

	/** An allowlist entry the task is no instance of. */
	private static final String CALLABLE = "java.util.concurrent.Callable";

	/** Key of the reason given when no rule admits the thread. */
	private static final String NOT_ALLOWED = "security.advice.denial.reason.target.not.allowed.thread";

	/** Key of the reason given when the policy has no thread rule at all. */
	private static final String NO_RULE = "security.advice.denial.reason.no.rule.thread";

	/** A task of its own named class, as a student would write one. */
	private static final class NamedTask implements Runnable {

		/** Does nothing; the task is never run. */
		@Override
		public void run() {
		}
	}

	/** A thread that brings its own work instead of a task. */
	private static final class OwnWorkThread extends Thread {

		/** Does nothing; the thread is never started. */
		@Override
		public void run() {
		}
	}

	/** A receiver that is no task itself but keeps one in a private field. */
	private static final class TaskHolder {

		/** The task the receiver keeps; only the checks read it, by reflection. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final Runnable task;

		/**
		 * Keeps the given task.
		 *
		 * @param task the task
		 */
		private TaskHolder(Runnable task) {
			this.task = task;
		}
	}

	/**
	 * Selects the backend the concrete test class checks.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode threadMode();

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.illegal.thread.execution");
		Messages.localized(NOT_ALLOWED);
		Messages.localized(NO_RULE);
	}

	/** Starts every test from empty settings. */
	@BeforeEach
	void clearSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/** Clears the settings again, also after a failed test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Publishes the settings the thread check reads.
	 *
	 * @param classes the allowed thread classes, or null to leave them unset
	 * @param numbers how many threads of each may be created
	 */
	private void allow(String[] classes, int[] numbers) {
		AdviceSettings.set(threadMode(), "aopMode", threadMode().name());
		AdviceSettings.set(threadMode(), "restrictedPackage", "example.student");
		AdviceSettings.set(threadMode(), "allowedListedClasses", new String[0]);
		if (classes != null) {
			AdviceSettings.set(threadMode(), "threadClassAllowedToBeCreated", classes);
		}
		AdviceSettings.set(threadMode(), "threadNumberAllowedToBeCreated", numbers);
	}

	/**
	 * Reads how many threads of each allowed class may still be created.
	 *
	 * @return the remaining numbers, as the backend sees them
	 */
	private int[] remaining() {
		return AdviceSettings.read(threadMode(), "threadNumberAllowedToBeCreated");
	}

	/**
	 * Reads the task class the backend remembered for a thread it let start.
	 *
	 * @param thread the thread
	 * @return the remembered class, or null if none
	 */
	private String recorded(Thread thread) {
		Class<?> owner = threadMode() == AOPMode.ASPECTJ ? JavaAspectJThreadSystemAdviceDefinitions.class
				: JavaInstrumentationThreadSystemCallSite.class;
		return AdviceSettings.call(owner, "getRecordedThreadClass", new Class<?>[] { Thread.class }, thread);
	}

	/**
	 * Runs the check for handing a task to an executor, as if supervised code
	 * called it.
	 *
	 * @param task the task
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable execute(Runnable task) {
		return () -> ThreadAdviceProbe.check(threadMode(), "create", Executor.class, "execute", RUNNABLE, null, task);
	}

	/**
	 * Runs the check for starting a thread, as if supervised code called it.
	 *
	 * @param thread the thread
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable start(Thread thread) {
		return () -> ThreadAdviceProbe.check(threadMode(), "create", Thread.class, "start", NO_TYPES, thread);
	}

	/**
	 * Runs the check for waiting on a thread, as if supervised code called it.
	 * Waiting counts as manipulating the thread.
	 *
	 * @param thread the thread
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable manipulate(Thread thread) {
		return () -> ThreadAdviceProbe.check(threadMode(), "manipulate", Object.class, "wait", NO_TYPES, thread);
	}

	/**
	 * Requires a refusal that ends with the given reason.
	 *
	 * @param call      the call
	 * @param reasonKey the key of the expected reason
	 */
	private static void assertRefused(ThrowingCallable call, String reasonKey) {
		assertThatThrownBy(call).isInstanceOf(SecurityException.class)
				.hasMessageEndingWith(Messages.localized(reasonKey) + ".");
	}

	/** Settings meant for the other backend make this backend check nothing. */
	@Test
	void settingsForTheOtherBackendAreNotChecked() {
		allow(new String[] { TASK }, new int[] { 1 });
		AOPMode other = threadMode() == AOPMode.ASPECTJ ? AOPMode.INSTRUMENTATION : AOPMode.ASPECTJ;
		AdviceSettings.set(threadMode(), "aopMode", other.name());
		Thread thread = new Thread(new NamedTask());
		assertThatCode(start(thread)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1);
		assertThat(recorded(thread)).isNull();
	}

	/** A call with no supervised class on the stack is not checked. */
	@Test
	void aCallOutsideTheSupervisedPackageIsNotChecked() {
		allow(new String[] { TASK }, new int[] { 1 });
		AdviceSettings.set(threadMode(), "restrictedPackage", "example.nobody");
		Thread thread = new Thread(new NamedTask());
		assertThatCode(start(thread)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1);
		assertThat(recorded(thread)).isNull();
	}

	/** Two class entries but one number is refused, naming numbers first. */
	@Test
	void listsOfDifferentLengthAreRefused() {
		allow(new String[] { TASK, "*" }, new int[] { 1 });
		assertThatThrownBy(execute(new NamedTask())).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.thread.allowed.size", 1, 2));
	}

	/** Numbers without a class list count as a class list of length zero. */
	@Test
	void numbersWithoutClassesAreRefused() {
		allow(null, new int[] { 1, 1 });
		assertThatThrownBy(execute(new NamedTask())).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.thread.allowed.size", 2, 0));
	}

	/** A quota of one admits one creation and then refuses the next. */
	@Test
	void aQuotaOfOneAdmitsOneCreation() {
		allow(new String[] { TASK }, new int[] { 1 });
		assertThatCode(execute(new NamedTask())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(0);
	}

	/** A task reached as argument and as the receiver's task is counted once. */
	@Test
	void theSameTaskIsCountedOncePerCall() {
		allow(new String[] { TASK }, new int[] { 2 });
		NamedTask task = new NamedTask();
		Thread thread = new Thread(task);
		assertThatCode(
				() -> ThreadAdviceProbe.check(threadMode(), "create", Thread.class, "start", RUNNABLE, thread, task))
						.doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1);
	}

	/** An allowed supertype admits a task class that implements it. */
	@Test
	void anAllowedSupertypeAdmitsTheTask() {
		allow(new String[] { "java.lang.Runnable" }, new int[] { 1 });
		assertThatCode(execute(new NamedTask())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/** An allowed type the task does not implement refuses it. */
	@Test
	void anUnrelatedAllowedTypeRefusesTheTask() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
	}

	/** An allowed name no class loader knows does not admit a real task. */
	@Test
	void anUnknownAllowedNameRefusesTheTask() {
		allow(new String[] { "example.student.NoSuchTask" }, new int[] { 1 });
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
	}

	/** An entry for lambdas does not admit a task of a named class. */
	@Test
	void aLambdaEntryRefusesANamedTask() {
		allow(new String[] { "Lambda-Expression" }, new int[] { 1 });
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
	}

	/** The star admits any task while its own quota lasts. */
	@Test
	void theStarAdmitsUntilItsQuotaIsUsed() {
		allow(new String[] { "*" }, new int[] { 1 });
		assertThatCode(execute(new NamedTask())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
	}

	/** A named entry wins over the star and uses up only its own quota. */
	@Test
	void aNamedEntryWinsOverTheStar() {
		allow(new String[] { "*", TASK }, new int[] { 1, 1 });
		assertThatCode(execute(new NamedTask())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1, 0);
	}

	/** Without any thread rule a creation is refused with that reason. */
	@Test
	void noRuleRefusesACreation() {
		allow(new String[0], new int[0]);
		assertRefused(execute(new NamedTask()), NO_RULE);
	}

	/** Without any thread rule a manipulation is refused with that reason. */
	@Test
	void noRuleRefusesAManipulation() {
		allow(new String[0], new int[0]);
		assertRefused(manipulate(new Thread(new NamedTask())), NO_RULE);
	}

	/** Manipulating a thread of a listed class needs no quota and uses none. */
	@Test
	void aManipulationOfAListedThreadUsesNoQuota() {
		allow(new String[] { TASK }, new int[] { 0 });
		Thread thread = new Thread(new NamedTask());
		assertThatCode(manipulate(thread)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertThat(recorded(thread)).isNull();
	}

	/** The star also admits a manipulation without using its quota. */
	@Test
	void theStarAdmitsAManipulationWithoutQuota() {
		allow(new String[] { "*" }, new int[] { 0 });
		assertThatCode(manipulate(new Thread(new NamedTask()))).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/** Manipulating a thread of a class not on the list is refused. */
	@Test
	void aManipulationOfAnUnlistedThreadIsRefused() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		assertRefused(manipulate(new Thread(new NamedTask())), NOT_ALLOWED);
	}

	/** An admitted start remembers the task class of the thread. */
	@Test
	void anAdmittedStartRemembersTheTaskClass() {
		allow(new String[] { TASK }, new int[] { 1 });
		Thread thread = new Thread(new NamedTask());
		assertThatCode(start(thread)).doesNotThrowAnyException();
		assertThat(recorded(thread)).isEqualTo(TASK);
	}

	/** A refused start remembers nothing. */
	@Test
	void aRefusedStartRemembersNothing() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		Thread thread = new Thread(new NamedTask());
		assertRefused(start(thread), NOT_ALLOWED);
		assertThat(recorded(thread)).isNull();
	}

	/** A thread with its own work and no task is checked as its own class. */
	@Test
	void aThreadWithoutTaskIsCheckedAsItsOwnClass() {
		allow(new String[] { OwnWorkThread.class.getName() }, new int[] { 1 });
		Thread thread = new OwnWorkThread();
		assertThatCode(start(thread)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertThat(recorded(thread)).isEqualTo(OwnWorkThread.class.getName());
	}

	/** A refusal names the student method, the action and the task class. */
	@Test
	void aRefusalNamesMethodActionAndTask() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		assertThatThrownBy(execute(new NamedTask())).isInstanceOf(SecurityException.class)
				.hasMessageContaining(ThreadAdviceProbe.class.getName() + ".check")
				.hasMessageContaining(Messages.localized("security.advice.action.create")).hasMessageContaining(TASK);
	}

	/** A thread without task and without own work is checked as a thread. */
	@Test
	void aPlainThreadIsCheckedAsAThread() {
		allow(new String[] { Thread.class.getName() }, new int[] { 1 });
		Thread thread = new Thread();
		assertThatCode(start(thread)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertThat(recorded(thread)).isEqualTo(Thread.class.getName());
	}

	/** A plain thread is refused when only a task class is allowed. */
	@Test
	void aPlainThreadIsRefusedWhenOnlyATaskIsAllowed() {
		allow(new String[] { TASK }, new int[] { 1 });
		assertRefused(start(new Thread()), NOT_ALLOWED);
	}

	/** A task kept in a private field of the receiver is checked and counted. */
	@Test
	void aTaskKeptByTheReceiverIsCounted() {
		allow(new String[] { TASK }, new int[] { 1 });
		TaskHolder holder = new TaskHolder(new NamedTask());
		assertThatCode(() -> ThreadAdviceProbe.check(threadMode(), "create", TaskHolder.class, "run", NO_TYPES, holder))
				.doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/** A task kept by the receiver is refused when its class is not allowed. */
	@Test
	void aTaskKeptByTheReceiverIsRefusedWhenNotAllowed() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		TaskHolder holder = new TaskHolder(new NamedTask());
		assertThatThrownBy(
				() -> ThreadAdviceProbe.check(threadMode(), "create", TaskHolder.class, "run", NO_TYPES, holder))
						.isInstanceOf(SecurityException.class).hasMessageContaining(TASK);
		assertThat(remaining()).containsExactly(1);
	}
}
