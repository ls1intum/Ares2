package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.net.InetAddress;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A network endpoint as the network checks compare it: a host name or text, a
 * port, and the address itself when the call named one. It is a top-level class
 * so the agent can load it onto the boot class path on its own.
 *
 * @param host     the host name or text, or {@code null}
 * @param port     the port, or -1 if unknown
 * @param address  the address the call named, or {@code null} for a name only
 * @param computer whether the host surely names a computer to contact, and not
 *                 a file
 * @param ownEnd   whether this is the code's own end, where it waits for others
 *                 or serves one that connected
 * @param client   who connected to that own end, or {@code null}
 */
public record NetworkTarget(@Nullable String host, int port, @Nullable InetAddress address, boolean computer,
		boolean ownEnd, @Nullable InetAddress client) {

	/**
	 * Creates a target that is not the code's own end.
	 *
	 * @param host     the host name or text
	 * @param port     the port, or -1 if unknown
	 * @param address  the address the call named, or {@code null} for a name only
	 * @param computer whether the host surely names a computer
	 */
	public NetworkTarget(@Nullable String host, int port, @Nullable InetAddress address, boolean computer) {
		this(host, port, address, computer, false, null);
	}

	/**
	 * Returns the same place, marked as the code's own end.
	 *
	 * @param connected who connected to it, or {@code null} while the code only
	 *                  starts to wait
	 * @return the own end
	 */
	@Nonnull
	public NetworkTarget asOwnEnd(@Nullable InetAddress connected) {
		return new NetworkTarget(host, port, address, computer, true, connected);
	}

	/**
	 * Creates a target whose host need not be the name of a computer.
	 *
	 * @param host    the host name or text
	 * @param port    the port, or -1 if unknown
	 * @param address the address the call named, or {@code null} for a name only
	 */
	public NetworkTarget(@Nullable String host, int port, @Nullable InetAddress address) {
		this(host, port, address, false);
	}

	/**
	 * Creates a target given only by name or text, with no address of its own.
	 *
	 * @param host the host name or text
	 * @param port the port, or -1 if unknown
	 */
	public NetworkTarget(@Nullable String host, int port) {
		this(host, port, null);
	}

	/**
	 * Returns a human-readable string representation of this network target.
	 * <p>
	 * Description: Formats the host and port as {@code host:port}. If the host is
	 * {@code null} or blank, substitutes the placeholder {@code <unknown>}.
	 *
	 * @return non-null display string in the form {@code host:port}
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	@Nonnull
	public String toDisplayString() {
		String normalizedHost = host == null || host.isBlank() ? "<unknown>" : host;
		return normalizedHost + ":" + port;
	}
}
