package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox;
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

	/** Key of the reason given when an entry admits no further thread. */
	private static final String LIMIT = "security.advice.denial.reason.limit.used.up.thread";

	/** Key of the reason given when the policy has no thread rule at all. */
	private static final String NO_RULE = "security.advice.denial.reason.no.rule.thread";

	/** A task of its own named class, as a student would write one. */
	private static final class NamedTask implements Runnable {

		/** Does nothing; the task is never run. */
		@Override
		public void run() {
		}
	}

	/** A step of a future with its own named class. */
	private static final class NamedConsumer implements Consumer<Object> {

		/**
		 * Does nothing; the step is never run.
		 *
		 * @param value the value of the step before
		 */
		@Override
		public void accept(Object value) {
		}
	}

	/** A thread that brings its own work instead of a task. */
	private static final class OwnWorkThread extends Thread {

		/** Does nothing; the thread is never started. */
		@Override
		public void run() {
		}
	}

	/** A thread that keeps values in its fields which are no work of its own. */
	private static final class FieldKeepingThread extends Thread {

		/** A value the thread computes while it runs; only the checks read it. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final Supplier<String> value = () -> "value";

		/** Tasks the thread runs one after the other; only the checks read them. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final List<Runnable> jobs = new ArrayList<>(List.of(new NamedTask()));

		/** Another thread, which is checked when it starts; only the checks read it. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final Thread other = new OwnWorkThread();

		/** Creates a thread that brings its own work. */
		private FieldKeepingThread() {
		}

		/**
		 * Creates a thread that runs a task.
		 *
		 * @param task the task
		 */
		private FieldKeepingThread(Runnable task) {
			super(task);
		}
	}

	/** An executor that keeps the threads which run its tasks. */
	private static final class ThreadKeepingExecutor implements Executor {

		/** The threads of the executor; only the checks read them. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final List<Thread> workers = new ArrayList<>(List.of(new OwnWorkThread(), new OwnWorkThread()));

		/**
		 * Does nothing; no task is ever run.
		 *
		 * @param task the task
		 */
		@Override
		public void execute(Runnable task) {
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
		Messages.localized(LIMIT);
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
	protected void allow(String[] classes, int[] numbers) {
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
		return AdviceSettings.call(recordOwner(), "getRecordedThreadClass", new Class<?>[] { Thread.class }, thread);
	}

	/**
	 * Names the class that remembers the task class of each admitted thread.
	 *
	 * @return the class
	 */
	private Class<?> recordOwner() {
		return threadMode() == AOPMode.ASPECTJ ? JavaAspectJThreadSystemAdviceDefinitions.class
				: JavaInstrumentationThreadSystemCallSite.class;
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
		assertRefused(execute(new NamedTask()), LIMIT);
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
		assertRefused(execute(new NamedTask()), LIMIT);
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

	/** What a thread keeps in its fields needs no entry and uses no quota. */
	@Test
	void theFieldsOfAThreadAreNotCounted() {
		allow(new String[] { FieldKeepingThread.class.getName() }, new int[] { 1 });
		assertThatCode(start(new FieldKeepingThread())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		allow(new String[] { "*" }, new int[] { 2 });
		assertThatCode(start(new FieldKeepingThread())).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1);
		assertThatCode(start(new FieldKeepingThread())).doesNotThrowAnyException();
		assertRefused(start(new FieldKeepingThread()), LIMIT);
	}

	/** The task of a thread is still checked, whatever its fields hold. */
	@Test
	void theTaskOfAThreadWithFieldsIsStillChecked() {
		allow(new String[] { FieldKeepingThread.class.getName() }, new int[] { 1 });
		assertRefused(start(new FieldKeepingThread(new NamedTask())), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
	}

	/** An executor's own threads are not counted again with each task. */
	@Test
	void theThreadsAnExecutorKeepsAreNotCountedWithATask() {
		allow(new String[] { TASK }, new int[] { 1 });
		Executor executor = new ThreadKeepingExecutor();
		ThrowingCallable handOver = () -> ThreadAdviceProbe.check(threadMode(), "create", Executor.class, "execute",
				RUNNABLE, executor, new NamedTask());
		assertThatCode(handOver).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertRefused(handOver, LIMIT);
		allow(new String[] { OwnWorkThread.class.getName() }, new int[] { 1 });
		assertRefused(handOver, NOT_ALLOWED);
	}

	/**
	 * A publisher remembers the thread that subscribed first. Publishing still
	 * counts as an operation of the publisher, and its quota still ends.
	 *
	 * @throws ReflectiveOperationException if this JDK keeps no such thread
	 */
	@Test
	void theThreadAPublisherRemembersIsNotCounted() throws ReflectiveOperationException {
		allow(new String[] { "<implicit-thread-op:SubmissionPublisher.submit>" }, new int[] { 1 });
		try (SubmissionPublisher<Object> publisher = new SubmissionPublisher<>()) {
			ClosedObjects.put(publisher, SubmissionPublisher.class.getDeclaredField("owner"), Thread.currentThread());
			ThrowingCallable submit = () -> ThreadAdviceProbe.check(threadMode(), "create", SubmissionPublisher.class,
					"submit", new Class<?>[] { Object.class }, publisher, "item");
			assertThatCode(submit).doesNotThrowAnyException();
			assertThat(remaining()).containsExactly(0);
			assertRefused(submit, LIMIT);
		}
	}

	/**
	 * A policy that allows the class of the thread a publisher remembers allows
	 * publishing with it. When that entry is used up, the entry of the method
	 * counts.
	 *
	 * @throws ReflectiveOperationException if this JDK keeps no such thread
	 */
	@Test
	void theThreadAPublisherRemembersMayPayForPublishing() throws ReflectiveOperationException {
		allow(new String[] { Thread.class.getName(), "<implicit-thread-op:SubmissionPublisher.submit>" },
				new int[] { 1, 1 });
		try (SubmissionPublisher<Object> publisher = new SubmissionPublisher<>()) {
			ClosedObjects.put(publisher, SubmissionPublisher.class.getDeclaredField("owner"), new Thread());
			ThrowingCallable submit = () -> ThreadAdviceProbe.check(threadMode(), "create", SubmissionPublisher.class,
					"submit", new Class<?>[] { Object.class }, publisher, "item");
			assertThatCode(submit).doesNotThrowAnyException();
			assertThat(remaining()).containsExactly(0, 1);
			assertThatCode(submit).doesNotThrowAnyException();
			assertThat(remaining()).containsExactly(0, 0);
			assertRefused(submit, LIMIT);
		}
	}

	/**
	 * Names the class that holds the thread helpers of the backend under test.
	 *
	 * @return the helper class
	 */
	private Class<?> helpers() {
		return threadMode() == AOPMode.ASPECTJ ? JavaAspectJThreadSystemAdviceDefinitions.class
				: JavaInstrumentationAdviceThreadSystemToolbox.class;
	}

	/**
	 * Calls a hidden thread helper of the backend under test.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private <T> T helper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(helpers(), name, types, arguments);
	}

	/**
	 * Builds the backend's own description of a thread to check.
	 *
	 * @param className the class name it carries, or null
	 * @return the description
	 * @throws ReflectiveOperationException if the description type is missing
	 */
	private Object threadTarget(String className) throws ReflectiveOperationException {
		Constructor<?> constructor = threadTargetType().getDeclaredConstructor(String.class);
		constructor.setAccessible(true);
		return constructor.newInstance(className);
	}

	/**
	 * Names the backend's own type describing a thread to check.
	 *
	 * @return the type
	 * @throws ClassNotFoundException if the type is missing
	 */
	private Class<?> threadTargetType() throws ClassNotFoundException {
		return Class.forName(helpers().getPackageName() + ".ThreadTarget", false, helpers().getClassLoader());
	}

	/**
	 * Asks the backend whether a thread is refused under the given lists.
	 *
	 * @param target  the thread description, or null
	 * @param classes the allowed classes
	 * @param numbers the quotas
	 * @return whether it is refused
	 * @throws ClassNotFoundException if the description type is missing
	 */
	private boolean forbidden(Object target, String[] classes, int[] numbers) throws ClassNotFoundException {
		return helper("checkIfThreadIsForbidden",
				new Class<?>[] { threadTargetType(), String[].class, int[].class, boolean.class }, target, classes,
				numbers, true);
	}

	/**
	 * Runs the check for an operation that starts threads without handing over a
	 * task, as if supervised code called it.
	 *
	 * @param owner  the class declaring the operation
	 * @param method the operation
	 * @param types  its parameter types
	 * @param items  its arguments, none of them a task
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable implicit(Class<?> owner, String method, Class<?>[] types, Object... items) {
		return () -> ThreadAdviceProbe.check(threadMode(), "create", owner, method, types, null, items);
	}

	/** A parallel stream needs an entry of its own and uses its quota. */
	@Test
	void aParallelStreamNeedsItsOwnEntry() {
		allow(new String[] { "<implicit-thread-op:parallelStream>" }, new int[] { 1 });
		assertThatCode(implicit(Collection.class, "parallelStream", NO_TYPES)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
		assertRefused(implicit(Collection.class, "parallelStream", NO_TYPES), LIMIT);
	}

	/** The star admits named thread classes, but no parallel operation. */
	@Test
	void theStarDoesNotAdmitAParallelOperation() {
		allow(new String[] { "*" }, new int[] { 5 });
		assertRefused(implicit(Stream.class, "parallel", NO_TYPES), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(5);
	}

	/**
	 * Publishing an item counts as an operation of the publisher, by its method.
	 */
	@Test
	void publishingNeedsTheEntryOfItsMethod() {
		allow(new String[] { "<implicit-thread-op:SubmissionPublisher.submit>" }, new int[] { 1 });
		Class<?>[] item = new Class<?>[] { Object.class };
		assertRefused(implicit(SubmissionPublisher.class, "offer", item, "item"), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
		assertThatCode(implicit(SubmissionPublisher.class, "submit", item, "item")).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/** Submitting to any other type without a task starts nothing to check. */
	@Test
	void submittingWithoutATaskElsewhereIsNotCounted() {
		allow(new String[] { TASK }, new int[] { 1 });
		assertThatCode(implicit(ExecutorService.class, "submit", new Class<?>[] { Object.class }, "item"))
				.doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(1);
	}

	/** Only the operations that start threads behind the scenes get a name. */
	@Test
	void onlyKnownOperationsGetAnImplicitName() {
		Class<?>[] types = new Class<?>[] { String.class, String.class };
		assertThat((String) helper("implicitThreadOperationToken", types, "java.util.List", null)).isNull();
		assertThat((String) helper("implicitThreadOperationToken", types, "java.util.List", "stream")).isNull();
		assertThat((String) helper("implicitThreadOperationToken", types, "java.util.List", "offer")).isNull();
		assertThat((String) helper("implicitThreadOperationToken", types, SubmissionPublisher.class.getName(), "offer"))
				.isEqualTo("<implicit-thread-op:SubmissionPublisher.offer>");
	}

	/** Without a supervised package, no caller counts as supervised. */
	@Test
	void withoutAPackageNoCallerIsSupervised() {
		Class<?>[] types = new Class<?>[] { String.class };
		assertThat((Boolean) helper("isImmediateCallerWithinRestrictedPackage", types, (Object) null)).isFalse();
		assertThat((Boolean) helper("isImmediateCallerWithinRestrictedPackage", types, "")).isFalse();
	}

	/**
	 * A missing quota list refuses, and a missing thread or class name is not
	 * refused, since there is nothing to check.
	 *
	 * @throws ReflectiveOperationException if the description type is missing
	 */
	@Test
	void missingPartsDecideAsDocumented() throws ReflectiveOperationException {
		assertThat((Boolean) helper("handleFoundClassIsForbidden", new Class<?>[] { int[].class, int.class }, null, 0))
				.isTrue();
		assertThat(forbidden(null, new String[] { TASK }, new int[] { 1 })).isFalse();
		assertThat(forbidden(threadTarget(null), new String[] { TASK }, new int[] { 1 })).isFalse();
		assertThat(forbidden(threadTarget(TASK), new String[0], new int[] { 1 })).isTrue();
		assertThat(forbidden(threadTarget(TASK), new String[] { TASK }, null)).isTrue();
		assertThat(forbidden(threadTarget(TASK), new String[] { TASK }, new int[0])).isTrue();
		assertThat(forbidden(threadTarget(TASK), null, new int[] { 1 })).isTrue();
		assertThat(remaining()).isNull();
	}

	/** Nothing, a plain text and a byte array name no thread class. */
	@Test
	void nonTasksNameNoThreadClass() {
		Class<?>[] one = new Class<?>[] { Object.class };
		assertThat((String) helper("variableToClassname", one, (Object) null)).isNull();
		assertThat((String) helper("variableToClassname", one, "text")).isNull();
		assertThat((Boolean) helper("isThreadFieldHolder", one, (Object) null)).isFalse();
		Set<String> names = new LinkedHashSet<>();
		helper("collectThreadClassNames", new Class<?>[] { Object.class, Collection.class }, new Byte[] { 1 }, names);
		helper("collectThreadClassNames", new Class<?>[] { Object.class, Collection.class }, new byte[] { 1 }, names);
		helper("collectThreadClassNames", new Class<?>[] { Object.class, Collection.class },
				new Object[] { new NamedTask(), "text" }, names);
		assertThat(names).containsExactly(TASK);
	}

	/** An object without a task field is refused as a thread holder. */
	@Test
	void aHolderWithoutTaskFieldIsRefused() {
		assertThatThrownBy(() -> helper("getTaskFromThreadFieldHolder", new Class<?>[] { Object.class }, "no holder"))
				.isInstanceOf(SecurityException.class).hasCauseInstanceOf(NoSuchFieldException.class);
	}

	/**
	 * When plain reflection may not open a holder's class, the task is still read
	 * by the fallback, both when it is empty and when it holds a task.
	 *
	 * @throws ReflectiveOperationException if the JDK classes used are missing
	 */
	@Test
	void aClosedHolderIsReadByTheFallback() throws ReflectiveOperationException {
		Class<?> holderType = Class.forName("javax.management.monitor.Monitor$SchedulerTask");
		Class<?> taskType = Class.forName("javax.management.monitor.Monitor$MonitorTask");
		Object holder = ClosedObjects.allocate(holderType);
		Class<?>[] one = new Class<?>[] { Object.class };
		assertThat((String) helper("getTaskFromThreadFieldHolder", one, holder)).isNull();
		ClosedObjects.put(holder, holderType.getDeclaredField("task"), ClosedObjects.allocate(taskType));
		assertThat((String) helper("getTaskFromThreadFieldHolder", one, holder)).isEqualTo(taskType.getName());
	}

	/**
	 * When plain reflection may not open a field, its value is still read by the
	 * fallback.
	 *
	 * @throws NoSuchFieldException if the JDK field used is missing
	 */
	@Test
	void aClosedFieldIsReadByTheFallback() throws NoSuchFieldException {
		ZonedDateTime moment = ZonedDateTime.of(2026, 12, 1, 12, 0, 0, 0, ZoneOffset.UTC);
		Object value = helper("readField", new Class<?>[] { Field.class, Object.class },
				ZonedDateTime.class.getDeclaredField("dateTime"), moment);
		assertThat(value).isEqualTo(moment.toLocalDateTime());
	}

	/**
	 * A virtual thread is named by its task, as a platform thread is, although it
	 * keeps the task elsewhere.
	 *
	 * @throws ReflectiveOperationException if the JDK has no virtual threads
	 */
	@Test
	void aVirtualThreadIsNamedByItsTask() throws ReflectiveOperationException {
		assumeTrue(Runtime.version().feature() >= 21, "virtual threads exist from Java 21 on");
		Thread thread = ClosedObjects.unstartedVirtualThread(new NamedTask());
		assertThat((String) helper("variableToClassname", new Class<?>[] { Object.class }, thread))
				.isEqualTo(NamedTask.class.getName());
	}

	/**
	 * Remembering no class keeps nothing, and remembering a thread again replaces
	 * the class remembered before. The entry is removed again afterwards.
	 *
	 * @throws ReflectiveOperationException if the remembered classes cannot be read
	 */
	@Test
	void rememberingAgainReplacesTheClass() throws ReflectiveOperationException {
		Class<?>[] types = new Class<?>[] { Thread.class, String.class };
		Thread thread = new Thread(new NamedTask());
		try {
			AdviceSettings.call(recordOwner(), "recordAllowedThread", types, thread, null);
			assertThat(recorded(thread)).isNull();
			AdviceSettings.call(recordOwner(), "recordAllowedThread", types, thread, "first");
			AdviceSettings.call(recordOwner(), "recordAllowedThread", types, thread, "second");
			assertThat(recorded(thread)).isEqualTo("second");
		} finally {
			forgetRecorded(thread);
		}
		assertThat(recorded(thread)).isNull();
	}

	/**
	 * Removes what the backend remembers about a thread, so no test leaves an entry
	 * behind.
	 *
	 * @param thread the thread
	 * @throws ReflectiveOperationException if the remembered classes cannot be read
	 */
	@SuppressWarnings("unchecked")
	private void forgetRecorded(Thread thread) throws ReflectiveOperationException {
		Field field = recordOwner().getDeclaredField("ALLOWED_THREAD_CLASSES");
		field.setAccessible(true);
		Map<WeakReference<Thread>, String> remembered = (Map<WeakReference<Thread>, String>) field.get(null);
		synchronized (remembered) {
			remembered.keySet().removeIf(reference -> reference.get() == thread);
		}
	}

	/**
	 * A thread description shows its class name, or a placeholder when it has none.
	 *
	 * @throws ReflectiveOperationException if the description type is missing
	 */
	@Test
	void aThreadDescriptionShowsItsClass() throws ReflectiveOperationException {
		Method display = threadTargetType().getDeclaredMethod("toDisplayString");
		display.setAccessible(true);
		assertThat(display.invoke(threadTarget(null))).isEqualTo("<unknown>");
		assertThat(display.invoke(threadTarget(TASK))).isEqualTo(TASK);
	}

	/**
	 * A check started while another check runs on the same thread is skipped, as
	 * only the outermost call is checked; outside it the same call is refused.
	 */
	@Test
	void aNestedThreadCheckIsSkipped() {
		allow(new String[] { CALLABLE }, new int[] { 1 });
		AdviceSettings.whileACheckRuns(threadMode(),
				() -> assertThatCode(execute(new NamedTask())).doesNotThrowAnyException());
		assertRefused(execute(new NamedTask()), NOT_ALLOWED);
		assertThat(remaining()).containsExactly(1);
	}

	/**
	 * A task written as a lambda counts only for the lambda entry, and that entry's
	 * quota is used.
	 */
	@Test
	void aLambdaTaskCountsOnlyForTheLambdaEntry() {
		Runnable lambda = () -> {
		};
		allow(new String[] { TASK }, new int[] { 1 });
		assertRefused(execute(lambda), NOT_ALLOWED);
		allow(new String[] { "Lambda-Expression" }, new int[] { 1 });
		assertThatCode(execute(lambda)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/**
	 * Tasks handed over in a list are each looked at, so a refused task after an
	 * allowed one is still found, and each task uses the quota of its class.
	 */
	@Test
	void tasksInAListAreCheckedAndEachUsesTheQuota() {
		Runnable lambda = () -> {
		};
		ThrowingCallable mixed = () -> ThreadAdviceProbe.check(threadMode(), "create", ExecutorService.class,
				"invokeAll", new Class<?>[] { Collection.class }, null, List.of(new NamedTask(), lambda));
		ThrowingCallable invokeAll = () -> ThreadAdviceProbe.check(threadMode(), "create", ExecutorService.class,
				"invokeAll", new Class<?>[] { Collection.class }, null, List.of(new NamedTask(), new NamedTask()));
		allow(new String[] { TASK }, new int[] { 2 });
		assertRefused(mixed, NOT_ALLOWED);
		allow(new String[] { CALLABLE }, new int[] { 1 });
		assertRefused(invokeAll, NOT_ALLOWED);
		allow(new String[] { TASK }, new int[] { 1 });
		assertRefused(invokeAll, LIMIT);
		allow(new String[] { TASK }, new int[] { 2 });
		assertThatCode(invokeAll).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/**
	 * Tasks in a collection Ares does not read are refused as something it could
	 * not inspect, so the feedback level applies. The message names the method, the
	 * call and the collection.
	 */
	@Test
	void aBatchAresCannotReadIsRefusedAsUninspectable() {
		allow(new String[] { TASK }, new int[] { 1 });
		Collection<Runnable> view = Collections.unmodifiableList(List.of(new NamedTask()));
		assertThatThrownBy(() -> ThreadAdviceProbe.check(threadMode(), "create", ExecutorService.class, "invokeAll",
				new Class<?>[] { Collection.class }, null, view)).isInstanceOf(SecurityException.class)
						.hasMessageContaining(ThreadAdviceProbe.class.getName() + ".check")
						.hasMessageContaining("java.util.concurrent.ExecutorService.invokeAll(java.util.Collection)")
						.hasMessageContaining(view.getClass().getName()).extracting("kind").isEqualTo("uninspectable");
		assertThat(remaining()).containsExactly(1);
	}

	/** A step of a future is named by the function it runs. */
	@Test
	void aStepOfAFutureIsNamedByItsFunction() {
		AtomicReference<Runnable> step = new AtomicReference<>();
		CompletableFuture.completedFuture(1).thenAcceptAsync(new NamedConsumer(), step::set);
		assertThat((String) helper("variableToClassname", new Class<?>[] { Object.class }, step.get()))
				.isEqualTo(NamedConsumer.class.getName());
		assertThat((String) helper("variableToClassname", new Class<?>[] { Object.class }, new Thread(step.get())))
				.isEqualTo(NamedConsumer.class.getName());
	}

	/**
	 * Runs the check of an operation on the given receiver, as if supervised code
	 * called it.
	 *
	 * @param owner    the class declaring the operation
	 * @param method   the operation
	 * @param types    its parameter types
	 * @param receiver the receiver
	 * @param items    its arguments
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable on(Class<?> owner, String method, Class<?>[] types, Object receiver, Object... items) {
		return () -> ThreadAdviceProbe.check(threadMode(), "create", owner, method, types, receiver, items);
	}

	/**
	 * A step of a future that runs on another thread is counted by the class of its
	 * function when it is requested, not when the thread starts.
	 */
	@Test
	void aStepOnAnotherThreadIsCountedByItsFunction() {
		CompletableFuture<Object> future = CompletableFuture.completedFuture(1);
		ThrowingCallable accept = on(CompletableFuture.class, "thenAcceptAsync", new Class<?>[] { Consumer.class },
				future, new NamedConsumer());
		ThrowingCallable run = on(CompletableFuture.class, "runAfterBothAsync",
				new Class<?>[] { CompletionStage.class, Runnable.class }, future, CompletableFuture.completedFuture(2),
				new NamedTask());
		allow(new String[] { NamedConsumer.class.getName(), TASK }, new int[] { 1, 1 });
		assertThatCode(accept).doesNotThrowAnyException();
		assertThatCode(run).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0, 0);
		assertRefused(accept, LIMIT);
		allow(new String[] { TASK }, new int[] { 1 });
		assertRefused(accept, NOT_ALLOWED);
	}

	/** Waiting with a time limit is counted by the JDK's timer task. */
	@Test
	void aTimeLimitOnAFutureIsCountedByTheTimerTask() {
		Class<?>[] limit = { long.class, TimeUnit.class };
		ThrowingCallable timeout = on(CompletableFuture.class, "orTimeout", limit, new CompletableFuture<>(), 1L,
				TimeUnit.SECONDS);
		allow(new String[] { TASK }, new int[] { 1 });
		assertRefused(timeout, NOT_ALLOWED);
		allow(new String[] { "java.util.concurrent.CompletableFuture$Timeout" }, new int[] { 1 });
		assertThatCode(timeout).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}

	/**
	 * A bulk operation of a concurrent map counts as the implicit parallel
	 * operation, unless its threshold keeps it on the calling thread.
	 */
	@Test
	void aBulkOperationOfAConcurrentMapNeedsTheParallelEntry() {
		ConcurrentHashMap<Integer, Integer> map = new ConcurrentHashMap<>(Map.of(1, 1));
		Class<?>[] types = { long.class, BiConsumer.class };
		BiConsumer<Object, Object> nothing = (key, value) -> {
		};
		allow(new String[] { "Lambda-Expression" }, new int[] { 5 });
		assertRefused(on(ConcurrentHashMap.class, "forEach", types, map, 1L, nothing), NOT_ALLOWED);
		assertThatCode(on(ConcurrentHashMap.class, "forEach", types, map, Long.MAX_VALUE, nothing))
				.doesNotThrowAnyException();
		assertThatCode(on(ConcurrentHashMap.class, "forEach", new Class<?>[] { BiConsumer.class }, map, nothing))
				.doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(5);
		allow(new String[] { "<implicit-thread-op:parallel>" }, new int[] { 1 });
		assertThatCode(on(ConcurrentHashMap.class, "forEach", types, map, 1L, nothing)).doesNotThrowAnyException();
		assertThat(remaining()).containsExactly(0);
	}
}
