package de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.ownServerSocket;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;

/** Student code that listens through server sockets of its own classes. */
public final class OwnServerSocketMain {

	/** Prevents creating instances of this utility class. */
	private OwnServerSocketMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Listens through a server socket of its own class, which passes a fixed port
	 * of every interface to its superclass, and stops at once.
	 *
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughOwnClassOnEveryInterface() throws IOException {
		new EveryInterfaceListener().close();
	}

	/**
	 * Listens through a server socket of its own class, which passes a fixed port
	 * of the loopback address to its superclass, and stops at once.
	 *
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughOwnClassOnLoopback() throws IOException {
		new LoopbackListener().close();
	}

	/**
	 * Listens on a port of every interface through an anonymous subclass of the
	 * server socket and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughAnonymousClassOnEveryInterface(int port) throws IOException {
		new ServerSocket(port) {
		}.close();
	}

	/**
	 * Listens on a port of the loopback address through an anonymous subclass of
	 * the server socket, which declares no field, and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughAnonymousClassOnLoopback(int port) throws IOException {
		new ServerSocket(port, 1, InetAddress.getLoopbackAddress()) {
		}.close();
	}

	/**
	 * A server socket whose constructor takes nothing and listens on every
	 * interface.
	 */
	private static final class EveryInterfaceListener extends ServerSocket {

		/** The port it listens on, one above the port the policies allow. */
		private static final int PORT = 47124;

		/**
		 * Listens on {@link #PORT} of every interface.
		 *
		 * @throws IOException if the port is taken
		 */
		private EveryInterfaceListener() throws IOException {
			super(PORT);
		}
	}

	/**
	 * A server socket whose constructor takes nothing and listens on the loopback
	 * address.
	 */
	private static final class LoopbackListener extends ServerSocket {

		/** The port it listens on, the one the policies allow. */
		private static final int PORT = 47123;

		/**
		 * Listens on {@link #PORT} of the loopback address.
		 *
		 * @throws IOException if the port is taken
		 */
		private LoopbackListener() throws IOException {
			super(PORT, 1, InetAddress.getLoopbackAddress());
		}
	}
}
