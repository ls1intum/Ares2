package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.ThreadSystemContract;

import example.student.ThreadAdviceProbe;

/** Runs the shared thread rules against this backend. */
class JavaAspectJThreadSystemContractTest extends ThreadSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode threadMode() {
		return AOPMode.ASPECTJ;
	}

	/** The refusal of a class the policy does not name contains the class. */
	private static final String TASK = "NamedCall";

	/** A task with a result. */
	private static final class NamedCall implements Callable<Integer> {

		/**
		 * Returns one. The task is never run.
		 *
		 * @return one
		 */
		@Override
		public Integer call() {
			return 1;
		}
	}

	/**
	 * Runs the check for a call on the common pool. The Java version need not have
	 * the method.
	 *
	 * @param method     the method of {@code ForkJoinPool}
	 * @param types      its parameter types
	 * @param parameters the arguments
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable handOver(String method, Class<?>[] types, Object... parameters) {
		return () -> ThreadAdviceProbe.check(threadMode(), "create", ForkJoinPool.class, method, types,
				ForkJoinPool.commonPool(), parameters);
	}

	/**
	 * The ways newer Java versions hand a task to a fork-join pool count it by its
	 * class, once for each task.
	 */
	@Test
	void theNewerPoolMethodsCountTheTask() {
		Class<?>[] task = { ForkJoinTask.class };
		Class<?>[] timed = { Callable.class, long.class, TimeUnit.class, Consumer.class };
		Class<?>[] batch = { Collection.class };
		for (ThrowingCallable call : List.of(handOver("lazySubmit", task, ForkJoinTask.adapt(new NamedCall())),
				handOver("externalSubmit", task, ForkJoinTask.adapt(new NamedCall())),
				handOver("submitWithTimeout", timed, new NamedCall(), 1L, TimeUnit.SECONDS, null))) {
			allow(new String[] { NamedCall.class.getName() }, new int[] { 1 });
			assertThatCode(call).doesNotThrowAnyException();
			assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessageContaining(TASK);
		}
		ThrowingCallable two = handOver("invokeAllUninterruptibly", batch, List.of(new NamedCall(), new NamedCall()));
		allow(new String[] { NamedCall.class.getName() }, new int[] { 3 });
		assertThatCode(two).doesNotThrowAnyException();
		assertThatThrownBy(two).isInstanceOf(SecurityException.class).hasMessageContaining(TASK);
	}

	/**
	 * A task from {@code adaptInterruptible} counts by the class it wraps.
	 *
	 * @throws ReflectiveOperationException if the method cannot be called
	 */
	@Test
	void anInterruptibleAdaptedTaskCountsByWhatItWraps() throws ReflectiveOperationException {
		Method adapt = Arrays.stream(ForkJoinTask.class.getMethods())
				.filter(method -> "adaptInterruptible".equals(method.getName())
						&& Arrays.equals(method.getParameterTypes(), new Class<?>[] { Callable.class }))
				.findAny().orElse(null);
		assumeTrue(adapt != null, "This Java version has no such method");
		allow(new String[] { NamedCall.class.getName() }, new int[] { 1 });
		ThrowingCallable call = handOver("submit", new Class<?>[] { ForkJoinTask.class },
				adapt.invoke(null, new NamedCall()));
		assertThatCode(call).doesNotThrowAnyException();
		assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessageContaining(TASK);
	}

	/** A publisher of a library that hands tasks on as well. */
	private static final class ExecutingPublisher extends SubmissionPublisher<String> implements Executor {

		/**
		 * Does nothing. No task is ever run.
		 *
		 * @param task the task
		 */
		@Override
		public void execute(Runnable task) {
		}

		/**
		 * Does nothing. No task is ever run.
		 *
		 * @param task the task
		 */
		public void submit(Runnable task) {
		}
	}

	/**
	 * A publisher that is an executor too counts the task it is given, since its
	 * own code may not be woven.
	 */
	@Test
	void aPublisherThatIsAnExecutorCountsItsTask() {
		Runnable task = new Thread();
		try (ExecutingPublisher publisher = new ExecutingPublisher()) {
			for (String method : List.of("execute", "submit")) {
				ThrowingCallable call = () -> ThreadAdviceProbe.check(threadMode(), "create", ExecutingPublisher.class,
						method, new Class<?>[] { Runnable.class }, publisher, task);
				allow(new String[] { "java.lang.Thread" }, new int[] { 1 });
				assertThatCode(call).doesNotThrowAnyException();
				assertThatThrownBy(call).isInstanceOf(SecurityException.class).hasMessageContaining("java.lang.Thread");
			}
		}
	}
}
