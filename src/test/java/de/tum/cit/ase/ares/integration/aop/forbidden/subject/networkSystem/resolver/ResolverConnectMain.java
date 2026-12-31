package de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.resolver;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Student code connecting to a host by name or to an address, used to check
 * which resolver Ares trusts for host names.
 */
public final class ResolverConnectMain {

	/** How long a connection attempt may take, in milliseconds. */
	private static final int CONNECT_TIMEOUT = 1000;

	/** Prevents creating instances of this utility class. */
	private ResolverConnectMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Connects to a host by name, which the JVM's resolver turns into an address.
	 *
	 * @param host the host name
	 * @param port the port
	 * @throws IOException if nothing listens there
	 */
	public static void connectByName(String host, int port) throws IOException {
		connect(new InetSocketAddress(host, port));
	}

	/**
	 * Hands a host name to the socket, so Ares sees only the name and the JVM's
	 * resolver turns it into an address after the check.
	 *
	 * @param host the host name
	 * @param port the port
	 * @throws IOException if nothing listens there
	 */
	public static void connectByUnresolvedName(String host, int port) throws IOException {
		new Socket(host, port).close();
	}

	/**
	 * Connects to an address given as its bytes, without any name.
	 *
	 * @param address the address
	 * @param port    the port
	 * @throws IOException if nothing listens there
	 */
	public static void connectByAddress(byte[] address, int port) throws IOException {
		connect(new InetSocketAddress(InetAddress.getByAddress(address), port));
	}

	/**
	 * Connects a socket to an address.
	 *
	 * @param address the address
	 * @throws IOException if nothing listens there
	 */
	private static void connect(InetSocketAddress address) throws IOException {
		try (Socket socket = new Socket()) {
			socket.connect(address, CONNECT_TIMEOUT);
		}
	}
}
