package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.platform.commons.util.CollectionUtils;

/**
 * Checks that the tests of a factory stay the same, in every shape JUnit
 * accepts, when each step of reading them has a time limit.
 */
class TimedFactoryTestsTest {

	/** How many steps ran under the limit. */
	private final AtomicInteger steps = new AtomicInteger();

	/** Counts each step and runs it without a limit. */
	private final TimedFactoryTests.Timer timer = new TimedFactoryTests.Timer() {
		@Override
		public <T> T run(Invocation<T> step) throws Throwable {
			steps.incrementAndGet();
			return step.proceed();
		}
	};

	/** What a factory can return besides JUnit's own types. */
	public static final class WithAnIterator {

		/**
		 * Gives the tests.
		 *
		 * @return their iterator
		 */
		public Iterator<DynamicNode> iterator() {
			return List.of(test("a"), test("b")).iterator();
		}
	}

	/**
	 * Makes a test that does nothing.
	 *
	 * @param name its name
	 * @return the test
	 */
	private static DynamicNode test(String name) {
		return DynamicTest.dynamicTest(name, () -> {
		});
	}

	/**
	 * Lists two tests in every shape JUnit accepts.
	 *
	 * @return the shapes
	 */
	static Stream<Arguments> shapes() {
		List<DynamicNode> tests = List.of(test("a"), test("b"));
		return Stream
				.<Object>of(tests, tests.stream(), tests.iterator(), tests.toArray(DynamicNode[]::new),
						(Iterable<DynamicNode>) tests::iterator, new WithAnIterator())
				.map(shape -> Arguments.of((Object) shape));
	}

	/**
	 * Reads the names of the tests as JUnit does.
	 *
	 * @param result what the factory returns to JUnit
	 * @return the names
	 */
	private static List<String> namesOf(Object result) {
		try (Stream<?> tests = CollectionUtils.toStream(result)) {
			List<String> names = new ArrayList<>();
			tests.iterator().forEachRemaining(test -> names.add(((DynamicNode) test).getDisplayName()));
			return names;
		}
	}

	/**
	 * Every shape gives the same tests, each read in a limited step.
	 *
	 * @param shape what the factory returned
	 * @throws Throwable if the tests cannot be read
	 */
	@ParameterizedTest
	@MethodSource("shapes")
	void everyShapeGivesItsTests(Object shape) throws Throwable {
		assertThat(namesOf(TimedFactoryTests.of(shape, timer))).containsExactly("a", "b");
		assertThat(steps).hasValueGreaterThanOrEqualTo(5);
	}

	/**
	 * The children of a container are read lazily and under the limit, and closing
	 * their stream is passed on.
	 *
	 * @throws Throwable if the tests cannot be read
	 */
	@Test
	void theChildrenOfAContainerAreLimited() throws Throwable {
		AtomicInteger made = new AtomicInteger();
		AtomicBoolean closed = new AtomicBoolean();
		Stream<DynamicNode> children = Stream.of("a", "b").peek(name -> made.incrementAndGet())
				.map(TimedFactoryTestsTest::test).onClose(() -> closed.set(true));
		DynamicNode wrapped = TimedFactoryTests.of(DynamicContainer.dynamicContainer("inside", children), timer);
		assertThat(wrapped.getDisplayName()).isEqualTo("inside");
		try (Stream<? extends DynamicNode> read = ((DynamicContainer) wrapped).getChildren()) {
			Iterator<? extends DynamicNode> iterator = read.iterator();
			assertThat(iterator.next().getDisplayName()).isEqualTo("a");
			assertThat(made).hasValue(1);
			assertThat(iterator.next().getDisplayName()).isEqualTo("b");
			assertThat(iterator.hasNext()).isFalse();
		}
		assertThat(closed).isTrue();
	}

	/**
	 * A container keeps its source and how it and its children run.
	 *
	 * @throws Throwable if the container cannot be wrapped
	 */
	@Test
	void aContainerKeepsItsSettings() throws Throwable {
		URI source = URI.create("classpath:/tests.txt");
		DynamicContainer wrapped = TimedFactoryTests.of(DynamicContainer.dynamicContainer(container -> container
				.displayName("inside").testSourceUri(source).executionMode(ExecutionMode.CONCURRENT)
				.childExecutionMode(ExecutionMode.SAME_THREAD).children(test("a"))), timer);
		assertThat(wrapped.getTestSourceUri()).contains(source);
		assertThat(wrapped.getExecutionMode()).contains(ExecutionMode.CONCURRENT);
		assertThat(wrapped.getChildExecutionMode()).contains(ExecutionMode.SAME_THREAD);
	}

	/**
	 * What JUnit does not accept is left for JUnit to refuse.
	 *
	 * @throws Throwable if a result cannot be wrapped
	 */
	@Test
	void anUnknownResultIsLeftAlone() throws Throwable {
		assertThat(TimedFactoryTests.<Object>of(null, timer)).isNull();
		assertThat(TimedFactoryTests.<Object>of("text", timer)).isEqualTo("text");
	}

	/**
	 * A failure of the factory's own stream reaches JUnit unchanged, although it is
	 * a checked one, and a wrong element fails as it does without a limit.
	 *
	 * @throws Throwable if a result cannot be wrapped
	 */
	@Test
	void aFailureIsPassedOnUnchanged() throws Throwable {
		InterruptedException failure = new InterruptedException("stopped");
		TimedFactoryTests.Timer failing = new TimedFactoryTests.Timer() {
			@Override
			public <T> T run(Invocation<T> step) throws Throwable {
				if (steps.incrementAndGet() > 1) {
					throw failure;
				}
				return step.proceed();
			}
		};
		Object result = TimedFactoryTests.<Object>of(List.of(test("a")), failing);
		assertThatThrownBy(() -> namesOf(result)).isSameAs(failure);
		Object wrong = TimedFactoryTests.<Object>of(List.of("text"), timer);
		assertThatThrownBy(() -> namesOf(wrong)).isInstanceOf(ClassCastException.class);
	}
}
