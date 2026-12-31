package de.tum.cit.ase.ares.api.policy;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ProgrammingLanguageConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceAccesses;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SupervisedCode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Immutable security policy for supervised code. The canonical constructor
 * validates, so every way of creating one meets the same rules.
 *
 * @since 2.0.0
 * @version 2.1.0
 * @author Markus Paulsen
 * @param thisPolicyFileCompliesToThePolicyVersion the format version, within
 *                                                 the supported range.
 * @param regardingTheSupervisedCode               the supervised code; not
 *                                                 null.
 * @param basedOnTheFollowingPresets               the presets; null is empty.
 * @param extendsThePolicyFile                     the parent file, relative to
 *                                                 this one; null for none.
 */
@SuppressWarnings("unused")
public record SecurityPolicy(int thisPolicyFileCompliesToThePolicyVersion,
		@Nonnull SupervisedCode regardingTheSupervisedCode,
		@Nonnull List<SecurityPolicyPreset> basedOnTheFollowingPresets, @Nullable String extendsThePolicyFile) {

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
	 * Validates the version and the supervised code and copies the presets. A
	 * policy configuring test behaviour needs version
	 * {@value AresConstants#TEST_BEHAVIOR_POLICY_VERSION} or later.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @throws IllegalArgumentException if the version is unsupported or too old for
	 *                                  the configured test behaviour.
	 * @throws NullPointerException     if the code or a preset is null.
	 */
	public SecurityPolicy {
		requireSupportedPolicyVersion(thisPolicyFileCompliesToThePolicyVersion);
		Objects.requireNonNull(regardingTheSupervisedCode, "regardingTheSupervisedCode must not be null");
		basedOnTheFollowingPresets = basedOnTheFollowingPresets == null ? List.of()
				: List.copyOf(basedOnTheFollowingPresets);
		requireVersionForTestBehavior(thisPolicyFileCompliesToThePolicyVersion,
				regardingTheSupervisedCode.theFollowingTestBehaviorIsConfiguredOrEmpty());
		requireVersionForNetworkListeners(thisPolicyFileCompliesToThePolicyVersion,
				regardingTheSupervisedCode.theFollowingResourceAccessesArePermitted());
	}

	/**
	 * Refuses a policy that uses the network lists of version 2 but declares an
	 * older version. The other way round is fine, since a version 2 policy can
	 * build on a version 1 file.
	 *
	 * @since 2.3.0
	 * @author Markus Paulsen
	 * @param version  the declared policy-format version.
	 * @param accesses the permitted accesses.
	 * @throws IllegalArgumentException naming the declared and the needed version.
	 */
	private static void requireVersionForNetworkListeners(int version, @Nonnull ResourceAccesses accesses) {
		if (version < AresConstants.NETWORK_LISTENER_POLICY_VERSION
				&& !(accesses.regardingNetworkConnectionTargets().isEmpty()
						&& accesses.regardingNetworkListeners().isEmpty())) {
			throw new IllegalArgumentException(Messages.localized("policy.version.network.listeners", version,
					AresConstants.NETWORK_LISTENER_POLICY_VERSION));
		}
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
	 * Constructs a SecurityPolicy instance with no preset and no parent file, for
	 * source and binary compatibility with code built against the two-argument
	 * constructor released before either existed.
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
		this(thisPolicyFileCompliesToThePolicyVersion, regardingTheSupervisedCode, List.of(), null);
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

		/** The presets this policy is built on; empty when none is used. */
		@Nonnull
		private List<SecurityPolicyPreset> basedOnTheFollowingPresets = List.of();

		/** The parent policy file, relative to this file's folder; null for none. */
		@Nullable
		private String extendsThePolicyFile;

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
		 * Sets the presets this policy is built on.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param basedOnTheFollowingPresets the presets; must not be null or hold null.
		 * @return the updated Builder.
		 * @throws NullPointerException if the list or one of its entries is null.
		 */
		@Nonnull
		public Builder basedOnTheFollowingPresets(@Nonnull List<SecurityPolicyPreset> basedOnTheFollowingPresets) {
			this.basedOnTheFollowingPresets = List.copyOf(
					Objects.requireNonNull(basedOnTheFollowingPresets, "basedOnTheFollowingPresets must not be null"));
			return this;
		}

		/**
		 * Sets the parent policy file this policy builds on.
		 *
		 * @since 2.3.0
		 * @author Luka Petrovic
		 * @param extendsThePolicyFile the path relative to this file's folder; null for
		 *                             none.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder extendsThePolicyFile(@Nullable String extendsThePolicyFile) {
			this.extendsThePolicyFile = extendsThePolicyFile;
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
					basedOnTheFollowingPresets, extendsThePolicyFile);
		}
	}
}
