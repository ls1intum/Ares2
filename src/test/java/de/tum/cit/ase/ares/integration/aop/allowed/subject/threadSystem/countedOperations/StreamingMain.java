package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;
import java.util.Spliterator;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Supervised code that evaluates streams in parallel and hands tasks to a
 * starter it is given, so a test can check how the allowances count both.
 */
public final class StreamingMain {

	/**
	 * How many numbers each stream sums up, enough for several workers.
	 */
	private static final int NUMBERS = 200_000;

	/**
	 * Hidden constructor of a utility class.
	 */
	private StreamingMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Counts the elements of a list with {@code parallelStream}.
	 *
	 * @return how many there are
	 */
	public static long parallelStream() {
		return Collections.nCopies(NUMBERS, 1).parallelStream().mapToInt(Integer::intValue).sum();
	}

	/**
	 * Counts numbers with a stream made parallel by {@code parallel}.
	 *
	 * @return how many there are
	 */
	public static long parallel() {
		return IntStream.range(0, NUMBERS).parallel().map(number -> 1).sum();
	}

	/**
	 * Counts the elements of a list with {@code StreamSupport}.
	 *
	 * @param parallel whether the stream runs in parallel from the start
	 * @return how many there are
	 */
	public static long streamSupport(boolean parallel) {
		return StreamSupport.stream(Collections.nCopies(NUMBERS, 1).spliterator(), parallel).mapToInt(Integer::intValue)
				.sum();
	}

	/**
	 * Joins a parallel stream with an ordinary one and counts the numbers of both.
	 *
	 * @return how many there are
	 */
	public static long joinedParallelStreams() {
		IntStream joined = IntStream.concat(IntStream.range(0, NUMBERS).parallel(), IntStream.range(0, NUMBERS));
		return joined.map(number -> 1).sum();
	}

	/**
	 * Hands {@code StreamSupport.stream} to the JDK, which calls it.
	 *
	 * @return how many elements the stream has
	 */
	public static long handedOverParallelStream() {
		BiFunction<Spliterator<Integer>, Boolean, Stream<Integer>> maker = StreamSupport::stream;
		return maker.andThen(Stream::count).apply(List.of(1).spliterator(), true);
	}

	/**
	 * Streams a list whose {@code spliterator} itself makes a parallel stream.
	 *
	 * @return how many elements the list has
	 */
	public static long parallelStreamOverAStreamingList() {
		return new StreamingList().parallelStream().count();
	}

	/**
	 * Starts a thread inside a parallel stream.
	 *
	 * @return how many threads were started
	 */
	public static long threadInsideAParallelStream() {
		return IntStream.range(0, 1).parallel().peek(number -> new Thread(new UnlistedTask()).start()).sum() + 1L;
	}

	/**
	 * Hands allowed tasks to a starter.
	 *
	 * @param starter runs each task on a thread
	 * @param tasks   how many tasks to hand over
	 */
	public static void startCounted(Consumer<Runnable> starter, int tasks) {
		for (int i = 0; i < tasks; i++) {
			starter.accept(new CountedTask());
		}
	}

	/**
	 * Hands a task no allowance names to a starter.
	 *
	 * @param starter runs the task on a thread
	 */
	public static void startUnlisted(Consumer<Runnable> starter) {
		starter.accept(new UnlistedTask());
	}

	/** A list whose {@code spliterator} makes a parallel stream of its own. */
	private static final class StreamingList extends AbstractList<Integer> {

		/**
		 * Returns the element at an index.
		 *
		 * @param index the index
		 * @return always one
		 */
		@Override
		public Integer get(int index) {
			return 1;
		}

		/**
		 * Returns how many elements there are.
		 *
		 * @return always two
		 */
		@Override
		public int size() {
			return 2;
		}

		/**
		 * Makes a parallel stream and returns the source of it.
		 *
		 * @return the elements
		 */
		@Override
		public Spliterator<Integer> spliterator() {
			return StreamSupport.stream(List.of(1, 1).spliterator(), true).spliterator();
		}
	}
}
