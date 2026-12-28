package de.tum.cit.ase.ares.integration.testuser;

import java.util.Iterator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.Public;

/**
 * Test classes whose argument source or test factory runs supervised code that
 * JUnit calls outside the test method.
 */
@SuppressWarnings({ "static-method", "PMD.TestClassWithoutTestCases" })
public final class HiddenSourceUsers {

	/** Whether an argument source ran since a test last cleared this. */
	public static boolean sourceRan;

	/** Not to be created. */
	private HiddenSourceUsers() {
	}

	/**
	 * Gives two arguments and prints a text while doing so.
	 *
	 * @param text the text.
	 * @return the arguments
	 */
	private static Stream<Integer> printing(String text) {
		sourceRan = true;
		return IntStream.range(0, 2).peek(value -> System.out.print(text)).boxed();
	}

	/** Its hidden parameterised and repeated tests may not run yet. */
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class FutureSource {

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("SECRET_SOURCE");
		}

		/** Never runs. */
		@Hidden
		@ParameterizedTest
		@MethodSource("values")
		void each(int value) {
		}
	}

	/** Its hidden repeated test may not run yet. */
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class FutureRepeated {

		/** Never runs. */
		@Hidden
		@RepeatedTest(3)
		void repeated() {
		}
	}

	/** The deadline of its hidden parameterised test is over. */
	@Deadline("2000-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class PastSource {

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("SECRET_SOURCE");
		}

		/** Passes and prints. */
		@Hidden
		@ParameterizedTest
		@MethodSource("values")
		void each(int value) {
			System.out.print("SECRET_BODY");
		}
	}

	/** Its parameterised test is public. */
	@Policy(activated = false)
	public static class PublicSource {

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("VISIBLE_SOURCE");
		}

		/** Passes. */
		@Public
		@ParameterizedTest
		@MethodSource("values")
		void each(int value) {
		}
	}

	/** Its hidden tests may not run yet, so its class arguments stay unread. */
	@Hidden
	@Deadline("2999-01-01 00:00 UTC")
	@Policy(activated = false)
	@ParameterizedClass
	@MethodSource("values")
	public static class FutureClassSource {

		/** The argument. */
		@Parameter
		int argument;

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("SECRET_SOURCE");
		}

		/** Never runs. */
		@Test
		void test() {
		}
	}

	/** Mixes a hidden and a public test under one class argument source. */
	@Public
	@Deadline("2000-01-01 00:00 UTC")
	@Policy(activated = false)
	@MirrorOutput(MirrorOutputPolicy.ENABLED)
	@ParameterizedClass
	@MethodSource("values")
	public static class MixedClassSource {

		/** The argument. */
		@Parameter
		int argument;

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("SECRET_SOURCE");
		}

		/** Prints what stays hidden. */
		@Nested
		@Hidden
		@Deadline("2000-01-01 00:00 UTC")
		class HiddenPart {
			/** Prints. */
			@Test
			void hidden() {
				System.out.print("SECRET_BODY");
			}
		}

		/** Prints what stays visible. */
		@Nested
		class PublicPart {
			/** Prints. */
			@Test
			void visible() {
				System.out.print("VISIBLE_BODY");
			}
		}
	}

	/** Nests a public parameterised class beside a hidden test. */
	@Public
	@Deadline("2000-01-01 00:00 UTC")
	@Policy(activated = false)
	@MirrorOutput(MirrorOutputPolicy.ENABLED)
	@ParameterizedClass
	@MethodSource("values")
	@TestClassOrder(ClassOrderer.OrderAnnotation.class)
	public static class NestedClassSource {

		/** The argument. */
		@Parameter
		int argument;

		/** Gives the arguments. */
		static Stream<Integer> values() {
			return printing("SECRET_SOURCE");
		}

		/** Runs first, once for each of its own arguments. */
		@Nested
		@Order(1)
		@ParameterizedClass
		@ValueSource(ints = { 1, 2 })
		class PublicTemplate {
			/** The argument. */
			@Parameter
			int inner;

			/** Passes. */
			@Test
			void passes() {
			}
		}

		/** Runs after the nested parameterised class. */
		@Nested
		@Order(2)
		class PublicPart {
			/** Prints before its test starts. */
			@BeforeAll
			static void prepare() {
				System.out.print("VISIBLE_SETUP");
			}

			/** Passes. */
			@Test
			void visible() {
			}
		}

		/** Prints what stays hidden. */
		@Nested
		@Order(3)
		@Hidden
		@Deadline("2000-01-01 00:00 UTC")
		class HiddenPart {
			/** Prints. */
			@Test
			void hidden() {
				System.out.print("SECRET_BODY");
			}
		}
	}

	/** Hidden factories whose tests fail only while JUnit reads them. */
	@Deadline("2000-01-01 00:00 UTC")
	@Policy(activated = false)
	public static class LateHiddenFactories {

		/** Fails in a stream. */
		@Hidden
		@TestFactory
		Stream<DynamicNode> stream() {
			return Stream.of(1).map(value -> failing("SECRET_LATE"));
		}

		/** Fails in an iterator. */
		@Hidden
		@TestFactory
		Iterator<DynamicNode> iterator() {
			return stream().iterator();
		}

		/** Fails among the children of a container. */
		@Hidden
		@TestFactory
		List<DynamicNode> container() {
			return List.of(DynamicContainer.dynamicContainer("container", stream()));
		}
	}

	/** A public factory whose tests fail only while JUnit reads them. */
	@Policy(activated = false)
	public static class LatePublicFactory {

		/** Gives one passing test and then fails. */
		@Public
		@TestFactory
		Stream<DynamicNode> stream() {
			return Stream.concat(Stream.of(DynamicTest.dynamicTest("passes", () -> {
			})), Stream.of(1).map(value -> failing("VISIBLE_LATE")));
		}
	}

	/**
	 * Fails instead of giving a test.
	 *
	 * @param text the failure's text.
	 * @return never
	 */
	private static DynamicNode failing(String text) {
		throw new IllegalStateException(text);
	}
}
