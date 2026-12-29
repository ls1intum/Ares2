package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveTask;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * Supervised code that hands tasks to a fork-join pool without naming the pool.
 */
public final class ForkingMain {

	/** Hidden constructor of a utility class. */
	private ForkingMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** A task that computes one. */
	public static class One extends RecursiveTask<Integer> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** A task kept in a field, which this one never starts. */
		@SuppressWarnings({ "unused", "PMD.UnusedPrivateField" })
		private final transient Runnable kept = new UnlistedTask();

		/**
		 * Computes one.
		 *
		 * @return one
		 */
		@Override
		protected Integer compute() {
			return 1;
		}
	}

	/** A task no allowance names. */
	public static final class Unlisted extends RecursiveTask<Integer> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/**
		 * Computes two.
		 *
		 * @return two
		 */
		@Override
		protected Integer compute() {
			return 2;
		}
	}

	/** A task that forks others from inside its pool. */
	public static final class Splitting extends RecursiveTask<Integer> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** How many tasks it forks in each way. */
		private final int parts;

		/**
		 * Creates the task.
		 *
		 * @param parts how many tasks to fork in each way
		 */
		public Splitting(int parts) {
			this.parts = parts;
		}

		/**
		 * Forks tasks one by one, as an array and as a list, and adds them up.
		 *
		 * @return the sum
		 */
		@Override
		protected Integer compute() {
			List<ForkJoinTask<Integer>> all = new ArrayList<>(unlisted(parts));
			all.forEach(ForkJoinTask::fork);
			ForkJoinTask<?>[] array = unlisted(parts).toArray(new ForkJoinTask<?>[0]);
			invokeAll(array);
			all.addAll(invokeAll(unlisted(parts)));
			return all.stream().mapToInt(ForkJoinTask::join).sum() + array.length * 2;
		}
	}

	/**
	 * Builds tasks no allowance names.
	 *
	 * @param tasks how many
	 * @return the tasks
	 */
	private static List<ForkJoinTask<Integer>> unlisted(int tasks) {
		List<ForkJoinTask<Integer>> list = new ArrayList<>();
		for (int i = 0; i < tasks; i++) {
			list.add(new Unlisted());
		}
		return list;
	}

	/**
	 * Builds tasks an allowance can name.
	 *
	 * @param tasks how many
	 * @return the tasks
	 */
	private static List<ForkJoinTask<Integer>> ones(int tasks) {
		List<ForkJoinTask<Integer>> list = new ArrayList<>();
		for (int i = 0; i < tasks; i++) {
			list.add(new One());
		}
		return list;
	}

	/**
	 * Forks tasks one by one from outside a pool and adds up their results.
	 *
	 * @param tasks how many
	 * @return the sum
	 */
	public static int fork(int tasks) {
		int sum = 0;
		for (ForkJoinTask<Integer> task : ones(tasks)) {
			sum += task.fork().join();
		}
		return sum;
	}

	/** Forks one task no allowance names. */
	public static void forkUnlisted() {
		new Unlisted().fork();
	}

	/** Forks one task no allowance names, through a method reference. */
	public static void forkUnlistedByReference() {
		Function<Unlisted, ForkJoinTask<Integer>> fork = Unlisted::fork;
		fork.apply(new Unlisted());
	}

	/** A task that forks itself through {@code super}. */
	private static final class ForkingItself extends RecursiveTask<Integer> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** Forks this task. */
		void start() {
			super.fork();
		}

		/**
		 * Computes three.
		 *
		 * @return three
		 */
		@Override
		protected Integer compute() {
			return 3;
		}
	}

	/** Forks one task no allowance names, through {@code super}. */
	public static void forkUnlistedThroughSuper() {
		new ForkingItself().start();
	}

	/**
	 * Hands over an adapted task and waits for it.
	 *
	 * @param task the task to adapt
	 */
	public static void forkAdapted(Runnable task) {
		ForkJoinTask.adapt(task).fork().join();
	}

	/**
	 * Hands over an adapted task no allowance names, with a result.
	 */
	public static void forkAdaptedUnlistedWithResult() {
		ForkJoinTask.adapt(new UnlistedTask(), "done").fork().join();
	}

	/** Hands over an adapted call no allowance names. */
	public static void forkAdaptedUnlistedCall() {
		ForkJoinTask.adapt(new UnlistedCall()).fork().join();
	}

	/** Hands an adapted task no allowance names to a pool. */
	public static void submitAdaptedUnlisted() {
		ForkJoinPool.commonPool().submit(ForkJoinTask.adapt(new UnlistedTask())).join();
	}

	/**
	 * Runs two tasks at once and adds up their results.
	 *
	 * @param second whether the second one is a task no allowance names
	 * @return the sum
	 */
	public static int invokePair(boolean second) {
		ForkJoinTask<Integer> left = new One();
		ForkJoinTask<Integer> right = second ? new Unlisted() : new One();
		ForkJoinTask.invokeAll(left, right);
		return left.join() + right.join();
	}

	/**
	 * Runs two tasks at once that are collections as well.
	 *
	 * @return the sum of their results
	 */
	public static int invokePairOfCollections() {
		ForkJoinTask<Integer> left = new OneOfMany();
		ForkJoinTask<Integer> right = new OneOfMany();
		ForkJoinTask.invokeAll(left, right);
		return left.join() + right.join();
	}

	/** Runs two tasks no allowance names, through a method reference. */
	public static void invokePairByReference() {
		BiConsumer<ForkJoinTask<?>, ForkJoinTask<?>> run = ForkJoinTask::invokeAll;
		run.accept(new Unlisted(), new Unlisted());
	}

	/**
	 * Runs tasks given as an array and adds up their results.
	 *
	 * @param tasks how many
	 * @return the sum
	 */
	public static int invokeArray(int tasks) {
		ForkJoinTask<?>[] array = ones(tasks).toArray(new ForkJoinTask<?>[0]);
		ForkJoinTask.invokeAll(array);
		int sum = 0;
		for (ForkJoinTask<?> task : array) {
			sum += (Integer) task.join();
		}
		return sum;
	}

	/**
	 * Runs tasks given as an array, through a method reference.
	 *
	 * @param tasks how many
	 * @return the sum
	 */
	public static int invokeArrayByReference(int tasks) {
		ForkJoinTask<?>[] array = ones(tasks).toArray(new ForkJoinTask<?>[0]);
		Consumer<ForkJoinTask<?>[]> run = ForkJoinTask::invokeAll;
		run.accept(array);
		int sum = 0;
		for (ForkJoinTask<?> task : array) {
			sum += (Integer) task.join();
		}
		return sum;
	}

	/**
	 * Runs tasks given as a list.
	 *
	 * @param tasks how many
	 * @return whether the JDK's method returned the list it was given
	 */
	public static boolean invokeList(int tasks) {
		Collection<ForkJoinTask<Integer>> given = ones(tasks);
		Collection<ForkJoinTask<Integer>> returned = ForkJoinTask.invokeAll(given);
		return given == returned && returned.stream().allMatch(task -> task.join() == 1);
	}

	/**
	 * Runs tasks given as a list, through a method reference.
	 *
	 * @param tasks how many
	 * @return whether the JDK's method returned the list it was given
	 */
	public static boolean invokeListByReference(int tasks) {
		Collection<ForkJoinTask<Integer>> given = ones(tasks);
		UnaryOperator<Collection<ForkJoinTask<Integer>>> run = ForkJoinTask::invokeAll;
		Collection<ForkJoinTask<Integer>> returned = run.apply(given);
		return given == returned && returned.stream().allMatch(task -> task.join() == 1);
	}

	/**
	 * Runs tasks given as a list Ares does not read.
	 */
	public static void invokeUnreadableList() {
		ForkJoinTask.invokeAll(new StudentTaskList(ones(1)));
	}

	/** A list of tasks with a body of its own. */
	private static final class StudentTaskList extends ArrayList<ForkJoinTask<Integer>> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/**
		 * Copies tasks.
		 *
		 * @param tasks the tasks
		 */
		StudentTaskList(Collection<ForkJoinTask<Integer>> tasks) {
			super(tasks);
		}
	}

	/** A task class with an {@code invokeAll} of its own, which runs nothing. */
	private abstract static class Hiding extends RecursiveTask<Integer> {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/**
		 * Counts tasks instead of running them.
		 *
		 * @param tasks the tasks
		 */
		public static void invokeAll(ForkJoinTask<?>... tasks) {
			Math.sqrt(tasks.length);
		}
	}

	/** Calls a method of its own that only has the name of the JDK's. */
	public static void callAMethodOfTheSameName() {
		Hiding.invokeAll(new Unlisted(), new Unlisted(), new Unlisted());
	}

	/**
	 * Lets a pool run a task that forks more tasks.
	 *
	 * @param parts how many tasks it forks in each way
	 * @return the sum of their results
	 */
	public static int splitInsideAPool(int parts) {
		return ForkJoinPool.commonPool().invoke(new Splitting(parts));
	}

	/**
	 * Lets one pool with one worker run tasks one after the other and waits for
	 * each.
	 *
	 * @param submit whether to submit the tasks instead of invoking them
	 * @param tasks  how many
	 * @return the sum of their results
	 */
	public static int runOnOnePool(boolean submit, int tasks) {
		ForkJoinPool pool = new ForkJoinPool(1);
		int sum = 0;
		try {
			for (ForkJoinTask<Integer> task : ones(tasks)) {
				sum += submit ? pool.submit(task).join() : pool.invoke(task);
			}
		} finally {
			pool.shutdown();
		}
		return sum;
	}
}
