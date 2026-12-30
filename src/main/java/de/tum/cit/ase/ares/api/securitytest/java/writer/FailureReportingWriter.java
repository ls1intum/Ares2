package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.internal.TimeoutUtils;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FailureFeedbackConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Writes the failure-reporting hooks of a precompile run: a JUnit extension
 * that shows the policy's message instead of a failed test's real error, and a
 * sentinel test proving it ran. Writes them only while the policy switches
 * {@code regardingTheFailureFeedbackForTheTestCases} on, and removes them again
 * otherwise.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
final class FailureReportingWriter {

	/** The shared generated-file handling of this exercise. */
	@Nonnull
	private final GeneratedHookFiles hookFiles;

	/**
	 * Creates the writer for one exercise.
	 *
	 * @param hookFiles the shared generated-file handling.
	 */
	FailureReportingWriter(@Nonnull GeneratedHookFiles hookFiles) {
		this.hookFiles = Objects.requireNonNull(hookFiles, "hookFiles must not be null");
	}

	/**
	 * Writes or removes the failure-reporting hooks for a policy whose file name is
	 * not known, so the DEBUG hints say only "the security policy".
	 *
	 * @param configuration  the policy's behaviour configuration.
	 * @param packageName    the exercise package the copied Ares classes live in.
	 * @param testFolderPath the test source root.
	 * @return what was written and which hook to register
	 */
	@Nonnull
	GeneratedHookFiles.Contribution write(@Nonnull TestBehaviorConfiguration configuration, @Nonnull String packageName,
			@Nonnull Path testFolderPath) {
		return write(configuration, false, packageName, testFolderPath, Optional.empty(),
				AresConstants.MINIMUM_POLICY_VERSION);
	}

	/**
	 * Writes or removes the failure-reporting hooks for the policy's setting.
	 *
	 * @param configuration  the policy's behaviour configuration.
	 * @param byDefault      whether to write the hook, without a sentinel test, even
	 *                       if the policy does not need it.
	 * @param packageName    the exercise package the copied Ares classes live in.
	 * @param testFolderPath the test source root.
	 * @param policyFile     the policy's file name, which the DEBUG hints name;
	 *                       empty when it is not known.
	 * @param policyVersion  the version of the policy format, which the hints
	 *                       follow.
	 * @return what was written and which hook to register; nothing when neither the
	 *         policy nor the default asks for it
	 */
	@Nonnull
	GeneratedHookFiles.Contribution write(@Nonnull TestBehaviorConfiguration configuration, boolean byDefault,
			@Nonnull String packageName, @Nonnull Path testFolderPath, @Nonnull Optional<String> policyFile,
			int policyVersion) {
		if (!contributes(configuration) && !byDefault) {
			hookFiles.deleteGenerated(testFolderPath, FailureReportingSources.JUPITER_HOOK);
			hookFiles.deleteGenerated(testFolderPath, FailureReportingSources.JUPITER_SENTINEL);
			return GeneratedHookFiles.Contribution.NONE;
		}
		requireSupported(configuration);
		String messagesClass = packageName + ".ares.api.localization.Messages";
		List<Path> written = new ArrayList<>();
		written.add(hookFiles.writeSource(testFolderPath, FailureReportingSources.JUPITER_HOOK,
						FailureReportingSources.jupiterHook(messagesClass, policyFile,
								configuration.regardingTheFailureFeedbackForTheTestCases()
										.theFailureMessageForOtherExceptionsIs(),
								timeoutLength(configuration),
								policyVersion)));
		if (contributes(configuration)) {
			written.add(hookFiles.writeSource(testFolderPath, FailureReportingSources.JUPITER_SENTINEL,
					FailureReportingSources.jupiterSentinel(messagesClass)));
		} else {
			hookFiles.deleteGenerated(testFolderPath, FailureReportingSources.JUPITER_SENTINEL);
		}
		return new GeneratedHookFiles.Contribution(written, List.of(FailureReportingSources.JUPITER_HOOK));
	}

	/**
	 * The strict timeout as Ares's messages show it.
	 *
	 * @param configuration the policy's behaviour configuration.
	 * @return its length, such as "2 s", or empty when the policy sets none
	 */
	@Nonnull
	private static Optional<String> timeoutLength(@Nonnull TestBehaviorConfiguration configuration) {
		return Optional.ofNullable(configuration.regardingTheStrictTimeoutForTheTestCases())
				.map(category -> TimeoutUtils.formatDuration(category.timeout()));
	}

	/**
	 * Fails when the policy asks for the failure reporting and the exercise
	 * compiles its tests for a Java version below 16, where the generated hook
	 * would not compile. Reads the version only when the hook is asked for.
	 *
	 * @param configuration the policy's behaviour configuration.
	 * @throws SecurityException naming the setting and the version
	 */
	void requireSupported(@Nonnull TestBehaviorConfiguration configuration) {
		if (contributes(configuration)) {
			hookFiles.requireLanguageLevel("regardingTheFailureFeedbackForTheTestCases");
		}
	}

	/**
	 * Whether the policy needs the hook: privileged-only reporting is on, or the
	 * feedback level is not {@code HIGH}.
	 *
	 * @param configuration the policy's behaviour configuration.
	 * @return true when either setting differs from its default
	 */
	static boolean contributes(@Nonnull TestBehaviorConfiguration configuration) {
		FailureFeedbackConfiguration category = configuration.regardingTheFailureFeedbackForTheTestCases();
		return category != null
				&& (category.privilegedOnly() || category.feedbackLevel() != SecurityViolationFeedbackLevel.HIGH);
	}
}
