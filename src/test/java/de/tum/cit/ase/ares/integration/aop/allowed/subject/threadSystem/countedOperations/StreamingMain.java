package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.AbstractList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Spliterator;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.BaseStream;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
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
	 * Makes a stream with one of the other methods of {@code StreamSupport} and
	 * counts its elements.
	 *
	 * @param method   which one: {@code supplier}, {@code int}, {@code long} or
	 *                 {@code double}, the last three also with {@code Supplier}
	 *                 added
	 * @param parallel whether the stream runs in parallel from the start
	 * @return how many there are
	 */
	public static long otherStreamSupport(String method, boolean parallel) {
		int size = Spliterator.SIZED | Spliterator.SUBSIZED;
		return switch (method) {
		case "supplier" -> StreamSupport.stream(() -> Collections.nCopies(3, 1).spliterator(), size, parallel).count();
		case "int" -> StreamSupport.intStream(IntStream.range(0, 3).spliterator(), parallel).count();
		case "intSupplier" -> StreamSupport.intStream(() -> IntStream.range(0, 3).spliterator(), size, parallel)
				.count();
		case "long" -> StreamSupport.longStream(LongStream.range(0, 3).spliterator(), parallel).count();
		case "longSupplier" -> StreamSupport.longStream(() -> LongStream.range(0, 3).spliterator(), size, parallel)
				.count();
		case "double" -> StreamSupport.doubleStream(DoubleStream.of(1, 2, 3).spliterator(), parallel).count();
		case "doubleSupplier" -> StreamSupport
				.doubleStream(() -> DoubleStream.of(1, 2, 3).spliterator(), size, parallel).count();
		default -> throw new IllegalArgumentException(method);
		};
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
	 * Joins a stream it is given with an ordinary one of the same kind.
	 *
	 * @param given the given stream
	 * @return whether the joined stream runs in parallel
	 */
	public static boolean joinedWith(BaseStream<?, ?> given) {
		if (given instanceof IntStream numbers) {
			return IntStream.concat(numbers, IntStream.of(3)).isParallel();
		}
		if (given instanceof LongStream numbers) {
			return LongStream.concat(numbers, LongStream.of(3)).isParallel();
		}
		if (given instanceof DoubleStream numbers) {
			return DoubleStream.concat(numbers, DoubleStream.of(3)).isParallel();
		}
		return Stream.concat((Stream<?>) given, List.of(3).stream()).isParallel();
	}

	/**
	 * Sorts the numbers of a parallel stream.
	 *
	 * @return the first one
	 */
	public static long sortedParallelStream() {
		return Collections.nCopies(NUMBERS, 1).parallelStream().sorted(Comparator.reverseOrder())
				.mapToInt(Integer::intValue).findFirst().orElseThrow();
	}

	/**
	 * Makes a stream parallel after a step with a function of its own.
	 *
	 * @return how many numbers it has
	 */
	public static long mappedParallel() {
		return IntStream.range(0, NUMBERS).map(number -> 1).parallel().sum();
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
