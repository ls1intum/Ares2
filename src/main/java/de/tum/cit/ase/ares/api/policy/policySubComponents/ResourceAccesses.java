package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Resource accesses permitted for the supervised code.
 * <p>
 * Each list is exhaustive, except that Ares adds its essential packages and
 * each of the supervised code's own packages to the imports, and timeouts
 * declare limits. The network has one list for policy version 1 and two for
 * version 2; a policy built from files of both versions can fill all three, and
 * an access is allowed if one of them allows it.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @param regardingFileSystemInteractions   files.
 * @param regardingNetworkConnections       network, version 1.
 * @param regardingCommandExecutions        commands.
 * @param regardingThreadCreations          threads.
 * @param regardingPackageImports           package imports.
 * @param regardingTimeouts                 time limits.
 * @param regardingNetworkConnectionTargets computers to connect to, version 2.
 * @param regardingNetworkListeners         ports to wait on, version 2.
 */
public record ResourceAccesses(@Nonnull List<FilePermission> regardingFileSystemInteractions,
		@Nonnull List<NetworkPermission> regardingNetworkConnections,
		@Nonnull List<CommandPermission> regardingCommandExecutions,
		@Nonnull List<ThreadPermission> regardingThreadCreations,
		@Nonnull List<PackagePermission> regardingPackageImports,
		@Nonnull List<ResourceLimitsPermission> regardingTimeouts,
		@Nonnull List<NetworkConnectionPermission> regardingNetworkConnectionTargets,
		@Nonnull List<NetworkListenerPermission> regardingNetworkListeners) {

	/**
	 * Copies the lists. Those of version 2 may be missing, since a version 1 policy
	 * has none.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @throws NullPointerException     if another list, or an entry, is null.
	 * @throws IllegalArgumentException if the listeners contradict each other.
	 */
	public ResourceAccesses {
		Objects.requireNonNull(regardingFileSystemInteractions, "File system interactions list must not be null");
		Objects.requireNonNull(regardingNetworkConnections, "Network connections list must not be null");
		Objects.requireNonNull(regardingCommandExecutions, "Command executions list must not be null");
		Objects.requireNonNull(regardingThreadCreations, "Thread creations list must not be null");
		Objects.requireNonNull(regardingPackageImports, "Package imports list must not be null");
		Objects.requireNonNull(regardingTimeouts, "Timeout list must not be null");
		regardingFileSystemInteractions = List.copyOf(regardingFileSystemInteractions);
		regardingNetworkConnections = List.copyOf(regardingNetworkConnections);
		regardingCommandExecutions = List.copyOf(regardingCommandExecutions);
		regardingThreadCreations = List.copyOf(regardingThreadCreations);
		regardingPackageImports = List.copyOf(regardingPackageImports);
		regardingTimeouts = List.copyOf(regardingTimeouts);
		regardingNetworkConnectionTargets = regardingNetworkConnectionTargets == null ? List.of()
				: List.copyOf(regardingNetworkConnectionTargets);
		regardingNetworkListeners = regardingNetworkListeners == null ? List.of()
				: List.copyOf(regardingNetworkListeners);
		requireDistinctExposedPorts(regardingNetworkListeners);
	}

	/**
	 * Creates resource accesses without the network lists of version 2, as before
	 * they existed.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param regardingFileSystemInteractions files.
	 * @param regardingNetworkConnections     network, version 1.
	 * @param regardingCommandExecutions      commands.
	 * @param regardingThreadCreations        threads.
	 * @param regardingPackageImports         package imports.
	 * @param regardingTimeouts               time limits.
	 */
	public ResourceAccesses(@Nonnull List<FilePermission> regardingFileSystemInteractions,
			@Nonnull List<NetworkPermission> regardingNetworkConnections,
			@Nonnull List<CommandPermission> regardingCommandExecutions,
			@Nonnull List<ThreadPermission> regardingThreadCreations,
			@Nonnull List<PackagePermission> regardingPackageImports,
			@Nonnull List<ResourceLimitsPermission> regardingTimeouts) {
		this(regardingFileSystemInteractions, regardingNetworkConnections, regardingCommandExecutions,
				regardingThreadCreations, regardingPackageImports, regardingTimeouts, List.of(), List.of());
	}

	/**
	 * Refuses listeners of which one is exposed on a port the code itself may wait
	 * on, or two are exposed on the same port. Entries can come from different
	 * files, so only the whole list shows it.
	 *
	 * @param listeners every listener of the policy.
	 * @throws IllegalArgumentException naming the port.
	 */
	private static void requireDistinctExposedPorts(@Nonnull List<NetworkListenerPermission> listeners) {
		Map<Integer, Integer> listenedByExposed = new HashMap<>();
		for (NetworkListenerPermission listener : listeners) {
			Integer exposed = listener.exposeOnThePort();
			if (exposed == null) {
				continue;
			}
			if (listeners.stream().anyMatch(other -> other.listenOnThePort() == exposed)) {
				throw new IllegalArgumentException(
						Messages.localized("policy.permission.network.listener.exposed.listened", exposed));
			}
			Integer other = listenedByExposed.putIfAbsent(exposed, listener.listenOnThePort());
			if (other != null && other != listener.listenOnThePort()) {
				throw new IllegalArgumentException(
						Messages.localized("policy.permission.network.listener.exposed.twice", exposed));
			}
		}
	}

	/**
	 * Returns every network permission of either version, the version 1 entries
	 * first, for code that asks whether there is one or picks a kind by its type.
	 *
	 * @since 2.3.0
	 * @author Markus Paulsen
	 * @return the entries, never null.
	 */
	@Nonnull
	public List<Record> everyNetworkPermission() {
		return Stream.<List<? extends Record>>of(regardingNetworkConnections, regardingNetworkConnectionTargets,
				regardingNetworkListeners).<Record>flatMap(List::stream).toList();
	}

	/**
	 * Creates restrictive resource accesses: every permission list is empty, and
	 * the timeouts hold the limit of
	 * {@link ResourceLimitsPermission#createRestrictive()}, since an empty list
	 * would declare no limit at all. The limit is recorded, not enforced in
	 * Postcompile; use {@code @StrictTimeout} for a deadline.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return resource accesses that permit nothing and record the restrictive
	 *         limit.
	 */
	@Nonnull
	public static ResourceAccesses createRestrictive() {
		return builder().regardingFileSystemInteractions(new ArrayList<>())
				.regardingNetworkConnections(new ArrayList<>()).regardingCommandExecutions(new ArrayList<>())
				.regardingThreadCreations(new ArrayList<>()).regardingPackageImports(new ArrayList<>())
				.regardingTimeouts(new ArrayList<>(List.of(ResourceLimitsPermission.createRestrictive()))).build();
	}

	/**
	 * Creates the resource accesses Ares applies when a test has no security
	 * policy: everything of {@link #createRestrictive()}, except that every
	 * {@code java.*} package may be imported. Whether a forbidden JDK operation is
	 * actually used stays the business of the other rules.
	 *
	 * @since 2.2.2
	 * @author Markus Paulsen
	 * @return a new ResourceAccesses instance for a test without a policy
	 */
	@Nonnull
	public static ResourceAccesses createRestrictiveWithoutPolicy() {
		ResourceAccesses restrictive = createRestrictive();
		return builder().regardingFileSystemInteractions(restrictive.regardingFileSystemInteractions())
				.regardingNetworkConnections(restrictive.regardingNetworkConnections())
				.regardingCommandExecutions(restrictive.regardingCommandExecutions())
				.regardingThreadCreations(restrictive.regardingThreadCreations())
				.regardingPackageImports(List.of(new PackagePermission("java")))
				.regardingTimeouts(restrictive.regardingTimeouts()).build();
	}

	/**
	 * Returns a builder for creating a ResourceAccesses instance.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @return a new ResourceAccesses.Builder instance.
	 */
	@Nonnull
	public static Builder builder() {
		return new Builder();
	}

	/**
	 * Builder for ResourceAccesses.
	 * <p>
	 * Description: Provides a fluent API to construct a ResourceAccesses instance.
	 * <p>
	 * Design Rationale: The builder pattern here allows for flexible configuration
	 * of resource accesses.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public static class Builder {

		/**
		 * The file system permissions.
		 */
		@Nullable
		private List<FilePermission> regardingFileSystemInteractions = new ArrayList<>();

		/**
		 * The network permissions.
		 */
		@Nullable
		private List<NetworkPermission> regardingNetworkConnections = new ArrayList<>();

		/**
		 * The command permissions.
		 */
		@Nullable
		private List<CommandPermission> regardingCommandExecutions = new ArrayList<>();

		/**
		 * The thread permissions.
		 */
		@Nullable
		private List<ThreadPermission> regardingThreadCreations = new ArrayList<>();

		/**
		 * The package permissions.
		 */
		@Nullable
		private List<PackagePermission> regardingPackageImports = new ArrayList<>();

		/**
		 * The execution limits.
		 * <p>
		 * The one field that does not default to empty: an empty list would declare no
		 * limit, so it starts at the limit {@link #createRestrictive()} records. A
		 * caller who wants none passes an empty list explicitly. The limit is recorded,
		 * not enforced in Postcompile.
		 */
		@Nullable
		private List<ResourceLimitsPermission> regardingTimeouts = new ArrayList<>(
				List.of(ResourceLimitsPermission.createRestrictive()));

		/** The computers to connect to, as version 2 writes them. */
		@Nonnull
		private List<NetworkConnectionPermission> regardingNetworkConnectionTargets = new ArrayList<>();

		/** The ports to wait on, as version 2 writes them. */
		@Nonnull
		private List<NetworkListenerPermission> regardingNetworkListeners = new ArrayList<>();

		/**
		 * Sets the file system permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingFileSystemInteractions the list of file permissions.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingFileSystemInteractions(@Nonnull List<FilePermission> regardingFileSystemInteractions) {
			this.regardingFileSystemInteractions = new ArrayList<>(Objects
					.requireNonNull(regardingFileSystemInteractions, "File system interactions list must not be null"));
			return this;
		}

		/**
		 * Sets the network permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingNetworkConnections the list of network permissions.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingNetworkConnections(@Nonnull List<NetworkPermission> regardingNetworkConnections) {
			this.regardingNetworkConnections = new ArrayList<>(
					Objects.requireNonNull(regardingNetworkConnections, "Network connections list must not be null"));
			return this;
		}

		/**
		 * Sets the command permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingCommandExecutions the list of command permissions.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingCommandExecutions(@Nonnull List<CommandPermission> regardingCommandExecutions) {
			this.regardingCommandExecutions = new ArrayList<>(
					Objects.requireNonNull(regardingCommandExecutions, "Command executions list must not be null"));
			return this;
		}

		/**
		 * Sets the thread permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingThreadCreations the list of thread permissions.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingThreadCreations(@Nonnull List<ThreadPermission> regardingThreadCreations) {
			this.regardingThreadCreations = new ArrayList<>(
					Objects.requireNonNull(regardingThreadCreations, "Thread creations list must not be null"));
			return this;
		}

		/**
		 * Sets the package permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingPackageImports the list of package permissions.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingPackageImports(@Nonnull List<PackagePermission> regardingPackageImports) {
			this.regardingPackageImports = new ArrayList<>(
					Objects.requireNonNull(regardingPackageImports, "Package imports list must not be null"));
			return this;
		}

		/**
		 * Sets the execution limits.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param regardingTimeouts the list of execution limits; must not be null.
		 *                          Where it holds several entries, the smallest value
		 *                          applies.
		 * @return the updated Builder.
		 * @throws NullPointerException if the list is null.
		 */
		@Nonnull
		public Builder regardingTimeouts(@Nonnull List<ResourceLimitsPermission> regardingTimeouts) {
			this.regardingTimeouts = new ArrayList<>(
					Objects.requireNonNull(regardingTimeouts, "Timeout list must not be null"));
			return this;
		}

		/**
		 * Sets the computers the code may connect to, as version 2 writes them.
		 *
		 * @since 2.3.0
		 * @author Markus Paulsen
		 * @param regardingNetworkConnectionTargets the computers; must not be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingNetworkConnectionTargets(
				@Nonnull List<NetworkConnectionPermission> regardingNetworkConnectionTargets) {
			this.regardingNetworkConnectionTargets = new ArrayList<>(Objects.requireNonNull(
					regardingNetworkConnectionTargets, "Network connection targets list must not be null"));
			return this;
		}

		/**
		 * Sets the ports the code may wait on, as version 2 writes them.
		 *
		 * @since 2.3.0
		 * @author Markus Paulsen
		 * @param regardingNetworkListeners the ports; must not be null.
		 * @return the updated Builder.
		 */
		@Nonnull
		public Builder regardingNetworkListeners(@Nonnull List<NetworkListenerPermission> regardingNetworkListeners) {
			this.regardingNetworkListeners = new ArrayList<>(
					Objects.requireNonNull(regardingNetworkListeners, "Network listeners list must not be null"));
			return this;
		}

		/**
		 * Builds a new ResourceAccesses instance.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @return a new ResourceAccesses instance.
		 * @throws NullPointerException if a list was explicitly set to null, or if a
		 *                              list holds a null entry.
		 */
		@Nonnull
		public ResourceAccesses build() {
			return new ResourceAccesses(
					Objects.requireNonNull(regardingFileSystemInteractions,
							"File system interactions list must not be null"),
					Objects.requireNonNull(regardingNetworkConnections, "Network connections list must not be null"),
					Objects.requireNonNull(regardingCommandExecutions, "Command executions list must not be null"),
					Objects.requireNonNull(regardingThreadCreations, "Thread creations list must not be null"),
					Objects.requireNonNull(regardingPackageImports, "Package imports list must not be null"),
					Objects.requireNonNull(regardingTimeouts, "Timeout list must not be null"),
					regardingNetworkConnectionTargets, regardingNetworkListeners);
		}
	}
}
