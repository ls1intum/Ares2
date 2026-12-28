package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.util.Objects;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.PolicyValueValidator;

/**
 * A computer the supervised code may connect to, as policy version 2 writes it.
 * The code may then also send to it and receive from it. A name with a dot
 * covers its subdomains too: {@code example.com} permits
 * {@code api.example.com}. Version 1 uses {@link NetworkPermission} instead.
 *
 * @since 2.3.0
 * @author Markus Paulsen
 * @param onTheHost a DNS name, an IP address, {@code localhost} or {@code *}.
 * @param onThePort the port; {@code 0} means every port.
 */
public record NetworkConnectionPermission(@Nonnull String onTheHost, int onThePort) {

	/**
	 * Checks the host and the port.
	 *
	 * @since 2.3.0
	 * @author Markus Paulsen
	 * @throws NullPointerException     if the host is null.
	 * @throws IllegalArgumentException if the host or the port is not valid.
	 */
	public NetworkConnectionPermission {
		Objects.requireNonNull(onTheHost, "onTheHost must not be null");
		PolicyValueValidator.requireMatch("onTheHost", onTheHost, PolicyValueValidator.HOST_PATTERN);
		if (onThePort < 0 || onThePort > 65535) {
			throw new IllegalArgumentException(Messages.localized("policy.permission.network.port.invalid"));
		}
	}
}
