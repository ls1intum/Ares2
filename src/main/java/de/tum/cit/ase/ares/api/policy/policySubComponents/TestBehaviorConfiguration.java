package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.util.List;
import java.util.Optional;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Wraps the behavioural test-lifecycle settings a policy configures, parallel
 * to {@link ResourceAccesses} on {@link SupervisedCode}. Every category is
 * optional, and omitting one means that feature was never configured.
 *
 * @since 2.2.0
 * @author Luka Petrovic
 * @param regardingTheStrictTimeoutForTheTestCases        the strict timeout;
 *                                                        null when not
 *                                                        configured.
 * @param regardingTheOutputOfTheTestCases                the I/O manager and
 *                                                        output settings; null
 *                                                        when not configured.
 * @param regardingTheFailureFeedbackForTheTestCases      what a failure shows;
 *                                                        null when not
 *                                                        configured.
 * @param regardingTheVisibilityAndScheduleOfTheTestCases hidden tests and their
 *                                                        deadline; null when
 *                                                        not configured.
 */
public record TestBehaviorConfiguration(@Nullable StrictTimeoutConfiguration regardingTheStrictTimeoutForTheTestCases,
		@Nullable OutputConfiguration regardingTheOutputOfTheTestCases,
		@Nullable FailureFeedbackConfiguration regardingTheFailureFeedbackForTheTestCases,
		@Nullable VisibilityAndScheduleConfiguration regardingTheVisibilityAndScheduleOfTheTestCases) {

	/**
	 * Preserves the public empty configuration constructor for existing callers.
	 */
	public TestBehaviorConfiguration() {
		this(null, null, null, null);
	}

	/**
	 * Fully-qualified name of the generated, compiled class that carries this
	 * configuration forward for a precompile deployment, as literal
	 * {@code public static final} fields - the same way file/network/command/thread
	 * permissions already reach enforcement code, so nothing re-reads or re-parses
	 * a policy artefact at test-run time. A class under this exact name only exists
	 * on the classpath once a category actually contributes a field to it.
	 */
	public static final String GENERATED_CLASS_NAME = "de.tum.cit.ase.ares.api.policy.policySubComponents.GeneratedTestBehaviorSettings";

	/**
	 * Literal field assignments for the generated settings class, read only when
	 * precompile writes the security tests. No category can be generated yet, so
	 * failure feedback is refused here rather than silently left out of the
	 * generated exercise.
	 *
	 * @since 2.2.0
	 * @author Luka Petrovic
	 * @return an empty list when no category is configured.
	 * @throws SecurityException when failure feedback is configured.
	 */
	@Nonnull
	public List<String> literalFieldAssignments() {
		if (regardingTheFailureFeedbackForTheTestCases != null) {
			throw new SecurityException(Messages.localized("security.creation.test.behavior.unsupported",
					TestBehaviorFieldNames.FAILURE_FEEDBACK));
		}
		return List.of();
	}

	/**
	 * Names the first category this configuration sets, in the order the policy
	 * file lists them. The version check uses it to say which setting needs the
	 * newer policy format.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @return the policy key of the first configured category; empty when none is
	 *         configured.
	 */
	@Nonnull
	public Optional<String> firstConfiguredCategory() {
		if (regardingTheStrictTimeoutForTheTestCases != null) {
			return Optional.of(TestBehaviorFieldNames.STRICT_TIMEOUT);
		}
		if (regardingTheOutputOfTheTestCases != null) {
			return Optional.of(TestBehaviorFieldNames.OUTPUT);
		}
		if (regardingTheFailureFeedbackForTheTestCases != null) {
			return Optional.of(TestBehaviorFieldNames.FAILURE_FEEDBACK);
		}
		if (regardingTheVisibilityAndScheduleOfTheTestCases != null) {
			return Optional.of(TestBehaviorFieldNames.VISIBILITY_AND_SCHEDULE);
		}
		return Optional.empty();
	}

	/**
	 * Returns a builder for creating a TestBehaviorConfiguration instance.
	 *
	 * @since 2.2.0
	 * @author Luka Petrovic
	 * @return a new Builder instance.
	 */
	@Nonnull
	public static Builder builder() {
		return new Builder();
	}

	/**
	 * Builder for TestBehaviorConfiguration.
	 *
	 * @since 2.2.0
	 * @author Luka Petrovic
	 */
	public static class Builder {

		/** The strict-timeout category, or null for none. */
		@Nullable
		private StrictTimeoutConfiguration regardingTheStrictTimeoutForTheTestCases;

		/** The output category, or null for none. */
		@Nullable
		private OutputConfiguration regardingTheOutputOfTheTestCases;

		/** The failure-feedback category, or null for none. */
		@Nullable
		private FailureFeedbackConfiguration regardingTheFailureFeedbackForTheTestCases;

		/** The visibility-and-schedule category, or null for none. */
		@Nullable
		private VisibilityAndScheduleConfiguration regardingTheVisibilityAndScheduleOfTheTestCases;

		/**
		 * Sets the strict-timeout category.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param category the category; may be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingTheStrictTimeoutForTheTestCases(@Nullable StrictTimeoutConfiguration category) {
			this.regardingTheStrictTimeoutForTheTestCases = category;
			return this;
		}

		/**
		 * Sets the output category.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param category the category; may be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingTheOutputOfTheTestCases(@Nullable OutputConfiguration category) {
			this.regardingTheOutputOfTheTestCases = category;
			return this;
		}

		/**
		 * Sets the failure-feedback category.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param category the category; may be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingTheFailureFeedbackForTheTestCases(@Nullable FailureFeedbackConfiguration category) {
			this.regardingTheFailureFeedbackForTheTestCases = category;
			return this;
		}

		/**
		 * Sets the visibility-and-schedule category.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param category the category; may be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingTheVisibilityAndScheduleOfTheTestCases(
				@Nullable VisibilityAndScheduleConfiguration category) {
			this.regardingTheVisibilityAndScheduleOfTheTestCases = category;
			return this;
		}

		/**
		 * Builds a new TestBehaviorConfiguration instance.
		 *
		 * @since 2.2.0
		 * @author Luka Petrovic
		 * @return a new TestBehaviorConfiguration instance.
		 */
		@Nonnull
		public TestBehaviorConfiguration build() {
			return new TestBehaviorConfiguration(regardingTheStrictTimeoutForTheTestCases,
					regardingTheOutputOfTheTestCases, regardingTheFailureFeedbackForTheTestCases,
					regardingTheVisibilityAndScheduleOfTheTestCases);
		}
	}
}
