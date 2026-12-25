package example.resource;

import java.io.IOException;
import java.net.DatagramSocket;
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
		super((SocketAddress) null);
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
