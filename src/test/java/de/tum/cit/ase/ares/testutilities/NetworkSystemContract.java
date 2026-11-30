package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnknownHostException;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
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
	private void allow(String[] hosts, int[] ports) {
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
	private void set(String name, Object value) {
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
	private ThrowingCallable call(String action, Class<?> owner, String method, Class<?>[] parameterTypes,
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
	private static void assertRefused(ThrowingCallable call, String target, String reasonKey, Object... details) {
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
	 * URI, as host and port or as a bracketed IPv6 address with port, and addresses
	 * with or without a port.
	 *
	 * @return one row per written target
	 * @throws Exception if a URL cannot be built
	 */
	static Stream<Arguments> writtenTargets() throws Exception {
		byte[] ipv6LoopbackBytes = new byte[16];
		ipv6LoopbackBytes[15] = 1;
		String ipv6Loopback = address(ipv6LoopbackBytes).getHostAddress();
		return Stream.of(Arguments.of(URI.create("http://evil.example.org/path"), "evil.example.org:80"),
				Arguments.of(URI.create("https://evil.example.org/path"), "evil.example.org:443"),
				Arguments.of(URI.create("http://evil.example.org:8080/"), "evil.example.org:8080"),
				Arguments.of(URI.create("ftp://evil.example.org/"), "evil.example.org:-1"),
				Arguments.of(URI.create("//evil.example.org/path"), "evil.example.org:-1"),
				Arguments.of(URI.create("http://evil.example.org/path").toURL(), "evil.example.org:80"),
				Arguments.of(URI.create("ftp://evil.example.org/").toURL(), "evil.example.org:21"),
				Arguments.of("evil.example.org:80", "evil.example.org:80"),
				Arguments.of("http://evil.example.org/path", "evil.example.org:80"),
				Arguments.of("[" + ipv6Loopback + "]:80", ipv6Loopback + ":80"),
				Arguments.of(LOOPBACK, LOOPBACK_TEXT + ":-1"),
				Arguments.of(new InetSocketAddress(LOOPBACK, 80), LOOPBACK_TEXT + ":80"));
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

	/** A caller outside the supervised package is not checked. */
	@Test
	void callerOutsideTheSupervisedPackageIsNotChecked() {
		allow(new String[0], new int[0]);
		set("restrictedPackage", "some.other.package");
		assertThatCode(connectTo(InetSocketAddress.createUnresolved("good.example.org", 443)))
				.doesNotThrowAnyException();
	}
}
