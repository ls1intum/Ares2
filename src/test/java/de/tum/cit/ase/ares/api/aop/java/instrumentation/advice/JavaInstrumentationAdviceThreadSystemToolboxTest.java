package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Deque;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.internal.TimeoutUtils;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.GeneratedStackFrames;

import example.student.InstrumentationSecurityProbe;

class JavaInstrumentationAdviceThreadSystemToolboxTest {
	private static final class ShortLivedTask implements Runnable {
		@Override
		public void run() {
			// Deliberately finish immediately so Thread may clear its task field.
		}
	}

	private static final class EqualitySpoofingThread extends Thread {
		private final Thread spoofedThread;

		private EqualitySpoofingThread(Thread spoofedThread) {
			this.spoofedThread = spoofedThread;
		}

		@Override
		public boolean equals(Object other) {
			return other == spoofedThread;
		}

		@Override
		public int hashCode() {
			return spoofedThread.hashCode();
		}
	}

	/**
	 * Loads the localization bundle while still unrestricted, so that building a
	 * denial message under INSTRUMENTATION mode hits the cached bundle instead of
	 * reading messages.properties, which the file-system advice would otherwise
	 * block. Without this, the message would degrade to the {@code !key!} fallback
	 * and the reason assertions would fail on a cold bundle.
	 */
	@BeforeAll
	static void warmLocalizationBundle() {
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.no.rule.thread");
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.target.not.allowed.thread");
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.illegal.thread.execution");
	}

	/**
	 * Resets both copies of the settings, as a test that ended before in this JVM
	 * leaves its mark in both.
	 */
	private static void resetSettings() throws Exception {
		Method reset = JavaAOPTestCaseSettings.class.getDeclaredMethod("reset");
		reset.setAccessible(true);
		reset.invoke(null);
		AdviceSettings.resetInstrumentationCopy();
	}

	private static void configureInstrumentationMode() {
		JavaAOPTestCase.setJavaAdviceSettingValue("aopMode", "INSTRUMENTATION", "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("restrictedPackage", "example.student", "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("allowedListedClasses", new String[0], "ARCH", "INSTRUMENTATION");
	}

	@Test
	void recordedThreadClassesUseIdentityRatherThanStudentEquality() {
		Thread admittedThread = new Thread();
		Thread spoofingThread = new EqualitySpoofingThread(admittedThread);

		JavaInstrumentationThreadSystemCallSite.recordAllowedThread(admittedThread, "allowed.Task");

		assertEquals("allowed.Task", JavaInstrumentationThreadSystemCallSite.getRecordedThreadClass(admittedThread));
		assertNull(JavaInstrumentationThreadSystemCallSite.getRecordedThreadClass(spoofingThread));
	}

	@Test
	void startCallSiteRetainsTaskClassAfterShortLivedThreadFinishes() throws InterruptedException {
		Thread thread = new Thread(new ShortLivedTask());

		JavaInstrumentationThreadSystemCallSite.start(thread);
		thread.join();

		assertEquals(ShortLivedTask.class.getName(),
				JavaInstrumentationThreadSystemCallSite.getRecordedThreadClass(thread));
	}

	@Test
	void checkThreadSystemInteraction_appendsNoAllowlistReasonWhenNoRuleConfigured() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("threadClassAllowedToBeCreated", new String[0], "ARCH",
					"INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("threadNumberAllowedToBeCreated", new int[0], "ARCH",
					"INSTRUMENTATION");

			SecurityException exception = assertThrows(SecurityException.class,
					() -> InstrumentationSecurityProbe.checkThreadCreation(() -> {
					}));
			assertDenialReason(exception, "security.advice.denial.reason.no.rule.thread");
		} finally {
			resetSettings();
		}
	}

	@Test
	void checkThreadSystemInteraction_appendsNotPermittedReasonWhenConfiguredButNotAllowed() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("threadClassAllowedToBeCreated",
					new String[] { "java.lang.Thread" }, "ARCH", "INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("threadNumberAllowedToBeCreated", new int[] { 1 }, "ARCH",
					"INSTRUMENTATION");

			SecurityException exception = assertThrows(SecurityException.class,
					() -> InstrumentationSecurityProbe.checkThreadCreation(() -> {
					}));
			assertDenialReason(exception, "security.advice.denial.reason.target.not.allowed.thread");
		} finally {
			resetSettings();
		}
	}

	@Test
	void wildcardDoesNotPermitImplicitParallelStream() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("threadClassAllowedToBeCreated", new String[] { "*" }, "ARCH",
					"INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("threadNumberAllowedToBeCreated", new int[] { 1 }, "ARCH",
					"INSTRUMENTATION");

			assertThrows(SecurityException.class, InstrumentationSecurityProbe::checkImplicitParallelStream);
		} finally {
			resetSettings();
		}
	}

	@Test
	void aStudentStackIsNotExemptedAsTimeoutMachineryWhenTheRestrictedPackageMatchesNothing() throws Throwable {
		// The @StrictTimeout worker runs the student's body inside
		// TimeoutUtils.rethrowThrowableSafe, so TimeoutUtils sits on the student's own
		// stack, below the student's frames. While the restricted package matched, the
		// student frame was always found first and this never showed. With a package
		// that matches nothing, accepting any TimeoutUtils frame exempted every thread
		// operation under a @StrictTimeout: enforcement switched itself off silently,
		// which is exactly what a mis-scoped supervised package produces.
		Method isThreadCreationFromAresTimeout = JavaInstrumentationAdviceThreadSystemToolbox.class
				.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class);
		isThreadCreationFromAresTimeout.setAccessible(true);

		Boolean exempted = TimeoutUtils.performTimeoutExecution(
				() -> (Boolean) isThreadCreationFromAresTimeout.invoke(null, "de.tum.cit.matches.nothing"),
				strictTimeoutContext());

		assertFalse(exempted, "a thread operation from the student's own body must never count as Ares' own");
	}

	private static TestContext strictTimeoutContext() throws NoSuchMethodException {
		Method target = JavaInstrumentationAdviceThreadSystemToolboxTest.class.getDeclaredMethod("strictTimeoutTarget");
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(target));
		when(context.testClass()).thenReturn(Optional.of(JavaInstrumentationAdviceThreadSystemToolboxTest.class));
		return context;
	}

	// See the note in JavaAspectJThreadSystemAdviceDefinitionsTest: reflective use
	// only.
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@StrictTimeout(value = 30, unit = TimeUnit.SECONDS)
	private static void strictTimeoutTarget() {
		// Supplies the annotation the mocked test context reports, so that
		// performTimeoutExecution really goes through its worker rather than running
		// the supplier inline.
	}

	/**
	 * The generated precompile timeout's worker is exempt only when it was loaded
	 * beside the copied checks, never in Ares itself and never as a copy planted in
	 * the student's output, and nothing else gains the exemption.
	 *
	 * @param tempDir where the stand-in classes are compiled.
	 * @throws Exception if a call fails
	 */
	@Test
	void theGeneratedTimeoutsExemptionIsExact(@TempDir Path tempDir) throws Exception {
		GeneratedStackFrames.compile(tempDir)
				.verifyTimeoutExemption(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}

	/**
	 * The generated failure reporting's copying worker is exempt only when it was
	 * loaded beside the copied checks, also under a student package covering the
	 * generated one, and nothing else gains the exemption.
	 *
	 * @param tempDir where the stand-in classes are compiled.
	 * @throws Exception if a call fails
	 */
	@Test
	void theGeneratedReportingsExemptionIsExact(@TempDir Path tempDir) throws Exception {
		GeneratedStackFrames.compile(tempDir)
				.verifyReportingExemption(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}

	/**
	 * Checks on the boot class path use the loader the first generated hook
	 * registered, so a hook from a child loader, as under Gradle, keeps its
	 * exemption and a later lookalike changes nothing.
	 *
	 * @param tempDir where the stand-in classes are compiled.
	 * @throws Exception if a call fails
	 */
	@Test
	void theFirstRegisteredHookLoaderIsTrustedFromTheBootPath(@TempDir Path tempDir) throws Exception {
		GeneratedStackFrames.compile(tempDir)
				.verifyRegisteredHookLoader(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}

	/**
	 * A hook registered from a second, different loader, before or after the real
	 * one, leaves no generated hook exempt, since one of the two must be a forged
	 * copy.
	 *
	 * @param tempDir where the stand-ins are compiled.
	 * @throws Exception if a call fails
	 */
	@Test
	void aSecondLoaderRegisteringAHookEndsTheTrust(@TempDir Path tempDir) throws Exception {
		GeneratedStackFrames.compile(tempDir)
				.verifyConflictingRegistrationIsRefused(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}

	/**
	 * With the copied {@code Messages} on the boot class path, as in the Gradle
	 * recipe, a hook counts as beside the copied checks only when its folder or JAR
	 * holds the test-output copy of {@code Messages.class}.
	 *
	 * @param tempDir where the stand-in classes are compiled.
	 * @throws Exception if a call fails
	 */
	@Test
	void theCopiedChecksAreFoundBesideAHookWhenMessagesIsBootLoaded(@TempDir Path tempDir) throws Exception {
		GeneratedStackFrames.compile(tempDir)
				.verifyCopiedChecksOnTheBootPath(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}

	/**
	 * Requires the denial to be the one denial sentence ending with the given
	 * reason, with no raw message key and no old reason splice left in it, which
	 * would show that instrumentation could not translate the message.
	 *
	 * @param exception the denial
	 * @param reasonKey the key of the expected reason clause
	 */
	private static void assertDenialReason(SecurityException exception, String reasonKey) {
		String message = exception.getMessage();
		String reason = JavaInstrumentationAdviceAbstractToolbox.localize(reasonKey);
		assertTrue(message.endsWith(reason + "."), () -> "Expected the reason '" + reason + "', but was:\n" + message);
		assertFalse(message.contains(" | "), () -> "Did not expect the old reason splice, but was:\n" + message);
		assertFalse(message.contains("security.advice."),
				() -> "Did not expect a raw message key, but was:\n" + message);
	}

	/**
	 * The copied checks find the exercise's package from their own fixed suffix, so
	 * an exercise package that itself contains {@code ares.api.} keeps its whole
	 * name, and Ares's own package is found as before.
	 */
	@Test
	void theCopiedPackageKeepsAnExercisePackageNamedLikeAres() {
		org.junit.jupiter.api.Assertions.assertEquals("org.ares.api.exercise.",
				JavaInstrumentationAdviceThreadSystemToolbox.copiedChecksPrefix(
						"org.ares.api.exercise.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox"));
		org.junit.jupiter.api.Assertions.assertEquals("de.tum.cit.ase.", JavaInstrumentationAdviceThreadSystemToolbox
				.copiedChecksPrefix(JavaInstrumentationAdviceThreadSystemToolbox.class.getName()));
	}

	/**
	 * A thread the JDK will start for a file method belongs to no counted task.
	 * Ares refuses it early inside a counted operation too, where the operation
	 * calls the file method itself. Only the check on Windows asks for such a
	 * thread, so this test asks directly.
	 *
	 * @throws Exception if the settings cannot be reset
	 */
	@Test
	void aThreadTheJdkStartsIsRefusedInsideACountedOperation() throws Exception {
		try {
			resetSettings();
			assertTrue(InstrumentationSecurityProbe.askAsStudent(() -> {
				int[] refused = new int[1];
				Arrays.parallelSetAll(refused, index -> refusesAThreadTheJdkStarts() ? 1 : 0);
				return refused[0] == 1;
			}));
		} finally {
			resetSettings();
		}
	}

	/**
	 * Asks for a thread the JDK will start, without any thread allowance and as if
	 * the check of {@code Arrays.parallelSetAll} had passed before.
	 *
	 * @return whether Ares refuses the thread
	 */
	@SuppressWarnings("unchecked")
	private static boolean refusesAThreadTheJdkStarts() {
		Deque<Object[]> scopes;
		try {
			Method scopesOfThisThread = JavaInstrumentationAdviceThreadSystemToolbox.class
					.getDeclaredMethod("countedOperationScopes");
			scopesOfThisThread.setAccessible(true);
			scopes = (Deque<Object[]>) scopesOfThisThread.invoke(null);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
		configureInstrumentationMode();
		scopes.push(new Object[] { true, false, null, false, null, "java.util.Arrays.parallelSetAll" });
		try {
			JavaInstrumentationAdviceThreadSystemToolbox.checkThreadTheJdkStartsFor("sun.nio.ch.Iocp$EventHandlerTask",
					"java.nio.channels.AsynchronousFileChannel", "open", "");
			return false;
		} catch (SecurityException refused) {
			return true;
		} finally {
			scopes.pop();
		}
	}

	/**
	 * The thread that ends a hanging run needs no allowance, and nothing else gains
	 * that.
	 *
	 * @throws Exception if a call fails
	 */
	@Test
	void onlyTheWatchdogStartsItsThreadWithoutAnAllowance() throws Exception {
		GeneratedStackFrames.verifyWatchdogExemption(JavaInstrumentationAdviceThreadSystemToolbox.class);
	}
}
