package example.resource;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.MulticastSocket;
import java.net.SocketAddress;

/**
 * A datagram socket of a class that a trusted library declares and creates.
 */
public final class LibraryDatagramSocket extends DatagramSocket {

	/**
	 * Creates the socket without binding it.
	 *
	 * @throws IOException if it cannot be created
	 */
	private LibraryDatagramSocket() throws IOException {
		this(null);
	}

	/**
	 * Creates the socket and binds it at once.
	 *
	 * @param address where it listens, or {@code null} not to bind it
	 * @throws IOException if the port is taken
	 */
	private LibraryDatagramSocket(SocketAddress address) throws IOException {
		super(address);
	}

	/**
	 * Creates such a socket for other code to bind.
	 *
	 * @return the socket, not bound yet
	 * @throws IOException if it cannot be created
	 */
	public static DatagramSocket unbound() throws IOException {
		return new LibraryDatagramSocket();
	}

	/**
	 * Creates such a socket that its constructor binds, and closes it.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	public static void bindAtOnce(SocketAddress address) throws IOException {
		new LibraryDatagramSocket(address).close();
	}

	/**
	 * Creates a multicast socket of a class of the library that its constructor
	 * binds, and closes it.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	public static void bindMulticastAtOnce(SocketAddress address) throws IOException {
		new MulticastSocket(address) {
		}.close();
	}

	/**
	 * Creates such a socket, binds it and closes it.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	public static void bindLater(SocketAddress address) throws IOException {
		try (LibraryDatagramSocket socket = new LibraryDatagramSocket()) {
			socket.bind(address);
		}
	}
}
