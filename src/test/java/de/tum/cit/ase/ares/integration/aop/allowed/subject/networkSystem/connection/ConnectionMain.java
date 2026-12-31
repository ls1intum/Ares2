package de.tum.cit.ase.ares.integration.aop.allowed.subject.networkSystem.connection;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketImpl;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousServerSocketChannel;
import java.nio.channels.AsynchronousSocketChannel;
import java.nio.channels.ByteChannel;
import java.nio.channels.Channels;
import java.nio.channels.CompletionHandler;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Scanner;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Student code that listens on a port and answers a client, and student code
 * that talks to a server over each kind of connection.
 */
public final class ConnectionMain {

	/** How long one step may take, in milliseconds. */
	private static final int TIMEOUT_MILLISECONDS = 5000;

	/** The byte the client sends and the server answers with. */
	private static final byte SIGN = 42;

	/** A utility class is not built. */
	private ConnectionMain() {
	}

	/**
	 * Listens on a port, lets a client connect and send one byte, and uses the
	 * accepted connection.
	 *
	 * @param form     how to accept: {@code socket}, {@code channel},
	 *                 {@code adaptor}, {@code future}, {@code handler}, or
	 *                 {@code waitingClient} for a handler whose client came first
	 * @param port     the port to listen on
	 * @param speaking whether the client sends a byte first
	 * @param use      what to do with the accepted connection: {@code receive} or
	 *                 {@code send}
	 * @return the byte received or sent
	 * @throws Exception if the exchange fails
	 */
	public static int accept(String form, int port, boolean speaking, String use) throws Exception {
		InetSocketAddress address = new InetSocketAddress(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), port);
		switch (form) {
		case "socket":
			try (ServerSocket server = new ServerSocket(port, 1, address.getAddress());
					Socket client = client(address, speaking);
					Socket accepted = server.accept()) {
				return use(accepted, use);
			}
		case "channel":
			try (ServerSocketChannel server = ServerSocketChannel.open().bind(address);
					Socket client = client(address, speaking);
					SocketChannel accepted = server.accept()) {
				return use(accepted, use);
			}
		case "adaptor":
			try (ServerSocketChannel server = ServerSocketChannel.open().bind(address);
					Socket client = client(address, speaking);
					Socket accepted = server.socket().accept()) {
				return use(accepted, use);
			}
		case "future":
			try (AsynchronousServerSocketChannel server = AsynchronousServerSocketChannel.open().bind(address);
					Socket client = client(address, speaking);
					AsynchronousSocketChannel accepted = server.accept().get(TIMEOUT_MILLISECONDS,
							TimeUnit.MILLISECONDS)) {
				return use(accepted, use);
			}
		case "waitingClient":
			BlockingQueue<AsynchronousSocketChannel> waiting = new ArrayBlockingQueue<>(1);
			try (AsynchronousServerSocketChannel server = AsynchronousServerSocketChannel.open().bind(address);
					Socket client = client(address, speaking)) {
				server.accept(null, new Arrival(waiting));
				try (AsynchronousSocketChannel accepted = waiting.poll(TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
					return use(accepted, use);
				}
			}
		default:
			BlockingQueue<AsynchronousSocketChannel> arrived = new ArrayBlockingQueue<>(1);
			try (AsynchronousServerSocketChannel server = AsynchronousServerSocketChannel.open().bind(address)) {
				server.accept(null, new Arrival(arrived));
				try (Socket client = client(address, speaking);
						AsynchronousSocketChannel accepted = arrived.poll(TIMEOUT_MILLISECONDS,
								TimeUnit.MILLISECONDS)) {
					return use(accepted, use);
				}
			}
		}
	}

	/**
	 * Lets a client connect to a server of this class and sends one urgent byte.
	 *
	 * @param port     the port to listen on
	 * @param asServer whether the server sends it, not the client
	 * @throws IOException if that fails
	 */
	public static void sendUrgently(int port, boolean asServer) throws IOException {
		InetAddress here = InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		try (ServerSocket server = new ServerSocket(port, 1, here);
				Socket client = new Socket(here, port);
				Socket accepted = server.accept()) {
			(asServer ? accepted : client).sendUrgentData(SIGN);
		}
	}

	/** The accepted connection kept after a test. */
	private static Socket kept;

	/** The stream of the kept connection. */
	private static OutputStream keptStream;

	/** The other end of the kept connection. */
	private static Socket keptClient;

	/**
	 * Accepts a connection and keeps it with the stream to answer through.
	 *
	 * @param port the port to listen on
	 * @throws IOException if that fails
	 */
	public static void keepConnection(int port) throws IOException {
		InetAddress here = InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		try (ServerSocket server = new ServerSocket(port, 1, here)) {
			keptClient = new Socket(here, port);
			kept = server.accept();
			keptStream = kept.getOutputStream();
		}
	}

	/** Sends one byte through the kept stream. */
	public static void useKeptStream() throws IOException {
		keptStream.write(SIGN);
	}

	/** Asks the kept connection for its stream again. */
	public static void askForStreamAgain() throws IOException {
		kept.getOutputStream();
	}

	/** Closes the kept connection. */
	public static void closeKept() throws IOException {
		kept.close();
		keptClient.close();
	}

	/**
	 * Hands an accepted connection to the waiting thread.
	 *
	 * @param arrived takes the connection
	 */
	private record Arrival(BlockingQueue<AsynchronousSocketChannel> arrived)
			implements CompletionHandler<AsynchronousSocketChannel, Object> {

		/**
		 * Hands the connection over.
		 *
		 * @param connection the connection
		 * @param attachment not used
		 */
		@Override
		public void completed(AsynchronousSocketChannel connection, Object attachment) {
			arrived.add(connection);
		}

		/**
		 * Does nothing, so the waiting thread gets no connection.
		 *
		 * @param failure    not used
		 * @param attachment not used
		 */
		@Override
		public void failed(Throwable failure, Object attachment) {
		}
	}

	/**
	 * Connects a client to the server of this class.
	 *
	 * @param address  where the server listens
	 * @param speaking whether the client sends a byte
	 * @return the connected client
	 * @throws IOException if it cannot connect
	 */
	private static Socket client(InetSocketAddress address, boolean speaking) throws IOException {
		Socket client = new Socket(address.getAddress(), address.getPort());
		if (speaking) {
			client.getOutputStream().write(SIGN);
		}
		return client;
	}

	/**
	 * Receives or sends one byte over a socket.
	 *
	 * @param connection the socket
	 * @param use        {@code receive} or {@code send}
	 * @return the byte
	 * @throws IOException if that fails
	 */
	private static int use(Socket connection, String use) throws IOException {
		connection.setSoTimeout(TIMEOUT_MILLISECONDS);
		if ("receive".equals(use)) {
			return connection.getInputStream().read();
		}
		connection.getOutputStream().write(SIGN);
		return SIGN;
	}

	/**
	 * Receives or sends one byte over a channel, known only as a channel for bytes.
	 *
	 * @param connection the channel
	 * @param use        {@code receive} or {@code send}
	 * @return the byte
	 * @throws IOException if that fails
	 */
	private static int use(ByteChannel connection, String use) throws IOException {
		ByteBuffer bytes = ByteBuffer.wrap(new byte[] { SIGN });
		if ("receive".equals(use)) {
			bytes.put(0, (byte) 0);
			connection.read(bytes);
		} else {
			connection.write(bytes);
		}
		return bytes.get(0);
	}

	/**
	 * Receives or sends one byte over an asynchronous channel.
	 *
	 * @param connection the channel
	 * @param use        {@code receive} or {@code send}
	 * @return the byte
	 * @throws Exception if that fails
	 */
	private static int use(AsynchronousSocketChannel connection, String use) throws Exception {
		ByteBuffer bytes = ByteBuffer.wrap(new byte[] { SIGN });
		if ("receive".equals(use)) {
			bytes.put(0, (byte) 0);
			connection.read(bytes).get(TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS);
		} else {
			connection.write(bytes).get(TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS);
		}
		return bytes.get(0);
	}

	/**
	 * Connects to a server and sends or receives one byte.
	 *
	 * @param form how to connect: {@code channel}, {@code stream} for a stream made
	 *             from a channel, {@code asynchronous}, {@code ownEnd} for a socket
	 *             that is told its own end, or {@code earlyStream} for a stream
	 *             made before the channel connects
	 * @param port the port of the server
	 * @param use  {@code receive} or {@code send}
	 * @return the byte
	 * @throws Exception if that fails
	 */
	public static int connect(String form, int port, String use) throws Exception {
		InetAddress loopback = InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		InetSocketAddress address = new InetSocketAddress(loopback, port);
		switch (form) {
		case "channel":
			try (SocketChannel channel = SocketChannel.open(address)) {
				return use(channel, use);
			}
		case "stream":
			try (SocketChannel channel = SocketChannel.open(address)) {
				return useStream(channel, use);
			}
		case "earlyStream":
			try (SocketChannel channel = SocketChannel.open()) {
				InputStream input = Channels.newInputStream(channel);
				OutputStream output = Channels.newOutputStream(channel);
				channel.connect(address);
				if ("receive".equals(use)) {
					return input.read();
				}
				output.write(SIGN);
				return SIGN;
			}
		case "asynchronous":
			try (AsynchronousSocketChannel channel = AsynchronousSocketChannel.open()) {
				channel.connect(address).get(TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS);
				return use(channel, use);
			}
		default:
			try (Socket socket = new Socket(loopback, port, loopback, 0);
					Socket other = new Socket(loopback, port, null, 0)) {
				use(other, use);
				return use(socket, use);
			}
		}
	}

	/**
	 * Receives or sends one byte over a stream made from a channel.
	 *
	 * @param channel the channel
	 * @param use     {@code receive} or {@code send}
	 * @return the byte
	 * @throws IOException if that fails
	 */
	private static int useStream(SocketChannel channel, String use) throws IOException {
		if ("receive".equals(use)) {
			InputStream input = Channels.newInputStream(channel);
			return input.read();
		}
		OutputStream output = Channels.newOutputStream(channel);
		output.write(SIGN);
		return SIGN;
	}

	/**
	 * Connects to a server and receives in one of the less common ways.
	 *
	 * @param way  {@code scanner}, or the part of a web answer to ask for
	 * @param port the port of the server
	 * @return what the call returns
	 * @throws IOException if that fails
	 */
	public static Object receiveInAnotherWay(String way, int port) throws IOException {
		InetAddress loopback = InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		URL page = new URL("http://127.0.0.1:" + port + "/");
		switch (way) {
		case "scanner":
			try (Scanner scanner = new Scanner(SocketChannel.open(new InetSocketAddress(loopback, port)))) {
				return scanner.next();
			}
		case "responseCode":
			return ((HttpURLConnection) page.openConnection()).getResponseCode();
		case "headerField":
			return page.openConnection().getHeaderField("Server");
		case "headerFields":
			return page.openConnection().getHeaderFields();
		case "connectionContent":
			return page.openConnection().getContent();
		default:
			return page.getContent();
		}
	}

	/**
	 * Connects to a server, claims that a server class of its own accepted this
	 * connection, and sends a byte over it.
	 *
	 * @param port the port of the server it connects to
	 * @return the byte
	 * @throws IOException if that fails
	 */
	public static int passOffAsAccepted(int port) throws IOException {
		InetSocketAddress address = new InetSocketAddress(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), port);
		try (ServerSocket server = new ServerSocket(port, 1, address.getAddress());
				SocketChannel channel = SocketChannel.open(address);
				PretendingServer pretender = new PretendingServer()) {
			pretender.pretendToAccept(channel.socket());
			return use(channel, "send");
		}
	}

	/** A server class that accepts nobody, but claims it did. */
	private static final class PretendingServer extends ServerSocket {

		/** Creates the server on a socket that does nothing. */
		PretendingServer() {
			super(new IdleSocket());
		}

		/**
		 * Makes the JDK treat a socket as accepted.
		 *
		 * @param socket any socket
		 * @throws IOException never
		 */
		void pretendToAccept(Socket socket) throws IOException {
			implAccept(socket);
		}
	}

	/** The inside of a socket that does nothing. */
	private static final class IdleSocket extends SocketImpl {

		/**
		 * Creates nothing.
		 *
		 * @param stream not used
		 */
		@Override
		protected void create(boolean stream) {
		}

		/**
		 * Connects to nobody.
		 *
		 * @param host not used
		 * @param port not used
		 */
		@Override
		protected void connect(String host, int port) {
		}

		/**
		 * Connects to nobody.
		 *
		 * @param address not used
		 * @param port    not used
		 */
		@Override
		protected void connect(InetAddress address, int port) {
		}

		/**
		 * Connects to nobody.
		 *
		 * @param address not used
		 * @param timeout not used
		 */
		@Override
		protected void connect(SocketAddress address, int timeout) {
		}

		/**
		 * Binds nothing.
		 *
		 * @param host not used
		 * @param port not used
		 */
		@Override
		protected void bind(InetAddress host, int port) {
		}

		/**
		 * Listens to nobody.
		 *
		 * @param backlog not used
		 */
		@Override
		protected void listen(int backlog) {
		}

		/**
		 * Accepts nobody, but does not say so.
		 *
		 * @param socket not used
		 */
		@Override
		protected void accept(SocketImpl socket) {
		}

		/**
		 * Has nothing to read.
		 *
		 * @return an empty stream
		 */
		@Override
		protected InputStream getInputStream() {
			return InputStream.nullInputStream();
		}

		/**
		 * Has nowhere to write.
		 *
		 * @return a stream that drops everything
		 */
		@Override
		protected OutputStream getOutputStream() {
			return OutputStream.nullOutputStream();
		}

		/**
		 * Has nothing to read.
		 *
		 * @return zero
		 */
		@Override
		protected int available() {
			return 0;
		}

		/**
		 * Closes nothing.
		 */
		@Override
		protected void close() {
		}

		/**
		 * Sends nothing.
		 *
		 * @param data not used
		 */
		@Override
		protected void sendUrgentData(int data) {
		}

		/**
		 * Keeps no option.
		 *
		 * @param option not used
		 * @param value  not used
		 */
		@Override
		public void setOption(int option, Object value) {
		}

		/**
		 * Knows no option.
		 *
		 * @param option not used
		 * @return {@code null}
		 */
		@Override
		public Object getOption(int option) {
			return null;
		}
	}

	/**
	 * Gives a channel without a connection to a class that reads or writes through
	 * it later.
	 *
	 * @param way what to make from the channel
	 * @throws IOException if the channel cannot be opened
	 */
	public static void wrapUnconnected(String way) throws IOException {
		try (SocketChannel channel = SocketChannel.open();
				AsynchronousSocketChannel asynchronous = AsynchronousSocketChannel.open()) {
			switch (way) {
			case "output" -> Channels.newOutputStream(channel);
			case "input" -> Channels.newInputStream(channel);
			case "writer" -> Channels.newWriter(channel, "UTF-8");
			case "reader" -> Channels.newReader(channel, "UTF-8");
			case "scanner" -> new Scanner(channel, "UTF-8");
			case "asynchronousOutput" -> Channels.newOutputStream(asynchronous);
			default -> Channels.newInputStream(asynchronous);
			}
		}
	}
}
