package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.Public;

/**
 * Ares initialises a test class with a policy before JUnit does. For a hidden
 * class that must show nothing and must wait for the deadline, as its set-up
 * and its constructor do.
 */
class HiddenInitialiserTest {

	/** The package of the student classes. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle";
	/** The folder that holds the policies of all four mode combinations. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";
	/** The policy file name, the same in every mode folder. */
	private static final String POLICY = "/PolicySupervisionLifecycle.yaml";
	/** A deadline that has passed. */
	private static final String PAST = "2000-01-01 00:00 UTC";
	/** A deadline that has not passed. */
	private static final String FUTURE = "2200-01-01 00:00 UTC";
	/** What each static initialiser prints before its class's name. */
	private static final String PRINTED = "printed while initialising ";
	/** The classes whose static initialiser ran. */
	private static final List<String> INITIALISED = new CopyOnWriteArrayList<>();
	/** What the fixture that ran last printed on both streams. */
	private String output;

	/**
	 * Records that a static initialiser ran, and prints on both streams.
	 *
	 * @param fixture the name of its class
	 */
	private static void print(String fixture) {
		INITIALISED.add(fixture);
		System.out.println(PRINTED + fixture);
		System.err.println(PRINTED + fixture);
	}

	/**
	 * Runs a fixture, which nothing initialised before, and keeps what it printed.
	 *
	 * @param name the name of the fixture
	 * @return its results
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	private EngineExecutionResults run(String name) throws ClassNotFoundException {
		Class<?> fixture = Class.forName(HiddenInitialiserTest.class.getName() + "$" + name, false,
				HiddenInitialiserTest.class.getClassLoader());
		PrintStream formerOut = System.out;
		PrintStream formerErr = System.err;
		ByteArrayOutputStream printed = new ByteArrayOutputStream();
		PrintStream stream = new PrintStream(printed, true, StandardCharsets.UTF_8);
		System.setOut(stream);
		System.setErr(stream);
		try {
			return EngineTestKit.engine("junit-jupiter").selectors(selectClass(fixture)).execute();
		} finally {
			System.setOut(formerOut);
			System.setErr(formerErr);
			output = printed.toString(StandardCharsets.UTF_8);
		}
	}

	/**
	 * The static initialiser of a hidden class that may run shows nothing.
	 *
	 * @param mode the end of the fixture's name
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ", "WalaInstrumentation",
			"Template" })
	void aHiddenInitialiserShowsNothing(String mode) throws ClassNotFoundException {
		EngineExecutionResults results = run("Due" + mode);
		assertEquals(1, results.testEvents().succeeded().count());
		assertTrue(INITIALISED.contains("Due" + mode));
		assertFalse(output.contains(PRINTED), output);
	}

	/**
	 * The static initialiser of a hidden class does not run before the deadline,
	 * and the message about the deadline is the only failure.
	 *
	 * @param mode the end of the fixture's name
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ArchunitAspectJ", "ArchunitInstrumentation", "WalaAspectJ", "WalaInstrumentation",
			"Template" })
	void aHiddenInitialiserWaitsForTheDeadline(String mode) throws ClassNotFoundException {
		EngineExecutionResults results = run("Early" + mode);
		assertFalse(INITIALISED.contains("Early" + mode));
		assertFalse(output.contains(PRINTED), output);
		List<String> failures = results.allEvents().failed().stream().map(event -> event
				.getRequiredPayload(TestExecutionResult.class).getThrowable().map(Throwable::getMessage).orElse(""))
				.toList();
		assertEquals(1, failures.size(), failures.toString());
		assertTrue(failures.get(0).contains("2200-01-01"), failures.toString());
	}

	/**
	 * What the static initialiser of a public class prints is still shown.
	 *
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@Test
	void aPublicInitialiserIsShown() throws ClassNotFoundException {
		assertEquals(1, run("Shown").testEvents().succeeded().count());
		assertTrue(output.contains(PRINTED + "Shown"), output);
	}

	/**
	 * One hidden test hides what the static initialiser of its public class prints.
	 * The initialiser runs, since the public test needs it.
	 *
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@Test
	void aHiddenTestBesideAPublicOneHidesTheInitialiser() throws ClassNotFoundException {
		assertEquals(1, run("Mixed").testEvents().succeeded().count());
		assertTrue(INITIALISED.contains("Mixed"));
		assertFalse(output.contains(PRINTED), output);
	}

	/**
	 * A hidden nested class waits for its deadline, while the public class around
	 * it runs. What either initialiser prints is hidden.
	 *
	 * @throws ClassNotFoundException if there is no such fixture
	 */
	@Test
	void aHiddenNestedClassWaitsForTheDeadline() throws ClassNotFoundException {
		assertEquals(1, run("Around").testEvents().succeeded().count());
		assertTrue(INITIALISED.contains("Around"));
		assertFalse(INITIALISED.contains("Inside"));
		assertFalse(output.contains(PRINTED), output);
	}

	/** Public, with a public test and a hidden one that may not run yet. */
	@Public
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class Mixed {

		static {
			print("Mixed");
		}

		/** Passes. */
		@Test
		void shownTest() {
			assertTrue(true);
		}

		/** Passes once it may run. */
		@HiddenTest
		@Deadline(FUTURE)
		void hiddenTest() {
			assertTrue(true);
		}
	}

	/** A public class around a hidden one that may not run yet. */
	@Public
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class Around {

		static {
			print("Around");
		}

		/** Passes. */
		@Test
		void test() {
			assertTrue(true);
		}

		/** The hidden class. */
		@Nested
		@Hidden
		@Deadline(FUTURE)
		class Inside {

			static {
				print("Inside");
			}

			/** Passes once it may run. */
			@Test
			void test() {
				assertTrue(true);
			}
		}
	}

	/** Hidden, and may run, under ArchUnit and AspectJ. */
	@Hidden
	@Deadline(PAST)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class DueArchunitAspectJ {

		static {
			print("DueArchunitAspectJ");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may not run yet, under ArchUnit and AspectJ. */
	@Hidden
	@Deadline(FUTURE)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EarlyArchunitAspectJ {

		static {
			print("EarlyArchunitAspectJ");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may run, under ArchUnit and instrumentation. */
	@Hidden
	@Deadline(PAST)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class DueArchunitInstrumentation {

		static {
			print("DueArchunitInstrumentation");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may not run yet, under ArchUnit and instrumentation. */
	@Hidden
	@Deadline(FUTURE)
	@Policy(value = POLICIES + "archunit/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EarlyArchunitInstrumentation {

		static {
			print("EarlyArchunitInstrumentation");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may run, under WALA and AspectJ. */
	@Hidden
	@Deadline(PAST)
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class DueWalaAspectJ {

		static {
			print("DueWalaAspectJ");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may not run yet, under WALA and AspectJ. */
	@Hidden
	@Deadline(FUTURE)
	@Policy(value = POLICIES + "wala/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class EarlyWalaAspectJ {

		static {
			print("EarlyWalaAspectJ");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may run, under WALA and instrumentation. */
	@Hidden
	@Deadline(PAST)
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class DueWalaInstrumentation {

		static {
			print("DueWalaInstrumentation");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may not run yet, under WALA and instrumentation. */
	@Hidden
	@Deadline(FUTURE)
	@Policy(value = POLICIES + "wala/instrumentation" + POLICY, withinPath = WITHIN_PATH)
	static class EarlyWalaInstrumentation {

		static {
			print("EarlyWalaInstrumentation");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may run, as a parameterised class. */
	@Hidden
	@Deadline(PAST)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class DueTemplate {

		static {
			print("DueTemplate");
		}

		/** The argument of the class. */
		@Parameter
		int argument;

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Hidden, and may not run yet, as a parameterised class. */
	@Hidden
	@Deadline(FUTURE)
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	@ParameterizedClass
	@ValueSource(ints = 1)
	static class EarlyTemplate {

		static {
			print("EarlyTemplate");
		}

		/** The argument of the class. */
		@Parameter
		int argument;

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}

	/** Public, so what it prints is shown. */
	@Public
	@Policy(value = POLICIES + "archunit/aspectj" + POLICY, withinPath = WITHIN_PATH)
	static class Shown {

		static {
			print("Shown");
		}

		/** Passes once it may run. */
		@Test
		void test() {
			assertTrue(true);
		}
	}
}
