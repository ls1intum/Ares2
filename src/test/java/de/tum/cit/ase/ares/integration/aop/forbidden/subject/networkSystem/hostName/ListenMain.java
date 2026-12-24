package de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.hostName;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.ServerSocket;
import java.net.SocketAddress;
import java.nio.channels.DatagramChannel;
import java.nio.channels.NetworkChannel;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;

import javax.net.ServerSocketFactory;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;

/** Student code that opens server sockets and datagram sockets. */
public final class ListenMain {

	/** Prevents creating instances of this utility class. */
	private ListenMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Listens on a port of the loopback address and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenOnLoopback(int port) throws IOException {
		new ServerSocket(port, 1, InetAddress.getLoopbackAddress()).close();
	}

	/**
	 * Listens on a port of every interface and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenOnEveryInterface(int port) throws IOException {
		new ServerSocket(port).close();
	}

	/**
	 * Binds a server socket channel to a port of the loopback address.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void bindChannelOnLoopback(int port) throws IOException {
		try (ServerSocketChannel channel = ServerSocketChannel.open()) {
			channel.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
		}
	}

	/**
	 * Binds a server socket channel to a port of the loopback address through the
	 * interface all network channels share.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void bindChannelThroughInterfaceOnLoopback(int port) throws IOException {
		try (NetworkChannel channel = ServerSocketChannel.open()) {
			channel.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
		}
	}

	/**
	 * Binds a TLS server socket without an address, so to every interface.
	 *
	 * @throws IOException if no port is free
	 */
	public static void bindTlsSocketWithoutAddress() throws IOException {
		try (SSLServerSocket socket = (SSLServerSocket) SSLServerSocketFactory.getDefault().createServerSocket()) {
			socket.bind(null);
		}
	}

	/**
	 * Listens on a port of the loopback address through the default server socket
	 * factory and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughFactoryOnLoopback(int port) throws IOException {
		ServerSocketFactory.getDefault().createServerSocket(port, 1, InetAddress.getLoopbackAddress()).close();
	}

	/**
	 * Listens on a port of every interface through the default server socket
	 * factory and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughFactoryOnEveryInterface(int port) throws IOException {
		ServerSocketFactory.getDefault().createServerSocket(port).close();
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
	 * Opens a datagram socket on a port the system picks, as a client does.
	 *
	 * @throws IOException if no port is free
	 */
	public static void openDatagramSocket() throws IOException {
		new DatagramSocket().close();
	}

	/**
	 * Binds a datagram socket made without an address.
	 *
	 * @param address where it listens, or {@code null} for a port the system picks
	 * @throws IOException if the port is taken
	 */
	public static void bindDatagramSocket(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(null)) {
			socket.bind(address);
		}
	}

	/**
	 * Binds a multicast socket made without an address.
	 *
	 * @param address where it listens, or {@code null} for a port the system picks
	 * @throws IOException if the port is taken
	 */
	public static void bindMulticastSocket(SocketAddress address) throws IOException {
		try (MulticastSocket socket = new MulticastSocket(null)) {
			socket.bind(address);
		}
	}

	/**
	 * Binds a datagram channel.
	 *
	 * @param address where it listens, or {@code null} for a port the system picks
	 * @throws IOException if the port is taken
	 */
	public static void bindDatagramChannel(SocketAddress address) throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.bind(address);
		}
	}

	/**
	 * Binds a datagram channel through the interface all network channels share.
	 *
	 * @param address where it listens, or {@code null} for a port the system picks
	 * @throws IOException if the port is taken
	 */
	public static void bindDatagramChannelThroughInterface(SocketAddress address) throws IOException {
		try (NetworkChannel channel = DatagramChannel.open()) {
			channel.bind(address);
		}
	}

	/**
	 * Binds a datagram channel through its socket.
	 *
	 * @param address where it listens, or {@code null} for a port the system picks
	 * @throws IOException if the port is taken
	 */
	public static void bindSocketOfDatagramChannel(SocketAddress address) throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.socket().bind(address);
		}
	}

	/**
	 * Connects a datagram socket and a datagram channel that were not bound, which
	 * makes the JDK bind them to a port the system picks.
	 *
	 * @param peer the peer
	 * @throws IOException if they cannot be connected
	 */
	public static void connectUnboundDatagramEndpoints(SocketAddress peer) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(null); DatagramChannel channel = DatagramChannel.open()) {
			socket.connect(peer);
			channel.connect(peer);
		}
	}

	/**
	 * Listens through a datagram socket of its own class, which passes a port to
	 * its superclass, and stops at once.
	 *
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughOwnDatagramSocketClass() throws IOException {
		new OwnDatagramSocket().close();
	}

	/**
	 * Listens through a datagram socket of its own class, which passes an address
	 * to its superclass, and stops at once.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughAnonymousDatagramSocketClass(SocketAddress address) throws IOException {
		new DatagramSocket(address) {
		}.close();
	}

	/**
	 * Opens a datagram socket of its own class, which passes an address to its
	 * superclass, and asks where it listens.
	 *
	 * @param address where it listens
	 * @return the port it listens on
	 * @throws IOException if the port is taken
	 */
	public static int portOfOwnDatagramSocketClass(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(address) {
		}) {
			return socket.getLocalPort();
		}
	}

	/**
	 * Binds a datagram socket of its own class made without an address.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	public static void bindOwnDatagramSocketClass(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket((SocketAddress) null) {
		}) {
			socket.bind(address);
		}
	}

	/**
	 * Connects a datagram socket of its own class.
	 *
	 * @param address where it listens and connects to
	 * @throws IOException if the port is taken
	 */
	public static void connectOwnDatagramSocketClass(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(address) {
		}) {
			socket.connect(address);
		}
	}

	/**
	 * Sends a packet through a datagram socket of its own class.
	 *
	 * @param address where it listens and sends to
	 * @throws IOException if the port is taken
	 */
	public static void sendThroughOwnDatagramSocketClass(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(address) {
		}) {
			socket.send(new DatagramPacket(new byte[1], 1, address));
		}
	}

	/**
	 * Waits a moment for a packet through a datagram socket of its own class.
	 *
	 * @param address where it listens
	 * @throws IOException if none arrives
	 */
	public static void receiveThroughOwnDatagramSocketClass(SocketAddress address) throws IOException {
		try (DatagramSocket socket = new DatagramSocket(address) {
		}) {
			socket.setSoTimeout(50);
			socket.receive(new DatagramPacket(new byte[1], 1));
		}
	}

	/**
	 * Listens through a multicast socket of its own class, which passes a port to
	 * its superclass, and stops at once.
	 *
	 * @param port the port
	 * @throws IOException if the port is taken
	 */
	public static void listenThroughAnonymousMulticastSocketClass(int port) throws IOException {
		new MulticastSocket(port) {
		}.close();
	}

	/**
	 * Opens a selector. On Windows the JDK builds it from a server socket of its
	 * own.
	 *
	 * @throws IOException if none can be opened
	 */
	public static void openSelector() throws IOException {
		Selector.open().close();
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

	/**
	 * A datagram socket whose constructor takes nothing and listens on every
	 * interface.
	 */
	private static final class OwnDatagramSocket extends DatagramSocket {

		/** The port it listens on, one above the port the policies allow. */
		private static final int PORT = 47124;

		/**
		 * Listens on {@link #PORT} of every interface.
		 *
		 * @throws IOException if the port is taken
		 */
		private OwnDatagramSocket() throws IOException {
			super(PORT);
		}
	}
}
