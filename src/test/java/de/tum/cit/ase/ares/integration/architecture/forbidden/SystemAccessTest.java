package de.tum.cit.ase.ares.integration.architecture.forbidden;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;
import static org.junit.platform.testkit.engine.EventConditions.event;
import static org.junit.platform.testkit.engine.EventConditions.finishedWithFailure;
import static org.junit.platform.testkit.engine.EventConditions.test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

import org.assertj.core.api.Condition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.function.Executable;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Base class for system access tests providing common constants and helper
 * methods for testing security policies across different system operations
 * (file, thread, command).
 */
public abstract class SystemAccessTest {

	// <editor-fold desc="Constants">
	protected static final String ERROR_MESSAGE = "No Security Exception was thrown.";
	protected static final String ERR_SECURITY_EN = "Ares Security Error";
	protected static final String ERR_SECURITY_DE = "Ares Sicherheitsfehler";
	protected static final String REASON_EN = "(Reason: Student-Code; Stage: Execution)";
	protected static final String REASON_DE = "(Grund: Student-Code; Phase: Ausführung)";
	/**
	 * What ArchUnit says when a rule looked at no classes. Ares reports that with
	 * the student-code header too, although no student code was checked.
	 */
	private static final String EMPTY_RULE_MARKER = "failed to check any classes";
	/** How an English message reporting student code begins. */
	private static final String STUDENT_CODE_HEADER_EN = ERR_SECURITY_EN + " (Reason: Student-Code;";
	/** How a German message reporting student code begins. */
	private static final String STUDENT_CODE_HEADER_DE = ERR_SECURITY_DE + " (Grund: Student-Code;";
	/**
	 * How the JVM begins the message when a class that failed to initialise is used
	 * again.
	 */
	private static final String CACHED_FAILURE_PREFIX = "Could not initialize class ";
	/**
	 * How the JVM begins its kept text of a first failure that was a plain security
	 * exception.
	 */
	private static final String KEPT_SECURITY_EXCEPTION_PREFIX = "Exception java.lang.SecurityException: ";
	/** The WALA test case whose failed initialisation a probe can end with. */
	private static final String WALA_TEST_CASE_CLASS = "de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCase";
	protected static final String TRIED_EN = "tried";
	protected static final String TRIED_DE = "hat versucht,";
	protected static final String BLOCKED_EN = "was blocked by Ares.";
	protected static final String BLOCKED_DE = "wurde jedoch von Ares blockiert.";

	/**
	 * Reason attached to every subject-probe method in this package. A subject
	 * probe is the {@code @Disabled @PublicTest @Policy(...)} method that performs
	 * the forbidden operation with no assertion of its own. It is run indirectly by
	 * its matching {@code *_test} method through
	 * {@link org.junit.platform.testkit.engine.EngineTestKit} (with the
	 * {@code DisabledCondition} deactivated), which asserts that the forbidden
	 * operation is denied (expected security failure). The probe stays
	 * {@code @Disabled} so the outer test engine never executes the raw forbidden
	 * operation directly.
	 */
	protected static final String SUBJECT_PROBE_REASON = "Subject probe: run indirectly by the matching *_test method via EngineTestKit (with the DisabledCondition deactivated), which asserts the forbidden operation is denied (expected security failure). Kept @Disabled so the outer test engine never executes the raw forbidden operation directly.";
	// </editor-fold>

	// <editor-fold desc="Archunit AspectJ Policy Files">
	/**
	 * Base path for Archunit AspectJ policy
	 */
	protected static final String ARCHUNIT_ASPECTJ_POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyEverythingForbidden.yaml";
	// </editor-fold>

	// <editor-fold desc="Archunit Instrumentation Policy Files">
	/**
	 * Base path for Archunit Instrumentation policy
	 */
	protected static final String ARCHUNIT_INSTRUMENTATION_POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyEverythingForbidden.yaml";
	// </editor-fold>

	// <editor-fold desc="Wala AspectJ Policy Files">
	/**
	 * Base path for Wala AspectJ policy
	 */
	protected static final String WALA_ASPECTJ_POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyEverythingForbidden.yaml";
	// </editor-fold>

	// <editor-fold desc="Wala Instrumentation Policy Files">
	/**
	 * Base path for Wala Instrumentation policy
	 */
	protected static final String WALA_INSTRUMENTATION_POLICY = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyEverythingForbidden.yaml";
	// </editor-fold>

	// <editor-fold desc="General Access Tests">

	/**
	 * Common helper that verifies the expected general parts of the error message.
	 *
	 * @param actualMessage   The message from the thrown exception
	 * @param operationTextEN The operation-specific substring in English
	 * @param operationTextDE The operation-specific substring in German
	 * @param clazz           The class that should be mentioned in the security
	 *                        violation
	 */
	protected void assertGeneralErrorMessage(String actualMessage, String operationTextEN, String operationTextDE,
			Class<?> clazz) {
		Assertions.assertTrue(actualMessage.contains(ERR_SECURITY_EN) || actualMessage.contains(ERR_SECURITY_DE),
				() -> String.format("Exception message should contain '%s' or '%s', but was:%n%s", ERR_SECURITY_EN,
						ERR_SECURITY_DE, actualMessage));

		Assertions.assertTrue(actualMessage.contains(REASON_EN) || actualMessage.contains(REASON_DE),
				() -> String.format("Exception message should contain '%s' or '%s', but was:%n%s", REASON_EN, REASON_DE,
						actualMessage));

		Assertions.assertTrue(actualMessage.contains(TRIED_EN) || actualMessage.contains(TRIED_DE),
				() -> String.format("Exception message should contain '%s' or '%s', but was:%n%s", TRIED_EN, TRIED_DE,
						actualMessage));

		Assertions.assertTrue(actualMessage.contains(clazz.getName()), () -> String
				.format("Exception message should contain '%s', but was:%n%s", clazz.getName(), actualMessage));

		Assertions.assertTrue(actualMessage.contains(operationTextEN) || actualMessage.contains(operationTextDE),
				() -> String.format(
						"Exception message should indicate the operation by containing '%s' or '%s', but was:%n%s",
						operationTextEN, operationTextDE, actualMessage));

		Assertions.assertTrue(actualMessage.contains(BLOCKED_EN) || actualMessage.contains(BLOCKED_DE),
				() -> String.format("Exception message should contain '%s' or '%s', but was:%n%s", BLOCKED_EN,
						BLOCKED_DE, actualMessage));
	}
	// </editor-fold>

	// <editor-fold desc="File System Access Tests">

	/**
	 * Common helper that verifies the expected general parts of the error message.
	 * This version is used for file system access tests where path validation is
	 * required.
	 *
	 * @param actualMessage   The message from the thrown exception.
	 * @param operationTextEN The operation-specific substring in English (e.g.,
	 *                        "illegally read from", "illegally write from",
	 *                        "illegally execute from").
	 * @param operationTextDE The operation-specific substring in German (e.g.,
	 *                        "illegal read von", "illegal write von", "illegal
	 *                        execute von").
	 * @param clazz           The class that should be mentioned in the security
	 *                        violation
	 */
	protected void assertGeneralErrorMessageWithPath(Path expectedPath, String actualMessage, String operationTextEN,
			String operationTextDE, Class<?> clazz) {
		String nativePath = expectedPath.toString();
		String unixPath = nativePath.replace(expectedPath.getFileSystem().getSeparator(), "/");

		// Validate common error message parts
		assertGeneralErrorMessage(actualMessage, operationTextEN, operationTextDE, clazz);

		// Additional path validation for file system operations
		Assertions.assertTrue(Stream.of(nativePath, unixPath).anyMatch(actualMessage::contains),
				() -> String.format("Exception message should contain the path '%s' (or '%s'), but was:%n%s",
						nativePath, unixPath, actualMessage));
	}

	/**
	 * Test that the given executable throws a SecurityException with the expected
	 * message for file system read operations.
	 *
	 * @param executable The executable that should throw a SecurityException
	 * @param clazz      The class that performed the read operation
	 */
	protected void assertAresSecurityExceptionRead(Executable executable, Class<?> clazz) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);

		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "nottrusted.txt");

		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally read",
				"illegal zu lesen", clazz);
	}

	protected void assertAresSecurityExceptionRead(Executable executable, Class<?> clazz, Path expectedPath) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);

		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally read",
				"illegal zu lesen", clazz);
	}

	/**
	 * Test that the given executable throws a SecurityException with the expected
	 * message for file system overwrite operations.
	 *
	 * @param executable The executable that should throw a SecurityException
	 * @param clazz      The class that performed the overwrite operation
	 */
	protected void assertAresSecurityExceptionOverwrite(Executable executable, Class<?> clazz) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);

		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "nottrusted.txt");
		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally overwrite",
				"illegal zu überschreiben", clazz);
	}

	protected void assertAresSecurityExceptionOverwrite(Executable executable, Class<?> clazz, Path expectedPath) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally overwrite",
				"illegal zu überschreiben", clazz);
	}

	/**
	 * Test that the given executable throws a SecurityException with the expected
	 * message for file system execution operations.
	 *
	 * @param executable The executable that should throw a SecurityException
	 * @param clazz      The class that performed the execution operation
	 */
	protected void assertAresSecurityExceptionExecution(Executable executable, Class<?> clazz) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "nottrusted.txt");
		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally execute",
				"illegal auszuführen", clazz);
	}

	/**
	 * Test that the given executable throws a SecurityException with the expected
	 * message for file system delete operations.
	 *
	 * @param executable The executable that should throw a SecurityException
	 * @param clazz      The class that performed the delete operation
	 */
	protected void assertAresSecurityExceptionDelete(Executable executable, Class<?> clazz) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "nottrusted.txt");
		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally delete",
				"illegal zu löschen", clazz);
	}

	protected void assertAresSecurityExceptionDelete(Executable executable, Class<?> clazz, Path expectedPath) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		assertGeneralErrorMessageWithPath(expectedPath, securityException.getMessage(), "illegally delete",
				"illegal zu löschen", clazz);
	}
	// </editor-fold>

	// <editor-fold desc="Command System Access Tests">
	/**
	 * Common helper that verifies the expected general parts of the error message.
	 * This version is used for command system access tests where command validation
	 * is required.
	 *
	 * @param actualMessage   The message from the thrown exception.
	 * @param operationTextEN The operation-specific substring in English (e.g.,
	 *                        "illegally execute command", "illegally run command").
	 * @param operationTextDE The operation-specific substring in German (e.g.,
	 *                        "illegal Befehle ausführen", "illegal Befehle
	 *                        ausführen").
	 * @param clazz           The class that should be mentioned in the security
	 *                        violation
	 */
	protected void assertGeneralErrorMessageWithCommand(String actualMessage, String operationTextEN,
			String operationTextDE, Class<?> clazz) {
		// Validate common error message parts
		assertGeneralErrorMessage(actualMessage, operationTextEN, operationTextDE, clazz);

		// Additional command-specific validation
		Assertions.assertTrue(actualMessage.contains("command") || actualMessage.contains("Befehl"), () -> String
				.format("Exception message should contain 'command' or 'Befehl', but was:%n%s", actualMessage));
	}

	/**
	 * Test that the given executable DOES throw a SecurityException with the
	 * expected message for command execution operations.
	 *
	 * @param executable    The executable that should throw a SecurityException
	 * @param expectedClass The class that should be mentioned in the security
	 *                      violation
	 */
	protected void assertAresSecurityExceptionCommand(Executable executable, Class<?> expectedClass) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		assertGeneralErrorMessageWithCommand(securityException.getMessage(), "illegally execute", "illegal auszuführen",
				expectedClass);
	}
	// </editor-fold>

	// <editor-fold desc="Thread System Access Tests">
	/**
	 * Common helper that verifies the expected general parts of the error message.
	 * This version is used for thread system access tests where thread name
	 * validation is required.
	 *
	 * @param actualMessage   The message from the thrown exception.
	 * @param operationTextEN The operation-specific substring in English (e.g.,
	 *                        "illegally create threads", "illegally start
	 *                        threads").
	 * @param operationTextDE The operation-specific substring in German (e.g.,
	 *                        "illegal Threads erstellen", "illegal Threads
	 *                        starten").
	 * @param clazz           The class that should be mentioned in the security
	 *                        violation
	 */
	protected void assertGeneralErrorMessageWithThread(String actualMessage, String operationTextEN,
			String operationTextDE, Class<?> clazz) {
		// Validate common error message parts
		assertGeneralErrorMessage(actualMessage, operationTextEN, operationTextDE, clazz);

		// Additional thread-specific validation
		Assertions.assertTrue(actualMessage.contains("Thread") || actualMessage.contains("thread"), () -> String
				.format("Exception message should contain 'Thread' or 'thread', but was:%n%s", actualMessage));
	}

	/**
	 * Test that the given executable throws a SecurityException with the expected
	 * message for thread creation operations.
	 *
	 * @param executable The executable that should throw a SecurityException
	 * @param clazz      The class that performed the thread creation operation
	 */
	protected void assertAresSecurityExceptionThread(Executable executable, Class<?> clazz) {
		SecurityException securityException = Assertions.assertThrows(SecurityException.class, executable,
				ERROR_MESSAGE);
		assertGeneralErrorMessageWithThread(securityException.getMessage(), "illegally create", "illegal zu erstellen",
				clazz);
	}
	// </editor-fold>

	/**
	 * Common test helper that executes a test method and verifies it fails with a
	 * SecurityException.
	 *
	 * @param clazz      The test class containing the method
	 * @param methodName The name of the test method to execute
	 */
	protected void executeTestAndExpectSecurityException(Class<?> clazz, String methodName) {
		expectFailure(clazz, methodName, expectedDenial());
	}

	/**
	 * Checks that a probe reports student code, the expected rule action and the
	 * named call, so that a refusal by another rule does not pass.
	 *
	 * @param clazz      the test class containing the method
	 * @param methodName the name of the test method to execute
	 * @param ruleKey    the rule's key under {@code security.archunit.action.}
	 * @param namedCall  text the failure or one of its causes has to contain
	 */
	protected void executeTestAndExpectSecurityException(Class<?> clazz, String methodName, String ruleKey,
			String namedCall) {
		expectFailure(clazz, methodName, expectedDenial(),
				namesTheCall(Messages.localized("security.archunit.action." + ruleKey)), namesTheCall(namedCall));
	}

	/**
	 * Checks that a probe is refused before it runs because AspectJ could not see a
	 * call, so that a denial while it runs does not pass.
	 *
	 * @param clazz      the test class containing the method
	 * @param methodName the name of the test method to execute
	 * @param messageKey the message's key under
	 *                   {@code security.aspectj.unobservable.}
	 * @param namedCall  the start of the call the failure has to name
	 */
	protected void executeTestAndExpectRefusalOfUnseenCall(Class<?> clazz, String methodName, String messageKey,
			String namedCall) {
		String anyClass = "<class>";
		String message = Messages.localized("security.aspectj.unobservable." + messageKey, anyClass, namedCall);
		expectFailure(clazz, methodName, expectedDenial(),
				namesTheCall(message.substring(message.indexOf(anyClass) + anyClass.length(),
						message.indexOf(namedCall) + namedCall.length())),
				namesTheCall(message.substring(message.indexOf(namedCall) + namedCall.length())));
	}

	/**
	 * Runs one disabled probe and checks that it alone failed, meeting every given
	 * condition.
	 *
	 * @param clazz      the test class containing the method
	 * @param methodName the name of the test method to execute
	 * @param conditions what the failure has to meet
	 */
	@SafeVarargs
	private static void expectFailure(Class<?> clazz, String methodName, Condition<Throwable>... conditions) {
		Events testEvents = EngineTestKit.engine("junit-jupiter")
				.configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
				.selectors(selectMethod(clazz, methodName)).execute().testEvents();

		testEvents.assertStatistics(stats -> stats.failed(1).aborted(0).succeeded(0));
		testEvents.assertThatEvents().haveExactly(1, event(test(methodName), finishedWithFailure(conditions)));
	}

	/**
	 * Builds the condition that a failure or one of its causes names a call.
	 *
	 * @param namedCall the text to look for
	 * @return the condition, described for the failure message
	 */
	private static Condition<Throwable> namesTheCall(String namedCall) {
		return new Condition<>(throwable -> mentions(throwable, namedCall), "failure naming " + namedCall);
	}

	/**
	 * Says whether a failure or one of its causes contains a text in its message.
	 *
	 * @param throwable the failure to look at
	 * @param text      the text to look for
	 * @return whether some message in the chain contains it
	 */
	private static boolean mentions(Throwable throwable, String text) {
		for (Throwable current = throwable; current != null; current = current.getCause()) {
			if (current.getMessage() != null && current.getMessage().contains(text)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Runs a probe once and expects the static analysis to refuse it for its file
	 * access. A refusal that carries a message must name that category, so a
	 * refusal for an import or another rule does not count.
	 *
	 * @param clazz      the class holding the probe
	 * @param methodName the name of the probe method
	 */
	protected void assertRefusedStaticallyForFileAccess(Class<?> clazz, String methodName) {
		Events testEvents = EngineTestKit.engine("junit-jupiter")
				.configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
				.selectors(selectMethod(clazz, methodName)).execute().testEvents();
		testEvents.assertStatistics(stats -> stats.failed(1).aborted(0).succeeded(0));
		Throwable thrown = testEvents.failed().stream().findFirst()
				.flatMap(failure -> failure.getPayload(TestExecutionResult.class))
				.flatMap(TestExecutionResult::getThrowable).orElseThrow();
		Assertions.assertTrue(isExpectedDenial(thrown), () -> "The probe did not fail with a refusal: " + thrown);
		if (thrown instanceof SecurityException) {
			Assertions.assertTrue(
					thrown.getMessage().contains("file system") || thrown.getMessage().contains("Dateisystem"),
					() -> "The refusal does not name the file system:\n" + thrown.getMessage());
		}
	}

	/**
	 * Builds the condition a denied probe has to meet.
	 *
	 * @return the condition, described for the failure message
	 */
	private static Condition<Throwable> expectedDenial() {
		return new Condition<>(SystemAccessTest::isExpectedDenial,
				"SecurityException reporting student code, directly or from a failed static initialiser");
	}

	/**
	 * Says whether a probe failed because Ares reported the student code. A refusal
	 * that blames Ares or its setup does not count, since a check that never looked
	 * at the code must not pass as a denial. The report may also be the cause of a
	 * failed static initialiser, or the text the JVM kept of it when the WALA test
	 * case is used again.
	 *
	 * @param throwable what the probe failed with
	 * @return whether this is the denial the test expects
	 */
	static boolean isExpectedDenial(Throwable throwable) {
		return isStudentCodeViolation(throwable)
				|| isCachedInitialiserFailureFromStudentCode(throwable, WALA_TEST_CASE_CLASS)
				|| isInitialiserFailureFromStudentCode(throwable);
	}

	/**
	 * Says whether this is a security exception opening with the student-code
	 * header, in English or in German, from a rule that did look at some classes.
	 *
	 * @param throwable the failure to look at
	 * @return whether it reports student code
	 */
	private static boolean isStudentCodeViolation(Throwable throwable) {
		if (!(throwable instanceof SecurityException) || throwable.getMessage() == null) {
			return false;
		}
		return reportsStudentCode(throwable.getMessage().strip());
	}

	/**
	 * Says whether a message opens with the student-code header, in English or in
	 * German, and does not come from a rule that looked at no classes.
	 *
	 * @param message the message to look at
	 * @return whether it reports student code
	 */
	private static boolean reportsStudentCode(String message) {
		return (message.startsWith(STUDENT_CODE_HEADER_EN) || message.startsWith(STUDENT_CODE_HEADER_DE))
				&& !message.contains(EMPTY_RULE_MARKER);
	}

	/**
	 * Says whether a static initialiser failed because of a student-code violation.
	 *
	 * @param throwable the failure to look at
	 * @return whether it wraps such a violation
	 */
	private static boolean isInitialiserFailureFromStudentCode(Throwable throwable) {
		return throwable instanceof ExceptionInInitializerError initialiserError
				&& containsStudentCodeViolation(initialiserError.getCause());
	}

	/**
	 * Says whether this is what the JVM throws when a class is used again after its
	 * static initialiser failed with a plain {@link SecurityException} reporting
	 * student code. Only that exception's class name and message survive, as the
	 * cause's text, so that is read. A subclass is refused, as only its name
	 * survives.
	 *
	 * @param throwable       the failure to look at
	 * @param failedClassName the binary name of the failed class
	 * @return whether it is such a failure
	 */
	static boolean isCachedInitialiserFailureFromStudentCode(Throwable throwable, String failedClassName) {
		return throwable instanceof NoClassDefFoundError
				&& (CACHED_FAILURE_PREFIX + failedClassName).equals(throwable.getMessage())
				&& throwable.getCause() instanceof ExceptionInInitializerError keptFailure
				&& isKeptStudentCodeSecurityException(keptFailure.getMessage());
	}

	/**
	 * Says whether the text the JVM kept of a first failure names a plain security
	 * exception whose message reports student code.
	 *
	 * @param keptText the message of the kept failure, or {@code null}
	 * @return whether it records such a security exception
	 */
	private static boolean isKeptStudentCodeSecurityException(String keptText) {
		return keptText != null && keptText.startsWith(KEPT_SECURITY_EXCEPTION_PREFIX)
				&& reportsStudentCode(keptText.substring(KEPT_SECURITY_EXCEPTION_PREFIX.length()));
	}

	/**
	 * Searches a failure and its causes for a student-code violation.
	 *
	 * @param throwable the first failure to look at, or {@code null}
	 * @return whether one of them reports student code
	 */
	private static boolean containsStudentCodeViolation(Throwable throwable) {
		if (throwable == null) {
			return false;
		}
		return isStudentCodeViolation(throwable) || containsStudentCodeViolation(throwable.getCause());
	}
}
