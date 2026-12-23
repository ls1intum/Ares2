package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.socketConnect;

import java.io.IOException;
import java.net.Socket;

/**
 * Supervised code that connects a socket.
 */
public final class SocketConnectMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private SocketConnectMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Connects to a port of this machine.
	 *
	 * @throws IOException if connecting fails
	 */
	public static void connect() throws IOException {
		new Socket("127.0.0.1", 9).close();
	}
}
