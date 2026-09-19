package de.tum.cit.ase.ares.api.policy;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Immutable security policy for supervised code execution.
 * <p>
 * Description: Validation happens in the canonical constructor, so an instance
 * created directly, through the builder or from a policy file meets the same
 * invariants.
 *
 * @since 2.0.0
 * @version 2.1.0
 * @author Markus Paulsen
 * @param thisPolicyFileCompliesToThePolicyVersion the declared policy-format
 *                                                 version; must lie in the
 *                                                 range set in
 *                                                 {@link AresConstants}.
 * @param regardingTheSupervisedCode               the supervised code; must not
 *                                                 be null.
 * @param basedOnTheFollowingPreset                the named preset this policy
 *                                                 is merged on top of; null
 *                                                 when no preset is used.
 */
@SuppressWarnings("unused")
public record SecurityPolicy(int thisPolicyFileCompliesToThePolicyVersion,
		@Nonnull SupervisedCode regardingTheSupervisedCode, @Nullable SecurityPolicyPreset basedOnTheFollowingPreset) {

	/**
	 * The policy-format version supported by this Ares release.
	 *
	 * @since 2.0.0
	 * @deprecated Superseded by the supported range from
	 *             {@link AresConstants#MINIMUM_POLICY_VERSION} to
	 *             {@link AresConstants#MAXIMUM_POLICY_VERSION}. Kept as an alias of
	 *             the maximum because it shipped in the released 2.1.0 API. An
	 *             equality check against it should become a range check, or it will
	 *             reject a version 1 policy once version 2 exists.
	 */
	@Deprecated(forRemoval = true)
	public static final int CURRENT_POLICY_VERSION = AresConstants.MAXIMUM_POLICY_VERSION;

	/**
	 * Constructs a SecurityPolicy instance with a validated policy-format version
	 * and validated supervised code.
	 * <p>
	 * The range check is shared with the builder's version setter through
	 * {@link #requireSupportedPolicyVersion(int)}, so the two cannot drift apart. A
	 * policy that configures test behaviour must declare at least
	 * {@value AresConstants#TEST_BEHAVIOR_POLICY_VERSION}.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @throws IllegalArgumentException if the declared policy-format version lies
	 *                                  outside the supported range, or is too old
	 *                                  for the test behaviour it configures.
	 * @throws NullPointerException     if the supervised code is null.
	 */
	public SecurityPolicy {
		requireSupportedPolicyVersion(thisPolicyFileCompliesToThePolicyVersion);
		Objects.requireNonNull(regardingTheSupervisedCode, "regardingTheSupervisedCode must not be null");
		requireVersionForTestBehavior(thisPolicyFileCompliesToThePolicyVersion,
				regardingTheSupervisedCode.theFollowingTestBehaviorIsConfiguredOrEmpty());
	}

	/**
	 * Refuses a policy whose declared version is older than the first format with
	 * test-behaviour categories while it configures one. An empty test-behaviour
	 * section is allowed in every version, so released version 1 policies keep
	 * working.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param version  the declared policy-format version.
	 * @param behavior the configured test behaviour; empty when none.
	 * @throws IllegalArgumentException naming the declared version, the first
	 *                                  configured category and the required
	 *                                  version.
	 */
	private static void requireVersionForTestBehavior(int version, @Nonnull TestBehaviorConfiguration behavior) {
		if (version < AresConstants.TEST_BEHAVIOR_POLICY_VERSION) {
			behavior.firstConfiguredCategory().ifPresent(category -> {
				throw new IllegalArgumentException(Messages.localized("policy.version.test.behavior", version, category,
						AresConstants.TEST_BEHAVIOR_POLICY_VERSION));
			});
		}
	}

	/**
	 * Validates that a declared policy-format version lies within the supported
	 * range. Shared by the canonical constructor and {@link Builder}, so the rule
	 * is stated once.
	 *
	 * @since 2.1.0
	 * @author Markus Paulsen
	 * @param version the declared policy-format version.
	 * @return the same version, when it lies within the supported range.
	 * @throws IllegalArgumentException if the version lies outside
	 *                                  [{@value AresConstants#MINIMUM_POLICY_VERSION},
	 *                                  {@value AresConstants#MAXIMUM_POLICY_VERSION}].
	 */
	private static int requireSupportedPolicyVersion(int version) {
		if (version < AresConstants.MINIMUM_POLICY_VERSION || version > AresConstants.MAXIMUM_POLICY_VERSION) {
			throw new IllegalArgumentException(Messages.localized("policy.version.range",
					AresConstants.MINIMUM_POLICY_VERSION, AresConstants.MAXIMUM_POLICY_VERSION, version));
		}
		return version;
	}

	/**
	 * Constructs a SecurityPolicy instance with no preset, for source and binary
	 * compatibility with code built against the two-argument constructor released
	 * before {@link #basedOnTheFollowingPreset} existed.
	 *
	 * @since 2.1.5
	 * @author Luka Petrovic
	 * @param thisPolicyFileCompliesToThePolicyVersion the declared policy-format
	 *                                                 version; must lie in the
	 *                                                 range set in
	 *                                                 {@link AresConstants}.
	 * @param regardingTheSupervisedCode               the supervised code; must not
	 *                                                 be null.
	 */
	public SecurityPolicy(int thisPolicyFileCompliesToThePolicyVersion,
			@Nonnull SupervisedCode regardingTheSupervisedCode) {
		this(thisPolicyFileCompliesToThePolicyVersion, regardingTheSupervisedCode, null);
	}

	/**
	 * Creates a restrictive security policy with all permissions denied by default.
	 * <p>
	 * The returned policy declares {@value AresConstants#MAXIMUM_POLICY_VERSION} as
	 * its policy-format version.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param programmingLanguageConfiguration the programming language
	 *                                         configuration for the restrictive
	 *                                         policy; must not be null.
	 * @return a new SecurityPolicy instance.
	 * @throws NullPointerException if the programming language configuration is
	 *                              null.
	 */
	@Nonnull
	public static SecurityPolicy createRestrictive(
			@Nonnull ProgrammingLanguageConfiguration programmingLanguageConfiguration) {
		return builder().regardingTheSupervisedCode(SupervisedCode.createRestrictive(Objects
				.requireNonNull(programmingLanguageConfiguration, "programmingLanguageConfiguration must not be null")))
				.build();
	}

	/**
	 * Returns a builder for creating a SecurityPolicy instance.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return a new SecurityPolicy.Builder instance.
	 */
	@Nonnull
	public static Builder builder() {
		return new Builder();
	}

	/**
	 * Builder for SecurityPolicy.
	 * <p>
	 * Description: Provides a fluent API to construct a SecurityPolicy instance.
	 * <p>
	 * Design Rationale: The builder pattern here allows for step-by-step
	 * configuration of a SecurityPolicy, ensuring immutability. Each setter
	 * validates its argument immediately, so an invalid value is reported at the
	 * call that introduced it rather than at {@link #build()}.
	 *
	 * @since 2.0.0
	 * @version 2.1.0
	 * @author Markus Paulsen
	 */
	public static class Builder {

		/**
		 * The policy-format version declared by the policy under construction.
		 * <p>
		 * Defaults to {@value AresConstants#MAXIMUM_POLICY_VERSION}, because a policy
		 * assembled in code rather than read from a file is by construction expressed
		 * in the newest format this release understands.
		 */
		private int thisPolicyFileCompliesToThePolicyVersion = AresConstants.MAXIMUM_POLICY_VERSION;

		/**
		 * The supervised code for the SecurityPolicy.
		 */
		@Nullable
		private SupervisedCode regardingTheSupervisedCode;

		/**
		 * The named preset this policy is merged on top of, or null when none is used.
		 */
		@Nullable
		private SecurityPolicyPreset basedOnTheFollowingPreset;

		/**
		 * Sets the policy-format version declared by the policy file.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param thisPolicyFileCompliesToThePolicyVersion the declared policy-format
		 *                                                 version; must be between
		 *                                                 {@value AresConstants#MINIMUM_POLICY_VERSION}
		 *                                                 and
		 *                                                 {@value AresConstants#MAXIMUM_POLICY_VERSION},
		 *                                                 both inclusive.
		 * @return the updated Builder.
		 * @throws IllegalArgumentException if the version lies outside the supported
		 *                                  range.
		 */
		@Nonnull
		public Builder thisPolicyFileCompliesToThePolicyVersion(int thisPolicyFileCompliesToThePolicyVersion) {
			this.thisPolicyFileCompliesToThePolicyVersion = requireSupportedPolicyVersion(
					thisPolicyFileCompliesToThePolicyVersion);
			return this;
		}

		/**
		 * Sets the supervised code for the SecurityPolicy.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingTheSupervisedCode the supervised code instance; must not be
		 *                                   null.
		 * @return the updated Builder.
		 * @throws NullPointerException if the supervised code is null.
		 */
		@Nonnull
		public Builder regardingTheSupervisedCode(@Nonnull SupervisedCode regardingTheSupervisedCode) {
			this.regardingTheSupervisedCode = Objects.requireNonNull(regardingTheSupervisedCode,
					"regardingTheSupervisedCode must not be null");
			return this;
		}

		/**
		 * Sets the named preset this policy is merged on top of.
		 *
		 * @since 2.1.5
		 * @author Luka Petrovic
		 * @param basedOnTheFollowingPreset the preset to use; null for none.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder basedOnTheFollowingPreset(@Nullable SecurityPolicyPreset basedOnTheFollowingPreset) {
			this.basedOnTheFollowingPreset = basedOnTheFollowingPreset;
			return this;
		}

		/**
		 * Builds a new SecurityPolicy instance.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @return a new SecurityPolicy instance.
		 * @throws NullPointerException if no supervised code has been set.
		 */
		@Nonnull
		public SecurityPolicy build() {
			return new SecurityPolicy(thisPolicyFileCompliesToThePolicyVersion,
					Objects.requireNonNull(regardingTheSupervisedCode, "regardingTheSupervisedCode must not be null"),
					basedOnTheFollowingPreset);
		}
	}
}
