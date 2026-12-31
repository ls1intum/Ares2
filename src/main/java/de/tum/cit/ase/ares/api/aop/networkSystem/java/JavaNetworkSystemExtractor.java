package de.tum.cit.ase.ares.api.aop.networkSystem.java;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.aop.networkSystem.NetworkSystemExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;

public class JavaNetworkSystemExtractor implements NetworkSystemExtractor {

	/**
	 * The supplier for the resource accesses permitted as defined in the security
	 * policy.
	 */
	@Nonnull
	private final Supplier<List<?>> resourceAccessSupplier;

	/**
	 * Constructs a new JavaNetworkConnectionExtractor with the specified resource
	 * access supplier.
	 *
	 * @param resourceAccessSupplier the supplier for the resource accesses
	 *                               permitted as defined in the security policy,
	 *                               must not be null.
	 */
	public JavaNetworkSystemExtractor(@Nonnull Supplier<List<?>> resourceAccessSupplier) {
		this.resourceAccessSupplier = resourceAccessSupplier;
	}

	// <editor-fold desc="Network Connections related methods">

	/**
	 * Extracts the permitted network hosts from the provided configurations based
	 * on the given predicate.
	 *
	 * @param configs   the list of JavaTestCase configurations, must not be null.
	 * @param predicate a filter for determining which hosts are permitted, must not
	 *                  be null.
	 * @return a list of permitted hosts.
	 */
	@Nonnull
	public static List<String> extractHosts(@Nonnull List<NetworkPermission> configs,
			@Nonnull Predicate<NetworkPermission> predicate) {
		return configs.stream().filter(predicate).map(NetworkPermission::onTheHost).toList();
	}

	/**
	 * Extracts the permitted network ports from the provided configurations based
	 * on the given predicate.
	 *
	 * @param configs   the list of JavaTestCase configurations, must not be null.
	 * @param predicate a filter for determining which ports are permitted, must not
	 *                  be null.
	 * @return a list of permitted ports.
	 */
	@Nonnull
	public static List<String> extractPorts(@Nonnull List<NetworkPermission> configs,
			@Nonnull Predicate<NetworkPermission> predicate) {
		return configs.stream().filter(predicate).map(NetworkPermission::onThePort).map(String::valueOf).toList();
	}

	/**
	 * Retrieves the list of network hosts that are permitted for the given
	 * permission type.
	 *
	 * @param networkPermission the type of network permission to filter by (e.g.,
	 *                          "connect", "send"), must not be null.
	 * @return a list of permitted network hosts for the specified network
	 *         permission type.
	 */
	@Nonnull
	public List<String> getPermittedNetworkHosts(@Nonnull String networkPermission) {
		@Nonnull
		Predicate<NetworkPermission> filter = switch (networkPermission) {
		case "connect" -> NetworkPermission::openConnections;
		case "send" -> NetworkPermission::sendData;
		case "receive" -> NetworkPermission::receiveData;
		default -> throw new SecurityException(
				Messages.localized("security.advice.settings.invalid.network.permission", networkPermission));
		};
		return permissionsOf(NetworkPermission.class).stream().filter(filter).map(NetworkPermission::onTheHost)
				.toList();
	}

	/**
	 * Retrieves the list of network ports that are permitted for the given
	 * permission type.
	 *
	 * @param networkPermission the type of network permission to filter by (e.g.,
	 *                          "connect", "send"), must not be null.
	 * @return a list of permitted network ports for the specified network
	 *         permission type.
	 */
	@Nonnull
	public List<Integer> getPermittedNetworkPorts(@Nonnull String networkPermission) {
		@Nonnull
		Predicate<NetworkPermission> filter = switch (networkPermission) {
		case "connect" -> NetworkPermission::openConnections;
		case "send" -> NetworkPermission::sendData;
		case "receive" -> NetworkPermission::receiveData;
		default -> throw new SecurityException(
				Messages.localized("security.advice.settings.invalid.network.permission", networkPermission));
		};
		return permissionsOf(NetworkPermission.class).stream().filter(filter).map(NetworkPermission::onThePort)
				.toList();
	}

	/**
	 * Returns the entries of one kind. The supplier gives the entries of both
	 * policy versions, so each reader takes only those it knows.
	 *
	 * @param <T>  the kind.
	 * @param kind the record of that kind.
	 * @return the entries, in policy order.
	 */
	@Nonnull
	private <T> List<T> permissionsOf(@Nonnull Class<T> kind) {
		return entriesOf(resourceAccessSupplier.get(), kind);
	}

	/**
	 * Picks the entries of one kind out of a mixed list.
	 *
	 * @param <T>     the kind.
	 * @param entries the mixed list.
	 * @param kind    the record of that kind.
	 * @return the entries, in the given order.
	 */
	@Nonnull
	public static <T> List<T> entriesOf(@Nonnull List<?> entries, @Nonnull Class<T> kind) {
		return entries.stream().filter(kind::isInstance).map(kind::cast).toList();
	}

	/**
	 * Lists the checks' settings that hold the version 2 rules, by name. The hosts
	 * stand beside their ports, and each address that may be served from outside
	 * stands beside the port it may reach.
	 *
	 * @param targets   the computers to connect to.
	 * @param listeners the ports to wait on.
	 * @return each setting's {@code String[]} or {@code int[]}, in a fixed order.
	 */
	@Nonnull
	public static Map<String, Object> settingsOf(@Nonnull List<NetworkConnectionPermission> targets,
			@Nonnull List<NetworkListenerPermission> listeners) {
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("hostsAllowedToBeReached",
				targets.stream().map(NetworkConnectionPermission::onTheHost).toArray(String[]::new));
		settings.put("portsAllowedToBeReached",
				targets.stream().mapToInt(NetworkConnectionPermission::onThePort).toArray());
		settings.put("portsAllowedToBeListenedOn",
				listeners.stream().mapToInt(NetworkListenerPermission::listenOnThePort).toArray());
		settings.put("sourcesAllowedToBeServed", listeners.stream()
				.flatMap(listener -> listener.acceptConnectionsFrom().stream()).toArray(String[]::new));
		settings.put("portsAllowedToBeServedOn", listeners.stream().flatMapToInt(
				listener -> listener.acceptConnectionsFrom().stream().mapToInt(source -> listener.listenOnThePort()))
				.toArray());
		return settings;
	}

	/**
	 * Lists the settings of this extractor's own version 2 rules, see
	 * {@link #settingsOf}.
	 *
	 * @return the settings.
	 */
	@Nonnull
	public Map<String, Object> getVersionTwoSettings() {
		return settingsOf(permissionsOf(NetworkConnectionPermission.class),
				permissionsOf(NetworkListenerPermission.class));
	}
	// </editor-fold>
}
