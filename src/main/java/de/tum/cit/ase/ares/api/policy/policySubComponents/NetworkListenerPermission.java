package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.PolicyValueValidator;

/**
 * A port the supervised code may wait on for others to connect. Programs on the
 * same machine are always served. Others are served only if the entry names
 * their address and the port they reach from outside.
 *
 * @since 2.3.0
 * @author Markus Paulsen
 * @param listenOnThePort       the port; {@code 0} means one the system picks.
 * @param exposeOnThePort       the port seen from outside, or {@code null}.
 * @param acceptConnectionsFrom the addresses and ranges served from outside.
 */
public record NetworkListenerPermission(int listenOnThePort, @Nullable Integer exposeOnThePort,
		@Nonnull List<String> acceptConnectionsFrom) {

	/** The lowest port that may be exposed, as Phobos requires. */
	public static final int LOWEST_EXPOSED_PORT = 1024;

	/**
	 * Checks the ports and the addresses. The last two parts belong together, so an
	 * entry has both or neither, and what is exposed needs a fixed port behind it.
	 *
	 * @since 2.3.0
	 * @author Markus Paulsen
	 * @throws IllegalArgumentException if a part is not valid or one is missing.
	 */
	public NetworkListenerPermission {
		acceptConnectionsFrom = acceptConnectionsFrom == null ? List.of() : List.copyOf(acceptConnectionsFrom);
		if (listenOnThePort < 0 || listenOnThePort > 65535) {
			throw new IllegalArgumentException(Messages.localized("policy.permission.network.listener.port.invalid"));
		}
		if (exposeOnThePort == null != acceptConnectionsFrom.isEmpty()) {
			throw new IllegalArgumentException(Messages.localized("policy.permission.network.listener.pair"));
		}
		if (exposeOnThePort != null) {
			requireExposable(listenOnThePort, exposeOnThePort);
		}
		for (String source : acceptConnectionsFrom) {
			PolicyValueValidator.requireMatch("acceptConnectionsFrom", source,
					PolicyValueValidator.ADDRESS_RANGE_PATTERN);
		}
	}

	/**
	 * Creates a permission that serves programs on the same machine only.
	 *
	 * @since 2.3.0
	 * @author Markus Paulsen
	 * @param listenOnThePort the port; {@code 0} means one the system picks.
	 */
	public NetworkListenerPermission(int listenOnThePort) {
		this(listenOnThePort, null, List.of());
	}

	/**
	 * Refuses an exposed port outside the range, equal to the port behind it, or
	 * without a fixed port behind it.
	 *
	 * @param listened the port the code waits on.
	 * @param exposed  the port seen from outside.
	 * @throws IllegalArgumentException if it cannot be exposed.
	 */
	private static void requireExposable(int listened, int exposed) {
		if (exposed < LOWEST_EXPOSED_PORT || exposed > 65535) {
			throw new IllegalArgumentException(
					Messages.localized("policy.permission.network.listener.exposed.range", exposed));
		}
		if (listened == 0) {
			throw new IllegalArgumentException(Messages.localized("policy.permission.network.listener.exposed.any"));
		}
		if (listened == exposed) {
			throw new IllegalArgumentException(
					Messages.localized("policy.permission.network.listener.exposed.listened", exposed));
		}
	}
}
