package de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.addressRule;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;

/**
 * Student code that connects to a host by name under a policy that names only
 * the address {@code 127.0.0.1}.
 */
public final class AddressRuleMain {

	/** Prevents creating instances of this utility class. */
	private AddressRuleMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Hands the name to the socket, so the JDK looks it up after the check.
	 *
	 * @param host the name
	 * @param port the port
	 * @throws IOException if nothing listens on the port
	 */
	public static void connectByName(String host, int port) throws IOException {
		new Socket(host, port).close();
	}

	/**
	 * Opens the connection of a URL without reading from it.
	 *
	 * @param address the URL
	 * @throws IOException if nothing answers there
	 */
	public static void openUrlConnection(String address) throws IOException {
		new URL(address).openConnection().connect();
	}

	/**
	 * Looks the name up first and connects to the result, so the address that is
	 * checked is the address that is used.
	 *
	 * @param port the port
	 * @throws IOException if nothing listens on the port
	 */
	public static void connectToResolvedAddress(int port) throws IOException {
		new Socket(InetAddress.getByName("localhost"), port).close();
	}

	/**
	 * Looks the name up while building the endpoint and connects to it.
	 *
	 * @param port the port
	 * @throws IOException if nothing listens on the port
	 */
	public static void connectToResolvedEndpoint(int port) throws IOException {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress("localhost", port));
		}
	}
}
