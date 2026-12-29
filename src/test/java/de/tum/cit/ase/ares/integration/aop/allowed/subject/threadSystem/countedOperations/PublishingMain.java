package de.tum.cit.ase.ares.integration.aop.allowed.subject.threadSystem.countedOperations;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Supervised code that publishes items through publisher classes of its own.
 */
public final class PublishingMain {

	/** How long to wait for work that runs elsewhere, in seconds. */
	private static final int PATIENCE = 30;

	/** Hidden constructor of a utility class. */
	private PublishingMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/** A publisher without methods of its own. */
	public static final class Plain extends SubmissionPublisher<Integer> {

		/** Publishes one item from inside the class. */
		void publishInside() {
			submit(1);
		}
	}

	/** A publisher that adds to an item before it publishes it. */
	public static class Adding extends SubmissionPublisher<Integer> {

		/**
		 * Publishes the item plus one.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int submit(Integer item) {
			return super.submit(item + 1);
		}

		/**
		 * Publishes nothing. The number tells it apart from the JDK's method.
		 *
		 * @param item  the item
		 * @param times how often it is not published
		 * @return the number
		 */
		public int submit(Integer item, int times) {
			return item + times;
		}

		/**
		 * Offers the item as it is.
		 *
		 * @param item   the item
		 * @param onDrop asked when a subscriber is full
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int offer(Integer item, BiPredicate<Flow.Subscriber<? super Integer>, ? super Integer> onDrop) {
			return super.offer(item, onDrop);
		}
	}

	/** A publisher whose superclass overrides the method as well. */
	public static final class AddingTwice extends Adding {

		/**
		 * Publishes the item plus two.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int submit(Integer item) {
			return super.submit(item + 1);
		}
	}

	/**
	 * Publishes one item from inside a publisher class.
	 */
	public static void publishInside() {
		try (Plain publisher = new Plain()) {
			publisher.publishInside();
		}
	}

	/**
	 * Publishes through a variable of the subclass and waits for the consumer.
	 *
	 * @param items how many items to publish
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void publishByItsOwnType(int items) throws Exception {
		CompletableFuture<Void> consumed;
		try (Plain publisher = new Plain()) {
			consumed = publisher.consume(new CountedConsumer());
			for (int i = 0; i < items; i++) {
				publisher.submit(i);
			}
		}
		consumed.get(PATIENCE, TimeUnit.SECONDS);
	}

	/** Publishes one item through a reference to the method of the subclass. */
	public static void publishByReference() {
		try (Plain publisher = new Plain()) {
			Consumer<Integer> publish = publisher::submit;
			publish.accept(1);
		}
	}

	/** Publishes one item with each of the methods that offer it. */
	public static void offerByItsOwnType() {
		try (Plain publisher = new Plain()) {
			publisher.offer(1, null);
			publisher.offer(1, 1, TimeUnit.MILLISECONDS, null);
		}
	}

	/**
	 * Publishes one item through an override, called on its own type.
	 *
	 * @param publisher the publisher, closed afterwards
	 */
	public static void publishThroughAnOverride(Adding publisher) {
		try (publisher) {
			publisher.submit(1);
		}
	}

	/**
	 * Publishes one item through an override, called on the type of the JDK.
	 *
	 * @param publisher the publisher, closed afterwards
	 */
	public static void publishThroughAnOverrideOfTheJdkType(SubmissionPublisher<Integer> publisher) {
		try (publisher) {
			publisher.submit(1);
		}
	}

	/** A publisher that hands on items of any type. */
	public static class Forwarding<T> extends SubmissionPublisher<T> {

		/**
		 * Hands the item on.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int submit(T item) {
			return super.submit(item);
		}
	}

	/** A publisher that hands on numbers. */
	public static class ForwardingNumbers<N extends Number> extends Forwarding<N> {

		/**
		 * Hands the item on.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int submit(N item) {
			return super.submit(item);
		}
	}

	/** A publisher that hands on whole numbers. */
	public static final class ForwardingIntegers extends ForwardingNumbers<Integer> {

		/**
		 * Hands the item on.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind
		 */
		@Override
		public int submit(Integer item) {
			return super.submit(item);
		}
	}

	/**
	 * Publishes one item through three overrides with narrower and narrower types.
	 */
	public static void publishThroughNarrowerOverrides() {
		try (Forwarding<Integer> publisher = new ForwardingIntegers()) {
			publisher.submit(1);
		}
	}

	/** A publisher that does more than hand an item on. */
	public static final class Numbering<T> extends SubmissionPublisher<T> {

		/**
		 * Hands the item on and adds one to the answer.
		 *
		 * @param item the item
		 * @return how far the slowest subscriber is behind, plus one
		 */
		@Override
		public int submit(T item) {
			return super.submit(item) + 1;
		}
	}

	/**
	 * Publishes one item to a consumer, through a reference to an override.
	 *
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void publishNumberedToAConsumer() throws Exception {
		CompletableFuture<Void> consumed;
		try (Numbering<Integer> publisher = new Numbering<>()) {
			consumed = publisher.consume(new CountedConsumer());
			Consumer<Integer> publish = publisher::submit;
			publish.accept(1);
		}
		consumed.get(PATIENCE, TimeUnit.SECONDS);
	}

	/** A publisher that can be run as well, which publishing does not do. */
	public static final class RunnablePublisher extends Adding implements Runnable {

		/** Does nothing. */
		@Override
		public void run() {
			Math.sqrt(4);
		}
	}

	/**
	 * Publishes one item through an override and waits for the consumer.
	 *
	 * @param publisher the publisher, closed afterwards
	 * @throws Exception if the consumer fails or the wait is interrupted
	 */
	public static void publishThroughAnOverrideToAConsumer(Adding publisher) throws Exception {
		CompletableFuture<Void> consumed;
		try (publisher) {
			consumed = publisher.consume(new CountedConsumer());
			publisher.submit(1);
			publisher.submit(1, 2);
		}
		consumed.get(PATIENCE, TimeUnit.SECONDS);
	}

	/** Offers one item through an override that hands it on. */
	public static void offerThroughAnOverride() {
		try (Adding publisher = new Adding()) {
			publisher.offer(1, null);
		}
	}

	/**
	 * Calls a method of the publisher that only shares its name with the JDK's.
	 *
	 * @return its result
	 */
	public static int callAnOverload() {
		try (Adding publisher = new Adding()) {
			return publisher.submit(1, 2);
		}
	}
}
