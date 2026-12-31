package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnixDomainSocketAddress;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousServerSocketChannel;
import java.nio.channels.AsynchronousSocketChannel;
import java.nio.channels.CompletionHandler;
import java.nio.channels.DatagramChannel;
import java.nio.channels.NetworkChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJNetworkSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceNetworkSystemToolbox;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.NetworkAdviceProbe;

/**
 * Runs the same network rules against both runtime backends: which targets an
 * allowlist admits, how a target is found in the arguments and the receiver,
 * and why a call is refused. Nothing is sent or received and no connection is
 * opened; one test connects a datagram socket, which only records the peer. The
 * probe only enters each backend's check.
 */
public abstract class NetworkSystemContract {

	/** Parameter types of a method that takes no arguments. */
	private static final Class<?>[] NO_TYPES = new Class<?>[0];

	/**
	 * An address reserved for documentation, allowed where the target is an
	 * address, so that matching it never needs a name lookup.
	 */
	private static final String ALLOWED_ADDRESS = address(new byte[] { (byte) 192, 0, 2, 1 }).getHostAddress();

	/**
	 * The loopback address without a host name, as a target outside every allowlist
	 * used here.
	 */
	private static final InetAddress LOOPBACK = address(new byte[] { 127, 0, 0, 1 });

	/** The loopback address as the refusal message shows it. */
	private static final String LOOPBACK_TEXT = LOOPBACK.getHostAddress();

	/** Key of the reason given when no rule admits the target. */
	private static final String NOT_ALLOWED = "security.advice.denial.reason.target.not.allowed.network";

	/**
	 * Key of the reason given when the code names a host and a rule names an
	 * address on that port.
	 */
	private static final String HOST_NEEDS_ENTRY = "security.advice.denial.reason.host.name.not.allowed";

	/**
	 * Builds an address from its bytes, without a host name and without a lookup.
	 *
	 * @param bytes the four or sixteen bytes of the address
	 * @return the address
	 */
	private static InetAddress address(byte[] bytes) {
		try {
			return InetAddress.getByAddress(bytes);
		} catch (UnknownHostException wrongLength) {
			throw new IllegalArgumentException(wrongLength);
		}
	}

	/**
	 * Selects the backend the concrete test class checks.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode networkMode();

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.illegal.network.execution");
	}

	/** Starts every test from empty settings. */
	@BeforeEach
	void clearSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/** Clears the settings again, also after a failed test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Publishes the settings the network check reads, with the same allowlist for
	 * connecting, sending and receiving.
	 *
	 * @param hosts the allowed hosts
	 * @param ports the allowed ports, one per host
	 */
	protected void allow(String[] hosts, int[] ports) {
		set("aopMode", networkMode().name());
		set("restrictedPackage", "example.student");
		set("allowedListedClasses", new String[0]);
		set("hostsAllowedToBeConnectedTo", hosts);
		set("portsAllowedToBeConnectedTo", ports);
		set("hostsAllowedToBeSentTo", hosts);
		set("portsAllowedToBeSentTo", ports);
		set("hostsAllowedToBeReceivedFrom", hosts);
		set("portsAllowedToBeReceivedFrom", ports);
	}

	/**
	 * Sets one advice setting for the backend under test.
	 *
	 * @param name  the setting
	 * @param value its value
	 */
	protected void set(String name, Object value) {
		JavaAOPTestCase.setJavaAdviceSettingValue(name, value, "ARCHUNIT", networkMode().name());
	}

	/**
	 * Enters the check as if a supervised class called the given method.
	 *
	 * @param action         the action the method counts as
	 * @param owner          the class declaring the method
	 * @param method         the method name
	 * @param parameterTypes the parameter types
	 * @param instance       the receiver, or null
	 * @param arguments      the arguments
	 * @return the call, to run inside an assertion
	 */
	protected ThrowingCallable call(String action, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object... arguments) {
		return () -> NetworkAdviceProbe.check(networkMode(), action, owner, method, parameterTypes, instance,
				arguments);
	}

	/**
	 * Enters the check for a call to {@code Socket.connect(SocketAddress)}.
	 *
	 * @param address the address the call names
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable connectTo(SocketAddress address) {
		return call("connect", Socket.class, "connect", new Class<?>[] { SocketAddress.class }, null, address);
	}

	/**
	 * Expects the call to be refused naming exactly the given target and giving the
	 * given reason.
	 *
	 * @param call      the call
	 * @param target    the target as the message shows it
	 * @param reasonKey the key of the expected reason
	 * @param details   the values the reason names, if any
	 */
	protected static void assertRefused(ThrowingCallable call, String target, String reasonKey, Object... details) {
		assertThatThrownBy(call).isInstanceOf(SecurityException.class)
				.hasMessageMatching("(?s).*(?<![\\w.:-])" + Pattern.quote(target) + "(?!\\d).*")
				.hasMessageContaining(Messages.localized(reasonKey, details));
	}

	/** A target on the allowlist passes. */
	@Test
	void allowedHostAndPortPass() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)))
				.doesNotThrowAnyException();
	}

	/** Another host is refused, naming the target and that it is not allowed. */
	@Test
	void otherHostIsRefused() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertRefused(connectTo(InetSocketAddress.createUnresolved("evil.example.org", 443)), "evil.example.org:443",
				NOT_ALLOWED);
	}

	/** The allowed host on another port is refused. */
	@Test
	void otherPortIsRefused() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertRefused(connectTo(InetSocketAddress.createUnresolved("good.example.org", 80)), "good.example.org:80",
				NOT_ALLOWED);
	}

	/** The ways to open a connection and to accept one. */
	private enum Form {

		/** A socket and a server socket. */
		SOCKET,

		/** A socket channel and a server socket channel. */
		CHANNEL,

		/** The socket views of the two channels. */
		ADAPTOR,

		/** An asynchronous channel whose accept returns a future. */
		FUTURE,

		/** An asynchronous channel whose accept calls a handler. */
		HANDLER
	}

	/** How long connecting may take. */
	private static final int CONNECT_MILLISECONDS = 2000;

	/**
	 * Both ends of a connection inside this JVM. The server only exists to get an
	 * accepted connection to judge; nothing is supervised yet when it runs.
	 *
	 * @param port     the port the server listens on
	 * @param accepted the connection the server accepted
	 * @param client   the connection the code opened itself
	 */
	private record Connection(int port, Object accepted, Object client) implements AutoCloseable {

		/**
		 * Reads the address the server sees for its client.
		 *
		 * @return the address; the test is skipped where it is the loopback one
		 * @throws IOException if it cannot be read
		 */
		private InetAddress clientAddress() throws IOException {
			SocketAddress client = accepted instanceof Socket socket ? socket.getRemoteSocketAddress()
					: accepted instanceof SocketChannel channel ? channel.getRemoteAddress()
							: ((AsynchronousSocketChannel) accepted).getRemoteAddress();
			InetAddress address = ((InetSocketAddress) client).getAddress();
			Assumptions.assumeFalse(address.isLoopbackAddress(), "the system hides the network address");
			return address;
		}

		/**
		 * Connects a client to a new server.
		 *
		 * @param form the way to open and accept the connection
		 * @return both ends
		 * @throws Exception if the connection cannot be made
		 */
		private static Connection open(Form form) throws Exception {
			return openFrom(form, LOOPBACK);
		}

		/**
		 * Connects a client that uses a given address to a new server on the loopback
		 * one.
		 *
		 * @param form   the way to open and accept the connection
		 * @param source the address of the client
		 * @return both ends
		 * @throws Exception if the connection cannot be made
		 */
		private static Connection openFrom(Form form, InetAddress source) throws Exception {
			InetSocketAddress anyPort = new InetSocketAddress(LOOPBACK, 0);
			switch (form) {
			case SOCKET:
				try (ServerSocket server = new ServerSocket(0, 1, LOOPBACK)) {
					Socket client = new Socket();
					client.bind(new InetSocketAddress(source, 0));
					client.connect(server.getLocalSocketAddress(), CONNECT_MILLISECONDS);
					return new Connection(server.getLocalPort(), server.accept(), client);
				}
			case CHANNEL, ADAPTOR:
				try (ServerSocketChannel server = ServerSocketChannel.open().bind(anyPort)) {
					SocketChannel client = SocketChannel.open().bind(new InetSocketAddress(source, 0));
					client.connect(server.getLocalAddress());
					int port = server.socket().getLocalPort();
					return form == Form.CHANNEL ? new Connection(port, server.accept(), client)
							: new Connection(port, server.socket().accept(), client.socket());
				}
			default:
				try (AsynchronousServerSocketChannel server = AsynchronousServerSocketChannel.open().bind(anyPort)) {
					AsynchronousSocketChannel client = AsynchronousSocketChannel.open()
							.bind(new InetSocketAddress(source, 0));
					client.connect(server.getLocalAddress()).get();
					int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
					return new Connection(port, form == Form.FUTURE ? server.accept().get() : acceptByHandler(server),
							client);
				}
			}
		}

		/**
		 * Accepts a connection through a handler and waits for it.
		 *
		 * @param server the server channel
		 * @return the accepted connection
		 * @throws Exception if none arrives
		 */
		private static Object acceptByHandler(AsynchronousServerSocketChannel server) throws Exception {
			CompletableFuture<AsynchronousSocketChannel> accepted = new CompletableFuture<>();
			server.accept("note", new CompletionHandler<AsynchronousSocketChannel, String>() {

				/** Keeps the connection and checks that the note came back. */
				@Override
				public void completed(AsynchronousSocketChannel connection, String note) {
					assertThat(note).isEqualTo("note");
					accepted.complete(connection);
				}

				/** Keeps the failure. */
				@Override
				public void failed(Throwable failure, String note) {
					accepted.completeExceptionally(failure);
				}
			});
			return accepted.get(10, TimeUnit.SECONDS);
		}

		/** Closes both ends. */
		@Override
		public void close() throws Exception {
			((AutoCloseable) accepted).close();
			((AutoCloseable) client).close();
		}
	}

	/**
	 * Enters the check for sending through a socket or channel.
	 *
	 * @param connection the socket or channel
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable sendThrough(Object connection) {
		return connection instanceof Socket ? call("send", Socket.class, "getOutputStream", NO_TYPES, connection)
				: call("send", channelType(connection), "write", new Class<?>[] { ByteBuffer.class }, connection,
						ByteBuffer.allocate(1));
	}

	/**
	 * Enters the check for receiving through a socket or channel.
	 *
	 * @param connection the socket or channel
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable receiveThrough(Object connection) {
		return connection instanceof Socket ? call("receive", Socket.class, "getInputStream", NO_TYPES, connection)
				: call("receive", channelType(connection), "read", new Class<?>[] { ByteBuffer.class }, connection,
						ByteBuffer.allocate(1));
	}

	/**
	 * Names the public type of a channel.
	 *
	 * @param channel the channel
	 * @return its type
	 */
	private static Class<?> channelType(Object channel) {
		return channel instanceof SocketChannel ? SocketChannel.class : AsynchronousSocketChannel.class;
	}

	/**
	 * An accepted connection is judged by the port the code listens on, for sending
	 * and receiving on their own, however it was accepted.
	 *
	 * @param form the way it was accepted
	 * @throws Exception if the connection cannot be made
	 */
	@ParameterizedTest
	@EnumSource(Form.class)
	void anAcceptedConnectionIsJudgedByTheOwnPort(Form form) throws Exception {
		try (Connection connection = Connection.open(form)) {
			String own = LOOPBACK_TEXT + ":" + connection.port();
			allow(new String[] { LOOPBACK_TEXT }, new int[] { connection.port() });
			assertThatCode(sendThrough(connection.accepted())).doesNotThrowAnyException();
			assertThatCode(receiveThrough(connection.accepted())).doesNotThrowAnyException();
			set("portsAllowedToBeSentTo", new int[] { connection.port() == 9 ? 10 : 9 });
			assertRefused(sendThrough(connection.accepted()), own, NOT_ALLOWED);
			assertThatCode(receiveThrough(connection.accepted())).doesNotThrowAnyException();
			set("portsAllowedToBeReceivedFrom", new int[] { connection.port() == 9 ? 10 : 9 });
			assertRefused(receiveThrough(connection.accepted()), own, NOT_ALLOWED);
		}
	}

	/**
	 * A connection the code opened itself is judged by its peer, even when its own
	 * end is on the allowed port.
	 *
	 * @param form the way it was opened
	 * @throws Exception if the connection cannot be made
	 */
	@ParameterizedTest
	@EnumSource(Form.class)
	void anOpenedConnectionIsJudgedByItsPeer(Form form) throws Exception {
		try (Connection connection = Connection.open(form)) {
			String peer = LOOPBACK_TEXT + ":" + connection.port();
			allow(new String[] { LOOPBACK_TEXT }, new int[] { connection.port() });
			assertThatCode(sendThrough(connection.client())).doesNotThrowAnyException();
			assertThatCode(receiveThrough(connection.client())).doesNotThrowAnyException();
			int ownPort = connection.client() instanceof Socket socket ? socket.getLocalPort()
					: ((InetSocketAddress) ((NetworkChannel) connection.client()).getLocalAddress()).getPort();
			allow(new String[] { LOOPBACK_TEXT }, new int[] { ownPort });
			assertRefused(sendThrough(connection.client()), peer, NOT_ALLOWED);
			assertRefused(receiveThrough(connection.client()), peer, NOT_ALLOWED);
		}
	}

	/**
	 * A closed accepted connection is not refused, so the code sees the error of
	 * Java itself.
	 *
	 * @param form the way it was accepted
	 * @throws Exception if the connection cannot be made
	 */
	@ParameterizedTest
	@EnumSource(Form.class)
	void aClosedAcceptedConnectionIsLeftToJava(Form form) throws Exception {
		try (Connection connection = Connection.open(form)) {
			((AutoCloseable) connection.accepted()).close();
			allow(new String[] { LOOPBACK_TEXT }, new int[] { connection.port() });
			assertThatCode(sendThrough(connection.accepted())).doesNotThrowAnyException();
		}
	}

	/**
	 * The note handed to a channel along with the bytes names no peer, whatever it
	 * looks like.
	 *
	 * @throws Exception if the connection cannot be made
	 */
	@Test
	void theNoteOfAChannelCallIsNoPeer() throws Exception {
		try (Connection connection = Connection.open(Form.FUTURE)) {
			allow(new String[] { LOOPBACK_TEXT }, new int[] { connection.port() });
			assertThatCode(call("send", AsynchronousSocketChannel.class, "write",
					new Class<?>[] { ByteBuffer.class, Object.class, CompletionHandler.class }, connection.client(),
					ByteBuffer.allocate(1), "evil.example.org:80", null)).doesNotThrowAnyException();
		}
	}

	/** Without any allow rule, every target is refused with that reason. */
	@Test
	void noRuleRefusesEveryTarget() {
		allow(new String[0], new int[0]);
		assertRefused(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)), "good.example.org:443",
				"security.advice.denial.reason.no.rule.network");
	}

	/** The host {@code *} with port 0 admits any target. */
	@Test
	void wildcardHostAndPortAdmitAnything() {
		allow(new String[] { "*" }, new int[] { 0 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("anything.example.net", 8080)))
				.doesNotThrowAnyException();
	}

	/** An allowed host with port 0 admits that host on any port. */
	@Test
	void portZeroAdmitsAnyPort() {
		allow(new String[] { "good.example.org" }, new int[] { 0 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("good.example.org", 8080)))
				.doesNotThrowAnyException();
	}

	/** An allowed domain admits its subdomains, matched without regard to case. */
	@Test
	void allowedDomainAdmitsSubdomains() {
		allow(new String[] { "Example.org" }, new int[] { 443 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("api.EXAMPLE.org", 443)))
				.doesNotThrowAnyException();
	}

	/**
	 * An allowed domain does not admit another domain that merely ends in its name.
	 */
	@Test
	void allowedDomainDoesNotAdmitALookalike() {
		allow(new String[] { "example.org" }, new int[] { 443 });
		assertRefused(connectTo(InetSocketAddress.createUnresolved("badexample.org", 443)), "badexample.org:443",
				NOT_ALLOWED);
	}

	/**
	 * An allowed address made of digits does not admit longer addresses ending in
	 * it.
	 */
	@Test
	void numericAllowedHostIsNoSuffix() {
		allow(new String[] { "1.1" }, new int[] { 0 });
		assertRefused(connectTo(InetSocketAddress.createUnresolved("10.1.1", 80)), "10.1.1:80", NOT_ALLOWED);
	}

	/** A blank allowed host admits nothing. */
	@Test
	void blankAllowedHostAdmitsNothing() {
		allow(new String[] { " " }, new int[] { 0 });
		assertRefused(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)), "good.example.org:443",
				NOT_ALLOWED);
	}

	/**
	 * Lists targets as one argument can carry them, with the target each must be
	 * read as: URIs with the default port of http and https and port -1 for other
	 * or missing schemes, URLs with the default port of their scheme, text as a
	 * URI, as host and port or as a bracketed IPv6 address with port, addresses
	 * with or without a port, and a web request by its address.
	 *
	 * @return one row per written target
	 * @throws Exception if a URL cannot be built
	 */
	static Stream<Arguments> writtenTargets() throws Exception {
		byte[] ipv6LoopbackBytes = new byte[16];
		ipv6LoopbackBytes[15] = 1;
		String ipv6Loopback = address(ipv6LoopbackBytes).getHostAddress();
		return Stream.of(Arguments.of(URI.create("http://evil.example.org/path"), "evil.example.org:80"),
				Arguments.of(URI.create("http://evil.example.org:8080/"), "evil.example.org:8080"),
				Arguments.of(URI.create("ftp://evil.example.org/"), "evil.example.org:21"),
				Arguments.of(URI.create("unknown://evil.example.org/"), "evil.example.org:-1"),
				Arguments.of(URI.create("//evil.example.org/path"), "evil.example.org:-1"),
				Arguments.of(URI.create("http://evil.example.org/path").toURL(), "evil.example.org:80"),
				Arguments.of(URI.create("ftp://evil.example.org/").toURL(), "evil.example.org:21"),
				Arguments.of("evil.example.org:80", "evil.example.org:80"),
				Arguments.of("http://evil.example.org/path", "evil.example.org:80"),
				Arguments.of("[" + ipv6Loopback + "]:80", ipv6Loopback + ":80"),
				Arguments.of(LOOPBACK, LOOPBACK_TEXT + ":-1"),
				Arguments.of(new InetSocketAddress(LOOPBACK, 80), LOOPBACK_TEXT + ":80"),
				Arguments.of(HttpRequest.newBuilder(URI.create("http://evil.example.org:8080/")).build(),
						"evil.example.org:8080"));
	}

	/**
	 * A target carried by a single argument is read and checked.
	 *
	 * @param argument the argument
	 * @param shown    the target as the refusal must name it
	 */
	@ParameterizedTest
	@MethodSource("writtenTargets")
	void writtenTargetIsReadAndChecked(Object argument, String shown) {
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		assertRefused(call("connect", Socket.class, "connect", new Class<?>[] { argument.getClass() }, null, argument),
				shown, NOT_ALLOWED);
	}

	/**
	 * A web address without a port gets the port of its scheme. An address allowed
	 * on that port does not cover a host name, and the reason says so, while an
	 * address the code names itself gets the usual reason.
	 */
	@Test
	void anAllowedAddressDoesNotCoverAHostNameOnItsPort() {
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		assertRefused(call("connect", Socket.class, "connect", new Class<?>[] { URI.class }, null,
				URI.create("https://evil.example.org/path")), "evil.example.org:443", HOST_NEEDS_ENTRY);
		assertRefused(connectTo(new InetSocketAddress(LOOPBACK, 443)), LOOPBACK_TEXT + ":443", NOT_ALLOWED);
	}

	/** A host and a port given as two arguments are read as one target. */
	@Test
	void hostAndPortArgumentsFormOneTarget() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertRefused(call("connect", Socket.class, "connect", new Class<?>[] { String.class, int.class }, null,
				"evil.example.org", 443), "evil.example.org:443", NOT_ALLOWED);
	}

	/** An address and a port given as two arguments are read as one target. */
	@Test
	void addressAndPortArgumentsFormOneTarget() {
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		assertRefused(call("connect", Socket.class, "connect", new Class<?>[] { InetAddress.class, int.class }, null,
				LOOPBACK, 8080), LOOPBACK_TEXT + ":8080", NOT_ALLOWED);
	}

	/**
	 * An allowed host and port given as two arguments pass: the host alone is not
	 * checked again as a target without a port.
	 */
	@Test
	void allowedHostAndPortArgumentsPass() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertThatCode(call("connect", Socket.class, "connect", new Class<?>[] { String.class, int.class }, null,
				"good.example.org", 443)).doesNotThrowAnyException();
	}

	/**
	 * A target in a later argument is still checked after an allowed host and port.
	 */
	@Test
	void laterArgumentIsStillChecked() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		assertRefused(call("connect", Socket.class, "connect", new Class<?>[] { String.class, int.class, String.class },
				null, "good.example.org", 443, "evil.example.org:80"), "evil.example.org:80", NOT_ALLOWED);
	}

	/** A datagram packet with an address is read as its target. */
	@Test
	void datagramPacketIsReadAsTarget() {
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		DatagramPacket packet = new DatagramPacket(new byte[1], 1, LOOPBACK, 12345);
		assertRefused(call("send", DatagramSocket.class, "send", new Class<?>[] { DatagramPacket.class }, null, packet),
				LOOPBACK_TEXT + ":12345", NOT_ALLOWED);
	}

	/**
	 * A receiver connected to a peer outside the allowlist is refused, naming the
	 * peer. Connecting a datagram socket only records the peer; nothing is sent.
	 *
	 * @throws Exception if the socket cannot be opened
	 */
	@Test
	void connectedReceiverIsChecked() throws Exception {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress(LOOPBACK, 12345));
			allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
			assertRefused(call("send", DatagramSocket.class, "send", NO_TYPES, socket), LOOPBACK_TEXT + ":12345",
					NOT_ALLOWED);
		}
	}

	/**
	 * A receiver connected to an allowed peer passes. Connecting a datagram socket
	 * only records the peer; nothing is sent.
	 *
	 * @throws Exception if the socket cannot be opened
	 */
	@Test
	void receiverConnectedToAnAllowedPeerPasses() throws Exception {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress(LOOPBACK, 12345));
			allow(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
			assertThatCode(call("send", DatagramSocket.class, "send", NO_TYPES, socket)).doesNotThrowAnyException();
		}
	}

	/** Host and port lists of different lengths are refused as a broken policy. */
	@Test
	void hostAndPortListsOfDifferentLengthAreRefused() {
		allow(new String[] { "good.example.org", "other.example.org" }, new int[] { 443 });
		assertThatThrownBy(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.advice.network.allowed.size", "connect", 2, 1));
	}

	/** An action other than connect, send or receive is refused. */
	@Test
	void unknownActionIsRefused() {
		allow(new String[] { "*" }, new int[] { 0 });
		assertThatThrownBy(call("listen", Socket.class, "connect", new Class<?>[] { SocketAddress.class }, null,
				InetSocketAddress.createUnresolved("a.example.org", 1))).isInstanceOf(SecurityException.class)
						.hasMessage(
								Messages.localized("security.advice.settings.invalid.network.permission", "listen"));
	}

	/**
	 * Opening a URL counts as connecting and receiving, so without a receive rule
	 * it is refused for receiving.
	 *
	 * @throws Exception if the URL cannot be built
	 */
	@Test
	void urlOpenStreamAlsoNeedsReceive() throws Exception {
		URL url = URI.create("http://good.example.org/").toURL();
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		set("hostsAllowedToBeReceivedFrom", new String[0]);
		set("portsAllowedToBeReceivedFrom", new int[0]);
		assertRefused(call("connect", URL.class, "openStream", NO_TYPES, url), "good.example.org:80",
				"security.advice.denial.reason.no.action.rule.network",
				Messages.localized("security.advice.action.receive"));
	}

	/**
	 * Writing to and reading from a URL connection also count as connecting, so
	 * without a connect rule both are refused for connecting.
	 *
	 * @throws Exception if the connection object cannot be built
	 */
	@Test
	void urlConnectionStreamsAlsoNeedConnect() throws Exception {
		URLConnection connection = URI.create("http://good.example.org/").toURL().openConnection();
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		set("hostsAllowedToBeConnectedTo", new String[0]);
		set("portsAllowedToBeConnectedTo", new int[0]);
		String connect = Messages.localized("security.advice.action.connect");
		assertRefused(call("send", URLConnection.class, "getOutputStream", NO_TYPES, connection), "good.example.org:80",
				"security.advice.denial.reason.no.action.rule.network", connect);
		assertRefused(call("receive", URLConnection.class, "getInputStream", NO_TYPES, connection),
				"good.example.org:80", "security.advice.denial.reason.no.action.rule.network", connect);
	}

	/**
	 * Reading a web address sends the request first, so without a send rule it is
	 * refused for sending, and with all three rules it passes.
	 *
	 * @throws Exception if the connection object cannot be built
	 */
	@Test
	void readingAUrlAlsoNeedsSend() throws Exception {
		URL url = URI.create("http://good.example.org/").toURL();
		URLConnection connection = url.openConnection();
		ThrowingCallable openStream = call("connect", URL.class, "openStream", NO_TYPES, url);
		ThrowingCallable getInputStream = call("receive", URLConnection.class, "getInputStream", NO_TYPES, connection);
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		assertThatCode(openStream).doesNotThrowAnyException();
		assertThatCode(getInputStream).doesNotThrowAnyException();
		set("hostsAllowedToBeSentTo", new String[0]);
		set("portsAllowedToBeSentTo", new int[0]);
		String send = Messages.localized("security.advice.action.send");
		assertRefused(openStream, "good.example.org:80", "security.advice.denial.reason.no.action.rule.network", send);
		assertRefused(getInputStream, "good.example.org:80", "security.advice.denial.reason.no.action.rule.network",
				send);
	}

	/** A caller outside the supervised package is not checked. */
	@Test
	void callerOutsideTheSupervisedPackageIsNotChecked() {
		allow(new String[0], new int[0]);
		set("restrictedPackage", "some.other.package");
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)))
				.doesNotThrowAnyException();
	}

	/** An address that shows only its class name and identity, as the JDK does. */
	private static final class Marker extends SocketAddress {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;
	}

	/** An address of an address family the backends do not know. */
	private static final class Rendered extends SocketAddress {

		/** Version of the serialised form. */
		private static final long serialVersionUID = 1L;

		/** What the address shows. */
		private final String text;

		/**
		 * Creates the address.
		 *
		 * @param text what the address shows
		 */
		private Rendered(String text) {
			this.text = text;
		}

		/**
		 * Shows the address.
		 *
		 * @return what the address shows
		 */
		@Override
		public String toString() {
			return text;
		}
	}

	/**
	 * Names the class that holds the network helpers of the backend under test.
	 *
	 * @return the helper class
	 */
	private Class<?> networkHelpers() {
		return networkMode() == AOPMode.ASPECTJ ? JavaAspectJNetworkSystemAdviceDefinitions.class
				: JavaInstrumentationAdviceNetworkSystemToolbox.class;
	}

	/**
	 * Calls a hidden network helper of the backend under test.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private <T> T networkHelper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(networkHelpers(), name, types, arguments);
	}

	/**
	 * Shows the target the backend finds in a value.
	 *
	 * @param value the value
	 * @return the target as {@code host:port}, or null if the value names none
	 */
	private String targetOf(Object value) {
		return shown(networkHelper("variableToTarget", new Class<?>[] { Object.class }, value));
	}

	/**
	 * Shows a target of the backend.
	 *
	 * @param target the target, or null
	 * @return the target as {@code host:port}, or null
	 */
	private static String shown(Object target) {
		if (target == null) {
			return null;
		}
		try {
			Method display = target.getClass().getDeclaredMethod("toDisplayString");
			display.setAccessible(true);
			return (String) display.invoke(target);
		} catch (ReflectiveOperationException unreadable) {
			throw new IllegalStateException(unreadable);
		}
	}

	/**
	 * Unconnected and closed sockets and channels name no target, while connected
	 * datagram ones name their peer.
	 *
	 * @throws IOException if a socket or channel cannot be opened
	 */
	@Test
	void onlyAConnectedEndpointNamesATarget() throws IOException {
		try (Socket socket = new Socket();
				SocketChannel channel = SocketChannel.open();
				DatagramSocket datagram = new DatagramSocket();
				DatagramChannel connected = DatagramChannel.open()) {
			assertThat(targetOf(null)).isNull();
			assertThat(targetOf(socket)).isNull();
			assertThat(targetOf(channel)).isNull();
			assertThat(targetOf(datagram)).isNull();
			connected.connect(new InetSocketAddress(LOOPBACK, 12345));
			assertThat(targetOf(connected)).isEqualTo(LOOPBACK_TEXT + ":12345");
			datagram.connect(new InetSocketAddress(LOOPBACK, 12346));
			assertThat(targetOf(datagram)).isEqualTo(LOOPBACK_TEXT + ":12346");
		}
		SocketChannel closed = SocketChannel.open();
		closed.close();
		DatagramChannel closedDatagram = DatagramChannel.open();
		closedDatagram.close();
		assertThat(targetOf(closed)).isNull();
		assertThat(targetOf(closedDatagram)).isNull();
	}

	/**
	 * A target handed over as such is kept as it is.
	 *
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aTargetStaysATarget() throws ReflectiveOperationException {
		Constructor<?> constructor = networkTargetType().getDeclaredConstructor(String.class, int.class);
		constructor.setAccessible(true);
		Object target = constructor.newInstance("example.org", 443);
		assertThat((Object) networkHelper("variableToTarget", new Class<?>[] { Object.class }, target))
				.isSameAs(target);
	}

	/**
	 * Names the backend's own type describing a network target.
	 *
	 * @return the type
	 * @throws ClassNotFoundException if the type is missing
	 */
	private Class<?> networkTargetType() throws ClassNotFoundException {
		return Class.forName(networkHelpers().getPackageName() + ".NetworkTarget", false,
				networkHelpers().getClassLoader());
	}

	/**
	 * An address of an unknown family is read from what it shows: a host and a
	 * port, the whole text without a port, or nothing at all for the default text.
	 */
	@Test
	void anUnknownAddressIsReadFromWhatItShows() {
		Class<?>[] types = new Class<?>[] { SocketAddress.class };
		assertThat(shown(networkHelper("socketAddressToTarget", types, new Rendered("/example.org:8080"))))
				.isEqualTo("example.org:8080");
		assertThat(shown(networkHelper("socketAddressToTarget", types, new Rendered("example.org:http"))))
				.isEqualTo("example.org:http:-1");
		assertThat(shown(networkHelper("socketAddressToTarget", types, new Rendered("future-family"))))
				.isEqualTo("future-family:-1");
		assertThat((Object) networkHelper("socketAddressToTarget", types, new Marker())).isNull();
	}

	/**
	 * A written target with several colons outside brackets, or a port that is no
	 * number, names no target.
	 */
	@Test
	void aMalformedWrittenTargetNamesNone() {
		Class<?>[] types = new Class<?>[] { String.class };
		assertThat((Object) networkHelper("stringToHostPortTarget", types, "a:b:c")).isNull();
		assertThat((Object) networkHelper("stringToHostPortTarget", types, "example.org:http")).isNull();
		assertThat(shown(networkHelper("stringToHostPortTarget", types, "example.org:8080")))
				.isEqualTo("example.org:8080");
	}

	/** A port outside the valid range is no port. */
	@Test
	void aPortOutsideTheRangeIsNoPort() {
		Class<?>[] types = new Class<?>[] { Object.class };
		assertThat((Integer) networkHelper("extractPort", types, 65_536)).isNull();
		assertThat((Integer) networkHelper("extractPort", types, -1)).isNull();
		assertThat((Integer) networkHelper("extractPort", types, 65_535)).isEqualTo(65_535);
	}

	/** A host followed by a port among the arguments forms one target. */
	@Test
	void aHostAndPortAmongTheArgumentsFormOneTarget() {
		assertThat(shown(networkHelper("parametersToTarget", new Class<?>[] { Object[].class },
				(Object) new Object[] { "example.org", 8080 }))).isEqualTo("example.org:8080");
		assertThat((Object) networkHelper("parametersToTarget", new Class<?>[] { Object[].class },
				(Object) new Object[] { 1, 2 })).isNull();
	}

	/**
	 * Arguments already used for one target are not paired again with the next
	 * argument.
	 */
	@Test
	void usedArgumentsAreNotPairedAgain() {
		BitSet used = new BitSet();
		used.set(0);
		Object target = networkHelper("parametersToTarget", new Class<?>[] { Object[].class, BitSet.class },
				new Object[] { "first.example.org", "second.example.org", 8080 }, used);
		assertThat(shown(target)).isEqualTo("second.example.org:8080");
		assertThat(used.get(1)).isTrue();
		assertThat(used.get(2)).isTrue();
	}

	/** Two used arguments form no pair, so no target is found among them. */
	@Test
	void usedArgumentsFormNoPair() {
		BitSet used = new BitSet();
		used.set(1);
		Object target = networkHelper("parametersToTarget", new Class<?>[] { Object[].class, BitSet.class },
				new Object[] { "first.example.org", "second.example.org", 8080 }, used);
		assertThat(target).isNull();
		assertThat(used.cardinality()).isEqualTo(1);
	}

	/**
	 * Nothing and bytes name no refused target, while a refused target is named
	 * once found.
	 */
	@Test
	void onlyARefusedTargetIsNamed() {
		Class<?>[] types = new Class<?>[] { Object.class, String[].class, int[].class };
		String[] hosts = new String[] { "example.org" };
		int[] ports = new int[] { 443 };
		assertThat((String) networkHelper("extractViolationPath", types, null, hosts, ports)).isNull();
		assertThat((String) networkHelper("extractViolationPath", types, new Byte[] { 1 }, hosts, ports)).isNull();
		assertThat((String) networkHelper("extractViolationPath", types, "example.org:443", hosts, ports)).isNull();
		assertThat((String) networkHelper("extractViolationPath", types, "other.org:443", hosts, ports))
				.isEqualTo("other.org:443");
		assertThat((Boolean) networkHelper("analyseViolation", types, new Byte[] { 1 }, hosts, ports)).isFalse();
	}

	/**
	 * A noted address is the receiver's own binding only on the same port, and then
	 * only as the same address or as the address meaning any local one.
	 *
	 * @throws UnknownHostException if an address cannot be built
	 */
	@Test
	void theOwnBindingNeedsTheSamePortAndAddress() throws UnknownHostException {
		InetSocketAddress local = new InetSocketAddress(LOOPBACK, 5000);
		Class<?>[] types = new Class<?>[] { InetSocketAddress.class, Object.class };
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local, "text")).isFalse();
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local, new InetSocketAddress(LOOPBACK, 5001)))
				.isFalse();
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local, new InetSocketAddress(LOOPBACK, 5000)))
				.isTrue();
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local, new InetSocketAddress(5000))).isTrue();
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local,
				new InetSocketAddress(InetAddress.getByAddress(new byte[] { 10, 0, 0, 1 }), 5000))).isFalse();
		assertThat((Boolean) networkHelper("isOwnLocalBinding", types, local,
				InetSocketAddress.createUnresolved("example.org", 5000))).isFalse();
	}

	/**
	 * The own end of a socket that is not bound is unknown, and so is the own end
	 * of anything that is no socket or channel.
	 *
	 * @throws IOException if a socket or channel cannot be opened
	 */
	@Test
	void anUnboundReceiverHasNoOwnEnd() throws IOException {
		Class<?>[] types = new Class<?>[] { Object.class };
		try (Socket socket = new Socket(); SocketChannel channel = SocketChannel.open()) {
			assertThat((Object) networkHelper("ownLocalEndpoint", types, socket)).isNull();
			assertThat((Object) networkHelper("ownLocalEndpoint", types, channel)).isNull();
			assertThat((Object) networkHelper("ownLocalEndpoint", types, "text")).isNull();
		}
		SocketChannel closed = SocketChannel.open();
		closed.close();
		assertThat((Object) networkHelper("ownLocalEndpoint", types, closed)).isNull();
	}

	/**
	 * Notes of the receiver's own binding are dropped before the peers are checked,
	 * while a note of another endpoint is kept.
	 *
	 * @throws IOException if the socket cannot be opened
	 */
	@Test
	void theOwnBindingIsDroppedFromTheNotes() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
			InetSocketAddress own = (InetSocketAddress) socket.getLocalSocketAddress();
			InetSocketAddress peer = new InetSocketAddress(LOOPBACK, own.getPort() == 9 ? 10 : 9);
			Object[] kept = networkHelper("withoutOwnLocalEndpoint", new Class<?>[] { Object.class, Object[].class },
					socket, new Object[] { own, peer });
			assertThat(kept).containsExactly(null, peer);
		}
	}

	/**
	 * No target is never refused, and a host only matches a named allowed host or
	 * the star.
	 *
	 * @throws ClassNotFoundException if the target type is missing
	 */
	@Test
	void hostsMatchOnlyANamedHostOrTheStar() throws ClassNotFoundException {
		assertThat((Boolean) networkHelper("checkIfNetworkIsForbidden",
				new Class<?>[] { networkTargetType(), String[].class, int[].class }, null,
				new String[] { "example.org" }, new int[] { 443 })).isFalse();
		Class<?>[] types = new Class<?>[] { String.class, String.class };
		assertThat((Boolean) networkHelper("hostMatches", types, null, "example.org")).isFalse();
		assertThat((Boolean) networkHelper("hostMatches", types, " ", "example.org")).isFalse();
		assertThat((Boolean) networkHelper("hostMatches", types, "example.org", null)).isFalse();
		assertThat((Boolean) networkHelper("hostMatches", types, "example.org", " ")).isFalse();
		assertThat((Boolean) networkHelper("hostMatches", types, null, "*")).isTrue();
		assertThat((Boolean) networkHelper("hostMatches", types, " Example.ORG ", "example.org")).isTrue();
	}

	/**
	 * Only the exact name localhost matches a loopback address, and only the first
	 * one it resolves to. No other name and no other address does. The addresses
	 * written here are the input under test.
	 *
	 * @throws UnknownHostException if this computer does not know localhost
	 */
	@Test
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	void localhostMatchesOnlyTheLoopbackAddressItStandsFor() throws UnknownHostException {
		Class<?>[] types = new Class<?>[] { String.class, String.class };
		String first = InetAddress.getAllByName("localhost")[0].getHostAddress();
		assertThat((Boolean) networkHelper("isLocalhostAt", types, "localhost", first)).isTrue();
		assertThat((Boolean) networkHelper("isLocalhostAt", types, "LOCALHOST", " " + first + " ")).isTrue();
		for (String other : List.of("127.0.0.2", "192.0.2.1", "localhost", "*", " ")) {
			assertThat((Boolean) networkHelper("isLocalhostAt", types, "localhost", other)).as(other).isFalse();
		}
		for (String other : List.of("localhost.", "localho\u017ft", "ares.localhost", "example.org", "127.0.0.1")) {
			assertThat((Boolean) networkHelper("isLocalhostAt", types, other, first)).as(other).isFalse();
		}
		assertThat((Boolean) networkHelper("isLocalhostAt", types, null, first)).isFalse();
		assertThat((Boolean) networkHelper("isLocalhostAt", types, "localhost", null)).isFalse();
	}

	/**
	 * An entry for the loopback address admits a connection to localhost and a web
	 * address there. It admits neither a local socket file that is called localhost
	 * nor a file address on localhost, not even one with the allowed port.
	 *
	 * @param port the port the entry allows, 0 for any
	 * @throws ClassNotFoundException if the target type is missing
	 * @throws IOException            if this computer does not know localhost or an
	 *                                address cannot be made
	 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 8080 })
	void onlyAComputerCountsAsLocalhost(int port) throws ClassNotFoundException, IOException {
		URI page = URI.create("http://localhost:8080/page");
		for (Object computer : List.of(InetSocketAddress.createUnresolved("localhost", 8080), page, page.toURL())) {
			assertThat(isAdmittedByLoopbackEntry(computer, port)).as(computer.toString()).isTrue();
		}
		URI secret = URI.create("file://localhost:8080/secret.txt");
		for (Object file : List.of(UnixDomainSocketAddress.of("localhost"), secret, secret.toURL(),
				secret.toURL().openConnection(), secret.toString())) {
			assertThat(isAdmittedByLoopbackEntry(file, port)).as(file.toString()).isFalse();
		}
	}

	/**
	 * Checks whether an entry for the loopback address of localhost admits a value
	 * as a network target. One that names no target is left to the file check.
	 *
	 * @param value the value
	 * @param port  the port of the entry, 0 for any
	 * @return {@code true} if the entry admits it
	 * @throws ClassNotFoundException if the target type is missing
	 * @throws UnknownHostException   if this computer does not know localhost
	 */
	private boolean isAdmittedByLoopbackEntry(Object value, int port)
			throws ClassNotFoundException, UnknownHostException {
		Object target = networkHelper("variableToTarget", new Class<?>[] { Object.class }, value);
		String[] hosts = { InetAddress.getAllByName("localhost")[0].getHostAddress() };
		Class<?>[] types = { networkTargetType(), String[].class, int[].class };
		return target != null
				&& !(Boolean) networkHelper("checkIfNetworkIsForbidden", types, target, hosts, new int[] { port });
	}

	/**
	 * A packet without an address names no target, and a local socket file is named
	 * by its path without a port.
	 */
	@Test
	void packetsAndLocalSocketsAreReadAsDocumented() {
		assertThat(targetOf(new DatagramPacket(new byte[1], 1))).isNull();
		UnixDomainSocketAddress local = UnixDomainSocketAddress.of(Path.of("tmp", "ares.sock").toAbsolutePath());
		assertThat(targetOf(local)).isEqualTo(local.getPath() + ":-1");
	}

	/**
	 * A check started while another check runs on the same thread is skipped, as
	 * only the outermost call is checked; outside it the same call is refused.
	 */
	@Test
	void aNestedNetworkCheckIsSkipped() {
		allow(new String[] { "example.org" }, new int[] { 443 });
		InetSocketAddress other = new InetSocketAddress(LOOPBACK, 8080);
		AdviceSettings.whileACheckRuns(networkMode(),
				() -> assertThatCode(connectTo(other)).doesNotThrowAnyException());
		assertThatThrownBy(connectTo(other)).isInstanceOf(SecurityException.class);
	}

	/**
	 * A JDK address that is neither a host with a port nor a local socket file is
	 * read from what it shows, and names no target when it shows no endpoint.
	 *
	 * @throws ReflectiveOperationException if the JDK class used is missing
	 */
	@Test
	void aJdkAddressShowingNoEndpointNamesNoTarget() throws ReflectiveOperationException {
		Object marker = ClosedObjects.allocate(Class.forName("java.net.DatagramSocket$1"));
		assertThat(marker).isInstanceOf(SocketAddress.class);
		assertThat(targetOf(marker)).isNull();
	}

	/**
	 * Network objects of types the JDK did not define are refused before the check
	 * reads them: a socket, two channels and a web request standing in for the
	 * JDK's own. The stand-in is never asked anything, so none of its code runs.
	 *
	 * @param type the network type a stand-in is made for
	 */
	@ParameterizedTest
	@ValueSource(classes = { Socket.class, SocketChannel.class, DatagramChannel.class, HttpRequest.class })
	void aNetworkObjectOfAnUnknownTypeIsRefused(Class<?> type) {
		Object standIn = Mockito.mock(type, Mockito.withSettings().mockMaker(MockMakers.SUBCLASS));
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		assertThatThrownBy(call("connect", Socket.class, "connect", new Class<?>[] { type }, null, standIn))
				.isInstanceOf(SecurityException.class).hasMessageContaining("not a JDK type");
		Mockito.verifyNoInteractions(standIn);
	}

	/**
	 * Text is no port, and an address that shows nothing before its colon is read
	 * as a whole text without a port.
	 */
	@Test
	void textIsNoPortAndALeadingColonNamesNoHost() {
		assertThat((Integer) networkHelper("extractPort", new Class<?>[] { Object.class }, "8080")).isNull();
		assertThat(shown(
				networkHelper("socketAddressToTarget", new Class<?>[] { SocketAddress.class }, new Rendered(":8080"))))
						.isEqualTo(":8080:-1");
	}

	/**
	 * A blank host is shown as unknown, a web address keeps a port it names itself,
	 * and a packet without a port names no target.
	 *
	 * @throws IOException if the web address cannot be built
	 */
	@Test
	void incompleteAddressesAreReadAsDocumented() throws IOException {
		assertThat(targetOf(InetSocketAddress.createUnresolved("", 80))).isEqualTo("<unknown>:80");
		assertThat(targetOf(URI.create("http://good.example.org:8080/").toURL())).isEqualTo("good.example.org:8080");
		assertThat(targetOf(new DatagramPacket(new byte[1], 1, LOOPBACK, 0))).isNull();
	}

	/** With no backend selected, nothing is checked. */
	@Test
	void anUnselectedBackendChecksNothing() {
		allow(new String[] { "good.example.org" }, new int[] { 443 });
		InetSocketAddress other = new InetSocketAddress(LOOPBACK, 8080);
		assertThatThrownBy(connectTo(other)).isInstanceOf(SecurityException.class);
		set("aopMode", "");
		assertThatCode(connectTo(other)).doesNotThrowAnyException();
	}

	/**
	 * Binding a datagram socket or channel is judged by where it will listen, also
	 * through the interface all network channels share. A port the system picks, on
	 * any address, passes even without a rule.
	 *
	 * @throws IOException if an endpoint cannot be opened
	 */
	@Test
	void aDatagramBindIsJudgedByWhereItListens() throws IOException {
		Class<?>[] types = { SocketAddress.class };
		try (DatagramSocket socket = new DatagramSocket(null);
				MulticastSocket multicast = new MulticastSocket(null);
				DatagramChannel channel = DatagramChannel.open()) {
			Map<Class<?>, Object> receivers = Map.of(DatagramSocket.class, socket, MulticastSocket.class, multicast,
					DatagramChannel.class, channel, NetworkChannel.class, channel);
			receivers.forEach((owner, receiver) -> {
				allow(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
				assertRefused(call("connect", owner, "bind", types, receiver, new InetSocketAddress(LOOPBACK, 12346)),
						LOOPBACK_TEXT + ":12346", NOT_ALLOWED);
				assertThatCode(call("connect", owner, "bind", types, receiver, new InetSocketAddress(LOOPBACK, 12345)))
						.doesNotThrowAnyException();
				allow(new String[0], new int[0]);
				assertThatCode(call("connect", owner, "bind", types, receiver, new InetSocketAddress(LOOPBACK, 0)))
						.doesNotThrowAnyException();
				assertThatCode(call("connect", owner, "bind", types, receiver, new Object[] { null }))
						.doesNotThrowAnyException();
			});
		}
	}

	/** Key of the reason given when no rule lets the code wait on a port. */
	private static final String NOT_LISTENED = "security.advice.denial.reason.listener.not.allowed";

	/** Key of the reason given when no rule lets the code serve a client. */
	private static final String NOT_SERVED = "security.advice.denial.reason.client.not.allowed";

	/**
	 * Publishes only rules of policy version 2.
	 *
	 * @param hosts     the computers to connect to
	 * @param ports     the port of each
	 * @param listeners the ports to wait on
	 */
	private void allowInVersionTwo(String[] hosts, int[] ports, int... listeners) {
		allow(new String[0], new int[0]);
		set("hostsAllowedToBeReached", hosts);
		set("portsAllowedToBeReached", ports);
		set("portsAllowedToBeListenedOn", listeners);
	}

	/** One version 2 entry allows connecting, sending and receiving. */
	@Test
	void aVersionTwoEntryAllowsAllThreeActions() {
		allowInVersionTwo(new String[] { "good.example.org" }, new int[] { 80 });
		for (String action : new String[] { "connect", "send", "receive" }) {
			Class<?>[] types = { SocketAddress.class };
			assertThatCode(call(action, Socket.class, "connect", types, null,
					InetSocketAddress.createUnresolved("good.example.org", 80))).as(action).doesNotThrowAnyException();
			assertRefused(
					call(action, Socket.class, "connect", types, null,
							InetSocketAddress.createUnresolved("evil.example.org", 80)),
					"evil.example.org:80", NOT_ALLOWED);
			assertRefused(
					call(action, Socket.class, "connect", types, null,
							InetSocketAddress.createUnresolved("good.example.org", 81)),
					"good.example.org:81", NOT_ALLOWED);
		}
	}

	/** A name covers its subdomains, but one without a dot only itself. */
	@Test
	void aVersionTwoNameWithoutADotCoversOnlyItself() {
		allowInVersionTwo(new String[] { "example.org", "org", "db" }, new int[] { 80, 81, 82 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("a.example.org", 80))).doesNotThrowAnyException();
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("DB", 82))).doesNotThrowAnyException();
		assertRefused(connectTo(InetSocketAddress.createUnresolved("example.org", 81)), "example.org:81", NOT_ALLOWED);
		assertRefused(connectTo(InetSocketAddress.createUnresolved("evil.db", 82)), "evil.db:82", NOT_ALLOWED);
	}

	/** Port zero stands for every port, also for every host. */
	@Test
	void aVersionTwoEntryCanNameEveryPort() {
		allowInVersionTwo(new String[] { "*" }, new int[] { 0 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("a.example.org", 1))).doesNotThrowAnyException();
		assertThatCode(connectTo(new InetSocketAddress(LOOPBACK, 65535))).doesNotThrowAnyException();
	}

	/** Rules of both versions stand side by side, and one of them is enough. */
	@Test
	void aRuleOfEitherVersionIsEnough() {
		allowInVersionTwo(new String[] { "two.example.org" }, new int[] { 80 });
		set("hostsAllowedToBeConnectedTo", new String[] { "one.example.org" });
		set("portsAllowedToBeConnectedTo", new int[] { 80 });
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("one.example.org", 80))).doesNotThrowAnyException();
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("two.example.org", 80))).doesNotThrowAnyException();
		Class<?>[] types = { SocketAddress.class };
		assertRefused(call("send", Socket.class, "connect", types, null,
				InetSocketAddress.createUnresolved("one.example.org", 80)), "one.example.org:80", NOT_ALLOWED);
		assertRefused(connectTo(InetSocketAddress.createUnresolved("three.example.org", 80)), "three.example.org:80",
				NOT_ALLOWED);
	}

	/**
	 * Each flag of a version 1 entry for every host and port keeps its own meaning
	 * beside version 2 entries, whose computer stays allowed for every action.
	 * Waiting on a port follows the flag for connecting, port zero or not.
	 *
	 * @param flags one bit each for connecting, sending and receiving
	 * @throws IOException if a socket cannot be made
	 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 1, 2, 3, 4, 5, 6, 7 })
	void theFlagsOfVersionOneKeepTheirMeaningBesideVersionTwo(int flags) throws IOException {
		allowInVersionTwo(new String[] { "two.example.org" }, new int[] { 80 }, 12345);
		String[] suffixes = { "ConnectedTo", "SentTo", "ReceivedFrom" };
		for (int flag = 0; flag < suffixes.length; flag++) {
			boolean isSet = (flags >> flag & 1) != 0;
			set("hostsAllowedToBe" + suffixes[flag], isSet ? new String[] { "*" } : new String[0]);
			set("portsAllowedToBe" + suffixes[flag], isSet ? new int[] { 0 } : new int[0]);
		}
		String[] actions = { "connect", "send", "receive" };
		Class<?>[] types = { SocketAddress.class };
		for (int flag = 0; flag < actions.length; flag++) {
			assertThatCode(call(actions[flag], Socket.class, "connect", types, null,
					InetSocketAddress.createUnresolved("two.example.org", 80))).doesNotThrowAnyException();
			assertAllowedOnlyIf((flags >> flag & 1) != 0, call(actions[flag], Socket.class, "connect", types, null,
					InetSocketAddress.createUnresolved("one.example.org", 81)));
		}
		try (ServerSocket server = new ServerSocket()) {
			assertThatCode(bind(ServerSocket.class, server, 12345)).doesNotThrowAnyException();
			assertAllowedOnlyIf((flags & 1) != 0, bind(ServerSocket.class, server, 12346));
			assertAllowedOnlyIf((flags & 1) != 0, bind(ServerSocket.class, server, 0));
		}
	}

	/**
	 * Expects a call to pass or to be refused by Ares.
	 *
	 * @param isAllowed whether it has to pass
	 * @param call      the call
	 */
	private static void assertAllowedOnlyIf(boolean isAllowed, ThrowingCallable call) {
		if (isAllowed) {
			assertThatCode(call).doesNotThrowAnyException();
		} else {
			assertThatThrownBy(call).isInstanceOf(SecurityException.class);
		}
	}

	/**
	 * Binds a server socket or a datagram socket.
	 *
	 * @param owner    the class whose method is called
	 * @param receiver the socket
	 * @param port     the port
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable bind(Class<?> owner, Object receiver, int port) {
		return call("connect", owner, "bind", new Class<?>[] { SocketAddress.class }, receiver,
				new InetSocketAddress(LOOPBACK, port));
	}

	/**
	 * Waiting on a port needs an entry for that port. An entry to connect to every
	 * host and port does not allow it.
	 *
	 * @throws IOException if a socket cannot be made
	 */
	@Test
	void waitingOnAPortNeedsAListenerEntry() throws IOException {
		try (ServerSocket server = new ServerSocket(); DatagramSocket datagram = new DatagramSocket(null)) {
			allowInVersionTwo(new String[] { "*" }, new int[] { 0 }, 12345);
			assertThatCode(bind(ServerSocket.class, server, 12345)).doesNotThrowAnyException();
			assertRefused(bind(ServerSocket.class, server, 12346), LOOPBACK_TEXT + ":12346", NOT_LISTENED);
			assertRefused(bind(ServerSocket.class, server, 0), LOOPBACK_TEXT + ":0", NOT_LISTENED);
			assertThatCode(bind(DatagramSocket.class, datagram, 12345)).doesNotThrowAnyException();
			assertRefused(bind(DatagramSocket.class, datagram, 12346), LOOPBACK_TEXT + ":12346", NOT_LISTENED);
			assertThatCode(bind(DatagramSocket.class, datagram, 0)).doesNotThrowAnyException();
			allowInVersionTwo(new String[0], new int[0], 0);
			assertThatCode(bind(ServerSocket.class, server, 0)).doesNotThrowAnyException();
			assertRefused(bind(ServerSocket.class, server, 12345), LOOPBACK_TEXT + ":12345", NOT_LISTENED);
		}
	}

	/** An entry to wait on a port does not allow connecting to that port. */
	@Test
	void aListenerEntryIsNoConnectionEntry() {
		allowInVersionTwo(new String[0], new int[0], 12345);
		assertRefused(connectTo(new InetSocketAddress(LOOPBACK, 12345)), LOOPBACK_TEXT + ":12345",
				"security.advice.denial.reason.no.action.rule.network",
				Messages.localized("security.advice.action.connect"));
	}

	/**
	 * A client on this machine is served through a port the code may wait on, and
	 * no other rule is needed for it.
	 *
	 * @param form the way the connection was accepted
	 * @throws Exception if the connection cannot be made
	 */
	@ParameterizedTest
	@EnumSource(Form.class)
	void aLocalClientIsServedOnAListedPort(Form form) throws Exception {
		try (Connection connection = Connection.open(form)) {
			allowInVersionTwo(new String[0], new int[0], connection.port());
			assertThatCode(sendThrough(connection.accepted())).doesNotThrowAnyException();
			assertThatCode(receiveThrough(connection.accepted())).doesNotThrowAnyException();
			allowInVersionTwo(new String[0], new int[0], 0);
			assertThatCode(sendThrough(connection.accepted())).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { "*" }, new int[] { 0 }, connection.port() == 9 ? 10 : 9);
			assertRefused(sendThrough(connection.accepted()), LOOPBACK_TEXT + ":" + connection.port(), NOT_LISTENED);
			assertRefused(receiveThrough(connection.accepted()), LOOPBACK_TEXT + ":" + connection.port(), NOT_LISTENED);
		}
	}

	/**
	 * Tells whether the version 2 rules let the code serve a client.
	 *
	 * @param client the client's address, or null while the code starts to wait
	 * @param port   the port it reached
	 * @return true if a rule allows it
	 * @throws ReflectiveOperationException if the target cannot be made
	 */
	private boolean serves(byte[] client, int port) throws ReflectiveOperationException {
		InetAddress own = address(new byte[] { (byte) 192, 0, 2, 1 });
		Constructor<?> constructor = networkTargetType().getDeclaredConstructor(String.class, int.class,
				InetAddress.class, boolean.class, boolean.class, InetAddress.class);
		constructor.setAccessible(true);
		Object target = constructor.newInstance(own.getHostAddress(), port, own, true, true,
				client == null ? null : address(client));
		return networkHelper("refusalByVersionTwo", new Class<?>[] { networkTargetType() }, target) == null;
	}

	/**
	 * A client on another machine is served only if an entry for that port names
	 * its address. Port zero never opens a port to other machines.
	 *
	 * @throws ReflectiveOperationException if a target cannot be made
	 */
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	@Test
	void aClientFromOutsideHasToBeNamedForThePort() throws ReflectiveOperationException {
		allowInVersionTwo(new String[] { "*" }, new int[] { 0 }, 8080, 8081, 0);
		set("sourcesAllowedToBeServed", new String[] { "198.51.100.0/25", "203.0.113.7", "2001:db8::/33" });
		set("portsAllowedToBeServedOn", new int[] { 8080, 8081, 8080 });
		assertThat(serves(new byte[] { (byte) 198, 51, 100, 127 }, 8080)).isTrue();
		assertThat(serves(new byte[] { (byte) 198, 51, 100, (byte) 128 }, 8080)).isFalse();
		assertThat(serves(new byte[] { (byte) 198, 51, 100, 127 }, 8081)).isFalse();
		assertThat(serves(new byte[] { (byte) 203, 0, 113, 7 }, 8081)).isTrue();
		assertThat(serves(new byte[] { (byte) 203, 0, 113, 6 }, 8081)).isFalse();
		assertThat(serves(new byte[] { (byte) 203, 0, 113, 7 }, 9000)).isFalse();
		byte[] sixth = { 0x20, 0x01, 0x0d, (byte) 0xb8, 0x7f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 };
		assertThat(serves(sixth, 8080)).isTrue();
		sixth[4] = (byte) 0x80;
		assertThat(serves(sixth, 8080)).isFalse();
		assertThat(serves(new byte[] { 0, 0, 0, 0 }, 9000)).as("unknown client").isFalse();
		assertThat(serves(new byte[] { (byte) 192, 0, 2, 1 }, 9000)).as("same machine, port zero").isTrue();
		assertThat(serves(null, 9000)).as("waiting itself").isFalse();
	}

	/**
	 * A range may write IPv4 addresses the IPv6 way. One that is IPv6 only covers
	 * no IPv4 client.
	 *
	 * @throws ReflectiveOperationException if a target cannot be made
	 */
	@Test
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	void aRangeCanWriteIpv4AsIpv6() throws ReflectiveOperationException {
		allowInVersionTwo(new String[0], new int[0], 1, 2, 3, 4, 5);
		set("sourcesAllowedToBeServed", new String[] { "::ffff:198.51.100.0/120", "::ffff:198.51.100.7",
				"::ffff:0:0/96", "::/0", "0.0.0.0/0" });
		set("portsAllowedToBeServedOn", new int[] { 1, 2, 3, 4, 5 });
		byte[] seven = { (byte) 198, 51, 100, 7 };
		byte[] other = { (byte) 198, 51, 101, 7 };
		byte[] sixth = { 0x20, 0x01, 0x0d, (byte) 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 };
		assertThat(serves(seven, 1)).isTrue();
		assertThat(serves(other, 1)).isFalse();
		assertThat(serves(seven, 2)).isTrue();
		assertThat(serves(other, 2)).isFalse();
		assertThat(serves(other, 3)).isTrue();
		assertThat(serves(sixth, 3)).isFalse();
		assertThat(serves(other, 4)).isFalse();
		assertThat(serves(sixth, 4)).isTrue();
		assertThat(serves(other, 5)).isTrue();
		assertThat(serves(sixth, 5)).isFalse();
	}

	/**
	 * A real client whose address is neither the loopback one nor the one it
	 * reached is served only if an entry for the port names it. The client uses a
	 * network address of this machine to reach the loopback one. The system may
	 * replace that address on the way, so the one the server sees counts.
	 *
	 * @param form the way the connection is accepted
	 * @throws Exception if the connection cannot be made
	 */
	@ParameterizedTest
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	@EnumSource(Form.class)
	void aRealClientFromAnotherAddressHasToBeNamed(Form form) throws Exception {
		try (Connection connection = Connection.openFrom(form, networkAddress())) {
			String source = connection.clientAddress().getHostAddress();
			String ownEnd = LOOPBACK_TEXT + ":" + connection.port();
			for (ThrowingCallable use : List.of(sendThrough(connection.accepted()),
					receiveThrough(connection.accepted()))) {
				allowInVersionTwo(new String[0], new int[0], connection.port(), 0);
				set("sourcesAllowedToBeServed", new String[] { source });
				set("portsAllowedToBeServedOn", new int[] { connection.port() });
				assertThatCode(use).doesNotThrowAnyException();
				set("sourcesAllowedToBeServed", new String[] { "192.0.2.1" });
				assertRefused(use, ownEnd, NOT_SERVED);
				allowInVersionTwo(new String[0], new int[0], 0);
				assertRefused(use, ownEnd, NOT_LISTENED);
			}
		}
		set("sourcesAllowedToBeServed", new String[0]);
		set("portsAllowedToBeServedOn", new int[0]);
	}

	/**
	 * Finds an IPv4 address of this machine, other than the loopback one, from
	 * which a client reaches the loopback one. One of a VPN may not.
	 *
	 * @return the address; the test is skipped where there is none
	 * @throws IOException if the interfaces cannot be read
	 */
	private static InetAddress networkAddress() throws IOException {
		return NetworkInterface.networkInterfaces().flatMap(NetworkInterface::inetAddresses)
				.filter(address -> address.getAddress().length == 4 && !address.isLoopbackAddress())
				.filter(NetworkSystemContract::reachesLoopback).findFirst()
				.orElseGet(() -> Assumptions.abort("no network address of this machine reaches the loopback one"));
	}

	/**
	 * Tells whether a client using an address can connect to the loopback one.
	 *
	 * @param source the address of the client
	 * @return {@code true} if it can
	 */
	private static boolean reachesLoopback(InetAddress source) {
		try (ServerSocket server = new ServerSocket(0, 1, LOOPBACK); Socket client = new Socket()) {
			client.bind(new InetSocketAddress(source, 0));
			client.connect(server.getLocalSocketAddress(), CONNECT_MILLISECONDS);
			return true;
		} catch (IOException unreachable) {
			return false;
		}
	}

	/**
	 * A server socket made from a channel is of a class inside the JDK. Binding it
	 * is judged like binding any other server socket.
	 *
	 * @throws IOException if the channel cannot be made
	 */
	@Test
	void aServerSocketOfAChannelNeedsAListenerEntry() throws IOException {
		try (ServerSocketChannel channel = ServerSocketChannel.open()) {
			ServerSocket server = channel.socket();
			allowInVersionTwo(new String[0], new int[0], 12345);
			assertThatCode(bind(server.getClass(), server, 12345)).doesNotThrowAnyException();
			assertRefused(bind(server.getClass(), server, 12346), LOOPBACK_TEXT + ":12346", NOT_LISTENED);
		}
	}

	/**
	 * A datagram channel receives by the same rules as a datagram socket.
	 *
	 * @throws IOException if the channel cannot be made
	 */
	@Test
	void aDatagramChannelReceivesByItsOwnPortOrItsPeer() throws IOException {
		Class<?>[] types = { ByteBuffer.class };
		try (DatagramChannel channel = DatagramChannel.open().bind(new InetSocketAddress(LOOPBACK, 0))) {
			int port = ((InetSocketAddress) channel.getLocalAddress()).getPort();
			ThrowingCallable receive = call("receive", DatagramChannel.class, "receive", types, channel,
					ByteBuffer.allocate(1));
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 9 });
			assertRefused(receive, LOOPBACK_TEXT + ":" + port, NOT_LISTENED);
			allowInVersionTwo(new String[0], new int[0], port);
			assertThatCode(receive).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 9 });
			channel.connect(new InetSocketAddress(LOOPBACK, 9));
			assertThatCode(receive).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 10 });
			assertThatThrownBy(receive).isInstanceOf(SecurityException.class);
			allowInVersionTwo(new String[0], new int[0], port);
			assertThatCode(receive).doesNotThrowAnyException();
		}
	}

	/**
	 * A datagram socket may receive when its own port is listed, or from the
	 * allowed computer it is connected to. An entry for a port the system picks is
	 * enough while it is not connected. An address left in the packet does not
	 * matter.
	 *
	 * @throws IOException if the socket cannot be made
	 */
	@Test
	void aDatagramSocketReceivesByItsOwnPortOrItsPeer() throws IOException {
		DatagramPacket reused = new DatagramPacket(new byte[1], 1, new InetSocketAddress(LOOPBACK, 7));
		Class<?>[] types = { DatagramPacket.class };
		try (DatagramSocket socket = new DatagramSocket(0, LOOPBACK)) {
			ThrowingCallable receive = call("receive", DatagramSocket.class, "receive", types, socket, reused);
			allowInVersionTwo(new String[] { "*" }, new int[] { 0 });
			assertRefused(receive, LOOPBACK_TEXT + ":" + socket.getLocalPort(), NOT_LISTENED);
			allowInVersionTwo(new String[0], new int[0], 0);
			assertThatCode(receive).doesNotThrowAnyException();
			allowInVersionTwo(new String[0], new int[0], socket.getLocalPort());
			assertThatCode(receive).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 9 });
			socket.connect(LOOPBACK, 9);
			assertThatCode(receive).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 10 });
			assertThatThrownBy(receive).isInstanceOf(SecurityException.class);
			allowInVersionTwo(new String[0], new int[0], socket.getLocalPort());
			assertThatCode(receive).doesNotThrowAnyException();
			assertRefused(call("send", DatagramSocket.class, "send", types, socket, reused), LOOPBACK_TEXT + ":7",
					"security.advice.denial.reason.no.action.rule.network",
					Messages.localized("security.advice.action.send"));
		}
	}

	/**
	 * Urgent data is judged like sending, but only where a version 2 rule exists,
	 * so nothing changes under a version 1 policy.
	 *
	 * @throws Exception if the connection cannot be made
	 */
	@Test
	void urgentDataIsJudgedOnlyBesideVersionTwoRules() throws Exception {
		try (Connection connection = Connection.open(Form.SOCKET)) {
			ThrowingCallable urgent = call("send", Socket.class, "sendUrgentData", new Class<?>[] { int.class },
					connection.client(), 1);
			allow(new String[0], new int[0]);
			assertThatCode(urgent).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { connection.port() });
			assertThatCode(urgent).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { "evil.example.org" }, new int[] { 80 });
			assertThatThrownBy(urgent).isInstanceOf(SecurityException.class)
					.hasMessageContaining(LOOPBACK_TEXT + ":" + connection.port());
			set("hostsAllowedToBeSentTo", new String[] { LOOPBACK_TEXT });
			set("portsAllowedToBeSentTo", new int[] { 0 });
			assertThatCode(urgent).as("version 1 rule beside it").doesNotThrowAnyException();
		}
	}

	/** Settings that lost a host or a port are refused, not guessed. */
	@Test
	void versionTwoListsOfDifferentLengthAreRefused() {
		allowInVersionTwo(new String[] { "a.example.org" }, new int[] { 1, 2 });
		assertThatThrownBy(connectTo(InetSocketAddress.createUnresolved("a.example.org", 1)))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining(Messages.localized("security.advice.network.allowed.size", "connect", 1, 2));
	}

	/**
	 * A request of an HTTP client opens a connection as well, so without a connect
	 * rule it is refused for connecting.
	 *
	 * @param method the way to send the request
	 */
	@ParameterizedTest
	@ValueSource(strings = { "send", "sendAsync" })
	void aRequestAlsoNeedsConnect(String method) {
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		ThrowingCallable request = request(HttpClient.Redirect.NEVER, method);
		assertThatCode(request).doesNotThrowAnyException();
		set("hostsAllowedToBeConnectedTo", new String[0]);
		set("portsAllowedToBeConnectedTo", new int[0]);
		assertRefused(request, "good.example.org:80", "security.advice.denial.reason.no.action.rule.network",
				Messages.localized("security.advice.action.connect"));
	}

	/**
	 * A client that follows redirects may end up at any address, so it needs a
	 * policy that allows every host and port, whatever the first address is.
	 *
	 * @param redirect when the client follows redirects
	 */
	@ParameterizedTest
	@EnumSource(value = HttpClient.Redirect.class, names = "NEVER", mode = EnumSource.Mode.EXCLUDE)
	void aClientFollowingRedirectsNeedsEveryAddress(HttpClient.Redirect redirect) {
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		assertThatThrownBy(request(redirect, "send")).isInstanceOf(SecurityException.class)
				.hasMessageContaining("HttpClient.Redirect.NEVER");
		assertThatThrownBy(request(redirect, "sendAsync")).isInstanceOf(SecurityException.class)
				.hasMessageContaining("HttpClient.Redirect.NEVER");
		allow(new String[] { "*" }, new int[] { 80 });
		assertThatThrownBy(request(redirect, "send")).isInstanceOf(SecurityException.class);
		allow(new String[] { "*" }, new int[] { 0 });
		assertThatCode(request(redirect, "send")).doesNotThrowAnyException();
	}

	/**
	 * Enters the check for a request to {@code good.example.org}.
	 *
	 * @param redirect when the client follows redirects
	 * @param method   {@code send} or {@code sendAsync}
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable request(HttpClient.Redirect redirect, String method) {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://good.example.org/")).build();
		HttpResponse.BodyHandler<Void> discarding = HttpResponse.BodyHandlers.discarding();
		return call("send", HttpClient.class, method,
				new Class<?>[] { HttpRequest.class, HttpResponse.BodyHandler.class },
				HttpClient.newBuilder().followRedirects(redirect).build(), request, discarding);
	}

	/**
	 * A datagram socket that is not connected may receive only where the policy
	 * allows the port it listens on, whatever address the packet handed over
	 * carries.
	 *
	 * @throws IOException if an endpoint cannot be opened
	 */
	@Test
	void anUnconnectedReceiveIsJudgedByWhereItListens() throws IOException {
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0));
				DatagramChannel channel = DatagramChannel.open().bind(new InetSocketAddress(LOOPBACK, 0))) {
			int channelPort = ((InetSocketAddress) channel.getLocalAddress()).getPort();
			DatagramPacket packet = new DatagramPacket(new byte[1], 1, LOOPBACK, 12345);
			allow(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
			assertRefused(receive(socket, packet), LOOPBACK_TEXT + ":" + socket.getLocalPort(), NOT_ALLOWED);
			assertRefused(receive(channel), LOOPBACK_TEXT + ":" + channelPort, NOT_ALLOWED);
			allow(new String[0], new int[0]);
			assertRefused(receive(socket, new DatagramPacket(new byte[1], 1)),
					LOOPBACK_TEXT + ":" + socket.getLocalPort(), "security.advice.denial.reason.no.rule.network");
			allow(new String[] { LOOPBACK_TEXT, LOOPBACK_TEXT }, new int[] { socket.getLocalPort(), channelPort });
			assertThatCode(receive(socket, packet)).doesNotThrowAnyException();
			assertThatCode(receive(channel)).doesNotThrowAnyException();
		}
	}

	/**
	 * After a permitted send, the answer may be received, unless the policy allows
	 * only sending there.
	 *
	 * @throws IOException if the socket cannot be opened
	 */
	@Test
	void theAnswerToAPermittedSendMayBeReceived() throws IOException {
		DatagramPacket packet = new DatagramPacket(new byte[1], 1, LOOPBACK, 12345);
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0));
				DatagramSocket other = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
			allow(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
			assertThatCode(
					call("send", DatagramSocket.class, "send", new Class<?>[] { DatagramPacket.class }, socket, packet))
							.doesNotThrowAnyException();
			assertThatCode(receive(socket, new DatagramPacket(new byte[1], 1))).doesNotThrowAnyException();
			set("hostsAllowedToBeReceivedFrom", new String[0]);
			set("portsAllowedToBeReceivedFrom", new int[0]);
			assertThatThrownBy(receive(socket, packet)).isInstanceOf(SecurityException.class);
			assertThatCode(
					call("send", DatagramSocket.class, "send", new Class<?>[] { DatagramPacket.class }, other, packet))
							.doesNotThrowAnyException();
			allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
			assertThatThrownBy(receive(other, packet)).isInstanceOf(SecurityException.class);
		}
	}

	/**
	 * Enters the check for receiving a datagram.
	 *
	 * @param end    the socket or channel
	 * @param packet the packet handed over, if any
	 * @return the call, to run inside an assertion
	 */
	private ThrowingCallable receive(Object end, Object... packet) {
		return packet.length == 0
				? call("receive", DatagramChannel.class, "receive", new Class<?>[] { ByteBuffer.class }, end,
						ByteBuffer.allocate(1))
				: call("receive", DatagramSocket.class, "receive", new Class<?>[] { DatagramPacket.class }, end,
						packet);
	}

	/**
	 * Looking up a host asks a name service about it, so only a host the policy
	 * names for any action may be looked up. A complete address and the own host
	 * need no question. A refusal shows no port, as a lookup has none.
	 */
	@Test
	void onlyAHostNamedInThePolicyIsLookedUp() {
		allow(new String[0], new int[0]);
		set("hostsAllowedToBeSentTo", new String[] { "good.example.org" });
		set("portsAllowedToBeSentTo", new int[] { 80 });
		Class<?>[] text = { String.class };
		Class<?>[] endpoint = { String.class, int.class };
		assertThatCode(call("connect", InetAddress.class, "getByName", text, null, "good.example.org"))
				.doesNotThrowAnyException();
		assertThatCode(call("connect", InetAddress.class, "getByName", text, null, ALLOWED_ADDRESS))
				.doesNotThrowAnyException();
		assertThatCode(call("connect", InetAddress.class, "getAllByName", text, null, "localhost"))
				.doesNotThrowAnyException();
		assertThatCode(call("connect", InetSocketAddress.class, "<init>", endpoint, null, "good.example.org", 443))
				.doesNotThrowAnyException();
		for (String lookup : new String[] { "getByName", "getAllByName" }) {
			assertRefused(call("connect", InetAddress.class, lookup, text, null, "evil.example.org"),
					"evil.example.org", NOT_ALLOWED);
		}
		assertRefused(call("connect", InetSocketAddress.class, "<init>", endpoint, null, "evil.example.org", 80),
				"evil.example.org", NOT_ALLOWED);
		assertThatThrownBy(call("connect", InetAddress.class, "getByName", text, null, "evil.example.org"))
				.hasMessageNotContaining(":-1");
		assertThatThrownBy(call("connect", InetAddress.class, "getLocalHost", NO_TYPES, null))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * Asking whose address it is, or whether it answers, is judged by the address.
	 * An address that carries its name already asks nobody for it, but it does for
	 * the canonical name.
	 *
	 * @throws UnknownHostException never, as no name is looked up
	 */
	@Test
	void anAddressIsAskedAboutOnlyIfAllowed() throws UnknownHostException {
		InetAddress other = address(new byte[] { (byte) 192, 0, 2, 7 });
		InetAddress allowed = address(new byte[] { (byte) 192, 0, 2, 1 });
		InetAddress named = InetAddress.getByAddress("evil.example.org", new byte[] { (byte) 192, 0, 2, 7 });
		allow(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
		for (String question : new String[] { "getHostName", "getCanonicalHostName", "isReachable" }) {
			assertThatThrownBy(call("connect", InetAddress.class, question, NO_TYPES, other))
					.isInstanceOf(SecurityException.class).hasMessageContaining(other.getHostAddress());
			assertThatCode(call("connect", InetAddress.class, question, NO_TYPES, allowed)).doesNotThrowAnyException();
		}
		assertThatThrownBy(
				call("connect", InetSocketAddress.class, "getHostName", NO_TYPES, new InetSocketAddress(other, 80)))
						.isInstanceOf(SecurityException.class);
		assertThatCode(call("connect", InetAddress.class, "getHostName", NO_TYPES, named)).doesNotThrowAnyException();
		assertThatThrownBy(call("connect", InetAddress.class, "getCanonicalHostName", NO_TYPES, named))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * A channel and the socket it hands out are one socket, so the answer to a
	 * permitted send through one may be received through the other. Another socket
	 * may not receive it.
	 *
	 * @throws IOException if a channel cannot be opened
	 */
	@Test
	void aChannelAndItsSocketShareTheAnswer() throws IOException {
		InetSocketAddress peer = new InetSocketAddress(LOOPBACK, 12345);
		DatagramPacket packet = new DatagramPacket(new byte[1], 1, LOOPBACK, 12345);
		InetSocketAddress anyPort = new InetSocketAddress(LOOPBACK, 0);
		try (DatagramChannel first = DatagramChannel.open().bind(anyPort);
				DatagramChannel second = DatagramChannel.open().bind(anyPort);
				DatagramChannel silent = DatagramChannel.open().bind(anyPort)) {
			allow(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
			assertThatCode(call("send", DatagramChannel.class, "send",
					new Class<?>[] { ByteBuffer.class, SocketAddress.class }, first, ByteBuffer.allocate(1), peer))
							.doesNotThrowAnyException();
			assertThatCode(receive(first.socket(), packet)).doesNotThrowAnyException();
			assertThatCode(call("send", DatagramSocket.class, "send", new Class<?>[] { DatagramPacket.class },
					second.socket(), packet)).doesNotThrowAnyException();
			assertThatCode(receive(second)).doesNotThrowAnyException();
			assertThatThrownBy(receive(silent)).isInstanceOf(SecurityException.class);
			assertThatThrownBy(receive(silent.socket(), packet)).isInstanceOf(SecurityException.class);
		}
	}

	/**
	 * A version 2 entry for the computer lets a socket receive the answer to what
	 * it sent there, but only while the entry stands.
	 *
	 * @throws IOException if the socket cannot be opened
	 */
	@Test
	void theAnswerToASendUnderVersionTwoMayBeReceived() throws IOException {
		DatagramPacket packet = new DatagramPacket(new byte[1], 1, LOOPBACK, 12345);
		try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
			allowInVersionTwo(new String[] { LOOPBACK_TEXT }, new int[] { 12345 });
			assertThatThrownBy(receive(socket, packet)).isInstanceOf(SecurityException.class);
			assertThatCode(
					call("send", DatagramSocket.class, "send", new Class<?>[] { DatagramPacket.class }, socket, packet))
							.doesNotThrowAnyException();
			assertThatCode(receive(socket, packet)).doesNotThrowAnyException();
			allowInVersionTwo(new String[] { ALLOWED_ADDRESS }, new int[] { 443 });
			assertThatThrownBy(receive(socket, packet)).isInstanceOf(SecurityException.class);
		}
	}

	/**
	 * A version 2 entry lets the code look up the host it names, whatever its port
	 * is. A name without a dot other than localhost covers only itself, and a port
	 * to wait on names no host.
	 */
	@Test
	void aHostNamedInVersionTwoMayBeLookedUp() {
		Class<?>[] text = { String.class };
		allowInVersionTwo(new String[] { "good.example.org", "db" }, new int[] { 80, 81 }, 12345);
		for (String host : new String[] { "good.example.org", "a.good.example.org", "db" }) {
			assertThatCode(call("connect", InetAddress.class, "getByName", text, null, host))
					.doesNotThrowAnyException();
		}
		for (String host : new String[] { "evil.example.org", "evil.db" }) {
			assertRefused(call("connect", InetAddress.class, "getByName", text, null, host), host, NOT_ALLOWED);
		}
		allowInVersionTwo(new String[] { "localhost" }, new int[] { 80 });
		assertThatCode(call("connect", InetAddress.class, "getByName", text, null, "app.localhost"))
				.doesNotThrowAnyException();
		assertRefused(call("connect", InetAddress.class, "getByName", text, null, "applocalhost"), "applocalhost",
				NOT_ALLOWED);
		allowInVersionTwo(new String[0], new int[0], 12345);
		assertRefused(call("connect", InetAddress.class, "getByName", text, null, "good.example.org"),
				"good.example.org", "security.advice.denial.reason.no.action.rule.network",
				Messages.localized("security.advice.action.connect"));
	}

	/**
	 * A version 2 entry covers a request to its host. A client that follows
	 * redirects needs one for every host and port.
	 */
	@Test
	void aRequestUnderVersionTwoNeedsItsHostOrEveryHost() {
		allowInVersionTwo(new String[] { "good.example.org" }, new int[] { 80 });
		assertThatCode(request(HttpClient.Redirect.NEVER, "send")).doesNotThrowAnyException();
		assertThatThrownBy(request(HttpClient.Redirect.ALWAYS, "send")).isInstanceOf(SecurityException.class)
				.hasMessageContaining("HttpClient.Redirect.NEVER");
		allowInVersionTwo(new String[] { "*" }, new int[] { 80 });
		assertThatThrownBy(request(HttpClient.Redirect.ALWAYS, "send")).isInstanceOf(SecurityException.class);
		allowInVersionTwo(new String[] { "*" }, new int[] { 0 });
		assertThatCode(request(HttpClient.Redirect.ALWAYS, "send")).doesNotThrowAnyException();
	}
}
