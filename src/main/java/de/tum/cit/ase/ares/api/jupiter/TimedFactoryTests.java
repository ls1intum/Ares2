package de.tum.cit.ase.ares.api.jupiter;

import java.util.Arrays;
import java.util.Iterator;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.junit.platform.commons.util.CollectionUtils;

/**
 * Reads the tests of a test factory one at a time, as JUnit does, and hands
 * each step to a runner that limits its time or reports its failure. Each test
 * still runs before the next one is produced. Under a time limit, a step that
 * never ends then fails the factory instead of holding JUnit up.
 */
final class TimedFactoryTests implements Iterator<DynamicNode> {

	/** The factory's own tests. */
	private final Iterator<?> source;

	/** Runs one step under the time limit. */
	private final Timer timer;

	/**
	 * Wraps the tests of a factory.
	 *
	 * @param source the factory's own tests
	 * @param timer  runs one step under the time limit
	 */
	private TimedFactoryTests(Iterator<?> source, Timer timer) {
		this.source = source;
		this.timer = timer;
	}

	/** Runs one step of reading a factory's tests under a time limit. */
	@FunctionalInterface
	interface Timer {

		/**
		 * Runs one step.
		 *
		 * @param <T>  the type the step returns
		 * @param step the step
		 * @return whatever the step returned
		 * @throws Throwable whatever the step threw, or the timeout
		 */
		<T> T run(Invocation<T> step) throws Throwable;
	}

	/**
	 * Wraps what a test factory returned, so each step of reading it is limited. A
	 * result JUnit does not accept is returned as it is, for JUnit to refuse.
	 *
	 * @param <T>    the type of the result
	 * @param result what the factory returned
	 * @param timer  runs one step under the time limit
	 * @return the wrapped result
	 * @throws Throwable whatever the first step threw, or the timeout
	 */
	@SuppressWarnings("unchecked")
	static <T> T of(T result, Timer timer) throws Throwable {
		if (result instanceof DynamicNode node) {
			return (T) timed(node, timer);
		}
		if (result instanceof Stream<?> stream) {
			return (T) timed(stream, timer);
		}
		if (result == null || !CollectionUtils.isConvertibleToStream(result.getClass())) {
			return result;
		}
		return (T) read(timer.run(() -> iteratorOf(result)), timer);
	}

	/**
	 * Returns the iterator of a result that is not a stream, without reading more
	 * than one test ahead.
	 *
	 * @param result what the factory returned
	 * @return its iterator
	 */
	private static Iterator<?> iteratorOf(Object result) {
		if (result instanceof Iterable<?> iterable) {
			return iterable.iterator();
		}
		if (result instanceof Iterator<?> iterator) {
			return iterator;
		}
		return result instanceof Object[] array ? Arrays.asList(array).iterator()
				: CollectionUtils.toStream(result).iterator();
	}

	/**
	 * Wraps a container so that reading its children is limited too. A single test
	 * has nothing to read. The name, source and execution modes stay the same.
	 *
	 * @param node  the test or container
	 * @param timer runs one step under the time limit
	 * @return the wrapped node
	 * @throws Throwable whatever the first step threw, or the timeout
	 */
	private static DynamicNode timed(DynamicNode node, Timer timer) throws Throwable {
		if (!(node instanceof DynamicContainer container)) {
			return node;
		}
		Stream<DynamicNode> children = timed(container.getChildren(), timer);
		return DynamicContainer.dynamicContainer(copy -> {
			copy.displayName(container.getDisplayName()).children(children);
			container.getTestSourceUri().ifPresent(copy::testSourceUri);
			container.getExecutionMode().ifPresent(copy::executionMode);
			container.getChildExecutionMode().ifPresent(copy::childExecutionMode);
		});
	}

	/**
	 * Wraps a stream so that reading and closing it are limited. A stream that
	 * gives no iterator is closed at once.
	 *
	 * @param stream the stream
	 * @param timer  runs one step under the time limit
	 * @return the wrapped stream
	 * @throws Throwable whatever the first step threw, or the timeout
	 */
	private static Stream<DynamicNode> timed(Stream<?> stream, Timer timer) throws Throwable {
		Runnable close = () -> unchecked(timer, () -> {
			stream.close();
			return null;
		});
		try {
			return read(timer.run(() -> stream.sequential().iterator()), timer).onClose(close);
		} catch (Throwable failure) {
			try {
				close.run();
			} catch (RuntimeException | Error closing) {
				if (closing != failure) {
					failure.addSuppressed(closing);
				}
			}
			throw failure;
		}
	}

	/**
	 * Makes a stream that takes one test at a time from the given ones.
	 *
	 * @param source the factory's own tests
	 * @param timer  runs one step under the time limit
	 * @return the stream
	 */
	private static Stream<DynamicNode> read(Iterator<?> source, Timer timer) {
		return StreamSupport.stream(
				Spliterators.spliteratorUnknownSize(new TimedFactoryTests(source, timer), Spliterator.ORDERED), false);
	}

	/**
	 * Runs one step where no checked failure can be declared.
	 *
	 * @param <T>   the type the step returns
	 * @param timer runs the step under the time limit
	 * @param step  the step
	 * @return whatever the step returned
	 */
	private static <T> T unchecked(Timer timer, Invocation<T> step) {
		try {
			return timer.run(step);
		} catch (Throwable failure) {
			throw TimedFactoryTests.<RuntimeException>undeclared(failure);
		}
	}

	/**
	 * Throws a failure without declaring it, so JUnit reports exactly that one.
	 *
	 * @param <E>     the type the compiler takes it for
	 * @param failure the failure
	 * @return never
	 * @throws E the failure
	 */
	@SuppressWarnings("unchecked")
	private static <E extends Throwable> RuntimeException undeclared(Throwable failure) throws E {
		throw (E) failure;
	}

	@Override
	public boolean hasNext() {
		return unchecked(timer, source::hasNext);
	}

	@Override
	public DynamicNode next() {
		try {
			return timed((DynamicNode) timer.run(source::next), timer);
		} catch (Throwable failure) {
			throw TimedFactoryTests.<RuntimeException>undeclared(failure);
		}
	}
}
