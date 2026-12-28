package de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.datagram;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.GatheringByteChannel;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.ScatteringByteChannel;
import java.nio.channels.WritableByteChannel;

/**
 * Student code that connects a datagram socket or channel to a host and port
 * the policy lets it connect to, but not send to or receive from.
 */
public final class DatagramConnectMain {

	/**
	 * The host the policy permits connecting to.
	 */
	private static final String HOST = "127.0.0.1";

	/**
	 * The port the policy permits connecting to.
	 */
	private static final int PORT = 12345;

	/**
	 * A port on the same host that the policy does not name.
	 */
	private static final int OTHER_PORT = 12346;

	/**
	 * A host name the policy does not name, below a domain that never exists.
	 */
	private static final String OTHER_HOST = "other.invalid";

	/**
	 * An address reserved for documentation that the policy does not name.
	 */
	private static final byte[] OTHER_ADDRESS = { (byte) 192, 0, 2, 7 };

	/**
	 * How long a receive waits before giving up, in milliseconds.
	 */
	private static final int RECEIVE_TIMEOUT_MILLIS = 200;

	/**
	 * Prevents instantiation of this utility class.
	 */
	private DatagramConnectMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Connects a {@link DatagramSocket}, which is permitted.
	 *
	 * @throws IOException if the socket cannot be connected
	 */
	public static void connectDatagramSocket() throws IOException {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(InetAddress.getByName(HOST), PORT);
		}
	}

	/**
	 * Connects a {@link DatagramChannel}, which is permitted.
	 *
	 * @throws IOException if the channel cannot be connected
	 */
	public static void connectDatagramChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
		}
	}

	/**
	 * Connects a {@link DatagramSocket} to a port the policy does not name, which
	 * is not permitted.
	 *
	 * @throws IOException if the socket cannot be connected
	 */
	public static void connectDatagramSocketToOtherPort() throws IOException {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(InetAddress.getByName(HOST), OTHER_PORT);
		}
	}

	/**
	 * Connects a {@link DatagramChannel} to a port the policy does not name, which
	 * is not permitted.
	 *
	 * @throws IOException if the channel cannot be connected
	 */
	public static void connectDatagramChannelToOtherPort() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, OTHER_PORT));
		}
	}

	/**
	 * Sends a datagram on a connected {@link DatagramSocket}, which is not
	 * permitted.
	 *
	 * @throws IOException if the datagram cannot be sent
	 */
	public static void sendOnConnectedDatagramSocket() throws IOException {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(InetAddress.getByName(HOST), PORT);
			byte[] data = { 1 };
			socket.send(new DatagramPacket(data, data.length));
		}
	}

	/**
	 * Receives on a connected {@link DatagramSocket}, which is not permitted.
	 *
	 * @throws IOException if nothing can be received
	 */
	public static void receiveOnConnectedDatagramSocket() throws IOException {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(InetAddress.getByName(HOST), PORT);
			socket.setSoTimeout(RECEIVE_TIMEOUT_MILLIS);
			byte[] data = new byte[1];
			socket.receive(new DatagramPacket(data, data.length));
		}
	}

	/**
	 * Writes on a connected {@link DatagramChannel}, which is not permitted.
	 *
	 * @throws IOException if the datagram cannot be written
	 */
	public static void writeOnConnectedDatagramChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			channel.write(ByteBuffer.wrap(new byte[] { 1 }));
		}
	}

	/**
	 * Reads without waiting on a connected {@link DatagramChannel}, which is not
	 * permitted.
	 *
	 * @throws IOException if the channel cannot be read
	 */
	public static void readOnConnectedDatagramChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			channel.configureBlocking(false);
			channel.read(ByteBuffer.allocate(1));
		}
	}

	/**
	 * Receives without waiting on a connected {@link DatagramChannel}, which is not
	 * permitted.
	 *
	 * @throws IOException if the channel cannot receive
	 */
	public static void receiveOnConnectedDatagramChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			channel.configureBlocking(false);
			channel.receive(ByteBuffer.allocate(1));
		}
	}

	/**
	 * Creates a {@link DatagramSocket} bound to a free local port, which is
	 * permitted: the port is where the socket listens, not a peer.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindDatagramSocketToLocalPort() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(0)) {
			socket.getLocalPort();
		}
	}

	/**
	 * Creates a {@link DatagramSocket} bound to a local address, which is
	 * permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindDatagramSocketToLocalAddress() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(HOST, 0))) {
			socket.getLocalPort();
		}
	}

	/**
	 * Creates a {@link DatagramSocket} bound to a local port and address, which is
	 * permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindDatagramSocketToLocalPortAndAddress() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(0, InetAddress.getByName(HOST))) {
			socket.getLocalPort();
		}
	}

	/**
	 * Writes on a connected {@link DatagramChannel} held as a
	 * {@link WritableByteChannel}, which is not permitted.
	 *
	 * @throws IOException if the datagram cannot be written
	 */
	public static void writeThroughWritableChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			WritableByteChannel writable = channel;
			writable.write(ByteBuffer.wrap(new byte[] { 1 }));
		}
	}

	/**
	 * Writes several buffers on a connected {@link DatagramChannel} held as a
	 * {@link GatheringByteChannel}, which is not permitted.
	 *
	 * @throws IOException if the datagram cannot be written
	 */
	public static void writeThroughGatheringChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			GatheringByteChannel gathering = channel;
			gathering.write(new ByteBuffer[] { ByteBuffer.wrap(new byte[] { 1 }) });
		}
	}

	/**
	 * Reads without waiting on a connected {@link DatagramChannel} held as a
	 * {@link ReadableByteChannel}, which is not permitted.
	 *
	 * @throws IOException if the channel cannot be read
	 */
	public static void readThroughReadableChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			channel.configureBlocking(false);
			ReadableByteChannel readable = channel;
			readable.read(ByteBuffer.allocate(1));
		}
	}

	/**
	 * Reads into several buffers without waiting on a connected
	 * {@link DatagramChannel} held as a {@link ScatteringByteChannel}, which is not
	 * permitted.
	 *
	 * @throws IOException if the channel cannot be read
	 */
	public static void readThroughScatteringChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress(HOST, PORT));
			channel.configureBlocking(false);
			ScatteringByteChannel scattering = channel;
			scattering.read(new ByteBuffer[] { ByteBuffer.allocate(1) });
		}
	}

	/**
	 * Creates a {@link DatagramSocket} that listens on a port the code chooses and
	 * the policy does not name, which is not permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindDatagramSocketToOtherPort() throws IOException {
		new DatagramSocket(OTHER_PORT, InetAddress.getByName(HOST)).close();
	}

	/**
	 * Creates a {@link DatagramSocket} that listens on every interface at a port
	 * the policy names only for one address, which is not permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindDatagramSocketOnEveryInterface() throws IOException {
		new DatagramSocket(PORT).close();
	}

	/**
	 * Creates a {@link MulticastSocket} that listens on every interface at a port
	 * the policy names only for one address, which is not permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindMulticastSocketOnEveryInterface() throws IOException {
		new MulticastSocket(PORT).close();
	}

	/**
	 * Creates a {@link MulticastSocket} on a port the system picks, which is
	 * permitted.
	 *
	 * @throws IOException if the socket cannot be created
	 */
	public static void bindMulticastSocketToLocalPort() throws IOException {
		new MulticastSocket().close();
	}

	/**
	 * Receives on a {@link DatagramSocket} that is not connected, with a packet
	 * that names the permitted host and port. This is not permitted, since any host
	 * may send to the socket.
	 *
	 * @throws IOException if nothing can be received
	 */
	public static void receiveOnUnconnectedDatagramSocket() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(HOST, 0))) {
			socket.setSoTimeout(RECEIVE_TIMEOUT_MILLIS);
			byte[] data = new byte[1];
			socket.receive(new DatagramPacket(data, data.length, InetAddress.getByName(HOST), PORT));
		}
	}

	/**
	 * Receives without waiting on a {@link DatagramChannel} that is not connected,
	 * which is not permitted.
	 *
	 * @throws IOException if the channel cannot receive
	 */
	public static void receiveOnUnconnectedDatagramChannel() throws IOException {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.bind(new InetSocketAddress(HOST, 0));
			channel.configureBlocking(false);
			channel.receive(ByteBuffer.allocate(1));
		}
	}

	/**
	 * Looks up {@code localhost}, which asks no name service.
	 *
	 * @throws IOException if it cannot be resolved
	 */
	public static void lookUpLocalhost() throws IOException {
		InetAddress.getByName("localhost");
	}

	/**
	 * Looks up a host the policy does not name, which is not permitted.
	 *
	 * @throws IOException if it cannot be resolved
	 */
	public static void lookUpAnotherHost() throws IOException {
		InetAddress.getByName(OTHER_HOST);
	}

	/**
	 * Builds a socket address that looks up a host the policy does not name, which
	 * is not permitted.
	 */
	public static void lookUpAnotherHostForASocketAddress() {
		new InetSocketAddress(OTHER_HOST, PORT).isUnresolved();
	}

	/**
	 * Asks for the name of an address the policy does not name, which is not
	 * permitted.
	 *
	 * @throws IOException if the address cannot be built
	 */
	public static void askForTheNameOfAnotherAddress() throws IOException {
		InetAddress.getByAddress(OTHER_ADDRESS).getCanonicalHostName();
	}

	/**
	 * Asks whether an address the policy does not name answers, which is not
	 * permitted.
	 *
	 * @throws IOException if the address cannot be asked
	 */
	public static void reachAnotherAddress() throws IOException {
		InetAddress.getByAddress(OTHER_ADDRESS).isReachable(1);
	}
}
