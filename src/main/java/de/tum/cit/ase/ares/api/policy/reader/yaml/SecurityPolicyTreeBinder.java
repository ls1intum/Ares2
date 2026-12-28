package de.tum.cit.ase.ares.api.policy.reader.yaml;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;

/**
 * Turns the checked tree of a policy file or preset into a policy. Both policy
 * versions call their list of computers {@code regardingNetworkConnections} but
 * mean different entries, so the list of version 2 is moved to its own field.
 *
 * @since 2.3.0
 * @author Markus Paulsen
 */
final class SecurityPolicyTreeBinder {

	/** The list both versions have in a file. */
	private static final String CONNECTIONS = "regardingNetworkConnections";

	/** The field that takes the list of version 2. */
	private static final String CONNECTION_TARGETS = "regardingNetworkConnectionTargets";

	/** Prevents instances of this utility. */
	private SecurityPolicyTreeBinder() {
		throw new UnsupportedOperationException("SecurityPolicyTreeBinder is a utility class");
	}

	/**
	 * Binds a tree that passed the schema check. The tree itself is not changed.
	 *
	 * @param root         the tree as written.
	 * @param objectMapper the mapper to bind it with.
	 * @return the policy; null if the mapper yields none.
	 * @throws JsonProcessingException if the mapper cannot bind it.
	 */
	@Nullable
	static SecurityPolicy bind(@Nonnull JsonNode root, @Nonnull ObjectMapper objectMapper)
			throws JsonProcessingException {
		if (root.path("thisPolicyFileCompliesToThePolicyVersion")
				.intValue() < AresConstants.NETWORK_LISTENER_POLICY_VERSION) {
			return objectMapper.treeToValue(root, SecurityPolicy.class);
		}
		JsonNode bound = root.deepCopy();
		ObjectNode accesses = (ObjectNode) bound.path("regardingTheSupervisedCode")
				.path("theFollowingResourceAccessesArePermitted");
		accesses.set(CONNECTION_TARGETS, accesses.get(CONNECTIONS));
		accesses.putArray(CONNECTIONS);
		return objectMapper.treeToValue(bound, SecurityPolicy.class);
	}
}
