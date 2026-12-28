package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;

import example.student.InstrumentationSecurityProbe;

/**
 * Once a test has ended, the instrumentation advice refuses what code that test
 * left running on another thread tries, while the thread that ended the test
 * goes unchecked, and the walk for Ares' own utility reads stops at the first
 * student frame.
 */
class JavaInstrumentationAdviceSupervisionEndTest {

	/** The package the probe belongs to, standing in for student code. */
	private static final String STUDENT_PACKAGE = "example.student";

	/** A file every policy here allows to be read. */
	private URL readableFile;

	/** Loads the messages the denials use, before any check can block that. */
	@BeforeAll
	static void warmLocalizationBundle() {
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.test.ended");
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.illegal.file.execution");
	}

	/**
	 * Arms a policy that allows every read, as a running test would.
	 *
	 * @param tempDir the folder of the readable file
	 * @throws Exception if the file cannot be written
	 */
	@BeforeEach
	void armPolicyThatAllowsEveryRead(@TempDir Path tempDir) throws Exception {
		inBothCopies("reset");
		Path file = tempDir.resolve("readable.txt");
		Files.writeString(file, "readable");
		readableFile = file.toUri().toURL();
		JavaAOPTestCase.setJavaAdviceSettingValue("aopMode", "INSTRUMENTATION", "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("restrictedPackage", STUDENT_PACKAGE, "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("allowedListedClasses", new String[0], "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeRead", new String[] { "*" }, "ARCH",
				"INSTRUMENTATION");
	}

	/** Leaves nothing armed for the next test class. */
	@AfterEach
	void resetSettings() throws ReflectiveOperationException {
		inBothCopies("reset");
	}

	/**
	 * Runs a settings method in the copy the test sees and in the boot copy the
	 * instrumentation advice reads, which can be two classes.
	 *
	 * @param methodName the static method of the settings class
	 * @throws ReflectiveOperationException if the method cannot be run
	 */
	private static void inBothCopies(String methodName) throws ReflectiveOperationException {
		JavaAOPTestCaseSettings.class.getMethod(methodName).invoke(null);
		Class<?> bootCopy = Class.forName(JavaAOPTestCaseSettings.class.getName(), false, null);
		bootCopy.getMethod(methodName).invoke(null);
	}

	/** A thread that runs the read probe once. */
	private final class ReadingThread extends Thread {

		/** What the read threw, if anything. */
		private final AtomicReference<Throwable> failure = new AtomicReference<>();

		/** Creates a thread that inherits what the current one hands on. */
		ReadingThread() {
			this(true);
		}

		/**
		 * Creates the thread.
		 *
		 * @param inherits whether it inherits what the current one hands on
		 */
		ReadingThread(boolean inherits) {
			super(null, null, "reading", 0, inherits);
		}

		/** Reads the file. */
		@Override
		public void run() {
			try {
				InstrumentationSecurityProbe.checkFileUrlOpenStream(readableFile);
			} catch (Throwable thrown) {
				failure.set(thrown);
			}
		}

		/**
		 * Starts the thread and waits for its read.
		 *
		 * @return what the read threw, or {@code null} if it passed
		 * @throws InterruptedException if waiting for the thread is interrupted
		 */
		Throwable readFailure() throws InterruptedException {
			start();
			join();
			return failure.get();
		}
	}

	/** While the test runs, another thread may read what the policy allows. */
	@Test
	void anotherThreadReadsWhileTheTestRuns() throws InterruptedException {
		assertNull(new ReadingThread().readFailure());
	}

	/**
	 * After the test, the same read on a thread the test created is refused and
	 * says why, while the thread that ended the test is not checked.
	 */
	@Test
	void anotherThreadIsRefusedOnceTheTestHasEnded() throws ReflectiveOperationException, InterruptedException {
		ReadingThread createdDuringTheTest = new ReadingThread();
		inBothCopies("endSupervision");

		Throwable refusal = createdDuringTheTest.readFailure();
		assertInstanceOf(SecurityException.class, refusal);
		assertTrue(refusal.getMessage().endsWith(
				JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.test.ended") + "."),
				refusal.getMessage());
		assertDoesNotThrow(() -> InstrumentationSecurityProbe.checkFileUrlOpenStream(readableFile));
	}

	/**
	 * A thread the ending thread creates after the test is not checked, until the
	 * next test ends.
	 */
	@Test
	void threadCreatedAfterTheTestReadsUntilTheNextEnd() throws ReflectiveOperationException, InterruptedException {
		inBothCopies("endSupervision");
		ReadingThread createdAfterTheTest = new ReadingThread();
		ReadingThread leftForTheNextTest = new ReadingThread();

		assertNull(createdAfterTheTest.readFailure());
		inBothCopies("endSupervision");
		assertInstanceOf(SecurityException.class, leftForTheNextTest.readFailure());
	}

	/**
	 * While a test is still ahead, a thread keeps what the policy allows, and a
	 * refusal names the policy as its reason.
	 */
	@Test
	void anotherThreadKeepsItsAllowancesBeforeTheTest() throws ReflectiveOperationException, InterruptedException {
		ReadingThread allowed = new ReadingThread();
		ReadingThread refused = new ReadingThread();
		inBothCopies("pauseSupervision");
		assertNull(allowed.readFailure());

		JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeRead", new String[0], "ARCH", "INSTRUMENTATION");
		String message = refused.readFailure().getMessage();
		assertTrue(message.endsWith(
				JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.no.rule.file") + "."),
				message);
	}

	/** A phase Ares does not guard leaves each thread unchecked no phase made. */
	@Test
	void suspendedSupervisionChecksNoThreadMadeOutsideAPhase()
			throws ReflectiveOperationException, InterruptedException {
		ReadingThread createdBefore = new ReadingThread(false);
		JavaAOPTestCase.openPhase();
		inBothCopies("endSupervision");
		ReadingThread createdBetween = new ReadingThread();
		inBothCopies("suspendSupervision");

		assertNull(createdBefore.readFailure());
		assertNull(createdBetween.readFailure());
		assertNull(new ReadingThread().readFailure());
		assertNull(new ReadingThread(false).readFailure());
	}

	/** A thread made during a phase stays checked in one Ares does not guard. */
	@Test
	void suspendedSupervisionChecksThreadsOfAPhase() throws ReflectiveOperationException, InterruptedException {
		JavaAOPTestCase.openPhase();
		ReadingThread ofThePhase = new ReadingThread();
		ReadingThread withoutInheritance = new ReadingThread(false);
		inBothCopies("endSupervision");
		inBothCopies("suspendSupervision");

		assertInstanceOf(SecurityException.class, ofThePhase.readFailure());
		assertInstanceOf(SecurityException.class, withoutInheritance.readFailure());
	}

	/** A trusted utility called by Ares reads for Ares. */
	@Test
	void utilityCalledByAresReadsForAres() {
		assertTrue(
				JavaInstrumentationAdviceAbstractToolbox.isTrustedUtilityReadForAres(
						List.of("java.nio.file.Files", "de.tum.cit.ase.ares.api.util.FileTools",
								"de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension").iterator(),
						STUDENT_PACKAGE));
	}

	/**
	 * A utility that student code calls, or that calls student code back before the
	 * read, does not read for Ares.
	 */
	@Test
	void utilityWithStudentCodeAroundItDoesNotReadForAres() {
		assertFalse(JavaInstrumentationAdviceAbstractToolbox.isTrustedUtilityReadForAres(List
				.of("java.nio.file.Files", "de.tum.cit.ase.ares.api.util.FileTools", "example.student.Hog").iterator(),
				STUDENT_PACKAGE));
		assertFalse(
				JavaInstrumentationAdviceAbstractToolbox.isTrustedUtilityReadForAres(
						List.of("java.nio.file.Files", "example.student.Hog", "de.tum.cit.ase.ares.api.util.FileTools",
								"de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension").iterator(),
						STUDENT_PACKAGE));
	}

	/**
	 * The walk ends at the first student frame, so a deep student recursion does
	 * not make every check walk the whole stack.
	 */
	@Test
	void walkStopsAtTheFirstStudentFrame() {
		Iterator<String> endlessRecursion = new Iterator<>() {
			private int served;

			@Override
			public boolean hasNext() {
				return true;
			}

			@Override
			public String next() {
				served++;
				if (served > 2) {
					throw new NoSuchElementException("read past the first student frame");
				}
				return served == 1 ? "java.nio.file.Files" : "example.student.Hog";
			}
		};
		assertFalse(JavaInstrumentationAdviceAbstractToolbox.isTrustedUtilityReadForAres(endlessRecursion,
				STUDENT_PACKAGE));
	}
}
