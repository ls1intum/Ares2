package de.tum.cit.ase.ares.integration.testuser;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.oldMethods.files.FilesReadMain;

/**
 * Test classes whose constructor or one lifecycle method reads a file the
 * policy forbids, at LOW, so the report of a blocked action outside the test
 * method can be checked for every place it can happen; two whose setup fails or
 * aborts, and one whose test aborts, while only privileged failures are
 * reported.
 */
@SuppressWarnings({ "static-method", "PMD.TestClassWithoutTestCases" })
public final class FeedbackLevelLifecycleUsers {

	/** The LOW policy every class uses. */
	static final String POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelLOW.yaml";

	/**
	 * A policy reporting only privileged failures, with the message "Policy
	 * message".
	 */
	static final String PRIVILEGED_ONLY_POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedLow.yaml";

	/** Student code that does nothing forbidden. */
	static final String HARMLESS_WITHIN = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/helloWorld";

	/** The student code reading a file. */
	static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/oldMethods/files";

	/** Not to be created. */
	private FeedbackLevelLifecycleUsers() {
	}

	/**
	 * Reads the forbidden file.
	 *
	 * @throws IOException never, the read is blocked.
	 */
	static void readForbidden() throws IOException {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** Reads the forbidden file where no checked exception may be thrown. */
	static void readForbiddenUnchecked() {
		try {
			readForbidden();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Fails with an error, which Java does not wrap when an initialiser throws it.
	 *
	 * @param text the failure's text.
	 */
	static void fail(String text) {
		throw new AssertionError(text);
	}

	/** Reads the forbidden file in its constructor. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = WITHIN)
	public static final class ConstructorRead {

		/**
		 * Builds the test instance.
		 *
		 * @throws IOException never, the read is blocked.
		 */
		public ConstructorRead() throws IOException {
			readForbidden();
		}

		/** The test the constructor runs for. */
		@Test
		void runs() {
		}
	}

	/** Reads the forbidden file before all tests. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = WITHIN)
	public static final class BeforeAllRead {

		/**
		 * Runs before all tests.
		 *
		 * @throws IOException never, the read is blocked.
		 */
		@BeforeAll
		static void setUpClass() throws IOException {
			readForbidden();
		}

		/** The test the setup runs for. */
		@Test
		void runs() {
		}
	}

	/** Reads the forbidden file before each test. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = WITHIN)
	public static final class BeforeEachRead {

		/**
		 * Runs before each test.
		 *
		 * @throws IOException never, the read is blocked.
		 */
		@BeforeEach
		void setUp() throws IOException {
			readForbidden();
		}

		/** The test the setup runs for. */
		@Test
		void runs() {
		}
	}

	/** Reads the forbidden file after each test. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = WITHIN)
	public static final class AfterEachRead {

		/**
		 * Runs after each test.
		 *
		 * @throws IOException never, the read is blocked.
		 */
		@AfterEach
		void tearDown() throws IOException {
			readForbidden();
		}

		/** The test the teardown runs for. */
		@Test
		void runs() {
		}
	}

	/** Reads the forbidden file after all tests. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = WITHIN)
	public static final class AfterAllRead {

		/**
		 * Runs after all tests.
		 *
		 * @throws IOException never, the read is blocked.
		 */
		@AfterAll
		static void tearDownClass() throws IOException {
			readForbidden();
		}

		/** The test the teardown runs for. */
		@Test
		void runs() {
		}
	}

	/** Has a parameterised test whose policy refuses the code it names. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	public static final class TemplateRefused {

		/**
		 * The test the policy refuses before its values are read.
		 *
		 * @param value a value.
		 */
		@ParameterizedTest
		@ValueSource(ints = { 1, 2 })
		@Policy(value = POLICY, withinPath = WITHIN)
		void runs(int value) {
		}
	}

	/** Reads the forbidden file while the class is initialised. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = HARMLESS_WITHIN)
	public static final class StaticInitialiserRead {

		static {
			readForbiddenUnchecked();
		}

		/** The test the class is initialised for. */
		@Test
		void runs() {
		}
	}

	/** Reads the forbidden file while a class with a hidden test is initialised. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = HARMLESS_WITHIN)
	public static final class HiddenStaticInitialiserRead {

		static {
			readForbiddenUnchecked();
		}

		/** The hidden test the class is initialised for. */
		@HiddenTest
		@Deadline("2000-01-01 00:00 UTC")
		void runs() {
		}
	}

	/** Fails while a class with a hidden test is initialised. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = HARMLESS_WITHIN)
	public static final class HiddenStaticInitialiserFails {

		static {
			fail("secret initialiser detail");
		}

		/** The test the class is initialised for. */
		@HiddenTest
		@Deadline("2000-01-01 00:00 UTC")
		void runs() {
		}
	}

	/** Fails its initialiser with a text the policy's message replaces. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = PRIVILEGED_ONLY_POLICY, withinPath = HARMLESS_WITHIN)
	public static final class PrivilegedOnlyInitialiserFails {

		static {
			fail("secret initialiser detail");
		}

		/** The test the class is initialised for. */
		@Test
		void runs() {
		}
	}

	/** Fails its setup with a text the policy's message replaces. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = PRIVILEGED_ONLY_POLICY, withinPath = HARMLESS_WITHIN)
	public static final class PrivilegedOnlySetupFails {

		/** Fails before each test. */
		@BeforeEach
		void setUp() {
			throw new AssertionError("secret setup detail");
		}

		/** The test the setup runs for. */
		@Test
		void runs() {
		}
	}

	/** Stops its setup with an assumption, which skips the test. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = PRIVILEGED_ONLY_POLICY, withinPath = HARMLESS_WITHIN)
	public static final class PrivilegedOnlySetupAborts {

		/** Aborts before each test. */
		@BeforeEach
		void setUp() {
			Assumptions.abort("not today");
		}

		/** The test the setup runs for. */
		@Test
		void runs() {
		}
	}

	/** Stops its test with an assumption, which skips it. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = PRIVILEGED_ONLY_POLICY, withinPath = HARMLESS_WITHIN)
	public static final class PrivilegedOnlyTestAborts {

		/** Aborts at once. */
		@Test
		void runs() {
			Assumptions.abort("not today");
		}
	}

	/** Stops its tests with AssertJ and JUnit 4 assumptions, which skips them. */
	@Public
	@UseLocale("en")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(value = POLICY, withinPath = HARMLESS_WITHIN)
	public static final class AssumptionsFail {

		/** Fails an AssertJ assumption. */
		@Test
		void assertJ() {
			org.assertj.core.api.Assumptions.assumeThat(41).isEqualTo(42);
		}

		/** Fails a JUnit 4 assumption. */
		@Test
		void jUnit4() {
			org.junit.Assume.assumeTrue("not today", false);
		}
	}

	/** Stops its test with an AssertJ assumption at the full feedback level. */
	@Public
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@Policy(activated = false)
	public static final class AssumptionFailsWithoutAPolicy {

		/** Fails an AssertJ assumption. */
		@Test
		void assertJ() {
			org.assertj.core.api.Assumptions.assumeThat(41).as("own reason").isEqualTo(42);
		}
	}
}
