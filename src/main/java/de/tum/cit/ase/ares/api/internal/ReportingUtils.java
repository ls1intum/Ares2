package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.util.*;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.opentest4j.TestAbortedException;
import org.slf4j.*;

import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.sanitization.*;

/**
 * For handling and post processing Exceptions and Errors.
 *
 * @author Christian Femers
 */
@API(status = Status.INTERNAL)
public final class ReportingUtils {

	private static final Logger LOG = LoggerFactory.getLogger(ReportingUtils.class);

	static {
		// Initialize
		ThrowableSanitizer.sanitize(null);
	}

	private ReportingUtils() {
	}

	public static <T> T doProceedAndPostProcess(Invocation<T> invocation, TestContext context) throws Throwable {
		try {
			return invocation.proceed();
		} catch (Throwable t) {
			throw processThrowable(t, context);
		}
	}

	/**
	 * Turns a failure into what the report shows. A hidden test shows only that it
	 * failed or was aborted, as a fixed Ares message without cause or stack, also
	 * for an Ares fault, which is logged as a fixed line only. Otherwise an
	 * internal fault shows a fixed prefixed {@link SecurityException} asking to
	 * contact the instructor. Any other failure is cleaned, or replaced by the
	 * instructor text under privileged-only reporting.
	 *
	 * @param t       the failure the test threw
	 * @param context the context of the test
	 * @return the failure to report
	 */
	public static Throwable processThrowable(Throwable t, TestContext context) {
		if (context.findTestType().orElse(null) == TestType.HIDDEN) {
			logHiddenInternalError(t);
			return hiddenResult(t);
		}
		boolean aresInternalError = isAresInternalError(t);
		if (aresInternalError) {
			LOG.error("Ares internal error during test execution", t); //$NON-NLS-1$
		}
		if (aresInternalError) {
			return new SecurityException(localized("reporting.ares_internal_error")); //$NON-NLS-1$
		}
		Optional<String> nonprivilegedFailureMessage = ConfigurationUtils.getNonprivilegedFailureMessage(context);
		if (nonprivilegedFailureMessage.isPresent()) {
			return processThrowablePrivilegedOnly(t, nonprivilegedFailureMessage.get());
		}
		return processThrowableRegularly(t);
	}

	/**
	 * Notes in the build log that Ares itself failed during a hidden test. The line
	 * is fixed and carries neither the fault's text nor its stack, because a
	 * student can read the build log and a hidden test must not reveal why it
	 * failed.
	 */
	private static void logHiddenInternalError(Throwable t) {
		if (isAresInternalError(t)) {
			LOG.error("Ares internal error during a hidden test; details are withheld because the test is hidden"); //$NON-NLS-1$
		}
	}

	/**
	 * The result of a hidden test: aborted stays aborted, anything else is the
	 * fixed hidden failure. Neither carries the original's text, cause or stack.
	 */
	private static Throwable hiddenResult(Throwable original) {
		return original instanceof TestAbortedException ? new HiddenTestAbort() : hiddenFailure();
	}

	/**
	 * The fixed failure of a hidden test. Its reason is Student-Code whatever the
	 * cause, so the reason says nothing about why the hidden test failed.
	 */
	private static SecurityException hiddenFailure() {
		SecurityException failure = new SecurityException(localized("test_guard.hidden_test_failed")); //$NON-NLS-1$
		failure.setStackTrace(new StackTraceElement[0]);
		return failure;
	}

	/**
	 * Redacts a failure of a hidden test's setup, teardown or Ares callback, or of
	 * class setup shared with one, logging an Ares fault as the same fixed line a
	 * hidden test body logs.
	 *
	 * @param original the failure.
	 * @return the fixed hidden result
	 */
	public static Throwable redactHiddenLifecycleFailure(Throwable original) {
		logHiddenInternalError(original);
		return hiddenResult(original);
	}

	private static boolean isAresInternalError(Throwable t) {
		if (!(t instanceof SecurityException)) {
			return false;
		}
		String message = BlacklistedInvoker.invokeOrElse(t::getMessage, () -> null);
		if (message == null) {
			return false;
		}
		// Only suppress genuine framework setup failures: the message must carry the
		// Ares-Code reason marker AND name the settings class. Requiring both markers
		// avoids misclassifying a student-thrown SecurityException that merely mentions
		// the class name (e.g. an assertion on "JavaAOPTestCaseSettings").
		return message.contains("Reason: Ares-Code") //$NON-NLS-1$
				&& message.contains("JavaAOPTestCaseSettings"); //$NON-NLS-1$
	}

	private static Throwable processThrowableRegularly(Throwable t) {
		return trySanitizeThrowable(t, ReportingUtils::transformMessage);
	}

	private static Throwable processThrowablePrivilegedOnly(Throwable t, String nonprivilegedFailureMessage) {
		if (t instanceof PrivilegedException) {
			return trySanitizeThrowable(t, ReportingUtils::transformMessage);
		}
		return new AssertionError(nonprivilegedFailureMessage);
	}

	private static Throwable trySanitizeThrowable(Throwable t, MessageTransformer messageTransformer) {
		var name = "unknown"; //$NON-NLS-1$
		try {
			name = t.getClass().getName();
			return ThrowableSanitizer.sanitize(t, messageTransformer);
		} catch (Throwable sanitizationError) { // NOSONAR
			return handleSanitizationFailure(name, sanitizationError);
		}
	}

	private static String transformMessage(ThrowableInfo info) {
		return info.getMessage();
	}

	private static Throwable handleSanitizationFailure(String name, Throwable error) {
		var info = BlacklistedInvoker.invokeOrElse(error::toString, () -> error.getClass().toString());
		LOG.error("Sanitization failed for {} with error {}", name, info); //$NON-NLS-1$
		return new SecurityException(localized("sanitization.sanitization_failure", name, info)); //$NON-NLS-1$
	}
}
