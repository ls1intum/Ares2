package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.internal.TimeoutUtils;
import de.tum.cit.ase.ares.testutilities.GeneratedStackFrames;

/**
 * Regression test for the AspectJ backend's copy of the {@code @StrictTimeout}
 * exemption. The instrumentation backend carries the same logic in its own
 * class, and the two are kept in step by hand, so each needs its own test:
 * without this one a regression in the aspect would pass every other check,
 * since the self-tests reach this classifier only through the
 * restricted-package branch.
 */
class JavaAspectJThreadSystemAdviceDefinitionsTest {

	@Test
	void aStudentStackIsNotExemptedAsTimeoutMachineryWhenTheRestrictedPackageMatchesNothing() throws Throwable {
		// The @StrictTimeout worker runs the student's body inside
		// TimeoutUtils.rethrowThrowableSafe, so TimeoutUtils sits on the student's own
		// stack, below the student's frames. While the restricted package matched, the
		// student frame was always found first and this never showed. With a package
		// that matches nothing, accepting any TimeoutUtils frame exempted every thread
		// operation under a @StrictTimeout: enforcement switched itself off silently,
		// which is exactly what a mis-scoped supervised package produces.
		Method isThreadCreationFromAresTimeout = JavaAspectJThreadSystemAdviceDefinitions.class
				.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class);
		isThreadCreationFromAresTimeout.setAccessible(true);

		Boolean exempted = TimeoutUtils.performTimeoutExecution(
				() -> (Boolean) isThreadCreationFromAresTimeout.invoke(null, "de.tum.cit.matches.nothing"),
				strictTimeoutContext());

		assertFalse(exempted, "a thread operation from the student's own body must never count as Ares' own");
	}

	private static TestContext strictTimeoutContext() throws NoSuchMethodException {
		Method target = JavaAspectJThreadSystemAdviceDefinitionsTest.class.getDeclaredMethod("strictTimeoutTarget");
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(target));
		when(context.testClass()).thenReturn(Optional.of(JavaAspectJThreadSystemAdviceDefinitionsTest.class));
		return context;
	}

	// Read reflectively through the mocked test context, never called from Java,
	// which is
	// why PMD cannot see the use. Deleting it would make performTimeoutExecution
	// run the
	// supplier inline and the test would stop exercising the worker.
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
		GeneratedStackFrames.compile(tempDir).verifyTimeoutExemption(JavaAspectJThreadSystemAdviceDefinitions.class);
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
		GeneratedStackFrames.compile(tempDir).verifyReportingExemption(JavaAspectJThreadSystemAdviceDefinitions.class);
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
				.verifyRegisteredHookLoader(JavaAspectJThreadSystemAdviceDefinitions.class);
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
				.verifyConflictingRegistrationIsRefused(JavaAspectJThreadSystemAdviceDefinitions.class);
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
				.verifyCopiedChecksOnTheBootPath(JavaAspectJThreadSystemAdviceDefinitions.class);
	}

	/**
	 * The copied checks find the exercise's package from their own fixed suffix, so
	 * an exercise package that itself contains {@code ares.api.} keeps its whole
	 * name, and Ares's own package is found as before.
	 */
	@Test
	void theCopiedPackageKeepsAnExercisePackageNamedLikeAres() {
		org.junit.jupiter.api.Assertions.assertEquals("org.ares.api.exercise.",
				JavaAspectJThreadSystemAdviceDefinitions.copiedChecksPrefix(
						"org.ares.api.exercise.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions"));
		org.junit.jupiter.api.Assertions.assertEquals("de.tum.cit.ase.", JavaAspectJThreadSystemAdviceDefinitions
				.copiedChecksPrefix(JavaAspectJThreadSystemAdviceDefinitions.class.getName()));
	}

	/**
	 * The thread that ends a hanging run needs no allowance, and nothing else gains
	 * that.
	 *
	 * @throws Exception if a call fails
	 */
	@Test
	void onlyTheWatchdogStartsItsThreadWithoutAnAllowance() throws Exception {
		GeneratedStackFrames.verifyWatchdogExemption(JavaAspectJThreadSystemAdviceDefinitions.class);
	}
}
